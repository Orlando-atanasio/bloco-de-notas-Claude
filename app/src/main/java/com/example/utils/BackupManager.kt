package com.example.utils

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.AtomicFile
import androidx.core.content.FileProvider
import com.example.data.local.NoteEntity
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.NoteFormat
import com.example.data.model.PhotoTransform
import com.example.data.model.TableData
import com.example.data.model.UserProfile
import com.example.ui.components.NotePaperCatalog
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ParsedBackup(
    val folders: List<Folder>,
    val notes: List<Note>,
    val profile: UserProfile?,
    val encryptedEnvelopesByNoteId: Map<String, String> = emptyMap(),
    val isEncryptedBackup: Boolean = false,
    val restoreOperationId: String? = null
)

sealed class BackupParseResult {
    data class Success(val data: ParsedBackup) : BackupParseResult()
    data class PasswordRequired(val uri: Uri) : BackupParseResult()
    data class Error(val message: String) : BackupParseResult()
}

data class BackupActionResult(val ok: Boolean, val message: String)

sealed class BackupBuildResult {
    data class Success(val json: String) : BackupBuildResult()
    data class Blocked(val message: String) : BackupBuildResult()
}

sealed class BackupShareResult {
    data class Ready(val intent: Intent) : BackupShareResult()
    data class Blocked(val message: String) : BackupShareResult()
    data class Error(val message: String) : BackupShareResult()
}

class LockedNotesBackupBlockedException(
    message: String = BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE
) : IllegalStateException(message)

internal interface BackupMediaStoreGateway {
    fun insertPending(collection: Uri, values: ContentValues): Uri?
    fun openOutputStream(uri: Uri): OutputStream?
    fun publish(uri: Uri, values: ContentValues): Int
    fun delete(uri: Uri): Int
}

private class ContentResolverBackupMediaStoreGateway(
    private val resolver: ContentResolver
) : BackupMediaStoreGateway {
    override fun insertPending(collection: Uri, values: ContentValues): Uri? =
        resolver.insert(collection, values)

    override fun openOutputStream(uri: Uri): OutputStream? =
        resolver.openOutputStream(uri)

    override fun publish(uri: Uri, values: ContentValues): Int =
        resolver.update(uri, values, null, null)

    override fun delete(uri: Uri): Int =
        resolver.delete(uri, null, null)
}

object BackupManager {
    const val DEFAULT_BACKUP_FOLDER = "AnoteVocê"
    const val MIN_BACKUP_PASSWORD_LENGTH = NoteProtectionCoordinator.MIN_PROTECTED_PASSWORD_LENGTH
    const val LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE =
        "Não foi possível criar o backup porque existem notas protegidas. A exportação segura dessas notas estará disponível em uma atualização futura."
    private val BACKUP_V2_AAD = "ANOTEVOCE-BACKUP-V2".toByteArray(Charsets.UTF_8)
    private val gson = GsonBuilder().create()
    private val activeRestoreOperationIds = ConcurrentHashMap.newKeySet<String>()

    internal fun isRestoreOperationActive(operationId: String): Boolean =
        activeRestoreOperationIds.contains(operationId)

    internal fun releaseRestoreStaging(context: Context, operationId: String?) {
        if (operationId.isNullOrBlank()) return
        activeRestoreOperationIds.remove(operationId)
        ImageUtils.cleanupRestoreOperationStaging(context, operationId)
    }

    internal fun simulateProcessDeathClearActiveStagingForTest() {
        activeRestoreOperationIds.clear()
    }

    internal fun cleanupAbandonedRestoreStaging(
        context: Context,
        referencedPaths: Set<String> = emptySet()
    ) {
        runCatching {
            val root = ImageUtils.restoreStagingRoot(context)
            if (!root.exists() || !root.isDirectory) return
            val canonicalRefs = referencedPaths.mapNotNull { path ->
                runCatching { File(path).canonicalPath }.getOrNull()
            }.toSet()
            val opDirs = root.listFiles() ?: return
            for (opDir in opDirs) {
                if (!opDir.isDirectory) continue
                val opId = opDir.name
                if (activeRestoreOperationIds.contains(opId)) continue
                deleteUnreferencedFilesRecursively(opDir, canonicalRefs)
            }
        }
    }

