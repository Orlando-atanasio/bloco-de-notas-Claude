package com.example.utils

import androidx.annotation.VisibleForTesting
import com.example.data.local.NoteEntity
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.Note
import com.example.data.model.NoteFormat
import com.example.data.model.TableData
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.IOException
import java.io.StringReader

/**
 * Erros tipados e controlados do fluxo de desbloqueio e migração sob demanda (Etapa 2B.2b).
 * Nenhuma mensagem expõe `noteId`, senhas, hashes, salts, chaves ou conteúdo cifrado.
 */
sealed class NoteProtectionError(val userMessage: String) {
    data object IncorrectLegacyPassword : NoteProtectionError("Senha incorreta.")
    data object InvalidEnvelope : NoteProtectionError("Não foi possível validar os dados protegidos desta nota.")
    data object AuthenticationFailed : NoteProtectionError("Senha incorreta ou dados protegidos inválidos.")
    data object UnsupportedCryptoVersion : NoteProtectionError("Esta nota usa uma versão de proteção não suportada.")
    data object PersistenceFailed : NoteProtectionError("Não foi possível salvar a proteção da nota no momento.")
    data object SessionClosed : NoteProtectionError("A sessão protegida foi encerrada. Tente novamente.")
    data object NoteNotFound : NoteProtectionError("Esta nota não está mais disponível.")
    data object MigrationFailed : NoteProtectionError("Não foi possível concluir a atualização de proteção da nota.")
    data object OperationNotAllowed : NoteProtectionError("Esta operação não é permitida para o estado atual da nota.")
    data object ConcurrentModification : NoteProtectionError("Os dados de proteção da nota foram alterados. Tente novamente.")
    data object PayloadTooLarge : NoteProtectionError("O conteúdo da nota excede o limite suportado para proteção.")
    data object InvalidNewPassword : NoteProtectionError("A nova senha informada é inválida.")
}

sealed class NoteUnlockOutcome {
    data class Success(
        val unlockedNote: Note,
        val migratedFromLegacy: Boolean,
        val sessionGeneration: Long = 0L
    ) : NoteUnlockOutcome()

    data class Failure(
        val error: NoteProtectionError
    ) : NoteUnlockOutcome()
}

sealed class NoteLockUpdateOutcome {
    data object Success : NoteLockUpdateOutcome()
    data class Failure(val error: NoteProtectionError) : NoteLockUpdateOutcome()
}

sealed class NoteLockRemovalOutcome {
    data class Success(val unlockedNote: Note) : NoteLockRemovalOutcome()
    data class Failure(val error: NoteProtectionError) : NoteLockRemovalOutcome()
}

sealed class ProtectedNoteSaveOutcome {
    data class Success(
        val savedNote: Note,
        val sessionGeneration: Long
    ) : ProtectedNoteSaveOutcome()

    data class Failure(val error: NoteProtectionError) : ProtectedNoteSaveOutcome()
}

sealed class ProtectedNotePasswordChangeOutcome {
    data class Success(
        val sessionGeneration: Long,
        val sessionPreserved: Boolean = true
    ) : ProtectedNotePasswordChangeOutcome()

    data class Failure(val error: NoteProtectionError) : ProtectedNotePasswordChangeOutcome()
}

/**
 * Payload sensível integral protegido dentro do envelope V1 (Etapa 2B.2b).
 * Preserva todos os campos sensíveis de [NoteEntity] de forma fiel e reversível.
 */
data class ProtectedNotePayloadV1(
    val payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
    val title: String,
    val body: String,
    val subtitle: String? = null,
    val checklistJson: String? = null,
    val tableJson: String? = null,
    val formatJson: String? = null,
    val bodySpansJson: String? = null,
    val pageBackground: String? = null,
    val pageColor: String? = null,
    val passwordHint: String? = null,
    val hasScan: Boolean = false,
    val scanDataUrl: String? = null,
    val drawingDataUrl: String? = null
)

internal class PreparedNoteMigration(
    val envelopeJson: String,
    val payload: ProtectedNotePayloadV1,
    val dek: ByteArray
)

