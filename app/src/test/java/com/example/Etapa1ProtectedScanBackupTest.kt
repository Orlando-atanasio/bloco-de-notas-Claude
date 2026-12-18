package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.Folder
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ProtectedNoteSaveOutcome
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1ProtectedScanBackupTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: NotesPreferences
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = NotesPreferences(context)
        repository = NotesRepository(
            context = context,
            db = db,
            prefs = prefs,
            sessionVault = NoteSessionVault(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun realJpegBytes(tag: Byte = 0): ByteArray {
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, android.graphics.Color.rgb(tag.toInt() and 0xFF, 120, 200))
        val baos = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
        return baos.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun createScanFile(name: String, bytes: ByteArray): File {
        val dir = File(context.filesDir, "media/scan").apply { mkdirs() }
        return File(dir, name).apply { writeBytes(bytes) }
    }

    private fun buildV1LockedEntity(
        id: String,
        password: String,
        scanPath: String?,
        hasScan: Boolean = scanPath != null
    ): NoteEntity {
        val plain = NoteEntity(
            id = id,
            folderId = "notas",
            title = "Título Secreto $id",
            body = "Corpo confidencial $id",
            updatedAt = "2026-12-12T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            isLocked = true,
            lockSalt = "salt",
            lockHash = "hash",
            passwordHint = "dica $id",
            hasScan = hasScan,
            scanDataUrl = scanPath
        )
        val prepared = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = plain,
            passwordChars = password.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        CryptoManager.wipe(prepared.dek)
        return NoteProtectionCoordinator.buildMigratedEntity(plain, prepared.envelopeJson)
    }

    private fun parseEncryptedBackupFile(
        encryptedJson: String,
        name: String,
        password: String
    ): com.example.utils.ParsedBackup {
        val file = File(context.cacheDir, name).apply { writeText(encryptedJson, Charsets.UTF_8) }
        val result = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(file),
            password.toCharArray()
        )
        assertTrue("Expected parse success but was $result", result is BackupParseResult.Success)
        return (result as BackupParseResult.Success).data
    }

    @Test
    fun `E1 V1 locked note scan bytes round trip through encrypted backup after original file deletion`() = runBlocking {
        val noteId = "v1-scan-roundtrip"
        val notePassword = "NotaSegura!2026"
        val backupPassword = "BackupSeguro!2026"
        val scanBytes = realJpegBytes(1)
        val scanFile = createScanFile("e1_original.jpg", scanBytes)
        val originalSha = sha256(scanBytes)
        val originalPath = scanFile.absolutePath

        val v1Entity = buildV1LockedEntity(noteId, notePassword, originalPath)
        assertNull(v1Entity.scanDataUrl)
        assertEquals(originalPath, v1Entity.encryptedScanPath)

        val folders = listOf(Folder("notas", "Notas"))
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = folders,
            noteEntities = listOf(v1Entity),
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json

        val scanBase64 = Base64.getEncoder().encodeToString(scanBytes)
        assertFalse(encryptedJson.contains("data:image"))
        assertFalse(encryptedJson.contains("scanDataUrl"))
        assertFalse(encryptedJson.contains("encryptedScanPath"))
        assertFalse(encryptedJson.contains(scanBase64))
        assertFalse(encryptedJson.contains(originalPath))
        assertFalse(encryptedJson.contains("Corpo confidencial"))

        assertTrue(scanFile.delete())
        assertFalse(scanFile.exists())

        val parsed = parseEncryptedBackupFile(encryptedJson, "e1_roundtrip.json", backupPassword)
        assertEquals(1, parsed.notes.size)
        assertTrue(parsed.encryptedEnvelopesByNoteId.containsKey(noteId))

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            val (_, addedNotes, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(1, addedNotes)

            val restoredEntity = freshDb.noteDao().getById(noteId)!!
            assertEquals(CryptoConfig.CRYPTO_VERSION_V1, restoredEntity.cryptoVersion)
            assertTrue(restoredEntity.isLocked)
            assertNull(restoredEntity.scanDataUrl)
            assertNotNull(restoredEntity.encryptedScanPath)
            val restoredPath = restoredEntity.encryptedScanPath!!
            assertNotEquals(originalPath, restoredPath)
            val restoredFile = File(restoredPath)
            assertTrue(restoredFile.exists())
            val restoredBytes = restoredFile.readBytes()
            assertEquals(originalSha, sha256(restoredBytes))
            assertTrue(restoredBytes.contentEquals(scanBytes))

            val unlocked = freshRepo.unlockAndMigrateNote(noteId, notePassword)
            assertTrue(unlocked is NoteUnlockOutcome.Success)
            val unlockedNote = (unlocked as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Título Secreto $noteId", unlockedNote.title)
            assertEquals("Corpo confidencial $noteId", unlockedNote.body)
            assertTrue(unlockedNote.hasScan)
            assertEquals(restoredPath, unlockedNote.scanDataUrl)
            assertEquals(originalSha, sha256(File(unlockedNote.scanDataUrl!!).readBytes()))
            val openedBitmap = ImageUtils.decodeSampledBitmap(unlockedNote.scanDataUrl, 800)
            assertNotNull("Scanner restaurado deve abrir/decodificar corretamente", openedBitmap)
            assertEquals(16, openedBitmap!!.width)
            assertEquals(16, openedBitmap.height)

            val removal = freshRepo.verifyAndRemoveNoteLockWithOutcome(noteId, notePassword)
            assertTrue(removal is NoteLockRemovalOutcome.Success)
            val unlockedPermanent = (removal as NoteLockRemovalOutcome.Success).unlockedNote
            assertFalse(unlockedPermanent.isLocked)
            assertNull(freshDb.noteDao().getById(noteId)!!.encryptedScanPath)
            assertEquals(restoredPath, unlockedPermanent.scanDataUrl)
            assertEquals(originalSha, sha256(File(unlockedPermanent.scanDataUrl!!).readBytes()))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `E1 multiple V1 protected notes keep each scan attachment isolated and intact`() = runBlocking {
        val noteA = "v1-multi-a"
        val noteB = "v1-multi-b"
        val passA = "SenhaNotaA!1"
        val passB = "SenhaNotaB!2"
        val backupPassword = "BackupMulti!2026"
        val bytesA = realJpegBytes(11)
        val bytesB = realJpegBytes(22)
        val fileA = createScanFile("e1_multi_a.jpg", bytesA)
        val fileB = createScanFile("e1_multi_b.jpg", bytesB)
        val shaA = sha256(bytesA)
        val shaB = sha256(bytesB)

        val entities = listOf(
            buildV1LockedEntity(noteA, passA, fileA.absolutePath),
            buildV1LockedEntity(noteB, passB, fileB.absolutePath)
        )
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = entities,
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json

        assertTrue(fileA.delete())
        assertTrue(fileB.delete())

        val parsed = parseEncryptedBackupFile(encryptedJson, "e1_multi.json", backupPassword)
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            val (_, added, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(2, added)

            val restoredA = freshDb.noteDao().getById(noteA)!!
            val restoredB = freshDb.noteDao().getById(noteB)!!
            assertNotNull(restoredA.encryptedScanPath)
            assertNotNull(restoredB.encryptedScanPath)
            assertNotEquals(restoredA.encryptedScanPath, restoredB.encryptedScanPath)
            assertEquals(shaA, sha256(File(restoredA.encryptedScanPath!!).readBytes()))
            assertEquals(shaB, sha256(File(restoredB.encryptedScanPath!!).readBytes()))

            val unlockedA = (freshRepo.unlockAndMigrateNote(noteA, passA) as NoteUnlockOutcome.Success).unlockedNote
            val unlockedB = (freshRepo.unlockAndMigrateNote(noteB, passB) as NoteUnlockOutcome.Success).unlockedNote
            assertEquals(restoredA.encryptedScanPath, unlockedA.scanDataUrl)
            assertEquals(restoredB.encryptedScanPath, unlockedB.scanDataUrl)
            assertEquals(shaA, sha256(File(unlockedA.scanDataUrl!!).readBytes()))
            assertEquals(shaB, sha256(File(unlockedB.scanDataUrl!!).readBytes()))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `E1 missing or corrupt scan files do not abort encrypted backup export restore or unlock`() = runBlocking {
        val backupPassword = "BackupTolerante!2026"
        val missingNoteId = "v1-missing-scan"
        val corruptNoteId = "v1-corrupt-scan"
        val missingPass = "SenhaFalta!1"
        val corruptPass = "SenhaCorrupt!2"
        val missingPath = File(context.filesDir, "media/scan/does_not_exist.jpg").absolutePath
        val corruptFile = createScanFile("e1_corrupt.jpg", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val corruptPath = corruptFile.absolutePath

        val entities = listOf(
            buildV1LockedEntity(missingNoteId, missingPass, missingPath),
            buildV1LockedEntity(corruptNoteId, corruptPass, corruptPath)
        )
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = entities,
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(corruptFile.delete())

        val parsed = parseEncryptedBackupFile(
            (built as BackupBuildResult.Success).json,
            "e1_tolerant.json",
            backupPassword
        )
        assertEquals(2, parsed.notes.size)

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            val (_, added, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(2, added)

            val restoredMissing = freshDb.noteDao().getById(missingNoteId)!!
            val restoredCorrupt = freshDb.noteDao().getById(corruptNoteId)!!
            assertFalse(restoredMissing.hasScan)
            assertFalse(restoredCorrupt.hasScan)
            assertNull(restoredMissing.encryptedScanPath)
            assertNull(restoredCorrupt.encryptedScanPath)
            assertNull(restoredMissing.scanDataUrl)
            assertNull(restoredCorrupt.scanDataUrl)

            val unlockedMissing = freshRepo.unlockAndMigrateNote(missingNoteId, missingPass)
            val unlockedCorrupt = freshRepo.unlockAndMigrateNote(corruptNoteId, corruptPass)
            assertTrue(unlockedMissing is NoteUnlockOutcome.Success)
            assertTrue(unlockedCorrupt is NoteUnlockOutcome.Success)
            val unlockedMissingNote = (unlockedMissing as NoteUnlockOutcome.Success).unlockedNote
            val unlockedCorruptNote = (unlockedCorrupt as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Corpo confidencial $missingNoteId", unlockedMissingNote.body)
            assertEquals("Corpo confidencial $corruptNoteId", unlockedCorruptNote.body)
            assertNull(unlockedMissingNote.scanDataUrl)
            assertNull(unlockedCorruptNote.scanDataUrl)
            assertNull(ImageUtils.decodeSampledBitmap(unlockedMissingNote.scanDataUrl, 800))
            assertNull(ImageUtils.decodeSampledBitmap(unlockedCorruptNote.scanDataUrl, 800))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `E1 duplicate skipped notes delete freshly parsed scan files`() = runBlocking {
        val noteId = "v1-duplicate"
        val backupPassword = "BackupDuplicado!1"
        val scanFile = createScanFile("e1_dup_original.jpg", realJpegBytes(7))
        val entity = buildV1LockedEntity(noteId, "SenhaDup!1", scanFile.absolutePath)
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(entity),
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(scanFile.delete())

        val parsed = parseEncryptedBackupFile(
            (built as BackupBuildResult.Success).json,
            "e1_dup.json",
            backupPassword
        )
        val parsedScanPath = parsed.notes.first().scanDataUrl
        assertNotNull(parsedScanPath)
        val parsedScanFile = File(parsedScanPath!!)
        assertTrue(parsedScanFile.exists())

        db.noteDao().insertAll(
            listOf(
                NoteEntity(
                    id = noteId,
                    folderId = "notas",
                    title = "Já existente",
                    body = "Existente",
                    updatedAt = "2026-12-12T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje"
                )
            )
        )

        val (_, added, skipped) = repository.importBackup(
            parsed.folders,
            parsed.notes,
            parsed.profile,
            parsed.encryptedEnvelopesByNoteId
        )
        assertEquals(0, added)
        assertTrue(skipped >= 1)
        assertFalse(parsedScanFile.exists())
    }

    @Test
    fun `E1 failed import cleans up scan files created during restore parse`() = runBlocking {
        val noteId = "v1-failure-cleanup"
        val backupPassword = "BackupFalha!1"
        val scanFile = createScanFile("e1_fail_original.jpg", realJpegBytes(9))
        val entity = buildV1LockedEntity(noteId, "SenhaFalha!1", scanFile.absolutePath)
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(entity),
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(scanFile.delete())

        val parsed = parseEncryptedBackupFile(
            (built as BackupBuildResult.Success).json,
            "e1_fail.json",
            backupPassword
        )
        val parsedScanFile = File(parsed.notes.first().scanDataUrl!!)
        assertTrue(parsedScanFile.exists())

        val failingDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val failingRepo = NotesRepository(
                context = context,
                db = failingDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            failingDb.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_notes_insert BEFORE INSERT ON notes " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated import failure'); END"
            )
            try {
                failingRepo.importBackup(
                    parsed.folders,
                    parsed.notes,
                    parsed.profile,
                    parsed.encryptedEnvelopesByNoteId
                )
                fail("Expected import to fail on simulated insert error")
            } catch (_: Exception) {
            }
            assertFalse(parsedScanFile.exists())
        } finally {
            failingDb.close()
        }
    }

    @Test
    fun `E1 same device restore after purge preserves V1 scanner independently and opens bitmap`() = runBlocking {
        val noteId = "v1-same-device"
        val notePass = "MesmoAparelho!1"
        val backupPass = "BackupMesmo!2026"
        val scanBytes = realJpegBytes(33)
        val originalFile = createScanFile("e1_same_device.jpg", scanBytes)
        val originalSha = sha256(scanBytes)

        val v1Entity = buildV1LockedEntity(noteId, notePass, originalFile.absolutePath)
        db.noteDao().insertAll(listOf(v1Entity))

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = db.noteDao().getAllOnce(),
            profile = UserProfile(),
            password = backupPass.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json

        // Simula exclusão da nota no mesmo aparelho antes da restauração
        repository.purgeNote(noteId)
        assertNull(db.noteDao().getById(noteId))

        val parsed = parseEncryptedBackupFile(encryptedJson, "e1_same_device.json", backupPass)
        val (_, added, _) = repository.importBackup(
            parsed.folders,
            parsed.notes,
            parsed.profile,
            parsed.encryptedEnvelopesByNoteId
        )
        assertEquals(1, added)

        val restoredEntity = db.noteDao().getById(noteId)!!
        assertNotNull(restoredEntity.encryptedScanPath)
        assertEquals(originalSha, sha256(File(restoredEntity.encryptedScanPath!!).readBytes()))

        val unlocked = repository.unlockAndMigrateNote(noteId, notePass)
        assertTrue(unlocked is NoteUnlockOutcome.Success)
        val domain = (unlocked as NoteUnlockOutcome.Success).unlockedNote
        assertNotNull(ImageUtils.decodeSampledBitmap(domain.scanDataUrl, 800))
    }

    @Test
    fun `E1 mixed unlocked and V1 locked notes preserve all scanners and decode cleanly`() = runBlocking {
        val backupPass = "BackupMisto!2026"
        val unlockedBytes = realJpegBytes(41)
        val v1Bytes = realJpegBytes(42)
        val unlockedFile = createScanFile("e1_mixed_open.jpg", unlockedBytes)
        val v1File = createScanFile("e1_mixed_v1.jpg", v1Bytes)
        val unlockedSha = sha256(unlockedBytes)
        val v1Sha = sha256(v1Bytes)

        val unlockedEntity = NoteEntity(
            id = "open-scan-1",
            folderId = "notas",
            title = "Aberta com Scan",
            body = "Conteúdo aberto",
            updatedAt = "2026-12-12T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            hasScan = true,
            scanDataUrl = unlockedFile.absolutePath
        )
        val v1Entity = buildV1LockedEntity("v1-scan-1", "SenhaMista!1", v1File.absolutePath)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(unlockedEntity, v1Entity),
            profile = UserProfile(),
            password = backupPass.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json

        assertTrue(unlockedFile.delete())
        assertTrue(v1File.delete())

        val parsed = parseEncryptedBackupFile(encryptedJson, "e1_mixed.json", backupPass)
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            val (_, added, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(2, added)

            val openRestored = freshDb.noteDao().getById("open-scan-1")!!
            assertFalse(openRestored.isLocked)
            assertTrue(openRestored.hasScan)
            assertNotNull(openRestored.scanDataUrl)
            assertNull(openRestored.encryptedScanPath)
            assertEquals(unlockedSha, sha256(File(openRestored.scanDataUrl!!).readBytes()))
            assertNotNull(ImageUtils.decodeSampledBitmap(openRestored.scanDataUrl, 800))

            val v1Unlocked = (freshRepo.unlockAndMigrateNote("v1-scan-1", "SenhaMista!1") as NoteUnlockOutcome.Success).unlockedNote
            assertEquals(v1Sha, sha256(File(v1Unlocked.scanDataUrl!!).readBytes()))
            assertNotNull(ImageUtils.decodeSampledBitmap(v1Unlocked.scanDataUrl, 800))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `E1 corrupted or truncated encrypted backup fails cleanly without creating scan files`() {
        val backupPass = "BackupCorrompido!1"
        val scanFile = createScanFile("e1_corrupt_backup_src.jpg", realJpegBytes(55))
        val entity = buildV1LockedEntity("v1-corrupt-bk", "NotaCorrupt!1", scanFile.absolutePath)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(entity),
            profile = UserProfile(),
            password = backupPass.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val validJson = (built as BackupBuildResult.Success).json
        assertTrue(scanFile.delete())

        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val filesBefore = scanDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()

        // 1) JSON truncado no meio
        val truncatedFile = File(context.cacheDir, "e1_truncated.json").apply {
            writeText(validJson.take(validJson.length / 2), Charsets.UTF_8)
        }
        val truncatedRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(truncatedFile),
            backupPass.toCharArray()
        )
        assertTrue(truncatedRes is BackupParseResult.Error)

        // 2) Ciphertext adulterado em 1 bit
        val obj = JsonParser.parseString(validJson).asJsonObject
        val cipherBytes = Base64.getDecoder().decode(obj.get("ciphertextBase64").asString)
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0x01).toByte()
        obj.addProperty("ciphertextBase64", Base64.getEncoder().encodeToString(cipherBytes))
        val tamperedFile = File(context.cacheDir, "e1_tampered.json").apply {
            writeText(obj.toString(), Charsets.UTF_8)
        }
        val tamperedRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(tamperedFile),
            backupPass.toCharArray()
        )
        assertTrue(tamperedRes is BackupParseResult.Error)

        // 3) Senha incorreta
        val validFile = File(context.cacheDir, "e1_valid_for_wrong_pwd.json").apply {
            writeText(validJson, Charsets.UTF_8)
        }
        val wrongPwdRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(validFile),
            "SenhaIncorreta!99".toCharArray()
        )
        assertTrue(wrongPwdRes is BackupParseResult.Error)

        val filesAfter = scanDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        assertEquals(filesBefore, filesAfter)
    }

    @Test
    fun `E1 V1 scan attached after unlock via updateProtectedNoteV1 survives encrypted backup round trip`() = runBlocking {
        val noteId = "v1-edited-scan"
        val notePass = "SenhaEditScan!1"
        val backupPass = "BackupEditScan!1"
        val initialEntity = buildV1LockedEntity(noteId, notePass, scanPath = null, hasScan = false)
        db.noteDao().insertAll(listOf(initialEntity))

        val unlockRes = repository.unlockAndMigrateNote(noteId, notePass)
        assertTrue(unlockRes is NoteUnlockOutcome.Success)
        val gen = (unlockRes as NoteUnlockOutcome.Success).sessionGeneration

        val editedBytes = realJpegBytes(77)
        val editedScanFile = createScanFile("e1_edited_scan.jpg", editedBytes)
        val editedSha = sha256(editedBytes)

        val saveOutcome = repository.editProtectedNoteV1(
            noteId = noteId,
            expectedSessionGeneration = gen,
            bumpTimestamp = true
        ) { current ->
            current.copy(hasScan = true, scanDataUrl = editedScanFile.absolutePath)
        }
        assertTrue(saveOutcome is ProtectedNoteSaveOutcome.Success)
        repository.lockAllNotes()

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = db.noteDao().getAllOnce(),
            profile = UserProfile(),
            password = backupPass.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertFalse("JPEG em texto claro já deve ter sido removido após cifragem V1", editedScanFile.exists())
        val savedEncPath = db.noteDao().getById(noteId)!!.encryptedScanPath!!
        assertTrue(File(savedEncPath).delete())

        val parsed = parseEncryptedBackupFile((built as BackupBuildResult.Success).json, "e1_edited.json", backupPass)
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = NotesPreferences(context),
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            freshRepo.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId)
            val restoredEntity = freshDb.noteDao().getById(noteId)!!
            assertNotNull(restoredEntity.encryptedScanPath)
            val diskBytes = File(restoredEntity.encryptedScanPath!!).readBytes()
            assertFalse("Scan V1 em repouso não pode ter header JPEG em texto claro", diskBytes.size >= 3 && diskBytes[0] == 0xFF.toByte() && diskBytes[1] == 0xD8.toByte() && diskBytes[2] == 0xFF.toByte())
            assertTrue("Scan V1 em repouso deve usar container cifrado AVS1", com.example.utils.ProtectedScanStorage.isEncryptedScanFile(context, restoredEntity.encryptedScanPath))

            val unlocked = freshRepo.unlockAndMigrateNote(noteId, notePass)
            assertTrue(unlocked is NoteUnlockOutcome.Success)
            val domain = (unlocked as NoteUnlockOutcome.Success).unlockedNote
            assertTrue(domain.hasScan)
            assertNotNull(domain.scanDataUrl)
            assertTrue("Scan desbloqueado deve ser decifrado em memória como data URL", domain.scanDataUrl!!.startsWith("data:image/"))
            val decodedBytes = Base64.getDecoder().decode(domain.scanDataUrl!!.substringAfter(','))
            assertEquals(editedSha, sha256(decodedBytes))
            assertNotNull(ImageUtils.decodeSampledBitmap(domain.scanDataUrl, 800))
        } finally {
            freshDb.close()
        }
    }
}