    private fun deleteUnreferencedFilesRecursively(dir: File, canonicalRefs: Set<String>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                deleteUnreferencedFilesRecursively(child, canonicalRefs)
            } else if (child.isFile) {
                val canonical = runCatching { child.canonicalPath }.getOrNull()
                if (canonical == null || canonical !in canonicalRefs) {
                    runCatching { child.delete() }
                }
            }
        }
        if (dir.listFiles().isNullOrEmpty()) {
            runCatching { dir.delete() }
        }
    }

    fun validateBackupPassword(password: String, confirmPassword: String): String? = when {
        password.isEmpty() -> "A senha é obrigatória."
        password.length < MIN_BACKUP_PASSWORD_LENGTH ->
            "Use pelo menos $MIN_BACKUP_PASSWORD_LENGTH caracteres."
        password != confirmPassword -> "As senhas não coincidem."
        else -> null
    }

    fun hasLockedNotes(notes: List<Note>): Boolean = notes.any { it.isLocked }

    fun suggestBackupName(): String {
        val now = LocalDateTime.now()
        return "backup-${now.format(DateTimeFormatter.ofPattern("dd-MM-yy-HH'h'mm"))}"
    }

    fun sanitizeBackupName(raw: String): String {
        val fallback = "anotevoce-backup-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy-HH'h'mm"))}"
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "-")
            .replace(Regex("\\s+"), " ")
            .take(80)
            .ifBlank { fallback }
        return if (cleaned.lowercase().endsWith(".json")) cleaned else "$cleaned.json"
    }

    fun sanitizeBackupFolder(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|.]"), "-")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("-+"), "-")
            .take(40)
            .trim()
        return cleaned.ifBlank { DEFAULT_BACKUP_FOLDER }
    }

    fun tryBuildBackupJson(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile
    ): BackupBuildResult {
        if (hasLockedNotes(notes)) {
            return BackupBuildResult.Blocked(LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE)
        }
        val exportNotes = notes.map { n ->
            val resolvedScan = ImageUtils.pathOrDataUrlToDataUrl(context, n.scanDataUrl)
            n.copy(
                isUnlockedTemp = false,
                hasScan = resolvedScan != null,
                scanDataUrl = resolvedScan
            )
        }
        val exportProfile = profile.copy(
            photo = ImageUtils.pathOrDataUrlToDataUrl(context, profile.photo)
        )
        val payload = linkedMapOf(
            "app" to "AnoteVocê",
            "version" to 1,
            "exportedAt" to Instant.now().toString(),
            "folders" to folders,
            "notes" to exportNotes,
            "profile" to exportProfile
        )
        return BackupBuildResult.Success(gson.toJson(payload))
    }

    fun buildBackupJson(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile
    ): String {
        return when (val result = tryBuildBackupJson(context, folders, notes, profile)) {
            is BackupBuildResult.Success -> result.json
            is BackupBuildResult.Blocked -> throw LockedNotesBackupBlockedException(result.message)
        }
    }

    fun tryBuildEncryptedBackupJson(
        context: Context,
        folders: List<Folder>,
        noteEntities: List<NoteEntity>,
        profile: UserProfile,
        password: CharArray,
        kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): BackupBuildResult {
        if (password.isEmpty()) {
            return BackupBuildResult.Blocked("Informe uma senha para criptografar o backup.")
        }
        val exportEntities = noteEntities.map { entity ->
            val isLockedV1 = entity.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && entity.isLocked
            val scanSource = if (isLockedV1) {
                entity.encryptedScanPath?.takeIf { it.isNotBlank() } ?: entity.scanDataUrl
            } else {
                entity.scanDataUrl
            }
            val resolvedScan = if (isLockedV1 && ProtectedScanStorage.isEncryptedScanFile(context, scanSource)) {
                ProtectedScanStorage.readEncryptedScanAsDataUrl(context, scanSource)
            } else {
                ImageUtils.pathOrDataUrlToDataUrl(context, scanSource)
            }
            entity.copy(
                scanDataUrl = resolvedScan,
                encryptedScanPath = null,
                hasScan = resolvedScan != null
            )
        }
        val exportProfile = profile.copy(
            photo = ImageUtils.pathOrDataUrlToDataUrl(context, profile.photo)
        )
        val innerPayload = linkedMapOf(
            "app" to "AnoteVocê",
            "version" to 2,
            "exportedAt" to Instant.now().toString(),
            "folders" to folders,
            "notes" to exportEntities,
            "profile" to exportProfile
        )
        val plainBytes = gson.toJson(innerPayload).toByteArray(Charsets.UTF_8)
        val salt = CryptoManager.generateSalt()
        val kdfParams = CryptoManager.createKdfParams(iterations = kdfIterations, saltBytes = salt)
        CryptoManager.wipe(salt)
        val kek = CryptoManager.deriveKek(password, kdfParams)
        return try {
            val encrypted = CryptoManager.encryptAesGcm(kek, plainBytes, BACKUP_V2_AAD)
            val envelope = linkedMapOf(
                "app" to "AnoteVocê",
                "version" to 2,
                "encrypted" to true,
                "kdfParams" to kdfParams,
                "nonceBase64" to encrypted.nonceBase64,
                "ciphertextBase64" to encrypted.ciphertextBase64,
                "authTagBase64" to encrypted.authTagBase64
            )
            BackupBuildResult.Success(gson.toJson(envelope))
        } finally {
            CryptoManager.wipe(kek)
            CryptoManager.wipe(plainBytes)
        }
    }

    fun saveEncryptedBackupToDevice(
        context: Context,
        folders: List<Folder>,
        noteEntities: List<NoteEntity>,
        profile: UserProfile,
        name: String?,
        folderName: String?,
        password: CharArray,
        kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): BackupActionResult = saveEncryptedBackupToDevice(
        context = context,
        folders = folders,
        noteEntities = noteEntities,
        profile = profile,
        name = name,
        folderName = folderName,
        password = password,
        kdfIterations = kdfIterations,
        mediaStoreGateway = ContentResolverBackupMediaStoreGateway(context.contentResolver)
    )

    internal fun saveEncryptedBackupToDevice(
        context: Context,
        folders: List<Folder>,
        noteEntities: List<NoteEntity>,
        profile: UserProfile,
        name: String?,
        folderName: String?,
        password: CharArray,
        kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        mediaStoreGateway: BackupMediaStoreGateway
    ): BackupActionResult {
        val data = when (val built = tryBuildEncryptedBackupJson(context, folders, noteEntities, profile, password, kdfIterations)) {
            is BackupBuildResult.Success -> built.json
            is BackupBuildResult.Blocked -> return BackupActionResult(false, built.message)
        }
        return writeBackupPayloadToDevice(
            context = context,
            payloadBytes = data.toByteArray(Charsets.UTF_8),
            name = name,
            folderName = folderName,
            mediaStoreGateway = mediaStoreGateway
        )
    }

    fun prepareShareEncryptedBackup(
        context: Context,
        folders: List<Folder>,
        noteEntities: List<NoteEntity>,
        profile: UserProfile,
        name: String?,
        password: CharArray,
        kdfIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): BackupShareResult {
        val data = when (val built = tryBuildEncryptedBackupJson(context, folders, noteEntities, profile, password, kdfIterations)) {
            is BackupBuildResult.Success -> built.json
            is BackupBuildResult.Blocked -> return BackupShareResult.Blocked(built.message)
        }
        return writeShareBackupIntent(context, data, name)
    }

    fun saveBackupToDevice(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile,
        name: String?,
        folderName: String?
    ): BackupActionResult = saveBackupToDevice(
        context = context,
        folders = folders,
        notes = notes,
        profile = profile,
        name = name,
        folderName = folderName,
        mediaStoreGateway = ContentResolverBackupMediaStoreGateway(context.contentResolver)
    )

    internal fun saveBackupToDevice(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile,
        name: String?,
        folderName: String?,
        mediaStoreGateway: BackupMediaStoreGateway
    ): BackupActionResult {
        val data = when (val built = tryBuildBackupJson(context, folders, notes, profile)) {
            is BackupBuildResult.Success -> built.json
            is BackupBuildResult.Blocked -> return BackupActionResult(false, built.message)
        }
        val payloadBytes = data.toByteArray(Charsets.UTF_8)
        return writeBackupPayloadToDevice(
            context = context,
            payloadBytes = payloadBytes,
            name = name,
            folderName = folderName,
            mediaStoreGateway = mediaStoreGateway
        )
    }

    private fun writeBackupPayloadToDevice(
        context: Context,
        payloadBytes: ByteArray,
        name: String?,
        folderName: String?,
        mediaStoreGateway: BackupMediaStoreGateway
    ): BackupActionResult {
        val fileName = sanitizeBackupName(name ?: "")
        val folder = sanitizeBackupFolder(folderName ?: DEFAULT_BACKUP_FOLDER)

        // Android 10+ (Scoped Storage via MediaStore.Files in Documents/<folder>/)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (saveToMediaStore(mediaStoreGateway, fileName, folder, payloadBytes)) {
                return BackupActionResult(true, "Backup salvo em Documentos/$folder.")
            }
        } else {
            @Suppress("DEPRECATION")
            val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val targetFile = File(File(docsDir, folder), fileName)
            if (writeBytesAtomically(targetFile, payloadBytes)) {
                return BackupActionResult(true, "Backup salvo em Documentos/$folder.")
            }
        }

        // Fallback to internal app files dir
        val fallbackFile = File(File(context.filesDir, "backups"), fileName)
        return if (writeBytesAtomically(fallbackFile, payloadBytes)) {
            BackupActionResult(true, "Backup salvo no armazenamento do app.")
        } else {
            BackupActionResult(false, "Não foi possível salvar o backup.")
        }
    }

    private fun saveToMediaStore(
        mediaStoreGateway: BackupMediaStoreGateway,
        fileName: String,
        folder: String,
        payloadBytes: ByteArray
    ): Boolean {
        var pendingUri: Uri? = null
        return try {
            val insertValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOCUMENTS}/$folder"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            pendingUri = mediaStoreGateway.insertPending(collection, insertValues)
            if (pendingUri == null) {
                return false
            }

            val outputStream = mediaStoreGateway.openOutputStream(pendingUri)
                ?: throw IOException("MediaStore output stream is null for $pendingUri")

            outputStream.use { out ->
                out.write(payloadBytes)
                out.flush()
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            val updatedRows = mediaStoreGateway.publish(pendingUri, publishValues)
            if (updatedRows <= 0) {
                cleanupPendingUri(mediaStoreGateway, pendingUri)
                return false
            }

            true
        } catch (_: Exception) {
            if (pendingUri != null) {
                cleanupPendingUri(mediaStoreGateway, pendingUri)
            }
            false
        }
    }

    private fun cleanupPendingUri(
        mediaStoreGateway: BackupMediaStoreGateway,
        uri: Uri
    ) {
        try {
            mediaStoreGateway.delete(uri)
        } catch (_: Exception) {
            // Best-effort cleanup; do not abort fallback or mask original failure.
        }
    }

    internal fun writeBytesAtomically(
        targetFile: File,
        payloadBytes: ByteArray,
        streamWriter: (FileOutputStream, ByteArray) -> Unit = { out, bytes ->
            out.write(bytes)
            out.flush()
        }
    ): Boolean {
        val parentDir = targetFile.parentFile ?: return false
        if (parentDir.exists()) {
            if (!parentDir.isDirectory) return false
        } else if (!parentDir.mkdirs()) {
            return false
        }

        if (targetFile.exists() && !targetFile.isFile) {
            return false
        }

        val atomicFile = AtomicFile(targetFile)
        var fos: FileOutputStream? = null
        return try {
            fos = atomicFile.startWrite()
            streamWriter(fos, payloadBytes)
            try {
                fos.fd.sync()
            } catch (_: Exception) {
                // Best-effort explicit sync; finishWrite also calls FileUtils.sync(fos).
            }
            atomicFile.finishWrite(fos)
            fos = null
            targetFile.exists() &&
                targetFile.isFile &&
                targetFile.length() == payloadBytes.size.toLong() &&
                !File("${targetFile.path}.new").exists() &&
                !File("${targetFile.path}.bak").exists()
        } catch (_: Exception) {
            if (fos != null) {
                try {
                    atomicFile.failWrite(fos)
                } catch (_: Exception) {
                    try {
                        fos.close()
                    } catch (_: Exception) {
                    }
                }
            }
            false
        }
    }

    fun prepareShareBackup(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile,
        name: String?
    ): BackupShareResult {
        val data = when (val built = tryBuildBackupJson(context, folders, notes, profile)) {
            is BackupBuildResult.Success -> built.json
            is BackupBuildResult.Blocked -> return BackupShareResult.Blocked(built.message)
        }
        return writeShareBackupIntent(context, data, name)
    }

    internal const val MAX_BACKUP_FILE_BYTES = 25 * 1024 * 1024

    private fun readUtf8Bounded(stream: java.io.InputStream, maxBytes: Int = MAX_BACKUP_FILE_BYTES): String? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        stream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    return null
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    internal fun cleanupSharedBackupCache(context: Context, keepFileName: String? = null) {
        val dir = File(context.cacheDir, "shared_files")
        if (!dir.exists() || !dir.isDirectory) return
        val files = dir.listFiles() ?: return
        for (existing in files) {
            if (!existing.isFile) continue
            if (keepFileName != null && existing.name == keepFileName) continue
            if (existing.name.endsWith(".json", ignoreCase = true)) {
                runCatching { existing.delete() }
            }
        }
    }

    private fun writeShareBackupIntent(
        context: Context,
        data: String,
        name: String?
    ): BackupShareResult {
        return try {
            val fileName = sanitizeBackupName(name ?: "")
            val dir = File(context.cacheDir, "shared_files").apply { mkdirs() }
            cleanupSharedBackupCache(context, keepFileName = fileName)
            val file = File(dir, fileName)
            file.writeText(data, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "Backup AnoteVocê")
                putExtra(Intent.EXTRA_TEXT, "Backup das minhas notas (AnoteVocê)")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            BackupShareResult.Ready(Intent.createChooser(sendIntent, "Enviar backup para…"))
        } catch (_: OutOfMemoryError) {
            BackupShareResult.Error("Memória insuficiente para preparar o backup.")
        } catch (_: Exception) {
            BackupShareResult.Error("Não foi possível compartilhar o backup.")
        }
    }

    fun prepareShareBackupIntent(
        context: Context,
        folders: List<Folder>,
        notes: List<Note>,
        profile: UserProfile,
        name: String?
    ): Intent? {
        return when (val result = prepareShareBackup(context, folders, notes, profile, name)) {
            is BackupShareResult.Ready -> result.intent
            is BackupShareResult.Blocked, is BackupShareResult.Error -> null
        }
    }

    fun parseBackupFromUri(context: Context, uri: Uri): BackupParseResult {
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return BackupParseResult.Error("Não foi possível ler o arquivo.")
            val text = readUtf8Bounded(stream, MAX_BACKUP_FILE_BYTES)
                ?: return BackupParseResult.Error("Arquivo de backup muito grande (limite: 25 MB).")

            val rootEl = JsonParser.parseString(text)
            if (!rootEl.isJsonObject) {
                return BackupParseResult.Error("Arquivo inválido: formato desconhecido.")
            }
            val obj = rootEl.asJsonObject
            if (isEncryptedBackupEnvelope(obj)) {
                return BackupParseResult.PasswordRequired(uri)
            }
            parsePlainBackupObject(context, obj, isEncrypted = false)
        } catch (_: OutOfMemoryError) {
            BackupParseResult.Error("Memória insuficiente para ler o arquivo de backup.")
        } catch (_: Exception) {
            BackupParseResult.Error("Não foi possível ler o arquivo.")
        }
    }

    fun parseEncryptedBackupFromUri(
        context: Context,
        uri: Uri,
        password: CharArray
    ): BackupParseResult {
        if (password.isEmpty()) {
            return BackupParseResult.Error("Informe a senha do backup.")
        }
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return BackupParseResult.Error("Não foi possível ler o arquivo.")
            val text = readUtf8Bounded(stream, MAX_BACKUP_FILE_BYTES)
                ?: return BackupParseResult.Error("Arquivo de backup muito grande (limite: 25 MB).")

            val rootEl = JsonParser.parseString(text)
            if (!rootEl.isJsonObject) {
                return BackupParseResult.Error("Arquivo inválido: formato desconhecido.")
            }
            val obj = rootEl.asJsonObject
            if (!isEncryptedBackupEnvelope(obj)) {
                return parsePlainBackupObject(context, obj, isEncrypted = false)
            }

            val kdfObj = obj.get("kdfParams")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: return BackupParseResult.Error("Backup criptografado inválido.")
            val kdfParams = KdfParams(
                kdfAlgorithm = kdfObj.optString("kdfAlgorithm") ?: CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                iterations = kdfObj.optInt("iterations") ?: CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
                keyLengthBits = kdfObj.optInt("keyLengthBits") ?: CryptoConfig.AES_KEY_SIZE_BITS,
                saltBase64 = kdfObj.optString("saltBase64") ?: return BackupParseResult.Error("Backup criptografado inválido.")
            )
            val cipherPayload = AesGcmCiphertext(
                algorithm = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
                nonceBase64 = obj.optString("nonceBase64") ?: return BackupParseResult.Error("Backup criptografado inválido."),
                ciphertextBase64 = obj.optString("ciphertextBase64") ?: return BackupParseResult.Error("Backup criptografado inválido."),
                authTagBase64 = obj.optString("authTagBase64") ?: return BackupParseResult.Error("Backup criptografado inválido.")
            )
            val kek = CryptoManager.deriveKek(password, kdfParams)
            val plainBytes = try {
                CryptoManager.decryptAesGcm(kek, cipherPayload, BACKUP_V2_AAD)
            } finally {
                CryptoManager.wipe(kek)
            }
            val innerText = try {
                String(plainBytes, Charsets.UTF_8)
            } finally {
                CryptoManager.wipe(plainBytes)
            }
            val innerEl = JsonParser.parseString(innerText)
            if (!innerEl.isJsonObject) {
                return BackupParseResult.Error("Backup criptografado corrompido.")
            }
            parsePlainBackupObject(context, innerEl.asJsonObject, isEncrypted = true)
        } catch (_: CryptoException) {
            BackupParseResult.Error("Senha incorreta ou arquivo de backup inválido.")
        } catch (_: OutOfMemoryError) {
            BackupParseResult.Error("Memória insuficiente para abrir o backup criptografado.")
        } catch (_: Exception) {
            BackupParseResult.Error("Não foi possível abrir o backup criptografado.")
        }
    }

    private fun isEncryptedBackupEnvelope(obj: JsonObject): Boolean {
        val encryptedFlag = obj.optBoolean("encrypted", false)
        val version = obj.optInt("version")
        return encryptedFlag || (version == 2 && obj.has("ciphertextBase64") && obj.has("kdfParams"))
    }

    private fun parsePlainBackupObject(
        context: Context,
        obj: JsonObject,
        isEncrypted: Boolean
    ): BackupParseResult {
        val rawFolders = obj.get("folders")
        val rawNotes = obj.get("notes")
        if (rawFolders == null || !rawFolders.isJsonArray || rawNotes == null || !rawNotes.isJsonArray) {
            return BackupParseResult.Error("Arquivo inválido: não é um backup AnoteVocê.")
        }

        val operationId = UUID.randomUUID().toString()
        activeRestoreOperationIds.add(operationId)
        return try {
            val folders = parseFoldersArray(rawFolders.asJsonArray)
            val (notes, envelopes) = parseNotesArrayWithEnvelopes(context, rawNotes.asJsonArray, operationId)
            if (folders.isEmpty() && notes.isEmpty()) {
                releaseRestoreStaging(context, operationId)
                return BackupParseResult.Error("Backup vazio ou ilegível.")
            }

            val profileObj = obj.get("profile")?.takeIf { it.isJsonObject }?.asJsonObject
            val profile = profileObj?.let { parseProfile(context, it, operationId) }

            BackupParseResult.Success(
                ParsedBackup(
                    folders = folders,
                    notes = notes,
                    profile = profile,
                    encryptedEnvelopesByNoteId = envelopes,
                    isEncryptedBackup = isEncrypted,
                    restoreOperationId = operationId
                )
            )
        } catch (t: Throwable) {
            releaseRestoreStaging(context, operationId)
            throw t
        }
    }

    private fun parseFoldersArray(arr: JsonArray): List<Folder> {
        return arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val o = el.asJsonObject
            val id = o.optString("id") ?: return@mapNotNull null
            val name = o.optString("name") ?: return@mapNotNull null
            Folder(
                id = id,
                name = name,
                icon = o.optString("icon"),
                isSmart = o.optBoolean("isSmart", false),
                isSystemRoot = o.optBoolean("isSystemRoot", false)
            )
        }
    }

    private fun parseNotesArrayWithEnvelopes(
        context: Context,
        arr: JsonArray,
        operationId: String
    ): Pair<List<Note>, Map<String, String>> {
        val hexRegex = Regex("^#[0-9a-fA-F]{6}$")
        val envelopes = linkedMapOf<String, String>()
        val notes = arr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val o = el.asJsonObject
            val id = o.optString("id") ?: return@mapNotNull null
            val folderId = o.optString("folderId") ?: return@mapNotNull null

            val updatedAt = o.optString("updatedAt") ?: Instant.now().toString()
            val timeFormatted = o.optString("timeFormatted") ?: "00:00"
            val dateCategory = o.optString("dateCategory") ?: "Hoje"

            val checklistArr = o.get("checklist")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: o.optString("checklistJson")?.let { parseJsonArrayOrNull(it) }
            val checklist = checklistArr?.mapIndexedNotNull { idx, itemEl ->
                if (!itemEl.isJsonObject) return@mapIndexedNotNull null
                val io = itemEl.asJsonObject
                val cid = io.optString("id")?.takeIf { it.isNotBlank() } ?: "chk_$idx"
                ChecklistItem(
                    id = cid,
                    text = io.optString("text") ?: "",
                    checked = io.optBoolean("checked", false)
                )
            }

            val rawTablesArr = o.get("tables")?.takeIf { it.isJsonArray }?.asJsonArray
            val tableJsonStr = o.optString("tableJson")
            val tableJsonEl = tableJsonStr?.let { runCatching { JsonParser.parseString(it) }.getOrNull() }

            val parsedTables = (rawTablesArr ?: tableJsonEl?.takeIf { it.isJsonArray }?.asJsonArray)
                ?.mapIndexedNotNull { idx, te ->
                    if (!te.isJsonObject) return@mapIndexedNotNull null
                    parseTableData(te.asJsonObject, idx)
                }?.takeIf { it.isNotEmpty() }

            val singleTableObj = o.get("table")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: tableJsonEl?.takeIf { it.isJsonObject }?.asJsonObject
            val singleTable = singleTableObj?.let { parseTableData(it, 0) }
            val table = parsedTables?.firstOrNull() ?: singleTable

            val formatObj = o.get("format")?.takeIf { it.isJsonObject }?.asJsonObject
                ?: o.optString("formatJson")?.let { parseJsonObjectOrNull(it) }
            val format = formatObj?.let { fo ->
                val h = fo.optString("hierarchy")
                val validHierarchy = if (h != null && h in listOf("title", "heading", "subheading", "body")) h else "body"
                val checklistPos = fo.optInt("checklistPosition")?.takeIf { it >= 0 }
                val tablePos = fo.optInt("tablePosition")?.takeIf { it >= 0 }
                val scanPos = fo.optInt("scanPosition")?.takeIf { it >= 0 }
                val beforeChk = if (fo.has("tableBeforeChecklist") && !fo.get("tableBeforeChecklist").isJsonNull) {
                    fo.optBoolean("tableBeforeChecklist", false)
                } else null
                val fontSizeSp = fo.optInt("fontSizeSp")?.takeIf { it in listOf(17, 20, 24, 28) }
                NoteFormat(
                    hierarchy = validHierarchy,
                    bold = fo.optBoolean("bold", false),
                    italic = fo.optBoolean("italic", false),
                    underline = fo.optBoolean("underline", false),
                    strikethrough = fo.optBoolean("strikethrough", false),
                    checklistPosition = checklistPos,
                    tablePosition = tablePos,
                    tableBeforeChecklist = beforeChk,
                    scanPosition = scanPos,
                    fontSizeSp = fontSizeSp
                )
            }

            val bodySpansArr = o.get("bodySpans")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: o.optString("bodySpansJson")?.let { parseJsonArrayOrNull(it) }
            val bodySpans = bodySpansArr?.mapNotNull { se ->
                if (!se.isJsonObject) return@mapNotNull null
                val so = se.asJsonObject
                val text = so.optString("text") ?: return@mapNotNull null
                if (text.isEmpty()) return@mapNotNull null
                val c = so.optString("color")?.takeIf { hexRegex.matches(it) }
                val b = so.optString("bg")?.takeIf { hexRegex.matches(it) }
                val bold = so.optBoolean("bold", false).takeIf { it }
                val italic = so.optBoolean("italic", false).takeIf { it }
                val underline = so.optBoolean("underline", false).takeIf { it }
                val strikethrough = so.optBoolean("strikethrough", false).takeIf { it }
                BodySpan(
                    text = text,
                    color = c,
                    bg = b,
                    bold = bold,
                    italic = italic,
                    underline = underline,
                    strikethrough = strikethrough
                )
            }?.takeIf { it.isNotEmpty() }

            val cryptoVersion = o.optInt("cryptoVersion") ?: 0
            val encryptedEnvelopeJson = o.optString("encryptedEnvelopeJson")
            val hasV1Envelope = cryptoVersion == 1 && !encryptedEnvelopeJson.isNullOrBlank()
            if (hasV1Envelope) {
                envelopes[id] = encryptedEnvelopeJson
            }

            val rawScan = o.optString("scanDataUrl")
            val storedScanPath = if (!rawScan.isNullOrBlank()) {
                if (hasV1Envelope && rawScan.startsWith(ProtectedScanStorage.ENCRYPTED_SCAN_DATA_URL_PREFIX, ignoreCase = true)) {
                    ProtectedScanStorage.writeStagedEncryptedScanFromDataUrl(context, rawScan, operationId)
                } else {
                    ImageUtils.dataUrlToStagedFile(context, rawScan, operationId, "scan")
                }
            } else null

            Note(
                id = id,
                folderId = folderId,
                title = o.optString("title") ?: "",
                body = o.optString("body") ?: "",
                updatedAt = updatedAt,
                timeFormatted = timeFormatted,
                dateCategory = dateCategory,
                isPinned = o.optBoolean("isPinned", false),
                isLocked = o.optBoolean("isLocked", false),
                isUnlockedTemp = false,
                lockSalt = o.optString("lockSalt"),
                lockHash = o.optString("lockHash"),
                passwordHint = o.optString("passwordHint"),
                checklist = checklist,
                table = table,
                subtitle = o.optString("subtitle"),
                hasScan = storedScanPath != null,
                scanDataUrl = storedScanPath,
                drawingDataUrl = ImageUtils.sanitizeInlineDataUrl(o.optString("drawingDataUrl")),
                deletedAt = o.optString("deletedAt"),
                format = format,
                bodySpans = bodySpans,
                pageBackground = if (o.optString("pageBackground") == "lines") "lines" else null,
                pageColor = o.optString("pageColor")?.takeIf { NotePaperCatalog.isValidPageColor(it) },
                tables = parsedTables,
                cryptoVersion = cryptoVersion
            )
        }
        return notes to envelopes
    }

    private fun parseTableData(o: JsonObject, fallbackIndex: Int): TableData? {
        val headers = o.get("headers")?.takeIf { it.isJsonArray }?.asJsonArray?.map { el ->
            if (el.isJsonPrimitive) el.asString else ""
        } ?: emptyList()
        val rows = o.get("rows")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { rowEl ->
            if (!rowEl.isJsonArray) return@mapNotNull null
            rowEl.asJsonArray.map { cell -> if (cell.isJsonPrimitive) cell.asString else "" }
        } ?: emptyList()
        if (headers.isEmpty() && rows.isEmpty()) return null
        val id = o.optString("id")?.takeIf { it.isNotBlank() } ?: "table_$fallbackIndex"
        val position = o.optInt("position")?.takeIf { it >= 0 }
        val beforeChecklist = if (o.has("beforeChecklist") && !o.get("beforeChecklist").isJsonNull) {
            val el = o.get("beforeChecklist")
            if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean else null
        } else null
        return TableData(
            headers = headers,
            rows = rows,
            id = id,
            position = position,
            beforeChecklist = beforeChecklist
        )
    }

    private fun parseJsonArrayOrNull(raw: String): JsonArray? =
        runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray

    private fun parseJsonObjectOrNull(raw: String): JsonObject? =
        runCatching { JsonParser.parseString(raw) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject

    private fun parseProfile(
        context: Context,
        o: JsonObject,
        operationId: String
    ): UserProfile {
        val rawPhoto = o.optString("photo")
        val storedPhoto = if (!rawPhoto.isNullOrBlank()) {
            ImageUtils.dataUrlToStagedFile(context, rawPhoto, operationId, "profile")
        } else null
        val tObj = o.get("photoTransform")?.takeIf { it.isJsonObject }?.asJsonObject
        val transform = tObj?.let {
            PhotoTransform(
                x = it.optFloat("x", 0f),
                y = it.optFloat("y", 0f),
                scale = it.optFloat("scale", 1f).let { s -> if (s <= 0f) 1f else s },
                rotate = it.optFloat("rotate", 0f)
            )
        }
        return UserProfile(
            name = o.optString("name") ?: "",
            phone = o.optString("phone") ?: "",
            email = o.optString("email") ?: "",
            photo = storedPhoto,
            photoTransform = transform
        )
    }

    private fun JsonObject.optString(key: String): String? {
        val el = get(key) ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asString else null
    }

    private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean {
        val el = get(key) ?: return default
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isBoolean) el.asBoolean else default
    }

    private fun JsonObject.optFloat(key: String, default: Float): Float {
        val el = get(key) ?: return default
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asFloat else default
    }

    private fun JsonObject.optInt(key: String): Int? {
        val el = get(key) ?: return null
        return if (el.isJsonPrimitive && el.asJsonPrimitive.isNumber) el.asInt else null
    }
}