internal class DecryptedNoteData(
    val payload: ProtectedNotePayloadV1,
    val dek: ByteArray
)

internal class NoteProtectionFailureException(
    val error: NoteProtectionError
) : RuntimeException(error.userMessage)

/**
 * Coordenador criptográfico para migração sob demanda (V0 legado -> V1) e abertura de notas V1.
 * Utiliza exclusivamente as APIs aprovadas de [CryptoManager] e [LockUtils].
 */
object NoteProtectionCoordinator {
    // Limite seguro considerando overhead Base64 (~33%) e o limite de ~2 MB por linha do CursorWindow SQLite no Android.
    const val MAX_PROTECTED_PAYLOAD_BYTES: Int = 1_400_000
    const val MIN_PROTECTED_PASSWORD_LENGTH: Int = 6

    private val gson = GsonBuilder().disableHtmlEscaping().create()
    private val checklistType = object : TypeToken<List<ChecklistItem>>() {}.type
    private val spansType = object : TypeToken<List<BodySpan>>() {}.type
    private val tablesType = object : TypeToken<List<TableData>>() {}.type

    private val payloadAllowedKeys = setOf(
        "payloadSchemaVersion",
        "title",
        "body",
        "subtitle",
        "checklistJson",
        "tableJson",
        "formatJson",
        "bodySpansJson",
        "pageBackground",
        "pageColor",
        "passwordHint",
        "hasScan",
        "scanDataUrl",
        "drawingDataUrl"
    )

    fun extractPayloadFromLegacyEntity(entity: NoteEntity): ProtectedNotePayloadV1 =
        ProtectedNotePayloadV1(
            payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
            title = entity.title,
            body = entity.body,
            subtitle = entity.subtitle,
            checklistJson = entity.checklistJson,
            tableJson = entity.tableJson,
            formatJson = entity.formatJson,
            bodySpansJson = entity.bodySpansJson,
            pageBackground = entity.pageBackground,
            pageColor = entity.pageColor,
            passwordHint = entity.passwordHint,
            hasScan = entity.hasScan,
            scanDataUrl = entity.scanDataUrl,
            drawingDataUrl = entity.drawingDataUrl
        )

    fun serializePayload(payload: ProtectedNotePayloadV1): String {
        if (payload.payloadSchemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        }
        return gson.toJson(payload)
    }

