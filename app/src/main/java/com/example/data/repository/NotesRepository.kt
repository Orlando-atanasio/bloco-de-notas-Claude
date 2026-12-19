package com.example.data.repository

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.UserProfile
import com.example.utils.BackupManager
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.LockUtils
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteProtectionError
import com.example.utils.NoteProtectionFailureException
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteLockUpdateOutcome
import com.example.utils.NoteSessionClosedException
import com.example.utils.NoteSessionVault
import com.example.utils.NoteSessionVaultClosedException
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ProtectedNotePasswordChangeOutcome
import com.example.utils.ProtectedNotePayloadV1
import com.example.utils.ProtectedNoteSaveOutcome
import com.example.utils.ProtectedScanStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class NotesRepository @VisibleForTesting internal constructor(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: NotesPreferences,
    private val sessionVault: NoteSessionVault,
    private val kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
) {
    constructor(
        context: Context,
        db: AppDatabase,
        prefs: NotesPreferences
    ) : this(
        context = context,
        db = db,
        prefs = prefs,
        sessionVault = NoteSessionVault(),
        kdfIterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    )

    private val folderDao = db.folderDao()
    private val noteDao = db.noteDao()

    // Estado somente em memória da sessão desbloqueada (NUNCA persistido em disco)
    private val unlockedLegacyIds = MutableStateFlow<Set<String>>(emptySet())
    private val unlockedPayloads = MutableStateFlow<Map<String, ProtectedNotePayloadV1>>(emptyMap())

    private val sessionLock = Any()
    private val lockAllEpoch = AtomicLong(0L)
    private val nextSessionGeneration = AtomicLong(0L)
    private val noteLockVersions = ConcurrentHashMap<String, AtomicLong>()
    private val noteSessionGenerations = ConcurrentHashMap<String, Long>()
    private val noteSessionEnvelopeFingerprints = ConcurrentHashMap<String, String>()
    private val inFlightCommittedFingerprints = ConcurrentHashMap<String, InFlightCommittedState>()
    private val decryptedScanDataUrlCache = ConcurrentHashMap<String, Pair<String, String>>()
    private val noteOperationMutexes = ConcurrentHashMap<String, Mutex>()

    @Volatile
    private var isVaultClosed: Boolean = false

    @VisibleForTesting
    internal var onAfterLegacyVerifiedBeforeCryptoForTest: (suspend (noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onInsideMigrationTransactionBeforeWriteForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterMigrationCommitBeforeSessionRegisterForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onBatchCandidatesCollectedForTest: ((operation: String, noteIds: List<String>) -> Unit)? = null

    @VisibleForTesting
    internal var onInsideVerifyAndRemoveBeforeWriteForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterV1PayloadPreparedBeforeEncryptForTest: (suspend (noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterV1EncryptBeforeTransactionForTest: (suspend (noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onInsideV1SaveTransactionBeforeWriteForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterV1SaveCommitBeforeCacheUpdateForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onBeforeConditionalReadInvalidationForTest: ((noteId: String, generation: Long) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterPasswordRewrapBeforeTransactionForTest: (suspend (noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onInsidePasswordChangeTransactionBeforeWriteForTest: ((noteId: String) -> Unit)? = null

    @VisibleForTesting
    internal var onAfterPasswordChangeCommitBeforeSessionUpdateForTest: ((noteId: String) -> Unit)? = null

    companion object {
        const val TRASH_RETENTION_DAYS = 30L
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    }

    private data class CachedMappedNote(
        val entity: NoteEntity,
        val isUnlockedTemp: Boolean,
        val payload: ProtectedNotePayloadV1?,
        val domainNote: Note
    )

    val foldersFlow: Flow<List<Folder>> = folderDao.observeAll()
        .map { list -> list.map { it.toDomain() } }

    val notesFlow: Flow<List<Note>> = flow {
        val domainCache = HashMap<String, CachedMappedNote>()
        combine(
            noteDao.observeAll(),
            unlockedPayloads,
            unlockedLegacyIds
        ) { entities, _, legacyUnlocked ->
            suspend fun mapEntities(): List<Note> {
                val result = ArrayList<Note>(entities.size)
                val seenIds = HashSet<String>(entities.size * 2)

                for (entity in entities) {
                    if (
                        entity.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 &&
                        entity.isLocked
                    ) {
                        val resolved = resolveVerifiedV1ReadSession(entity)
                        val freshEntity = resolved.entity ?: continue
                        val isUnlockedTemp = resolved.payload != null
                        seenIds.add(freshEntity.id)
                        val cached = domainCache[freshEntity.id]
                        val mapped = if (
                            cached != null &&
                            cached.entity == freshEntity &&
                            cached.isUnlockedTemp == isUnlockedTemp &&
                            cached.payload == resolved.payload
                        ) {
                            cached.domainNote
                        } else {
                            mapV1DomainNote(
                                entity = freshEntity,
                                isUnlockedTemp = isUnlockedTemp,
                                decryptedPayload = resolved.payload
                            ).also { note ->
                                domainCache[freshEntity.id] = CachedMappedNote(
                                    entity = freshEntity,
                                    isUnlockedTemp = isUnlockedTemp,
                                    payload = resolved.payload,
                                    domainNote = note
                                )
                            }
                        }
                        result.add(mapped)
                    } else {
                        val isUnlockedTemp = legacyUnlocked.contains(entity.id)
                        seenIds.add(entity.id)
                        val cached = domainCache[entity.id]
                        val mapped = if (
                            cached != null &&
                            cached.entity == entity &&
                            cached.isUnlockedTemp == isUnlockedTemp &&
                            cached.payload == null
                        ) {
                            cached.domainNote
                        } else {
                            NoteProtectionCoordinator.toDomainNote(
                                entity = entity,
                                isUnlockedTemp = isUnlockedTemp,
                                decryptedPayload = null
                            ).also { note ->
                                domainCache[entity.id] = CachedMappedNote(
                                    entity = entity,
                                    isUnlockedTemp = isUnlockedTemp,
                                    payload = null,
                                    domainNote = note
                                )
                            }
                        }
                        result.add(mapped)
                    }
                }

                if (domainCache.size > seenIds.size) {
                    domainCache.keys.retainAll(seenIds)
                }
                return result
            }

            if (entities.size > 4) {
                withContext(Dispatchers.Default) { mapEntities() }
            } else {
                mapEntities()
            }
        }.collect { emit(it) }
    }

    val userProfileFlow: Flow<UserProfile> = prefs.userProfileFlow
    val notesGalleryViewFlow: Flow<Boolean> = prefs.notesGalleryViewFlow
    val darkModeFlow: Flow<Boolean> = prefs.isDarkModeFlow

    private fun noteMutex(noteId: String): Mutex =
        noteOperationMutexes.computeIfAbsent(noteId) { Mutex() }

    private fun noteLockVersion(noteId: String): AtomicLong =
        noteLockVersions.computeIfAbsent(noteId) { AtomicLong(0L) }

    private suspend fun <T> withSortedNoteMutexes(
        noteIds: Collection<String>,
        block: suspend () -> T
    ): T {
        val sortedIds = noteIds.distinct().sorted()
        suspend fun lockAt(index: Int): T {
            if (index >= sortedIds.size) {
                return block()
            }
            return noteMutex(sortedIds[index]).withLock {
                lockAt(index + 1)
            }
        }
        return lockAt(0)
    }

    suspend fun initializeIfNeeded() = withContext(Dispatchers.IO) {
        val starterCustomFolders = listOf(
            "folder-login-app" to "Login app",
            "folder-casa-reforma" to "Casa e reforma",
            "folder-servicos-prestados" to "Serviços prestados",
            "folder-investimentos" to "Investimentos",
            "folder-orcamento" to "Orçamento",
            "folder-emails" to "E-mails",
            "folder-prompt" to "Prompt",
            "folder-empresas-desqualificadas" to "Empresas desqualificadas",
            "folder-banco-corretora" to "Banco e corretora",
            "folder-automoveis" to "Automóveis",
            "folder-dicas-macetes" to "Dicas e macetes",
            "folder-usucapiao" to "Usucapião",
            "folder-licitacoes" to "Licitações",
            "folder-estudos-geral" to "Estudos em geral",
            "folder-telefonia-internet" to "Telefonia/internet",
            "folder-tabela-precos" to "Tabela/preços praticados",
            "folder-medicos-remedios" to "Médicos/remédios",
            "folder-filhos" to "Filhos",
            "folder-criacao-app" to "Criação de app",
            "folder-normas-padroes" to "Normas e padrões",
            "folder-comparativo-smartphones" to "Comparativo de smartphones",
            "folder-filmes" to "Filmes",
            "folder-supermercados" to "Supermercados",
            "folder-nomes-peixes" to "Nomes de peixes",
            "folder-ferramentas" to "Ferramentas",
            "folder-sites" to "Sites"
        )

        if (!prefs.isSeeded()) {
            val now = Instant.now()
            val timeStr = LocalDateTime.ofInstant(now, ZoneId.systemDefault()).format(TIME_FMT)
            val initialFolders = listOf(
                FolderEntity(
                    id = "all",
                    name = "Todas no Meu Phone",
                    isSystemRoot = true,
                    sortOrder = 0
                ),
                FolderEntity(
                    id = "notas",
                    name = "Notas",
                    isSystemRoot = false,
                    sortOrder = 1
                )
            ) + starterCustomFolders.mapIndexed { idx, (id, name) ->
                FolderEntity(
                    id = id,
                    name = name,
                    isSystemRoot = false,
                    sortOrder = 2 + idx
                )
            }
            val welcomeNote = Note(
                id = "note-boas-vindas",
                folderId = "notas",
                title = "Boas-vindas ao AnoteVocê",
                body = "Toque para editar. Use a barra de ferramentas para checklist, tabela, câmera e desenho.",
                updatedAt = now.toString(),
                timeFormatted = timeStr,
                dateCategory = "Hoje",
                isPinned = false,
                isLocked = false
            )
            db.withTransaction {
                folderDao.insertAll(initialFolders)
                noteDao.upsert(welcomeNote.toEntity())
            }
            prefs.markSeeded()
            prefs.markStarterFoldersV2()
            prefs.markStarterFoldersV3()
        } else {
            val folders = folderDao.getAllOnce()
            val allFolder = folders.firstOrNull { it.id == "all" }
            if (allFolder != null && allFolder.name != "Todas no Meu Phone") {
                folderDao.upsert(allFolder.copy(name = "Todas no Meu Phone"))
            }
            if (!prefs.hasStarterFoldersV3()) {
                val renameLegacyIds = mapOf(
                    "folder-login-app" to "Login app",
                    "folder-casa-reforma" to "Casa e reforma",
                    "folder-servicos-prestados" to "Serviços prestados"
                )
                for ((id, newName) in renameLegacyIds) {
                    val existing = folders.firstOrNull { it.id == id }
                    if (existing != null && existing.name != newName) {
                        folderDao.upsert(existing.copy(name = newName))
                    }
                }

                val existingNames = folders.map { it.name.trim().lowercase() }.toSet()
                val existingIds = folders.map { it.id }.toSet()
                var nextOrder = (folders.maxOfOrNull { it.sortOrder } ?: 1) + 1
                val toInsert = starterCustomFolders.mapNotNull { (id, name) ->
                    if (existingIds.contains(id) || existingNames.contains(name.lowercase())) {
                        null
                    } else {
                        FolderEntity(
                            id = id,
                            name = name,
                            isSystemRoot = false,
                            sortOrder = nextOrder++
                        )
                    }
                }
                if (toInsert.isNotEmpty()) {
                    folderDao.insertAll(toInsert)
                }
                prefs.markStarterFoldersV2()
                prefs.markStarterFoldersV3()
            }
            purgeExpiredTrash()
        }
        cleanupAbandonedRestoreStaging()
    }

    suspend fun cleanupAbandonedRestoreStaging() = withContext(Dispatchers.IO) {
        runCatching {
            val entities = noteDao.getAllOnce()
            val currentProfilePhoto = runCatching { prefs.userProfileFlow.first().photo }.getOrNull()
            val referencedPaths = buildSet {
                for (entity in entities) {
                    entity.scanDataUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                    entity.encryptedScanPath?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
                currentProfilePhoto?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            BackupManager.cleanupAbandonedRestoreStaging(context, referencedPaths)
        }
    }

    private suspend fun purgeExpiredTrash() {
        val now = Instant.now()
        val trashed = noteDao.getTrashedOnce()
        for (entity in trashed) {
            val del = entity.deletedAt ?: continue
            val deletedInstant = runCatching { Instant.parse(del) }.getOrNull() ?: continue
            val days = ChronoUnit.DAYS.between(deletedInstant, now)
            if (days >= TRASH_RETENTION_DAYS) {
                purgeNote(entity.id)
            }
        }
    }

    /**
     * Fluxo controlado de desbloqueio e migração sob demanda (Etapa 2B.2b):
     * - Notas legadas (`cryptoVersion == 0`): valida primeiro a senha antiga por comparação em
     *   tempo constante; somente se válida, prepara o envelope V1 autenticado, persiste
     *   atomicamente em transação Room limpando os campos sensíveis em claro e, após commit,
     *   registra a DEK no [NoteSessionVault].
     * - Notas já migradas (`cryptoVersion == 1`): valida e decifra exclusivamente via envelope V1
     *   (sem recorrer a `lockSalt`/`lockHash`) e registra a DEK no [NoteSessionVault].
     */
    suspend fun unlockAndMigrateNote(noteId: String, password: String): NoteUnlockOutcome {
        if (noteId.isBlank()) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        if (isVaultClosed) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        val passwordChars = password.toCharArray()
        return try {
            noteMutex(noteId).withLock {
                val startGlobalEpoch = lockAllEpoch.get()
                val startNoteVersion = noteLockVersion(noteId).get()

                if (isVaultClosed) {
                    return@withLock NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
                }

                val entity = withContext(Dispatchers.IO) {
                    noteDao.getById(noteId)
                } ?: return@withLock NoteUnlockOutcome.Failure(NoteProtectionError.NoteNotFound)

                if (!entity.isLocked) {
                    return@withLock NoteUnlockOutcome.Success(
                        unlockedNote = entity.toDomain(isUnlockedTemp = false),
                        migratedFromLegacy = false
                    )
                }

                when (entity.cryptoVersion) {
                    0 -> unlockLegacyAndMigrateLocked(
                        entity = entity,
                        passwordChars = passwordChars,
                        startGlobalEpoch = startGlobalEpoch,
                        startNoteVersion = startNoteVersion
                    )
                    CryptoConfig.CRYPTO_VERSION_V1 -> unlockExistingV1Locked(
                        entity = entity,
                        passwordChars = passwordChars,
                        startGlobalEpoch = startGlobalEpoch,
                        startNoteVersion = startNoteVersion
                    )
                    else -> NoteUnlockOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion)
                }
            }
        } finally {
            CryptoManager.wipeChars(passwordChars)
        }
    }

    private suspend fun unlockLegacyAndMigrateLocked(
        entity: NoteEntity,
        passwordChars: CharArray,
        startGlobalEpoch: Long,
        startNoteVersion: Long
    ): NoteUnlockOutcome {
        val noteId = entity.id

        // 1. Validar senha antiga em tempo constante ANTES de gerar DEK/envelope ou alterar DB.
        val legacyPasswordValid = withContext(Dispatchers.Default) {
            LockUtils.verifyPassword(passwordChars, entity.lockSalt, entity.lockHash)
        }
        if (!legacyPasswordValid) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.IncorrectLegacyPassword)
        }

        try {
            onAfterLegacyVerifiedBeforeCryptoForTest?.invoke(noteId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return NoteUnlockOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.MigrationFailed)
        }

        if (isVaultClosed ||
            lockAllEpoch.get() != startGlobalEpoch ||
            noteLockVersion(noteId).get() != startNoteVersion
        ) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        // 2. Construir e validar payload + envelope V1 fora da transação SQLite.
        val prepared = try {
            withContext(Dispatchers.Default) {
                NoteProtectionCoordinator.prepareMigrationFromLegacy(
                    entity = entity,
                    passwordChars = passwordChars,
                    kdfIterations = kdfIterations
                )
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return NoteUnlockOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.MigrationFailed)
        }

        return try {
            // 3. Se houver scanner legado em texto claro, cifrá-lo em repouso antes do commit V1.
            val legacyPlainScanPath = entity.scanDataUrl?.takeIf {
                it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) &&
                    !ProtectedScanStorage.isEncryptedScanFile(context, it)
            }
            val encryptedScanFile = if (legacyPlainScanPath != null ||
                entity.scanDataUrl?.startsWith("data:image/", ignoreCase = true) == true
            ) {
                withContext(Dispatchers.IO) {
                    val plainBytes = ProtectedScanStorage.readPlainImageBytesFromSource(context, entity.scanDataUrl)
                    if (plainBytes != null) {
                        try {
                            ProtectedScanStorage.encryptAndWriteScanFile(context, noteId, prepared.dek, plainBytes)
                        } finally {
                            CryptoManager.wipe(plainBytes)
                        }
                    } else null
                }
            } else null

            // 4. Persistir atomicamente em transação Room: gravar envelope V1 + limpar campos sensíveis.
            val (committedEntity, canDeleteLegacyPlainScan) = try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        val fresh = noteDao.getById(noteId)
                            ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                        if (!fresh.isLocked ||
                            fresh.cryptoVersion != 0 ||
                            fresh.lockSalt != entity.lockSalt ||
                            fresh.lockHash != entity.lockHash
                        ) {
                            throw NoteProtectionFailureException(NoteProtectionError.MigrationFailed)
                        }
                        onInsideMigrationTransactionBeforeWriteForTest?.invoke(noteId)
                        val baseMigrated = NoteProtectionCoordinator.buildMigratedEntity(
                            fresh = fresh,
                            envelopeJson = prepared.envelopeJson
                        )
                        val migrated = if (encryptedScanFile != null) {
                            baseMigrated.copy(
                                encryptedScanPath = encryptedScanFile.absolutePath,
                                hasScan = true
                            )
                        } else {
                            baseMigrated
                        }
                        noteDao.upsert(migrated)
                        val stillReferenced = if (encryptedScanFile != null && legacyPlainScanPath != null) {
                            noteDao.getAllOnce().any {
                                it.scanDataUrl == legacyPlainScanPath || it.encryptedScanPath == legacyPlainScanPath
                            }
                        } else true
                        migrated to (!stillReferenced)
                    }
                }
            } catch (ex: CancellationException) {
                encryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                currentCoroutineContext().ensureActive()
                return NoteUnlockOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } catch (ex: NoteProtectionFailureException) {
                encryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                return NoteUnlockOutcome.Failure(ex.error)
            } catch (_: Throwable) {
                encryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                return NoteUnlockOutcome.Failure(NoteProtectionError.PersistenceFailed)
            }

            if (canDeleteLegacyPlainScan && legacyPlainScanPath != null) {
                withContext(Dispatchers.IO) {
                    ImageUtils.deleteInternalScanFile(context, legacyPlainScanPath)
                }
            }

            // 5. Pós-commit: caso ocorra falha em registerSession, o envelope V1 válido já está salvo.
            try {
                onAfterMigrationCommitBeforeSessionRegisterForTest?.invoke(noteId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: NoteSessionVaultClosedException) {
                return NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
            } catch (_: Throwable) {
                return NoteUnlockOutcome.Failure(NoteProtectionError.MigrationFailed)
            }

            registerActiveSessionPostCommit(
                committedEntity = committedEntity,
                payload = prepared.payload,
                dek = prepared.dek,
                startGlobalEpoch = startGlobalEpoch,
                startNoteVersion = startNoteVersion,
                migratedFromLegacy = true
            )
        } finally {
            CryptoManager.wipe(prepared.dek)
        }
    }

    private fun sanitizeV1ScanEntityForRead(entity: NoteEntity): NoteEntity {
        val encPath = entity.encryptedScanPath
        if (!encPath.isNullOrBlank() &&
            ImageUtils.isInsideMediaDir(context, java.io.File(encPath)) &&
            !java.io.File(encPath).isFile
        ) {
            return entity.copy(encryptedScanPath = null, hasScan = false)
        }
        return entity
    }

    private suspend fun unlockExistingV1Locked(
        entity: NoteEntity,
        passwordChars: CharArray,
        startGlobalEpoch: Long,
        startNoteVersion: Long
    ): NoteUnlockOutcome {
        val noteId = entity.id
        if (passwordChars.isEmpty()) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed)
        }

        val effectiveEntity = sanitizeV1ScanEntityForRead(entity)
        val decrypted = try {
            withContext(Dispatchers.Default) {
                NoteProtectionCoordinator.decryptMigratedEntity(effectiveEntity, passwordChars)
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return NoteUnlockOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }

        return try {
            registerActiveSessionPostCommit(
                committedEntity = effectiveEntity,
                payload = decrypted.payload,
                dek = decrypted.dek,
                startGlobalEpoch = startGlobalEpoch,
                startNoteVersion = startNoteVersion,
                migratedFromLegacy = false
            )
        } finally {
            CryptoManager.wipe(decrypted.dek)
        }
    }

    private fun registerActiveSessionPostCommit(
        committedEntity: NoteEntity,
        payload: ProtectedNotePayloadV1,
        dek: ByteArray,
        startGlobalEpoch: Long,
        startNoteVersion: Long,
        migratedFromLegacy: Boolean
    ): NoteUnlockOutcome {
        val noteId = committedEntity.id
        val rawEnvelope = committedEntity.encryptedEnvelopeJson
        if (rawEnvelope.isNullOrBlank()) {
            return NoteUnlockOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }
        val envelopeFingerprint = computeEnvelopeFingerprint(rawEnvelope)
        val sessionGeneration: Long
        synchronized(sessionLock) {
            if (isVaultClosed ||
                lockAllEpoch.get() != startGlobalEpoch ||
                noteLockVersion(noteId).get() != startNoteVersion
            ) {
                return NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            try {
                sessionVault.registerSession(
                    noteId = noteId,
                    dek = dek,
                    cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1
                )
            } catch (_: NoteSessionVaultClosedException) {
                isVaultClosed = true
                return NoteUnlockOutcome.Failure(NoteProtectionError.SessionClosed)
            } catch (_: Throwable) {
                return NoteUnlockOutcome.Failure(NoteProtectionError.MigrationFailed)
            }

            sessionGeneration = nextSessionGeneration.incrementAndGet()
            noteSessionGenerations[noteId] = sessionGeneration
            noteSessionEnvelopeFingerprints[noteId] = envelopeFingerprint
            unlockedPayloads.value = unlockedPayloads.value + (noteId to payload)
            unlockedLegacyIds.value = unlockedLegacyIds.value - noteId
        }

        val domainNote = mapV1DomainNote(
            entity = committedEntity,
            isUnlockedTemp = true,
            decryptedPayload = payload
        )
        return NoteUnlockOutcome.Success(
            unlockedNote = domainNote,
            migratedFromLegacy = migratedFromLegacy,
            sessionGeneration = sessionGeneration
        )
    }

    private fun computeEnvelopeFingerprint(envelopeJson: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(envelopeJson.toByteArray(Charsets.UTF_8))
        val hex = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }

    suspend fun verifyAndRemoveNoteLock(noteId: String, password: String): Boolean =
        verifyAndRemoveNoteLockWithOutcome(noteId, password) is NoteLockRemovalOutcome.Success

    suspend fun verifyAndRemoveNoteLockWithOutcome(
        noteId: String,
        password: String
    ): NoteLockRemovalOutcome {
        if (noteId.isBlank()) {
            return NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        val passwordChars = password.toCharArray()
        return try {
            noteMutex(noteId).withLock {
                val entity = try {
                    withContext(Dispatchers.IO) { noteDao.getById(noteId) }
                } catch (ex: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                } catch (_: Throwable) {
                    return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                } ?: return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound)

                if (!entity.isLocked) {
                    return@withLock NoteLockRemovalOutcome.Success(
                        NoteProtectionCoordinator.toDomainNote(
                            entity = entity,
                            isUnlockedTemp = false,
                            decryptedPayload = null
                        )
                    )
                }

                when (entity.cryptoVersion) {
                    0 -> {
                        val ok = withContext(Dispatchers.Default) {
                            LockUtils.verifyPassword(passwordChars, entity.lockSalt, entity.lockHash)
                        }
                        if (!ok) {
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.IncorrectLegacyPassword)
                        }
                        val committedEntity = try {
                            withContext(Dispatchers.IO) {
                                db.withTransaction {
                                    onInsideVerifyAndRemoveBeforeWriteForTest?.invoke(noteId)
                                    val fresh = noteDao.getById(noteId)
                                        ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                                    if (!fresh.isLocked ||
                                        fresh.cryptoVersion != 0 ||
                                        fresh.lockSalt != entity.lockSalt ||
                                        fresh.lockHash != entity.lockHash
                                    ) {
                                        throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                                    }
                                    val unlocked = fresh.copy(
                                        isLocked = false,
                                        lockSalt = null,
                                        lockHash = null,
                                        passwordHint = fresh.passwordHint
                                    )
                                    noteDao.upsert(unlocked)
                                    unlocked
                                }
                            }
                        } catch (ex: NoteProtectionFailureException) {
                            return@withLock NoteLockRemovalOutcome.Failure(ex.error)
                        } catch (ex: CancellationException) {
                            currentCoroutineContext().ensureActive()
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                        } catch (_: Throwable) {
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                        }
                        invalidateSessionLocked(noteId)
                        NoteLockRemovalOutcome.Success(
                            NoteProtectionCoordinator.toDomainNote(
                                entity = committedEntity,
                                isUnlockedTemp = false,
                                decryptedPayload = null
                            )
                        )
                    }
                    CryptoConfig.CRYPTO_VERSION_V1 -> {
                        val decrypted = try {
                            withContext(Dispatchers.Default) {
                                NoteProtectionCoordinator.decryptMigratedEntity(entity, passwordChars)
                            }
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: NoteProtectionFailureException) {
                            return@withLock NoteLockRemovalOutcome.Failure(ex.error)
                        } catch (_: Throwable) {
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.InvalidEnvelope)
                        }
                        val payload = decrypted.payload
                        val oldEncryptedScanPath = entity.encryptedScanPath?.takeIf {
                            ProtectedScanStorage.isEncryptedScanFile(context, it)
                        }
                        val materializedPlainFile: java.io.File? = try {
                            if (oldEncryptedScanPath != null) {
                                withContext(Dispatchers.IO) {
                                    ProtectedScanStorage.materializePlainScanFile(
                                        context = context,
                                        noteId = noteId,
                                        dek = decrypted.dek,
                                        encryptedPath = oldEncryptedScanPath
                                    )
                                }
                            } else null
                        } finally {
                            CryptoManager.wipe(decrypted.dek)
                        }
                        val (committedEntity, canDeleteOldEnc) = try {
                            withContext(Dispatchers.IO) {
                                db.withTransaction {
                                    onInsideVerifyAndRemoveBeforeWriteForTest?.invoke(noteId)
                                    val fresh = noteDao.getById(noteId)
                                        ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                                    if (!fresh.isLocked ||
                                        fresh.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1 ||
                                        fresh.encryptedEnvelopeJson != entity.encryptedEnvelopeJson
                                    ) {
                                        throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                                    }
                                    val effectiveFresh = sanitizeV1ScanEntityForRead(fresh)
                                    val baseUnlocked = NoteProtectionCoordinator.restoreUnlockedEntityFromPayload(effectiveFresh, payload)
                                    val unlocked = if (materializedPlainFile != null) {
                                        baseUnlocked.copy(
                                            scanDataUrl = materializedPlainFile.absolutePath,
                                            encryptedScanPath = null,
                                            hasScan = true
                                        )
                                    } else {
                                        baseUnlocked
                                    }
                                    noteDao.upsert(unlocked)
                                    val encStillUsed = if (materializedPlainFile != null && oldEncryptedScanPath != null) {
                                        noteDao.getAllOnce().any {
                                            it.scanDataUrl == oldEncryptedScanPath || it.encryptedScanPath == oldEncryptedScanPath
                                        }
                                    } else true
                                    unlocked to (!encStillUsed)
                                }
                            }
                        } catch (ex: NoteProtectionFailureException) {
                            materializedPlainFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                            return@withLock NoteLockRemovalOutcome.Failure(ex.error)
                        } catch (ex: CancellationException) {
                            materializedPlainFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                            currentCoroutineContext().ensureActive()
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                        } catch (_: Throwable) {
                            materializedPlainFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                            return@withLock NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed)
                        }
                        if (canDeleteOldEnc && oldEncryptedScanPath != null) {
                            withContext(Dispatchers.IO) {
                                ImageUtils.deleteInternalScanFile(context, oldEncryptedScanPath)
                            }
                        }
                        invalidateSessionLocked(noteId)
                        NoteLockRemovalOutcome.Success(
                            NoteProtectionCoordinator.toDomainNote(
                                entity = committedEntity,
                                isUnlockedTemp = false,
                                decryptedPayload = null
                            )
                        )
                    }
                    else -> NoteLockRemovalOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion)
                }
            }
        } finally {
            CryptoManager.wipeChars(passwordChars)
        }
    }

    suspend fun getNoteById(id: String): Note? {
        val entity = noteDao.getById(id) ?: return null
        return if (entity.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && entity.isLocked) {
            val resolved = resolveVerifiedV1ReadSession(entity)
            val freshEntity = resolved.entity ?: return null
            mapV1DomainNote(
                entity = freshEntity,
                isUnlockedTemp = resolved.payload != null,
                decryptedPayload = resolved.payload
            )
        } else {
            NoteProtectionCoordinator.toDomainNote(
                entity = entity,
                isUnlockedTemp = unlockedLegacyIds.value.contains(id),
                decryptedPayload = null
            )
        }
    }

    // Folder operations
    suspend fun createFolder(
        name: String,
        isSmart: Boolean = false,
        icon: String? = null
    ): Folder = withContext(Dispatchers.IO) {
        val current = folderDao.getAllOnce()
        val maxOrder = current.maxOfOrNull { it.sortOrder } ?: 1
        val folder = Folder(
            id = "folder-${System.currentTimeMillis()}",
            name = name.trim().ifBlank { "Nova Pasta" },
            icon = icon?.trim()?.takeIf { it.isNotEmpty() },
            isSmart = isSmart,
            isSystemRoot = false
        )
        folderDao.upsert(folder.toEntity(maxOrder + 1))
        folder
    }

    suspend fun updateFolderName(id: String, name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext
        val existing = folderDao.getAllOnce().firstOrNull { it.id == id } ?: return@withContext
        folderDao.upsert(existing.copy(name = trimmed))
    }

    suspend fun updateFolder(id: String, name: String, icon: String?) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext
        val existing = folderDao.getAllOnce().firstOrNull { it.id == id } ?: return@withContext
        folderDao.upsert(
            existing.copy(
                name = trimmed,
                icon = icon?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
    }

    suspend fun reorderFolders(orderedCustomIds: List<String>) = withContext(Dispatchers.IO) {
        val all = folderDao.getAllOnce()
        val fixed = all.filter { it.isSystemRoot || it.id == "notas" }.sortedBy { it.sortOrder }
        val byId = all.associateBy { it.id }
        val updated = mutableListOf<FolderEntity>()
        var order = 0
        fixed.forEach { updated.add(it.copy(sortOrder = order++)) }
        orderedCustomIds.forEach { id ->
            byId[id]?.let {
                if (!it.isSystemRoot && it.id != "notas") {
                    updated.add(it.copy(sortOrder = order++))
                }
            }
        }
        folderDao.insertAll(updated)
    }

    suspend fun deleteFolder(id: String) = withContext(Dispatchers.IO) {
        while (true) {
            val candidateIds = noteDao.getAllOnce()
                .filter { it.folderId == id && it.deletedAt == null }
                .map { it.id }
                .distinct()
                .sorted()
            if (candidateIds.isEmpty()) {
                val folderDeleted = db.withTransaction {
                    val remaining = noteDao.getAllOnce().any { it.folderId == id && it.deletedAt == null }
                    if (!remaining) {
                        folderDao.deleteById(id)
                        true
                    } else {
                        false
                    }
                }
                if (folderDeleted) break
                continue
            }
            onBatchCandidatesCollectedForTest?.invoke("deleteFolder", candidateIds)
            val allCovered = withSortedNoteMutexes(candidateIds) {
                db.withTransaction {
                    val now = Instant.now().toString()
                    for (noteId in candidateIds) {
                        val fresh = noteDao.getById(noteId) ?: continue
                        if (fresh.folderId != id || fresh.deletedAt != null) continue
                        val isLockedClosed = fresh.isLocked && !isNoteUnlockedInMemory(fresh)
                        if (isLockedClosed) {
                            noteDao.updateFolderId(noteId, "notas")
                        } else {
                            noteDao.markSoftDeletedIfActive(noteId, now)
                        }
                    }
                    val remaining = noteDao.getAllOnce().any { it.folderId == id && it.deletedAt == null }
                    if (!remaining) {
                        folderDao.deleteById(id)
                        true
                    } else {
                        false
                    }
                }
            }
            if (allCovered) break
        }
    }

    // Note operations
    suspend fun createNote(folderId: String, title: String = "", body: String = ""): Note = withContext(Dispatchers.IO) {
        val targetFolderId = if (folderId == "all" || folderId == "trash") "notas" else folderId
        val now = Instant.now()
        val timeFormatted = LocalDateTime.ofInstant(now, ZoneId.systemDefault()).format(TIME_FMT)
        val note = Note(
            id = "note-${System.currentTimeMillis()}-${(100..999).random()}",
            folderId = targetFolderId,
            title = title,
            body = body,
            updatedAt = now.toString(),
            timeFormatted = timeFormatted,
            dateCategory = "Hoje",
            isPinned = false,
            isLocked = false
        )
        noteDao.upsert(note.toEntity())
        note
    }

    /**
     * Gravação V1 por snapshot completo desativada permanentemente para impedir perda silenciosa
     * de atualizações com objetos antigos. Toda alteração de conteúdo V1 deve passar por [editProtectedNoteV1].
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun saveProtectedNoteV1(
        editedNote: Note,
        expectedSessionGeneration: Long? = null,
        bumpTimestamp: Boolean = true
    ): ProtectedNoteSaveOutcome =
        ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed)

    suspend fun editProtectedNoteV1(
        noteId: String,
        expectedSessionGeneration: Long? = null,
        bumpTimestamp: Boolean = true,
        transform: (Note) -> Note
    ): ProtectedNoteSaveOutcome = saveProtectedNoteV1Internal(
        noteId = noteId,
        expectedSessionGeneration = expectedSessionGeneration,
        bumpTimestamp = bumpTimestamp,
        buildTargetNote = transform
    )

    private suspend fun saveProtectedNoteV1Internal(
        noteId: String,
        expectedSessionGeneration: Long?,
        bumpTimestamp: Boolean,
        buildTargetNote: (Note) -> Note
    ): ProtectedNoteSaveOutcome {
        if (noteId.isBlank()) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        if (expectedSessionGeneration != null && expectedSessionGeneration <= 0L) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        }
        if (isVaultClosed) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        }
        return noteMutex(noteId).withLock {
            saveProtectedNoteV1MutexHeld(
                noteId = noteId,
                expectedSessionGeneration = expectedSessionGeneration,
                bumpTimestamp = bumpTimestamp,
                existingEntityFromCaller = null,
                buildTargetNote = buildTargetNote
            )
        }
    }

    private suspend fun saveProtectedNoteV1MutexHeld(
        noteId: String,
        expectedSessionGeneration: Long?,
        bumpTimestamp: Boolean,
        existingEntityFromCaller: NoteEntity?,
        buildTargetNote: (Note) -> Note
    ): ProtectedNoteSaveOutcome {
        val activeGeneration: Long
        val currentPayload: ProtectedNotePayloadV1
        val expectedSessionFingerprint: String
        val startGlobalEpoch: Long
        val startNoteVersion: Long
        synchronized(sessionLock) {
            if (isVaultClosed) {
                return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            val gen = noteSessionGenerations[noteId]
            val payload = unlockedPayloads.value[noteId]
            val fingerprint = noteSessionEnvelopeFingerprints[noteId]
            if (gen == null ||
                payload == null ||
                fingerprint.isNullOrBlank() ||
                !sessionVault.hasActiveSession(noteId)
            ) {
                return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            if (expectedSessionGeneration != null && gen != expectedSessionGeneration) {
                return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            activeGeneration = gen
            currentPayload = payload
            expectedSessionFingerprint = fingerprint
            startGlobalEpoch = lockAllEpoch.get()
            startNoteVersion = noteLockVersion(noteId).get()
        }

        val initialEntity = existingEntityFromCaller ?: try {
            withContext(Dispatchers.IO) { noteDao.getById(noteId) }
        } catch (ex: CancellationException) {
            currentCoroutineContext().ensureActive()
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
        } catch (_: Throwable) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
        } ?: return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.NoteNotFound)

        if (!initialEntity.isLocked) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        }
        if (initialEntity.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            return ProtectedNoteSaveOutcome.Failure(
                if (initialEntity.cryptoVersion == 0) NoteProtectionError.OperationNotAllowed
                else NoteProtectionError.UnsupportedCryptoVersion
            )
        }
        val expectedEnvelopeJson = initialEntity.encryptedEnvelopeJson
        if (expectedEnvelopeJson.isNullOrBlank() ||
            initialEntity.lockSalt != null ||
            initialEntity.lockHash != null
        ) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }

        val dbFingerprint = computeEnvelopeFingerprint(expectedEnvelopeJson)
        if (dbFingerprint != expectedSessionFingerprint) {
            invalidateSessionIfGenerationMatches(noteId, activeGeneration)
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.ConcurrentModification)
        }

        try {
            val parsed = CryptoManager.parseEncryptedNoteEnvelopeJson(expectedEnvelopeJson)
            CryptoManager.validateEncryptedNoteEnvelope(parsed)
        } catch (_: com.example.utils.CryptoException.UnsupportedCryptoVersionException) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion)
        } catch (_: com.example.utils.CryptoException) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }

        val currentDomainNote = NoteProtectionCoordinator.toDomainNote(
            entity = initialEntity,
            isUnlockedTemp = true,
            decryptedPayload = currentPayload
        )
        val candidateRaw = buildTargetNote(currentDomainNote)
        if (candidateRaw.id != noteId) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        }

        val (resolvedUpdatedAt, resolvedTimeFormatted, resolvedDateCategory) = if (bumpTimestamp) {
            val now = Instant.now()
            val timeStr = LocalDateTime.ofInstant(now, ZoneId.systemDefault()).format(TIME_FMT)
            Triple(now.toString(), timeStr, "Hoje")
        } else {
            Triple(initialEntity.updatedAt, initialEntity.timeFormatted, initialEntity.dateCategory)
        }
        val oldEncPath = initialEntity.encryptedScanPath?.takeIf { it.isNotBlank() }
        val cachedDecryptedPair = decryptedScanDataUrlCache[noteId]
        val incomingScan = candidateRaw.scanDataUrl?.takeIf { it.isNotBlank() }
        var newlyEncryptedScanFile: java.io.File? = null
        var supersededScanPathToDelete: String? = null
        val resolvedScanPath: String? = when {
            !candidateRaw.hasScan && incomingScan == null -> {
                if (oldEncPath != null) supersededScanPathToDelete = oldEncPath
                null
            }
            incomingScan == null -> null
            oldEncPath != null && incomingScan == oldEncPath -> oldEncPath
            oldEncPath != null && cachedDecryptedPair != null &&
                cachedDecryptedPair.first == oldEncPath && cachedDecryptedPair.second == incomingScan -> oldEncPath
            ProtectedScanStorage.isEncryptedScanFile(context, incomingScan) -> incomingScan
            else -> {
                val createdEnc = withContext(Dispatchers.IO) {
                    val plainBytes = ProtectedScanStorage.readPlainImageBytesFromSource(context, incomingScan)
                    if (plainBytes != null) {
                        try {
                            sessionVault.withDekIfActive(noteId) { dek ->
                                ProtectedScanStorage.encryptAndWriteScanFile(context, noteId, dek, plainBytes)
                            }
                        } finally {
                            CryptoManager.wipe(plainBytes)
                        }
                    } else null
                }
                if (createdEnc != null) {
                    newlyEncryptedScanFile = createdEnc
                    if (!incomingScan.startsWith("data:", ignoreCase = true)) {
                        supersededScanPathToDelete = incomingScan
                    } else if (oldEncPath != null) {
                        supersededScanPathToDelete = oldEncPath
                    }
                    createdEnc.absolutePath
                } else {
                    incomingScan.takeIf { !it.startsWith("data:", ignoreCase = true) }
                }
            }
        }
        val resolvedHasScan = !resolvedScanPath.isNullOrBlank() ||
            (incomingScan != null && incomingScan.startsWith("data:image/", ignoreCase = true) && newlyEncryptedScanFile == null)
        val payloadScanForEnvelope = if (resolvedScanPath != null &&
            ProtectedScanStorage.isEncryptedScanFile(context, resolvedScanPath)
        ) {
            null
        } else {
            incomingScan
        }
        val updatedPayload = NoteProtectionCoordinator.payloadFromDomainNote(
            candidateRaw.copy(
                hasScan = resolvedHasScan,
                scanDataUrl = payloadScanForEnvelope
            )
        )

        try {
            onAfterV1PayloadPreparedBeforeEncryptForTest?.invoke(noteId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return ProtectedNoteSaveOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
        }

        val stillActiveBeforeEncrypt = synchronized(sessionLock) {
            !isVaultClosed &&
                lockAllEpoch.get() == startGlobalEpoch &&
                noteLockVersion(noteId).get() == startNoteVersion &&
                noteSessionGenerations[noteId] == activeGeneration &&
                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                sessionVault.hasActiveSession(noteId)
        }
        if (!stillActiveBeforeEncrypt) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        val newEnvelopeJson = try {
            withContext(Dispatchers.Default) {
                sessionVault.withDekIfActive(noteId) { dek ->
                    NoteProtectionCoordinator.reencryptEnvelopeWithSessionDek(
                        noteId = noteId,
                        existingEnvelopeJson = expectedEnvelopeJson,
                        updatedPayload = updatedPayload,
                        dek = dek
                    )
                }
            } ?: return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return ProtectedNoteSaveOutcome.Failure(ex.error)
        } catch (_: NoteSessionClosedException) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        } catch (_: NoteSessionVaultClosedException) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
        } catch (_: Throwable) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
        }

        try {
            onAfterV1EncryptBeforeTransactionForTest?.invoke(noteId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return ProtectedNoteSaveOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
        }

        val newEnvelopeFingerprint = computeEnvelopeFingerprint(newEnvelopeJson)
        val inFlightMarker = InFlightCommittedState(
            generation = activeGeneration,
            fingerprint = newEnvelopeFingerprint,
            payload = updatedPayload
        )
        try {
            val committedEntity: NoteEntity = try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        onInsideV1SaveTransactionBeforeWriteForTest?.invoke(noteId)
                        val fresh = noteDao.getById(noteId)
                            ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                        val freshEnvelope = fresh.encryptedEnvelopeJson
                        if (!fresh.isLocked ||
                            fresh.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1 ||
                            fresh.lockSalt != null ||
                            fresh.lockHash != null ||
                            freshEnvelope != expectedEnvelopeJson ||
                            computeEnvelopeFingerprint(freshEnvelope) != expectedSessionFingerprint
                        ) {
                            throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                        }
                        val validBeforeWrite = synchronized(sessionLock) {
                            !isVaultClosed &&
                                lockAllEpoch.get() == startGlobalEpoch &&
                                noteLockVersion(noteId).get() == startNoteVersion &&
                                noteSessionGenerations[noteId] == activeGeneration &&
                                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                                sessionVault.hasActiveSession(noteId)
                        }
                        if (!validBeforeWrite) {
                            throw NoteProtectionFailureException(NoteProtectionError.SessionClosed)
                        }
                        val updatedRows = noteDao.updateProtectedEnvelopeV1(
                            id = noteId,
                            expectedEnvelopeJson = expectedEnvelopeJson,
                            newEnvelopeJson = newEnvelopeJson,
                            updatedAt = resolvedUpdatedAt,
                            timeFormatted = resolvedTimeFormatted,
                            dateCategory = resolvedDateCategory,
                            hasScan = resolvedHasScan,
                            encryptedScanPath = resolvedScanPath
                        )
                        if (updatedRows != 1) {
                            throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                        }
                        val validAtCommit = synchronized(sessionLock) {
                            !isVaultClosed &&
                                lockAllEpoch.get() == startGlobalEpoch &&
                                noteLockVersion(noteId).get() == startNoteVersion &&
                                noteSessionGenerations[noteId] == activeGeneration &&
                                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                                sessionVault.hasActiveSession(noteId)
                        }
                        if (!validAtCommit) {
                            throw NoteProtectionFailureException(NoteProtectionError.SessionClosed)
                        }
                        inFlightCommittedFingerprints[noteId] = inFlightMarker
                        fresh.copy(
                            updatedAt = resolvedUpdatedAt,
                            timeFormatted = resolvedTimeFormatted,
                            dateCategory = resolvedDateCategory,
                            hasScan = resolvedHasScan,
                            encryptedEnvelopeJson = newEnvelopeJson,
                            encryptedScanPath = resolvedScanPath
                        )
                    }
                }
            } catch (ex: NoteProtectionFailureException) {
                newlyEncryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                if (ex.error == NoteProtectionError.ConcurrentModification) {
                    invalidateSessionIfGenerationMatches(noteId, activeGeneration)
                }
                return ProtectedNoteSaveOutcome.Failure(ex.error)
            } catch (ex: CancellationException) {
                newlyEncryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                currentCoroutineContext().ensureActive()
                return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } catch (_: Throwable) {
                newlyEncryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed)
            }

            if (supersededScanPathToDelete != null && supersededScanPathToDelete != resolvedScanPath) {
                val pathToRemove = supersededScanPathToDelete
                withContext(Dispatchers.IO) {
                    val stillReferenced = noteDao.getAllOnce().any {
                        it.scanDataUrl == pathToRemove || it.encryptedScanPath == pathToRemove
                    }
                    if (!stillReferenced) {
                        ImageUtils.deleteInternalScanFile(context, pathToRemove)
                    }
                }
                if (oldEncPath != null && oldEncPath != resolvedScanPath) {
                    decryptedScanDataUrlCache.remove(noteId)
                }
            }

            try {
                onAfterV1SaveCommitBeforeCacheUpdateForTest?.invoke(noteId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Throwable) {
                // Ignora falha do hook; a decisão baseia-se no estado real da sessão.
            }

            val updatedDomainNote = synchronized(sessionLock) {
                if (isVaultClosed ||
                    lockAllEpoch.get() != startGlobalEpoch ||
                    noteLockVersion(noteId).get() != startNoteVersion ||
                    noteSessionGenerations[noteId] != activeGeneration ||
                    noteSessionEnvelopeFingerprints[noteId] != expectedSessionFingerprint ||
                    !sessionVault.hasActiveSession(noteId)
                ) {
                    null
                } else {
                    unlockedPayloads.value = unlockedPayloads.value + (noteId to updatedPayload)
                    noteSessionEnvelopeFingerprints[noteId] = newEnvelopeFingerprint
                    mapV1DomainNote(
                        entity = committedEntity,
                        isUnlockedTemp = true,
                        decryptedPayload = updatedPayload
                    )
                }
            } ?: return ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)

            return ProtectedNoteSaveOutcome.Success(
                savedNote = updatedDomainNote,
                sessionGeneration = activeGeneration
            )
        } finally {
            inFlightCommittedFingerprints.remove(noteId, inFlightMarker)
        }
    }

    /**
     * Altera exclusivamente a senha que protege a DEK de uma nota V1 desbloqueada em sessão ativa,
     * preservando DEK, ciphertext do conteúdo, payload em memória, metadados e geração da sessão.
     */
    suspend fun changeProtectedNoteV1Password(
        noteId: String,
        currentPassword: String,
        newPassword: String,
        expectedSessionGeneration: Long? = null
    ): ProtectedNotePasswordChangeOutcome {
        if (noteId.isBlank()) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        if (newPassword.length < NoteProtectionCoordinator.MIN_PROTECTED_PASSWORD_LENGTH) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidNewPassword)
        }
        if (expectedSessionGeneration != null && expectedSessionGeneration <= 0L) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
        }
        if (isVaultClosed) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        val currentChars = currentPassword.toCharArray()
        val newChars = newPassword.toCharArray()
        return try {
            noteMutex(noteId).withLock {
                changeProtectedNoteV1PasswordMutexHeld(
                    noteId = noteId,
                    currentChars = currentChars,
                    newChars = newChars,
                    expectedSessionGeneration = expectedSessionGeneration
                )
            }
        } finally {
            CryptoManager.wipeChars(currentChars, newChars)
        }
    }

    private suspend fun changeProtectedNoteV1PasswordMutexHeld(
        noteId: String,
        currentChars: CharArray,
        newChars: CharArray,
        expectedSessionGeneration: Long?
    ): ProtectedNotePasswordChangeOutcome {
        val activeGeneration: Long
        val currentPayload: ProtectedNotePayloadV1
        val expectedSessionFingerprint: String
        val startGlobalEpoch: Long
        val startNoteVersion: Long
        synchronized(sessionLock) {
            if (isVaultClosed) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            val gen = noteSessionGenerations[noteId]
            val payload = unlockedPayloads.value[noteId]
            val fingerprint = noteSessionEnvelopeFingerprints[noteId]
            if (gen == null ||
                gen <= 0L ||
                payload == null ||
                fingerprint.isNullOrBlank() ||
                !sessionVault.hasActiveSession(noteId)
            ) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            if (expectedSessionGeneration != null && gen != expectedSessionGeneration) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
            }
            activeGeneration = gen
            currentPayload = payload
            expectedSessionFingerprint = fingerprint
            startGlobalEpoch = lockAllEpoch.get()
            startNoteVersion = noteLockVersion(noteId).get()
        }

        val initialEntity = try {
            withContext(Dispatchers.IO) { noteDao.getById(noteId) }
        } catch (ex: CancellationException) {
            currentCoroutineContext().ensureActive()
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed)
        } catch (_: Throwable) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed)
        } ?: return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.NoteNotFound)

        if (!initialEntity.isLocked) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        }
        if (initialEntity.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            return ProtectedNotePasswordChangeOutcome.Failure(
                if (initialEntity.cryptoVersion == 0) NoteProtectionError.OperationNotAllowed
                else NoteProtectionError.UnsupportedCryptoVersion
            )
        }
        val expectedEnvelopeJson = initialEntity.encryptedEnvelopeJson
        if (expectedEnvelopeJson.isNullOrBlank() ||
            initialEntity.lockSalt != null ||
            initialEntity.lockHash != null
        ) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }

        val dbFingerprint = computeEnvelopeFingerprint(expectedEnvelopeJson)
        if (dbFingerprint != expectedSessionFingerprint) {
            invalidateSessionIfGenerationMatches(noteId, activeGeneration)
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.ConcurrentModification)
        }

        try {
            val parsed = CryptoManager.parseEncryptedNoteEnvelopeJson(expectedEnvelopeJson)
            CryptoManager.validateEncryptedNoteEnvelope(parsed)
        } catch (_: com.example.utils.CryptoException.UnsupportedCryptoVersionException) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion)
        } catch (_: com.example.utils.CryptoException) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidEnvelope)
        }

        val newEnvelopeJson = try {
            withContext(Dispatchers.Default) {
                NoteProtectionCoordinator.rewrapV1EnvelopePassword(
                    noteId = noteId,
                    existingEnvelopeJson = expectedEnvelopeJson,
                    currentPasswordChars = currentChars,
                    newPasswordChars = newChars,
                    newIterations = kdfIterations
                )
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return ProtectedNotePasswordChangeOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.AuthenticationFailed)
        }

        try {
            onAfterPasswordRewrapBeforeTransactionForTest?.invoke(noteId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: NoteProtectionFailureException) {
            return ProtectedNotePasswordChangeOutcome.Failure(ex.error)
        } catch (_: Throwable) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed)
        }

        val stillActiveBeforeTransaction = synchronized(sessionLock) {
            !isVaultClosed &&
                lockAllEpoch.get() == startGlobalEpoch &&
                noteLockVersion(noteId).get() == startNoteVersion &&
                noteSessionGenerations[noteId] == activeGeneration &&
                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                sessionVault.hasActiveSession(noteId)
        }
        if (!stillActiveBeforeTransaction) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        val newEnvelopeFingerprint = computeEnvelopeFingerprint(newEnvelopeJson)
        val inFlightMarker = InFlightCommittedState(
            generation = activeGeneration,
            fingerprint = newEnvelopeFingerprint,
            payload = currentPayload
        )
        try {
            try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        onInsidePasswordChangeTransactionBeforeWriteForTest?.invoke(noteId)
                        val fresh = noteDao.getById(noteId)
                            ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                        val freshEnvelope = fresh.encryptedEnvelopeJson
                        if (!fresh.isLocked ||
                            fresh.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1 ||
                            fresh.lockSalt != null ||
                            fresh.lockHash != null ||
                            freshEnvelope != expectedEnvelopeJson ||
                            computeEnvelopeFingerprint(freshEnvelope) != expectedSessionFingerprint
                        ) {
                            throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                        }
                        val validBeforeWrite = synchronized(sessionLock) {
                            !isVaultClosed &&
                                lockAllEpoch.get() == startGlobalEpoch &&
                                noteLockVersion(noteId).get() == startNoteVersion &&
                                noteSessionGenerations[noteId] == activeGeneration &&
                                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                                sessionVault.hasActiveSession(noteId)
                        }
                        if (!validBeforeWrite) {
                            throw NoteProtectionFailureException(NoteProtectionError.SessionClosed)
                        }
                        val updatedRows = noteDao.updateProtectedEnvelopePasswordV1(
                            id = noteId,
                            expectedEnvelopeJson = expectedEnvelopeJson,
                            newEnvelopeJson = newEnvelopeJson
                        )
                        if (updatedRows != 1) {
                            throw NoteProtectionFailureException(NoteProtectionError.ConcurrentModification)
                        }
                        val validAtCommit = synchronized(sessionLock) {
                            !isVaultClosed &&
                                lockAllEpoch.get() == startGlobalEpoch &&
                                noteLockVersion(noteId).get() == startNoteVersion &&
                                noteSessionGenerations[noteId] == activeGeneration &&
                                noteSessionEnvelopeFingerprints[noteId] == expectedSessionFingerprint &&
                                sessionVault.hasActiveSession(noteId)
                        }
                        if (!validAtCommit) {
                            throw NoteProtectionFailureException(NoteProtectionError.SessionClosed)
                        }
                        inFlightCommittedFingerprints[noteId] = inFlightMarker
                    }
                }
            } catch (ex: NoteProtectionFailureException) {
                if (ex.error == NoteProtectionError.ConcurrentModification) {
                    invalidateSessionIfGenerationMatches(noteId, activeGeneration)
                }
                return ProtectedNotePasswordChangeOutcome.Failure(ex.error)
            } catch (ex: CancellationException) {
                currentCoroutineContext().ensureActive()
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } catch (_: Throwable) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed)
            }

            try {
                onAfterPasswordChangeCommitBeforeSessionUpdateForTest?.invoke(noteId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Throwable) {
                // Ignora falha do hook; a decisão baseia-se no estado real da sessão.
            }

            val sessionPreserved = synchronized(sessionLock) {
                if (isVaultClosed ||
                    lockAllEpoch.get() != startGlobalEpoch ||
                    noteLockVersion(noteId).get() != startNoteVersion ||
                    noteSessionGenerations[noteId] != activeGeneration ||
                    noteSessionEnvelopeFingerprints[noteId] != expectedSessionFingerprint ||
                    !sessionVault.hasActiveSession(noteId)
                ) {
                    false
                } else {
                    noteSessionEnvelopeFingerprints[noteId] = newEnvelopeFingerprint
                    true
                }
            }

            return ProtectedNotePasswordChangeOutcome.Success(
                sessionGeneration = activeGeneration,
                sessionPreserved = sessionPreserved
            )
        } finally {
            inFlightCommittedFingerprints.remove(noteId, inFlightMarker)
        }
    }

    suspend fun moveNoteFolder(noteId: String, targetFolderId: String): Boolean {
        if (noteId.isBlank() || targetFolderId == "trash" || targetFolderId == "all") return false
        return noteMutex(noteId).withLock {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    noteDao.updateFolderId(noteId, targetFolderId) > 0
                }
            }
        }
    }

    suspend fun updateNote(note: Note, bumpTimestamp: Boolean = true) {
        noteMutex(note.id).withLock {
            withContext(Dispatchers.IO) {
                val existing = noteDao.getById(note.id)
                if (existing != null && existing.cryptoVersion != 0) {
                    // Notas V1 ou com versão criptográfica desconhecida não aceitam sobrescrita integral por snapshot.
                    return@withContext
                }
                if (existing == null && note.cryptoVersion != 0) {
                    // Nunca reinserir nota protegida V1/desconhecida já removida ou inexistente como texto claro.
                    return@withContext
                }
                val finalNote = if (bumpTimestamp) {
                    val now = Instant.now()
                    val timeFormatted = LocalDateTime.ofInstant(now, ZoneId.systemDefault()).format(TIME_FMT)
                    note.copy(
                        updatedAt = now.toString(),
                        timeFormatted = timeFormatted,
                        dateCategory = "Hoje"
                    )
                } else {
                    note
                }
                db.withTransaction {
                    noteDao.upsert(finalNote.toEntity())
                }
            }
        }
    }

    suspend fun softDeleteNote(id: String): Boolean {
        return noteMutex(id).withLock {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    noteDao.markSoftDeletedIfActive(id, Instant.now().toString()) > 0
                }
            }
        }
    }

    suspend fun softDeleteNotes(ids: List<String>): Pair<Int, Int> {
        val distinctIds = ids.distinct().sorted()
        if (distinctIds.isEmpty()) return 0 to 0
        onBatchCandidatesCollectedForTest?.invoke("softDeleteNotes", distinctIds)
        return withSortedNoteMutexes(distinctIds) {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    val now = Instant.now().toString()
                    var deleted = 0
                    var skippedLocked = 0
                    for (id in distinctIds) {
                        val fresh = noteDao.getById(id) ?: continue
                        if (fresh.deletedAt != null) continue
                        if (fresh.isLocked && !isNoteUnlockedInMemory(fresh)) {
                            skippedLocked++
                        } else if (noteDao.markSoftDeletedIfActive(id, now) > 0) {
                            deleted++
                        }
                    }
                    deleted to skippedLocked
                }
            }
        }
    }

    suspend fun moveNotes(ids: List<String>, targetFolderId: String): Pair<Int, Int> {
        if (targetFolderId == "trash" || targetFolderId == "all") return 0 to 0
        val distinctIds = ids.distinct().sorted()
        if (distinctIds.isEmpty()) return 0 to 0
        onBatchCandidatesCollectedForTest?.invoke("moveNotes", distinctIds)
        return withSortedNoteMutexes(distinctIds) {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    var moved = 0
                    var skippedLocked = 0
                    for (id in distinctIds) {
                        val fresh = noteDao.getById(id) ?: continue
                        if (fresh.isLocked && !isNoteUnlockedInMemory(fresh)) {
                            skippedLocked++
                        } else if (noteDao.updateFolderId(id, targetFolderId) > 0) {
                            moved++
                        }
                    }
                    moved to skippedLocked
                }
            }
        }
    }

    suspend fun restoreNote(id: String): Boolean {
        return noteMutex(id).withLock {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    noteDao.clearDeletedAt(id) > 0
                }
            }
        }
    }

    suspend fun purgeNote(id: String): Boolean {
        return noteMutex(id).withLock {
            val (deleted, orphanScanPaths) = withContext(Dispatchers.IO) {
                val (wasDeleted, candidatePaths, remainingRefs) = db.withTransaction {
                    val existing = noteDao.getById(id)
                    val candidates = listOfNotNull(existing?.scanDataUrl, existing?.encryptedScanPath)
                        .filter { it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) }
                        .toSet()
                    val deletedRows = noteDao.deleteById(id)
                    val stillReferenced = if (deletedRows > 0 && candidates.isNotEmpty()) {
                        noteDao.getAllOnce()
                            .flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                            .filter { it.isNotBlank() }
                            .toSet()
                    } else {
                        emptySet()
                    }
                    Triple(deletedRows > 0, candidates, stillReferenced)
                }
                wasDeleted to if (wasDeleted) candidatePaths - remainingRefs else emptySet()
            }
            invalidateSessionLocked(id)
            if (orphanScanPaths.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    cleanupIncomingScanFiles(orphanScanPaths)
                }
            }
            deleted
        }
    }

    suspend fun purgeTrash(): Int {
        val candidateIds = withContext(Dispatchers.IO) {
            noteDao.getTrashedIdsOnce()
                .distinct()
                .sorted()
        }
        if (candidateIds.isEmpty()) return 0
        onBatchCandidatesCollectedForTest?.invoke("purgeTrash", candidateIds)
        return withSortedNoteMutexes(candidateIds) {
            val (deletedIds, orphanScanPaths) = withContext(Dispatchers.IO) {
                val (toDelete, candidatePaths, remainingRefs) = db.withTransaction {
                    val freshTrashed = noteDao.getTrashedOnce()
                    val freshTrashedIds = freshTrashed.map { it.id }.toSet()
                    val matching = candidateIds.filter { it in freshTrashedIds }
                    val matchingSet = matching.toSet()
                    val candidates = freshTrashed
                        .filter { it.id in matchingSet }
                        .flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                        .filter { it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) }
                        .toSet()
                    for (chunk in matching.chunked(500)) {
                        noteDao.deleteTrashedByIds(chunk)
                    }
                    val stillReferenced = if (matching.isNotEmpty() && candidates.isNotEmpty()) {
                        noteDao.getAllOnce()
                            .flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                            .filter { it.isNotBlank() }
                            .toSet()
                    } else {
                        emptySet()
                    }
                    Triple(matching, candidates, stillReferenced)
                }
                toDelete to (candidatePaths - remainingRefs)
            }
            deletedIds.forEach { invalidateSessionLocked(it) }
            if (orphanScanPaths.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    cleanupIncomingScanFiles(orphanScanPaths)
                }
            }
            deletedIds.size
        }
    }

    suspend fun togglePin(id: String): Boolean {
        if (id.isBlank()) return false
        return noteMutex(id).withLock {
            withContext(Dispatchers.IO) {
                db.withTransaction {
                    noteDao.togglePinned(id) > 0
                }
            }
        }
    }

    suspend fun setNoteLock(
        id: String,
        isLocked: Boolean,
        salt: String? = null,
        hash: String? = null,
        hint: String? = null
    ): NoteLockUpdateOutcome {
        if (id.isBlank()) {
            return NoteLockUpdateOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        if (isLocked && (salt.isNullOrBlank() || hash.isNullOrBlank())) {
            return NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        }
        return noteMutex(id).withLock {
            try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        val existing = noteDao.getById(id)
                            ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                        if (existing.cryptoVersion != 0 || existing.encryptedEnvelopeJson != null) {
                            throw NoteProtectionFailureException(NoteProtectionError.OperationNotAllowed)
                        }
                        noteDao.upsert(
                            existing.copy(
                                isLocked = isLocked,
                                lockSalt = if (isLocked) salt else null,
                                lockHash = if (isLocked) hash else null,
                                passwordHint = if (isLocked) hint else null
                            )
                        )
                    }
                }
                invalidateSessionLocked(id)
                NoteLockUpdateOutcome.Success
            } catch (ex: NoteProtectionFailureException) {
                NoteLockUpdateOutcome.Failure(ex.error)
            } catch (ex: CancellationException) {
                currentCoroutineContext().ensureActive()
                NoteLockUpdateOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } catch (_: Throwable) {
                NoteLockUpdateOutcome.Failure(NoteProtectionError.PersistenceFailed)
            }
        }
    }

    /**
     * Protege e cifra imediatamente uma nota comum (cryptoVersion = 0) para o formato V1 (AES-256-GCM + PBKDF2),
     * sem persistir texto claro ou hash legado SHA-256 no SQLite.
     */
    suspend fun protectNoteWithPasswordV1(
        id: String,
        passwordChars: CharArray,
        hint: String?
    ): NoteLockUpdateOutcome {
        if (id.isBlank()) {
            return NoteLockUpdateOutcome.Failure(NoteProtectionError.NoteNotFound)
        }
        if (passwordChars.isEmpty()) {
            return NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        }
        return noteMutex(id).withLock {
            var preparedDek: ByteArray? = null
            try {
                withContext(Dispatchers.IO) {
                    val snapshot = noteDao.getById(id)
                        ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                    if (snapshot.cryptoVersion != 0 || snapshot.encryptedEnvelopeJson != null) {
                        throw NoteProtectionFailureException(NoteProtectionError.OperationNotAllowed)
                    }
                    val lockedSnapshot = snapshot.copy(
                        isLocked = true,
                        lockSalt = null,
                        lockHash = null,
                        passwordHint = hint?.trim()?.ifEmpty { null }
                    )
                    val prepared = NoteProtectionCoordinator.prepareMigrationFromLegacy(
                        entity = lockedSnapshot,
                        passwordChars = passwordChars,
                        kdfIterations = kdfIterations
                    )
                    preparedDek = prepared.dek
                    val plainScanPath = snapshot.scanDataUrl?.takeIf {
                        it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) &&
                            !ProtectedScanStorage.isEncryptedScanFile(context, it)
                    }
                    val encryptedScanFile = if (plainScanPath != null ||
                        snapshot.scanDataUrl?.startsWith("data:image/", ignoreCase = true) == true
                    ) {
                        val plainBytes = ProtectedScanStorage.readPlainImageBytesFromSource(context, snapshot.scanDataUrl)
                        if (plainBytes != null) {
                            try {
                                ProtectedScanStorage.encryptAndWriteScanFile(context, id, prepared.dek, plainBytes)
                            } finally {
                                CryptoManager.wipe(plainBytes)
                            }
                        } else null
                    } else null
                    val baseMigrated = NoteProtectionCoordinator.buildMigratedEntity(
                        fresh = lockedSnapshot,
                        envelopeJson = prepared.envelopeJson
                    )
                    val migratedEntity = if (encryptedScanFile != null) {
                        baseMigrated.copy(
                            encryptedScanPath = encryptedScanFile.absolutePath,
                            hasScan = true
                        )
                    } else {
                        baseMigrated
                    }
                    val canDeletePlain = try {
                        db.withTransaction {
                            val fresh = noteDao.getById(id)
                                ?: throw NoteProtectionFailureException(NoteProtectionError.NoteNotFound)
                            if (fresh.cryptoVersion != 0 || fresh.encryptedEnvelopeJson != null) {
                                throw NoteProtectionFailureException(NoteProtectionError.OperationNotAllowed)
                            }
                            noteDao.upsert(
                                migratedEntity.copy(
                                    folderId = fresh.folderId,
                                    updatedAt = fresh.updatedAt,
                                    timeFormatted = fresh.timeFormatted,
                                    dateCategory = fresh.dateCategory,
                                    isPinned = fresh.isPinned,
                                    deletedAt = fresh.deletedAt
                                )
                            )
                            if (encryptedScanFile != null && plainScanPath != null) {
                                !noteDao.getAllOnce().any {
                                    it.scanDataUrl == plainScanPath || it.encryptedScanPath == plainScanPath
                                }
                            } else false
                        }
                    } catch (t: Throwable) {
                        encryptedScanFile?.let { ImageUtils.deleteInternalScanFile(context, it.absolutePath) }
                        throw t
                    }
                    if (canDeletePlain && plainScanPath != null) {
                        ImageUtils.deleteInternalScanFile(context, plainScanPath)
                    }
                }
                invalidateSessionLocked(id)
                NoteLockUpdateOutcome.Success
            } catch (ex: NoteProtectionFailureException) {
                NoteLockUpdateOutcome.Failure(ex.error)
            } catch (ex: CancellationException) {
                currentCoroutineContext().ensureActive()
                NoteLockUpdateOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } catch (_: Throwable) {
                NoteLockUpdateOutcome.Failure(NoteProtectionError.PersistenceFailed)
            } finally {
                CryptoManager.wipe(preparedDek)
            }
        }
    }

    fun lockNote(id: String) {
        invalidateSessionLocked(id)
    }

    fun lockAllNotes() {
        lockAllEpoch.incrementAndGet()
        synchronized(sessionLock) {
            noteSessionGenerations.clear()
            noteSessionEnvelopeFingerprints.clear()
            inFlightCommittedFingerprints.clear()
            decryptedScanDataUrlCache.clear()
            unlockedLegacyIds.value = emptySet()
            unlockedPayloads.value = emptyMap()
            sessionVault.invalidateAll()
        }
    }

    fun closeSessionVault() {
        lockAllEpoch.incrementAndGet()
        synchronized(sessionLock) {
            isVaultClosed = true
            noteSessionGenerations.clear()
            noteSessionEnvelopeFingerprints.clear()
            inFlightCommittedFingerprints.clear()
            decryptedScanDataUrlCache.clear()
            unlockedLegacyIds.value = emptySet()
            unlockedPayloads.value = emptyMap()
            sessionVault.close()
        }
    }

    fun isSessionActiveForNote(noteId: String): Boolean {
        synchronized(sessionLock) {
            if (isVaultClosed) return false
            val activeV1 = (noteSessionGenerations[noteId] ?: 0L) > 0L &&
                unlockedPayloads.value.containsKey(noteId) &&
                !noteSessionEnvelopeFingerprints[noteId].isNullOrBlank() &&
                sessionVault.hasActiveSession(noteId)
            val activeLegacy = unlockedLegacyIds.value.contains(noteId)
            return activeV1 || activeLegacy
        }
    }

    fun isSessionGenerationActive(noteId: String, expectedSessionGeneration: Long): Boolean {
        if (expectedSessionGeneration <= 0L) return false
        synchronized(sessionLock) {
            if (isVaultClosed) return false
            return noteSessionGenerations[noteId] == expectedSessionGeneration &&
                unlockedPayloads.value.containsKey(noteId) &&
                !noteSessionEnvelopeFingerprints[noteId].isNullOrBlank() &&
                sessionVault.hasActiveSession(noteId)
        }
    }

    fun lockNoteIfSessionMatches(noteId: String, expectedSessionGeneration: Long): Boolean =
        invalidateSessionIfGenerationMatches(noteId, expectedSessionGeneration)

    private fun invalidateSessionIfGenerationMatches(
        noteId: String,
        expectedSessionGeneration: Long
    ): Boolean {
        synchronized(sessionLock) {
            if (expectedSessionGeneration <= 0L) return false
            if (noteSessionGenerations[noteId] != expectedSessionGeneration) return false
            noteLockVersion(noteId).incrementAndGet()
            noteSessionGenerations.remove(noteId)
            noteSessionEnvelopeFingerprints.remove(noteId)
            inFlightCommittedFingerprints.remove(noteId)
            decryptedScanDataUrlCache.remove(noteId)
            unlockedLegacyIds.value = unlockedLegacyIds.value - noteId
            unlockedPayloads.value = unlockedPayloads.value - noteId
            sessionVault.invalidateSession(noteId)
            return true
        }
    }

    private fun invalidateSessionLocked(id: String) {
        noteLockVersion(id).incrementAndGet()
        synchronized(sessionLock) {
            noteSessionGenerations.remove(id)
            noteSessionEnvelopeFingerprints.remove(id)
            inFlightCommittedFingerprints.remove(id)
            decryptedScanDataUrlCache.remove(id)
            unlockedLegacyIds.value = unlockedLegacyIds.value - id
            unlockedPayloads.value = unlockedPayloads.value - id
            sessionVault.invalidateSession(id)
        }
    }

    private fun mapV1DomainNote(
        entity: NoteEntity,
        isUnlockedTemp: Boolean,
        decryptedPayload: ProtectedNotePayloadV1?
    ): Note {
        val base = NoteProtectionCoordinator.toDomainNote(
            entity = entity,
            isUnlockedTemp = isUnlockedTemp,
            decryptedPayload = decryptedPayload
        )
        if (decryptedPayload == null) {
            return base
        }
        val encPath = entity.encryptedScanPath?.takeIf { it.isNotBlank() } ?: return base
        if (!ProtectedScanStorage.isEncryptedScanFile(context, encPath)) {
            return base
        }
        val cached = decryptedScanDataUrlCache[entity.id]
        val decryptedDataUrl = if (cached != null && cached.first == encPath) {
            cached.second
        } else {
            runCatching {
                sessionVault.withDekIfActive(entity.id) { dek ->
                    ProtectedScanStorage.decryptScanFileToDataUrl(context, entity.id, dek, encPath)
                }
            }.getOrNull()?.also { url ->
                decryptedScanDataUrlCache[entity.id] = encPath to url
            }
        }
        return base.copy(
            hasScan = !decryptedDataUrl.isNullOrBlank(),
            scanDataUrl = decryptedDataUrl
        )
    }

    private data class InFlightCommittedState(
        val generation: Long,
        val fingerprint: String,
        val payload: ProtectedNotePayloadV1
    )

    private data class ResolvedV1Read(
        val entity: NoteEntity?,
        val payload: ProtectedNotePayloadV1?
    )

    private data class VerifiedSessionSnapshot(
        val generation: Long?,
        val registeredFingerprint: String?,
        val payload: ProtectedNotePayloadV1?,
        val hasVaultSession: Boolean,
        val vaultClosed: Boolean
    )

    private suspend fun resolveVerifiedV1ReadSession(
        observedEntity: NoteEntity
    ): ResolvedV1Read {
        val noteId = observedEntity.id
        var latestFreshEntity: NoteEntity? = null

        for (attempt in 0 until 3) {
            // Etapa A — Captura consistente sob sessionLock (sem I/O dentro do lock)
            val snapshot = synchronized(sessionLock) {
                VerifiedSessionSnapshot(
                    generation = noteSessionGenerations[noteId],
                    registeredFingerprint = noteSessionEnvelopeFingerprints[noteId],
                    payload = unlockedPayloads.value[noteId],
                    hasVaultSession = sessionVault.hasActiveSession(noteId),
                    vaultClosed = isVaultClosed
                )
            }

            if (snapshot.vaultClosed) {
                return ResolvedV1Read(entity = observedEntity, payload = null)
            }

            val hasAnySessionArtifact = snapshot.generation != null ||
                snapshot.registeredFingerprint != null ||
                snapshot.payload != null ||
                snapshot.hasVaultSession
            if (!hasAnySessionArtifact) {
                return ResolvedV1Read(entity = observedEntity, payload = null)
            }

            val capturedGeneration = snapshot.generation
            if (capturedGeneration == null || capturedGeneration <= 0L) {
                synchronized(sessionLock) {
                    val curGen = noteSessionGenerations[noteId]
                    if (curGen == null || curGen <= 0L) {
                        if (curGen != null) {
                            noteSessionGenerations.remove(noteId)
                        }
                        noteSessionEnvelopeFingerprints.remove(noteId)
                        inFlightCommittedFingerprints.remove(noteId)
                        unlockedPayloads.value = unlockedPayloads.value - noteId
                        sessionVault.invalidateSession(noteId)
                    }
                }
                return ResolvedV1Read(entity = observedEntity, payload = null)
            }

            // Etapa B — Leitura da entidade realmente persistida (fora de sessionLock)
            val freshEntity = withContext(Dispatchers.IO) {
                noteDao.getById(noteId)
            }
            latestFreshEntity = freshEntity

            if (freshEntity == null) {
                invalidateSessionIfGenerationMatches(noteId, capturedGeneration)
                return ResolvedV1Read(entity = null, payload = null)
            }

            if (freshEntity.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1 || !freshEntity.isLocked) {
                invalidateSessionIfGenerationMatches(noteId, capturedGeneration)
                return ResolvedV1Read(entity = freshEntity, payload = null)
            }

            // Etapa C — Comparação com a sessão
            val rawEnvelope = freshEntity.encryptedEnvelopeJson
            val freshFingerprint = if (rawEnvelope.isNullOrBlank()) null else computeEnvelopeFingerprint(rawEnvelope)

            var shouldRetry = false
            var closedVault = false
            var matchedPayload: ProtectedNotePayloadV1? = null
            var inFlightMatchedPayload: ProtectedNotePayloadV1? = null
            var needsExternalInvalidation = false

            synchronized(sessionLock) {
                val currentGeneration = noteSessionGenerations[noteId]
                val currentFingerprint = noteSessionEnvelopeFingerprints[noteId]
                val currentPayload = unlockedPayloads.value[noteId]
                val currentVaultActive = sessionVault.hasActiveSession(noteId)
                val currentVaultClosed = isVaultClosed

                if (currentVaultClosed) {
                    closedVault = true
                } else {
                    val stateStable = currentGeneration == capturedGeneration &&
                        currentFingerprint == snapshot.registeredFingerprint &&
                        currentPayload == snapshot.payload &&
                        currentVaultActive == snapshot.hasVaultSession

                    if (!stateStable) {
                        shouldRetry = true
                    } else {
                        val sessionCoherent = currentGeneration > 0L &&
                            currentPayload != null &&
                            !currentFingerprint.isNullOrBlank() &&
                            currentVaultActive &&
                            freshFingerprint != null

                        if (sessionCoherent && freshFingerprint == currentFingerprint) {
                            // Etapa D — Envelope corresponde à sessão
                            matchedPayload = currentPayload
                        } else {
                            // Etapa E — Proteção contra commit próprio ainda não refletido no cache
                            val inFlight = inFlightCommittedFingerprints[noteId]
                            if (inFlight != null &&
                                inFlight.generation == capturedGeneration &&
                                freshFingerprint != null &&
                                inFlight.fingerprint == freshFingerprint &&
                                currentGeneration == capturedGeneration &&
                                currentVaultActive &&
                                !currentVaultClosed &&
                                inFlightCommittedFingerprints[noteId] == inFlight
                            ) {
                                inFlightMatchedPayload = inFlight.payload
                            } else {
                                // Etapa F — Envelope alterado externamente ou artefato de sessão inconsistente
                                needsExternalInvalidation = true
                            }
                        }
                    }
                }
            }

            if (closedVault) {
                return ResolvedV1Read(entity = freshEntity, payload = null)
            }

            if (shouldRetry) {
                continue
            }

            if (matchedPayload != null) {
                return ResolvedV1Read(entity = freshEntity, payload = matchedPayload)
            }

            if (inFlightMatchedPayload != null) {
                return ResolvedV1Read(entity = freshEntity, payload = inFlightMatchedPayload)
            }

            if (needsExternalInvalidation) {
                onBeforeConditionalReadInvalidationForTest?.invoke(noteId, capturedGeneration)
                val stillCapturedGeneration = synchronized(sessionLock) {
                    !isVaultClosed && noteSessionGenerations[noteId] == capturedGeneration
                }
                if (stillCapturedGeneration) {
                    invalidateSessionIfGenerationMatches(noteId, capturedGeneration)
                }
                return ResolvedV1Read(entity = freshEntity, payload = null)
            }
        }

        // Etapa G — Estado instável após 3 tentativas
        return ResolvedV1Read(
            entity = latestFreshEntity ?: observedEntity,
            payload = null
        )
    }

    private fun hasVerifiedV1SessionForFreshEntity(entity: NoteEntity): Boolean {
        if (entity.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1 || !entity.isLocked) {
            return false
        }
        val noteId = entity.id
        val rawEnvelope = entity.encryptedEnvelopeJson
        val entityFingerprint = if (rawEnvelope.isNullOrBlank()) null else computeEnvelopeFingerprint(rawEnvelope)

        val staleGenToInvalidate: Long? = synchronized(sessionLock) {
            if (isVaultClosed) return false
            val gen = noteSessionGenerations[noteId]
            val registeredFingerprint = noteSessionEnvelopeFingerprints[noteId]
            val payload = unlockedPayloads.value[noteId]
            val hasVaultSession = sessionVault.hasActiveSession(noteId)

            val hasAnyArtifact = gen != null ||
                registeredFingerprint != null ||
                payload != null ||
                hasVaultSession
            if (!hasAnyArtifact) {
                return false
            }

            if (gen != null &&
                gen > 0L &&
                payload != null &&
                !registeredFingerprint.isNullOrBlank() &&
                hasVaultSession &&
                entityFingerprint != null &&
                entityFingerprint == registeredFingerprint
            ) {
                return true
            }

            val inFlight = inFlightCommittedFingerprints[noteId]
            if (inFlight != null &&
                gen != null &&
                gen > 0L &&
                inFlight.generation == gen &&
                entityFingerprint != null &&
                inFlight.fingerprint == entityFingerprint &&
                hasVaultSession
            ) {
                return true
            }

            if (gen == null || gen <= 0L) {
                if (gen != null) {
                    noteSessionGenerations.remove(noteId)
                }
                noteSessionEnvelopeFingerprints.remove(noteId)
                inFlightCommittedFingerprints.remove(noteId)
                unlockedPayloads.value = unlockedPayloads.value - noteId
                sessionVault.invalidateSession(noteId)
                null
            } else {
                gen
            }
        }

        if (staleGenToInvalidate != null) {
            invalidateSessionIfGenerationMatches(noteId, staleGenToInvalidate)
        }
        return false
    }

    private fun isNoteUnlockedInMemory(entity: NoteEntity): Boolean =
        if (entity.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && entity.isLocked) {
            hasVerifiedV1SessionForFreshEntity(entity)
        } else {
            unlockedLegacyIds.value.contains(entity.id)
        }

    @VisibleForTesting
    internal fun getSessionVaultForTest(): NoteSessionVault = sessionVault

    @VisibleForTesting
    internal fun hasCachedDecryptedPayloadForTest(noteId: String): Boolean =
        unlockedPayloads.value.containsKey(noteId)

    @VisibleForTesting
    internal fun getCurrentSessionGenerationForTest(noteId: String): Long? =
        synchronized(sessionLock) {
            if (isVaultClosed) null else noteSessionGenerations[noteId]
        }

    @VisibleForTesting
    internal fun getSessionEnvelopeFingerprintForTest(noteId: String): String? =
        synchronized(sessionLock) {
            if (isVaultClosed) null else noteSessionEnvelopeFingerprints[noteId]
        }

    @VisibleForTesting
    internal suspend fun getPersistedEnvelopeFingerprintForTest(noteId: String): String? =
        withContext(Dispatchers.IO) {
            noteDao.getById(noteId)
                ?.encryptedEnvelopeJson
                ?.takeIf { it.isNotBlank() }
                ?.let { computeEnvelopeFingerprint(it) }
        }

    suspend fun saveUserProfile(profile: UserProfile) {
        prefs.saveUserProfile(profile)
    }

    suspend fun setNotesGalleryView(enabled: Boolean) {
        prefs.setNotesGalleryView(enabled)
    }

    suspend fun setDarkMode(enabled: Boolean) {
        prefs.setDarkMode(enabled)
    }

    suspend fun getAllNoteEntitiesOnce(): List<NoteEntity> = noteDao.getAllOnce()

    suspend fun getAllNotesSnapshotOnce(): List<Note> =
        noteDao.getAllOnce().map { entity -> entity.toDomain(isUnlockedTemp = false) }

    suspend fun getAllFoldersOnce(): List<Folder> = folderDao.getAllOnce().map { it.toDomain() }

    suspend fun getUserProfileOnce(): UserProfile = prefs.userProfileFlow.first()

    suspend fun importBackup(
        inFolders: List<Folder>,
        inNotes: List<Note>,
        inProfile: UserProfile?,
        encryptedEnvelopesByNoteId: Map<String, String> = emptyMap(),
        restoreOperationId: String? = null
    ): Triple<Int, Int, Int> {
        val opIdsToRelease = linkedSetOf<String>()
        restoreOperationId?.takeIf { it.isNotBlank() }?.let { opIdsToRelease.add(it) }
        for (n in inNotes) {
            ImageUtils.extractOperationIdFromStagedPath(context, n.scanDataUrl)?.let { opIdsToRelease.add(it) }
        }
        ImageUtils.extractOperationIdFromStagedPath(context, inProfile?.photo)?.let { opIdsToRelease.add(it) }

        val incomingScanPaths = inNotes.mapNotNull { it.scanDataUrl?.takeIf { p -> p.isNotBlank() } }.toSet()
        val skippedRestoredScanPaths = mutableSetOf<String>()
        val promotedDefinitivePaths = mutableSetOf<String>()
        var insertedScanPaths = emptySet<String>()
        var existingScanPaths = emptySet<String>()

        // Pré-consulta de IDs existentes e promoção/validação de mídia FORA da transação SQLite
        val existingNoteIdsSnapshot = noteDao.getAllOnce().map { it.id }.toSet()

        data class PreparedImportNote(
            val note: Note,
            val envelopeJson: String?,
            val isValidV1: Boolean,
            val restoredScanPath: String?
        )

        val preparedNotes = mutableListOf<PreparedImportNote>()
        var preSkippedCount = 0
        val seenIncomingNoteIds = existingNoteIdsSnapshot.toMutableSet()

        for (n in inNotes) {
            if (!seenIncomingNoteIds.add(n.id)) {
                preSkippedCount++
                n.scanDataUrl?.takeIf { it.isNotBlank() }?.let { skippedRestoredScanPaths.add(it) }
                continue
            }
            val envelopeJson = encryptedEnvelopesByNoteId[n.id]?.takeIf { it.isNotBlank() }
            val isV1Declared = n.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1
            val isValidV1 = if (isV1Declared) {
                envelopeJson != null && runCatching {
                    CryptoManager.parseEncryptedNoteEnvelopeJson(envelopeJson)
                }.isSuccess
            } else {
                false
            }
            if (isV1Declared && !isValidV1) {
                // Rejeita nota V1 sem envelope autenticado válido em vez de inserir em texto claro
                preSkippedCount++
                n.scanDataUrl?.takeIf { it.isNotBlank() }?.let { skippedRestoredScanPaths.add(it) }
                continue
            }
            val candidateScanPath = n.scanDataUrl?.takeIf { it.isNotBlank() }
            val restoredScanPath = candidateScanPath?.let { path ->
                val isEncContainer = ProtectedScanStorage.isEncryptedScanFile(context, path)
                if (ImageUtils.extractOperationIdFromStagedPath(context, path) != null) {
                    val promoted = if (isValidV1 && isEncContainer) {
                        ProtectedScanStorage.promoteStagedEncryptedScanFile(context, path)
                    } else {
                        ImageUtils.promoteStagedMediaFile(context, path, "scan")
                    }
                    promoted?.also { promotedDefinitivePaths.add(it) }
                } else {
                    if (isValidV1 && isEncContainer) {
                        path.takeIf { ProtectedScanStorage.isValidInternalEncryptedScanFile(context, it) }
                    } else {
                        path.takeIf { ImageUtils.isValidInternalMediaImageFile(context, it) }
                    }
                }
            }
            if (candidateScanPath != null && restoredScanPath == null) {
                skippedRestoredScanPaths.add(candidateScanPath)
            }
            preparedNotes.add(
                PreparedImportNote(
                    note = n,
                    envelopeJson = envelopeJson,
                    isValidV1 = isValidV1,
                    restoredScanPath = restoredScanPath
                )
            )
        }

        val counts = try {
            db.withTransaction {
                val curFolders = folderDao.getAllOnce()
                val curNotes = noteDao.getAllOnce()
                existingScanPaths = curNotes.flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                    .filter { it.isNotBlank() }
                    .toSet()
                val folderIds = curFolders.map { it.id }.toMutableSet()
                val noteIds = curNotes.map { it.id }.toMutableSet()
                var skippedCount = preSkippedCount
                var nextSort = (curFolders.maxOfOrNull { it.sortOrder } ?: 1) + 1

                val freshFolders = mutableListOf<FolderEntity>()
                for (f in inFolders) {
                    if (folderIds.contains(f.id)) {
                        skippedCount++
                    } else {
                        folderIds.add(f.id)
                        freshFolders.add(f.toEntity(nextSort++))
                    }
                }

                val freshNotes = mutableListOf<NoteEntity>()
                for (item in preparedNotes) {
                    val n = item.note
                    if (noteIds.contains(n.id)) {
                        skippedCount++
                        item.restoredScanPath?.let { skippedRestoredScanPaths.add(it) }
                        n.scanDataUrl?.takeIf { it.isNotBlank() }?.let { skippedRestoredScanPaths.add(it) }
                    } else {
                        noteIds.add(n.id)
                        val targetOk = n.folderId != "all" && n.folderId != "trash" && folderIds.contains(n.folderId)
                        val entity = n.copy(
                            folderId = if (targetOk) n.folderId else "notas",
                            deletedAt = n.deletedAt,
                            isUnlockedTemp = false
                        ).toEntity()
                        freshNotes.add(
                            if (item.isValidV1 && item.envelopeJson != null) {
                                entity.copy(
                                    cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
                                    encryptedEnvelopeJson = item.envelopeJson,
                                    scanDataUrl = null,
                                    encryptedScanPath = item.restoredScanPath,
                                    hasScan = item.restoredScanPath != null
                                )
                            } else {
                                entity.copy(
                                    scanDataUrl = item.restoredScanPath,
                                    encryptedScanPath = null,
                                    hasScan = item.restoredScanPath != null
                                )
                            }
                        )
                    }
                }

                if (freshFolders.isNotEmpty()) folderDao.insertAll(freshFolders)
                if (freshNotes.isNotEmpty()) noteDao.insertAll(freshNotes)
                insertedScanPaths = freshNotes.flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                    .filter { it.isNotBlank() }
                    .toSet()
                Triple(freshFolders.size, freshNotes.size, skippedCount)
            }
        } catch (t: Throwable) {
            val persistedRefs = try {
                noteDao.getAllOnce().flatMap { listOfNotNull(it.scanDataUrl, it.encryptedScanPath) }
                    .filter { it.isNotBlank() }
                    .toSet()
            } catch (_: Throwable) {
                null
            } ?: existingScanPaths
            cleanupIncomingScanFiles((incomingScanPaths + promotedDefinitivePaths) - persistedRefs)
            inProfile?.photo?.takeIf { it.isNotBlank() }?.let { incomingPhoto ->
                val currentPhoto = runCatching { prefs.userProfileFlow.first().photo }.getOrNull()
                if (incomingPhoto != currentPhoto) {
                    ImageUtils.deleteInternalMediaFile(context, incomingPhoto)
                }
            }
            for (opId in opIdsToRelease) {
                runCatching { BackupManager.releaseRestoreStaging(context, opId) }
            }
            throw t
        }
        try {
            cleanupIncomingScanFiles(skippedRestoredScanPaths - existingScanPaths - insertedScanPaths)
            val (addedFolders, addedNotes, skipped) = counts
            if (inProfile != null) {
                val currentProfile = prefs.userProfileFlow.first()
                val isCurrentEmpty = currentProfile.name.isBlank() &&
                    currentProfile.phone.isBlank() &&
                    currentProfile.email.isBlank() &&
                    currentProfile.photo.isNullOrBlank()
                if (isCurrentEmpty) {
                    val rawPhoto = inProfile.photo?.takeIf { it.isNotBlank() }
                    val finalPhoto = rawPhoto?.let { path ->
                        if (ImageUtils.extractOperationIdFromStagedPath(context, path) != null) {
                            ImageUtils.promoteStagedMediaFile(context, path, "profile")
                        } else {
                            path.takeIf { ImageUtils.isValidInternalMediaImageFile(context, it) }
                        }
                    }
                    try {
                        prefs.saveUserProfile(inProfile.copy(photo = finalPhoto))
                    } catch (t: Throwable) {
                        if (finalPhoto != null && finalPhoto != currentProfile.photo) {
                            ImageUtils.deleteInternalMediaFile(context, finalPhoto)
                        }
                        throw t
                    }
                } else if (!inProfile.photo.isNullOrBlank() && inProfile.photo != currentProfile.photo) {
                    ImageUtils.deleteInternalMediaFile(context, inProfile.photo)
                }
            }
            return Triple(addedFolders, addedNotes, skipped)
        } finally {
            for (opId in opIdsToRelease) {
                runCatching { BackupManager.releaseRestoreStaging(context, opId) }
            }
        }
    }

    private fun cleanupIncomingScanFiles(paths: Set<String>) {
        for (path in paths) {
            ImageUtils.deleteInternalScanFile(context, path)
        }
    }

    private fun FolderEntity.toDomain(): Folder = Folder(
        id = id,
        name = name,
        icon = icon,
        isSmart = isSmart,
        isSystemRoot = isSystemRoot
    )

    private fun Folder.toEntity(sortOrder: Int): FolderEntity = FolderEntity(
        id = id,
        name = name,
        icon = icon,
        isSmart = isSmart,
        isSystemRoot = isSystemRoot,
        sortOrder = sortOrder
    )

    private fun NoteEntity.toDomain(isUnlockedTemp: Boolean): Note =
        NoteProtectionCoordinator.toDomainNote(
            entity = this,
            isUnlockedTemp = isUnlockedTemp,
            decryptedPayload = null
        )

    private fun Note.toEntity(): NoteEntity =
        NoteProtectionCoordinator.noteToEntity(this)
}