    fun parsePayloadJsonStrict(json: String): ProtectedNotePayloadV1 {
        if (json.isBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        val reader = JsonReader(StringReader(json)).apply {
            strictness = Strictness.STRICT
        }
        val element = try {
            JsonParser.parseReader(reader)
        } catch (_: JsonParseException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        } catch (_: MalformedJsonException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        } catch (_: IOException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        if (!element.isJsonObject) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        try {
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
            }
        } catch (_: MalformedJsonException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        } catch (_: IOException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        val obj = element.asJsonObject
        for (key in obj.keySet()) {
            if (key !in payloadAllowedKeys) {
                throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
            }
        }

        val schemaVersion = requirePayloadInt(obj, "payloadSchemaVersion")
        if (schemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        }

        return ProtectedNotePayloadV1(
            payloadSchemaVersion = schemaVersion,
            title = requirePayloadString(obj, "title"),
            body = requirePayloadString(obj, "body"),
            subtitle = optionalPayloadString(obj, "subtitle"),
            checklistJson = optionalPayloadString(obj, "checklistJson"),
            tableJson = optionalPayloadString(obj, "tableJson"),
            formatJson = optionalPayloadString(obj, "formatJson"),
            bodySpansJson = optionalPayloadString(obj, "bodySpansJson"),
            pageBackground = optionalPayloadString(obj, "pageBackground"),
            pageColor = optionalPayloadString(obj, "pageColor"),
            passwordHint = optionalPayloadString(obj, "passwordHint"),
            hasScan = requirePayloadBoolean(obj, "hasScan"),
            scanDataUrl = optionalPayloadString(obj, "scanDataUrl"),
            drawingDataUrl = optionalPayloadString(obj, "drawingDataUrl")
        )
    }

    /**
     * Prepara o envelope V1 autenticado para uma nota legada após a validação da senha antiga.
     * Transfere posse de [PreparedNoteMigration.dek] ao chamador (que deve limpá-la com [CryptoManager.wipe]
     * em `finally`). Em qualquer falha, limpa `dek` internamente antes de lançar.
     */
    internal fun prepareMigrationFromLegacy(
        entity: NoteEntity,
        passwordChars: CharArray,
        kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        maxPayloadBytes: Int = MAX_PROTECTED_PAYLOAD_BYTES
    ): PreparedNoteMigration {
        if (entity.id.isBlank() || !entity.isLocked || entity.cryptoVersion != 0) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        }
        val payload = extractPayloadFromLegacyEntity(entity)
        val payloadJson = try {
            serializePayload(payload)
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (_: OutOfMemoryError) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        }

        val payloadByteCount = payloadJson.toByteArray(Charsets.UTF_8).size
        if (payloadByteCount > maxPayloadBytes) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        }

        var dek: ByteArray? = null
        return try {
            dek = CryptoManager.generateDek()
            val contentCiphertext = CryptoManager.encryptTextWithDek(
                noteId = entity.id,
                dek = dek,
                plaintext = payloadJson,
                cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
                payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
            )
            val dekEnvelope = CryptoManager.wrapDekWithPassword(
                noteId = entity.id,
                dek = dek,
                password = passwordChars,
                iterations = kdfIterations,
                cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
                payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
            )
            val envelope = EncryptedNoteEnvelope.fromParts(dekEnvelope, contentCiphertext)
            CryptoManager.validateEncryptedNoteEnvelope(envelope)
            val envelopeJson = CryptoManager.toJson(envelope)
            // Valida round-trip estrutural estrito antes de persistir
            CryptoManager.parseEncryptedNoteEnvelopeJson(envelopeJson)
            val ownedDek = dek
            dek = null
            PreparedNoteMigration(
                envelopeJson = envelopeJson,
                payload = payload,
                dek = ownedDek
            )
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (ex: CryptoException) {
            throw NoteProtectionFailureException(mapCryptoExceptionForMigration(ex))
        } catch (_: OutOfMemoryError) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    /**
     * Constrói a entidade V1 persistida preservando metadados estruturais atuais de [fresh]
     * e limpando integralmente os campos sensíveis e o hash legado em claro.
     */
    fun buildMigratedEntity(
        fresh: NoteEntity,
        envelopeJson: String
    ): NoteEntity = fresh.copy(
        title = "",
        body = "",
        isLocked = true,
        lockSalt = null,
        lockHash = null,
        passwordHint = null,
        checklistJson = null,
        tableJson = null,
        subtitle = null,
        scanDataUrl = null,
        encryptedScanPath = fresh.scanDataUrl?.takeIf {
            it.isNotBlank() && !it.startsWith("data:", ignoreCase = true)
        },
        drawingDataUrl = null,
        formatJson = null,
        bodySpansJson = null,
        pageBackground = null,
        pageColor = null,
        cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
        encryptedEnvelopeJson = envelopeJson
    )

    /**
     * Decifra e valida uma nota já migrada (V1), transferindo posse de [DecryptedNoteData.dek]
     * ao chamador para registro no [NoteSessionVault] (o chamador deve zerá-la em `finally`).
     */
    internal fun decryptMigratedEntity(
        entity: NoteEntity,
        passwordChars: CharArray
    ): DecryptedNoteData {
        if (entity.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        }
        val rawEnvelope = entity.encryptedEnvelopeJson
        if (rawEnvelope.isNullOrBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        val envelope = try {
            CryptoManager.parseEncryptedNoteEnvelopeJson(rawEnvelope)
        } catch (ex: CryptoException.UnsupportedCryptoVersionException) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        } catch (_: CryptoException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        var dek: ByteArray? = null
        return try {
            dek = CryptoManager.unwrapDekWithPassword(
                noteId = entity.id,
                envelope = envelope.toProtectedDekEnvelope(),
                password = passwordChars
            )
            val payloadJson = CryptoManager.decryptTextWithDek(
                noteId = entity.id,
                dek = dek,
                ciphertext = envelope.toContentCiphertext(),
                cryptoVersion = envelope.cryptoVersion,
                payloadSchemaVersion = envelope.payloadSchemaVersion
            )
            val payload = parsePayloadJsonStrict(payloadJson)
            val ownedDek = dek
            dek = null
            DecryptedNoteData(payload = payload, dek = ownedDek)
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (ex: CryptoException) {
            throw NoteProtectionFailureException(mapCryptoExceptionForUnlock(ex))
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    /**
     * Verifica a senha contra o envelope V1 sem manter a DEK em memória (útil ao remover bloqueio).
     */
    fun verifyPasswordAndDecryptPayload(
        entity: NoteEntity,
        passwordChars: CharArray
    ): ProtectedNotePayloadV1 {
        val decrypted = decryptMigratedEntity(entity, passwordChars)
        return try {
            decrypted.payload
        } finally {
            CryptoManager.wipe(decrypted.dek)
        }
    }

    /**
     * Restaura a entidade desbloqueada com os dados decifrados do envelope V1.
     * Política D6: preserva integralmente conteúdo, título e `passwordHint` como informação da nota
     * após a remoção definitiva da senha, removendo apenas credenciais e envelope cifrado.
     */
    fun restoreUnlockedEntityFromPayload(
        fresh: NoteEntity,
        payload: ProtectedNotePayloadV1
    ): NoteEntity {
        val resolvedScanDataUrl = if (fresh.hasScan || !fresh.encryptedScanPath.isNullOrBlank()) {
            resolveDecryptedScanUrl(fresh.encryptedScanPath, payload.scanDataUrl)
        } else {
            null
        }
        val resolvedHasScan = !resolvedScanDataUrl.isNullOrBlank()
        return fresh.copy(
            title = payload.title,
            body = payload.body,
            isLocked = false,
            lockSalt = null,
            lockHash = null,
            passwordHint = payload.passwordHint,
            checklistJson = payload.checklistJson,
            tableJson = payload.tableJson,
            subtitle = payload.subtitle,
            hasScan = resolvedHasScan,
            scanDataUrl = resolvedScanDataUrl,
            encryptedScanPath = null,
            drawingDataUrl = payload.drawingDataUrl,
            formatJson = payload.formatJson,
            bodySpansJson = payload.bodySpansJson,
            pageBackground = payload.pageBackground,
            pageColor = payload.pageColor,
            cryptoVersion = 0,
            encryptedEnvelopeJson = null
        )
    }

    fun toDomainNote(
        entity: NoteEntity,
        isUnlockedTemp: Boolean,
        decryptedPayload: ProtectedNotePayloadV1? = null
    ): Note {
        val rawChecklist = decryptedPayload?.checklistJson ?: entity.checklistJson
        val rawTable = decryptedPayload?.tableJson ?: entity.tableJson
        val rawFormat = decryptedPayload?.formatJson ?: entity.formatJson
        val rawSpans = decryptedPayload?.bodySpansJson ?: entity.bodySpansJson
        val parsedTables = parseTablesJson(rawTable)
        val resolvedScanDataUrl = if (decryptedPayload != null) {
            if (entity.hasScan || !entity.encryptedScanPath.isNullOrBlank()) {
                resolveDecryptedScanUrl(entity.encryptedScanPath, decryptedPayload.scanDataUrl)
            } else {
                null
            }
        } else {
            entity.scanDataUrl
        }
        val resolvedHasScan = when {
            decryptedPayload != null -> !resolvedScanDataUrl.isNullOrBlank()
            entity.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && entity.isLocked ->
                entity.hasScan && !entity.encryptedScanPath.isNullOrBlank()
            else -> entity.hasScan && !entity.scanDataUrl.isNullOrBlank()
        }

        return Note(
            id = entity.id,
            folderId = entity.folderId,
            title = decryptedPayload?.title ?: entity.title,
            body = decryptedPayload?.body ?: entity.body,
            updatedAt = entity.updatedAt,
            timeFormatted = entity.timeFormatted,
            dateCategory = entity.dateCategory,
            isPinned = entity.isPinned,
            isLocked = entity.isLocked,
            isUnlockedTemp = isUnlockedTemp,
            lockSalt = entity.lockSalt,
            lockHash = entity.lockHash,
            passwordHint = decryptedPayload?.passwordHint ?: entity.passwordHint,
            checklist = parseChecklistJson(rawChecklist),
            table = parsedTables?.firstOrNull(),
            subtitle = decryptedPayload?.subtitle ?: entity.subtitle,
            hasScan = resolvedHasScan,
            scanDataUrl = resolvedScanDataUrl,
            drawingDataUrl = decryptedPayload?.drawingDataUrl ?: entity.drawingDataUrl,
            deletedAt = entity.deletedAt,
            format = parseFormatJson(rawFormat),
            bodySpans = parseBodySpansJson(rawSpans),
            pageBackground = decryptedPayload?.pageBackground ?: entity.pageBackground,
            pageColor = decryptedPayload?.pageColor ?: entity.pageColor,
            tables = parsedTables,
            cryptoVersion = entity.cryptoVersion
        )
    }

    fun noteToEntity(note: Note): NoteEntity {
        val serializedTables = serializeTablesJson(note.resolvedTables())
        return NoteEntity(
            id = note.id,
            folderId = note.folderId,
            title = note.title,
            body = note.body,
            updatedAt = note.updatedAt,
            timeFormatted = note.timeFormatted,
            dateCategory = note.dateCategory,
            isPinned = note.isPinned,
            isLocked = note.isLocked,
            lockSalt = note.lockSalt,
            lockHash = note.lockHash,
            passwordHint = note.passwordHint,
            checklistJson = note.checklist?.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) },
            tableJson = serializedTables,
            subtitle = note.subtitle,
            hasScan = note.hasScan,
            scanDataUrl = note.scanDataUrl,
            drawingDataUrl = note.drawingDataUrl,
            deletedAt = note.deletedAt,
            formatJson = note.format?.let { gson.toJson(it) },
            bodySpansJson = note.bodySpans?.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) },
            pageBackground = note.pageBackground,
            pageColor = note.pageColor,
            cryptoVersion = note.cryptoVersion
        )
    }

    fun payloadFromDomainNote(note: Note): ProtectedNotePayloadV1 =
        ProtectedNotePayloadV1(
            payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
            title = note.title,
            body = note.body,
            subtitle = note.subtitle,
            checklistJson = note.checklist?.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) },
            tableJson = serializeTablesJson(note.resolvedTables()),
            formatJson = note.format?.let { gson.toJson(it) },
            bodySpansJson = note.bodySpans?.takeIf { it.isNotEmpty() }?.let { gson.toJson(it) },
            pageBackground = note.pageBackground,
            pageColor = note.pageColor,
            passwordHint = note.passwordHint,
            hasScan = note.hasScan,
            scanDataUrl = note.scanDataUrl,
            drawingDataUrl = note.drawingDataUrl
        )

    /**
     * Re-cifra [updatedPayload] utilizando exclusivamente a [dek] da sessão ativa para [noteId],
     * preservando integralmente os metadados e a DEK protegida de [existingEnvelopeJson] e gerando
     * novo nonce GCM aleatório de 12 bytes e nova tag de autenticação de 128 bits vinculada ao AAD.
     */
    internal fun reencryptEnvelopeWithSessionDek(
        noteId: String,
        existingEnvelopeJson: String,
        updatedPayload: ProtectedNotePayloadV1,
        dek: ByteArray,
        maxPayloadBytes: Int = MAX_PROTECTED_PAYLOAD_BYTES
    ): String {
        if (noteId.isBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
        }
        if (existingEnvelopeJson.isBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        if (updatedPayload.payloadSchemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        }

        val existingEnvelope = try {
            CryptoManager.parseEncryptedNoteEnvelopeJson(existingEnvelopeJson).also {
                CryptoManager.validateEncryptedNoteEnvelope(it)
            }
        } catch (ex: CryptoException.UnsupportedCryptoVersionException) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        } catch (_: CryptoException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        val payloadJson = try {
            serializePayload(updatedPayload)
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (_: OutOfMemoryError) {
            throw NoteProtectionFailureException(NoteProtectionError.PayloadTooLarge)
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8).size
        if (payloadBytes > maxPayloadBytes) {
            throw NoteProtectionFailureException(NoteProtectionError.PayloadTooLarge)
        }

        return try {
            var contentCiphertext = CryptoManager.encryptTextWithDek(
                noteId = noteId,
                dek = dek,
                plaintext = payloadJson,
                cryptoVersion = existingEnvelope.cryptoVersion,
                payloadSchemaVersion = existingEnvelope.payloadSchemaVersion
            )
            if (contentCiphertext.nonceBase64 == existingEnvelope.nonceBase64) {
                contentCiphertext = CryptoManager.encryptTextWithDek(
                    noteId = noteId,
                    dek = dek,
                    plaintext = payloadJson,
                    cryptoVersion = existingEnvelope.cryptoVersion,
                    payloadSchemaVersion = existingEnvelope.payloadSchemaVersion
                )
            }
            val updatedEnvelope = EncryptedNoteEnvelope.fromParts(
                dekEnvelope = existingEnvelope.toProtectedDekEnvelope(),
                contentCiphertext = contentCiphertext
            )
            CryptoManager.validateEncryptedNoteEnvelope(updatedEnvelope)
            val updatedJson = CryptoManager.toJson(updatedEnvelope)
            // Garante round-trip estrutural estrito antes da persistência no SQLite
            CryptoManager.parseEncryptedNoteEnvelopeJson(updatedJson)
            updatedJson
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (ex: CryptoException) {
            throw NoteProtectionFailureException(mapCryptoExceptionForUnlock(ex))
        } catch (_: OutOfMemoryError) {
            throw NoteProtectionFailureException(NoteProtectionError.PayloadTooLarge)
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.PersistenceFailed)
        }
    }

    /**
     * Rotaciona exclusivamente a proteção criptográfica da DEK no envelope V1 usando
     * [CryptoManager.rewrapEnvelopePassword], sem decifrar ou recifrar o conteúdo da nota.
     */
    internal fun rewrapV1EnvelopePassword(
        noteId: String,
        existingEnvelopeJson: String,
        currentPasswordChars: CharArray,
        newPasswordChars: CharArray,
        newIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): String {
        if (noteId.isBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
        }
        if (existingEnvelopeJson.isBlank()) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        if (newPasswordChars.size < MIN_PROTECTED_PASSWORD_LENGTH) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidNewPassword)
        }
        try {
            CryptoManager.wipe(CryptoManager.encodeCharsToUtf8Strict(newPasswordChars))
        } catch (_: CryptoException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidNewPassword)
        }

        val existingEnvelope = try {
            CryptoManager.parseEncryptedNoteEnvelopeJson(existingEnvelopeJson).also {
                CryptoManager.validateEncryptedNoteEnvelope(it)
            }
        } catch (_: CryptoException.UnsupportedCryptoVersionException) {
            throw NoteProtectionFailureException(NoteProtectionError.UnsupportedCryptoVersion)
        } catch (_: CryptoException) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }

        if (currentPasswordChars.isEmpty()) {
            throw NoteProtectionFailureException(NoteProtectionError.AuthenticationFailed)
        }
        try {
            CryptoManager.wipe(CryptoManager.encodeCharsToUtf8Strict(currentPasswordChars))
        } catch (_: CryptoException) {
            throw NoteProtectionFailureException(NoteProtectionError.AuthenticationFailed)
        }

        return try {
            val rotatedEnvelope = CryptoManager.rewrapEnvelopePassword(
                noteId = noteId,
                envelope = existingEnvelope,
                currentPassword = currentPasswordChars,
                newPassword = newPasswordChars,
                newIterations = newIterations
            )
            CryptoManager.validateEncryptedNoteEnvelope(rotatedEnvelope)
            val rotatedJson = CryptoManager.toJson(rotatedEnvelope)
            // Garante round-trip estrutural estrito antes da persistência no SQLite
            CryptoManager.parseEncryptedNoteEnvelopeJson(rotatedJson)
            rotatedJson
        } catch (ex: NoteProtectionFailureException) {
            throw ex
        } catch (ex: CryptoException) {
            throw NoteProtectionFailureException(mapCryptoExceptionForUnlock(ex))
        } catch (_: Exception) {
            throw NoteProtectionFailureException(NoteProtectionError.PersistenceFailed)
        }
    }

    private fun serializeTablesJson(allTables: List<TableData>): String? = when {
        allTables.isEmpty() -> null
        allTables.size == 1 -> gson.toJson(allTables.first())
        else -> gson.toJson(allTables)
    }

    private fun parseTablesJson(tableJson: String?): List<TableData>? =
        tableJson?.trim()?.let { raw ->
            runCatching {
                if (raw.startsWith("[")) {
                    gson.fromJson<List<TableData>>(raw, tablesType)?.takeIf { it.isNotEmpty() }
                } else {
                    gson.fromJson(raw, TableData::class.java)?.let { listOf(it) }
                }
            }.getOrNull()
        }

    private fun parseChecklistJson(checklistJson: String?): List<ChecklistItem>? =
        checklistJson?.let { runCatching { gson.fromJson<List<ChecklistItem>>(it, checklistType) }.getOrNull() }

    private fun parseFormatJson(formatJson: String?): NoteFormat? =
        formatJson?.let { runCatching { gson.fromJson(it, NoteFormat::class.java) }.getOrNull() }

    private fun parseBodySpansJson(bodySpansJson: String?): List<BodySpan>? =
        bodySpansJson?.let { runCatching { gson.fromJson<List<BodySpan>>(it, spansType) }.getOrNull() }

    private fun mapCryptoExceptionForMigration(ex: CryptoException): NoteProtectionError = when (ex) {
        is CryptoException.UnsupportedCryptoVersionException -> NoteProtectionError.UnsupportedCryptoVersion
        is CryptoException.InvalidPasswordOrCorruptedDataException -> NoteProtectionError.AuthenticationFailed
        else -> NoteProtectionError.MigrationFailed
    }

    private fun mapCryptoExceptionForUnlock(ex: CryptoException): NoteProtectionError = when (ex) {
        is CryptoException.UnsupportedCryptoVersionException -> NoteProtectionError.UnsupportedCryptoVersion
        is CryptoException.InvalidPasswordOrCorruptedDataException -> NoteProtectionError.AuthenticationFailed
        is CryptoException.InvalidKdfParametersException,
        is CryptoException.InvalidCryptoInputException -> NoteProtectionError.InvalidEnvelope
        else -> NoteProtectionError.InvalidEnvelope
    }

    private fun requirePayloadInt(obj: JsonObject, key: String): Int {
        if (!obj.has(key)) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonPrimitive || !el.asJsonPrimitive.isNumber) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        return el.asJsonPrimitive.asString.toIntOrNull()
            ?: throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
    }

    private fun requirePayloadString(obj: JsonObject, key: String): String {
        if (!obj.has(key)) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonPrimitive || !el.asJsonPrimitive.isString) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        return el.asString
    }

    private fun optionalPayloadString(obj: JsonObject, key: String): String? {
        if (!obj.has(key)) return null
        val el = obj.get(key) ?: return null
        if (el.isJsonNull) return null
        if (!el.isJsonPrimitive || !el.asJsonPrimitive.isString) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        return el.asString
    }

    private fun requirePayloadBoolean(obj: JsonObject, key: String): Boolean {
        if (!obj.has(key)) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonPrimitive || !el.asJsonPrimitive.isBoolean) {
            throw NoteProtectionFailureException(NoteProtectionError.InvalidEnvelope)
        }
        return el.asBoolean
    }

    private fun resolveDecryptedScanUrl(
        encryptedScanPath: String?,
        payloadScanDataUrl: String?
    ): String? {
        encryptedScanPath?.takeIf { it.isNotBlank() }?.let { return it }
        val raw = payloadScanDataUrl?.takeIf { it.isNotBlank() } ?: return null
        return ImageUtils.sanitizeInlineDataUrl(raw)
    }
}
