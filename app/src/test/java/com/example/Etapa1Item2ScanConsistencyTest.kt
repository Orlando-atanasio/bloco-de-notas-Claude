package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1Item2ScanConsistencyTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NotesRepository(
            context = context,
            db = db,
            prefs = NotesPreferences(context),
            sessionVault = NoteSessionVault(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun scanDir(): File = File(context.filesDir, "media/scan").apply { mkdirs() }

    private fun validJpegBytes(seed: Int = 42): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.rgb(seed, 100, 150))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun createV1Entity(
        id: String,
        password: String,
        payloadHasScan: Boolean,
        payloadScanPath: String?,
        dbHasScan: Boolean = payloadHasScan,
        dbEncryptedScanPath: String? = payloadScanPath
    ): NoteEntity {
        val plain = NoteEntity(
            id = id,
            folderId = "notas",
            title = "Título $id",
            body = "Corpo $id",
            updatedAt = "2026-12-16T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            isLocked = true,
            lockSalt = "salt",
            lockHash = "hash",
            hasScan = payloadHasScan,
            scanDataUrl = payloadScanPath
        )
        val prep = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = plain,
            passwordChars = password.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        CryptoManager.wipe(prep.dek)
        return NoteProtectionCoordinator.buildMigratedEntity(plain, prep.envelopeJson).copy(
            hasScan = dbHasScan,
            encryptedScanPath = dbEncryptedScanPath
        )
    }

    private fun exportAndDecryptToFreshDb(
        entity: NoteEntity,
        backupPassword: String = "BackupItem2!1",
        deleteSourceScan: File? = null
    ): Pair<AppDatabase, NotesRepository> {
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(entity),
            profile = UserProfile(),
            password = backupPassword.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        deleteSourceScan?.delete()

        val backupFile = File(context.cacheDir, "item2_${System.nanoTime()}.json").apply {
            writeText((built as BackupBuildResult.Success).json, Charsets.UTF_8)
        }
        val parseRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(backupFile),
            backupPassword.toCharArray()
        )
        assertTrue(parseRes is BackupParseResult.Success)
        val parsed = (parseRes as BackupParseResult.Success).data

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val freshRepo = NotesRepository(
            context = context,
            db = freshDb,
            prefs = NotesPreferences(context),
            sessionVault = NoteSessionVault(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        runBlocking {
            freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
        }
        return freshDb to freshRepo
    }

    @Test
    fun `1_valid file updates path on restore and stays valid on unlock`() = runBlocking {
        val bytes = validJpegBytes(1)
        val srcFile = File(scanDir(), "i2_valid.jpg").apply { writeBytes(bytes) }
        val entity = createV1Entity("i2-valid", "Pass!1", true, srcFile.absolutePath)

        val (freshDb, freshRepo) = exportAndDecryptToFreshDb(entity, deleteSourceScan = srcFile)
        try {
            val stored = freshDb.noteDao().getById("i2-valid")!!
            assertTrue(stored.hasScan)
            assertNotNull(stored.encryptedScanPath)
            assertNotEquals(srcFile.absolutePath, stored.encryptedScanPath)
            assertEquals(sha256(bytes), sha256(File(stored.encryptedScanPath!!).readBytes()))

            val unlocked = (freshRepo.unlockAndMigrateNote("i2-valid", "Pass!1") as NoteUnlockOutcome.Success).unlockedNote
            assertTrue(unlocked.hasScan)
            assertEquals(stored.encryptedScanPath, unlocked.scanDataUrl)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `2_missing scan file yields hasScan false and null scan on restore and unlock`() = runBlocking {
        val missingPath = File(scanDir(), "i2_missing.jpg").absolutePath
        val entity = createV1Entity("i2-missing", "Pass!2", true, missingPath)

        val (freshDb, freshRepo) = exportAndDecryptToFreshDb(entity)
        try {
            val stored = freshDb.noteDao().getById("i2-missing")!!
            assertFalse(stored.hasScan)
            assertNull(stored.encryptedScanPath)
            assertNull(stored.scanDataUrl)

            val unlocked = (freshRepo.unlockAndMigrateNote("i2-missing", "Pass!2") as NoteUnlockOutcome.Success).unlockedNote
            assertFalse(unlocked.hasScan)
            assertNull(unlocked.scanDataUrl)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `3_corrupt scan file is rejected on backup and leaves hasScan false on restore and unlock`() = runBlocking {
        val corruptFile = File(scanDir(), "i2_corrupt.jpg").apply { writeText("NOT_A_JPEG", Charsets.UTF_8) }
        val entity = createV1Entity("i2-corrupt", "Pass!3", true, corruptFile.absolutePath)

        val (freshDb, freshRepo) = exportAndDecryptToFreshDb(entity)
        try {
            val stored = freshDb.noteDao().getById("i2-corrupt")!!
            assertFalse(stored.hasScan)
            assertNull(stored.encryptedScanPath)

            val unlocked = (freshRepo.unlockAndMigrateNote("i2-corrupt", "Pass!3") as NoteUnlockOutcome.Success).unlockedNote
            assertFalse(unlocked.hasScan)
            assertNull(unlocked.scanDataUrl)
            // Mesmo com o arquivo corrompido ainda existindo no disco, não é reutilizado!
            assertTrue(corruptFile.exists())
        } finally {
            corruptFile.delete()
            freshDb.close()
        }
    }

    @Test
    fun `4_existing but invalid old path in payload is never resurrected by fallback`(): Unit = runBlocking {
        val invalidOldFile = File(scanDir(), "i2_old_invalid.jpg").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
        }
        // Payload interno aponta para invalidOldFile (que existe no disco!), mas DB restaurado não tem scanner recuperável
        val entity = createV1Entity(
            id = "i2-old-existing-bad",
            password = "Pass!4",
            payloadHasScan = true,
            payloadScanPath = invalidOldFile.absolutePath,
            dbHasScan = false,
            dbEncryptedScanPath = null
        )
        db.noteDao().insertAll(listOf(entity))

        val unlocked = (repository.unlockAndMigrateNote("i2-old-existing-bad", "Pass!4") as NoteUnlockOutcome.Success).unlockedNote
        assertFalse(unlocked.hasScan)
        assertNull(unlocked.scanDataUrl)

        val removed = (repository.verifyAndRemoveNoteLockWithOutcome("i2-old-existing-bad", "Pass!4") as NoteLockRemovalOutcome.Success).unlockedNote
        assertFalse(removed.hasScan)
        assertNull(removed.scanDataUrl)
        assertTrue(invalidOldFile.exists()) // Não apaga arquivos indevidamente
        invalidOldFile.delete()
        Unit
    }

    @Test
    fun `5_nonexistent old path in payload does not leak into unlocked note or removed lock`() = runBlocking {
        val deadDevicePath = "/data/user/0/old.device/files/media/scan/scan_999.jpg"
        val entity = createV1Entity(
            id = "i2-dead-path",
            password = "Pass!5",
            payloadHasScan = true,
            payloadScanPath = deadDevicePath,
            dbHasScan = false,
            dbEncryptedScanPath = null
        )
        db.noteDao().insertAll(listOf(entity))

        val unlocked = (repository.unlockAndMigrateNote("i2-dead-path", "Pass!5") as NoteUnlockOutcome.Success).unlockedNote
        assertFalse(unlocked.hasScan)
        assertNull(unlocked.scanDataUrl)

        val removed = (repository.verifyAndRemoveNoteLockWithOutcome("i2-dead-path", "Pass!5") as NoteLockRemovalOutcome.Success).unlockedNote
        assertFalse(removed.hasScan)
        assertNull(removed.scanDataUrl)
    }

    @Test
    fun `6_payload without scanner stays without scanner after restore and unlock`() = runBlocking {
        val entity = createV1Entity("i2-no-scan", "Pass!6", false, null)
        val (freshDb, freshRepo) = exportAndDecryptToFreshDb(entity)
        try {
            val stored = freshDb.noteDao().getById("i2-no-scan")!!
            assertFalse(stored.hasScan)
            assertNull(stored.encryptedScanPath)

            val unlocked = (freshRepo.unlockAndMigrateNote("i2-no-scan", "Pass!6") as NoteUnlockOutcome.Success).unlockedNote
            assertFalse(unlocked.hasScan)
            assertNull(unlocked.scanDataUrl)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `7_backup with hasScan true and invalid or null bytes restores with hasScan false`() = runBlocking {
        val v1Entity = createV1Entity(
            id = "i2-lying-flag",
            password = "Pass!7",
            payloadHasScan = true,
            payloadScanPath = "/old/path.jpg"
        )
        val backupPass = "BackupLie!7"
        val rawInner = JsonParser.parseString(
            """
            {
              "app": "AnoteVocê",
              "version": 2,
              "folders": [{"id":"notas","name":"Notas"}],
              "notes": [{
                "id": "i2-lying-flag",
                "folderId": "notas",
                "title": "",
                "body": "",
                "updatedAt": "2026-12-16T10:00:00Z",
                "timeFormatted": "10:00",
                "dateCategory": "Hoje",
                "isLocked": true,
                "hasScan": true,
                "scanDataUrl": "data:image/jpeg;base64,bm90LWEtanBlZw==",
                "cryptoVersion": 1,
                "encryptedEnvelopeJson": ${com.google.gson.Gson().toJson(v1Entity.encryptedEnvelopeJson)}
              }]
            }
            """.trimIndent()
        ).asJsonObject.toString().toByteArray(Charsets.UTF_8)

        val salt = CryptoManager.generateSalt()
        val kdf = CryptoManager.createKdfParams(CryptoConfig.MIN_PBKDF2_ITERATIONS, salt)
        CryptoManager.wipe(salt)
        val kek = CryptoManager.deriveKek(backupPass.toCharArray(), kdf)
        val enc = CryptoManager.encryptAesGcm(kek, rawInner, "ANOTEVOCE-BACKUP-V2".toByteArray(Charsets.UTF_8))
        CryptoManager.wipe(kek)

        val envelopeJson = com.google.gson.Gson().toJson(
            mapOf(
                "app" to "AnoteVocê",
                "version" to 2,
                "encrypted" to true,
                "kdfParams" to kdf,
                "nonceBase64" to enc.nonceBase64,
                "ciphertextBase64" to enc.ciphertextBase64,
                "authTagBase64" to enc.authTagBase64
            )
        )
        val file = File(context.cacheDir, "i2_lying.json").apply { writeText(envelopeJson) }
        val parseRes = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(file), backupPass.toCharArray())
        assertTrue(parseRes is BackupParseResult.Success)
        val parsed = (parseRes as BackupParseResult.Success).data
        assertFalse(parsed.notes.first().hasScan)
        assertNull(parsed.notes.first().scanDataUrl)

        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId)
        val dbRow = db.noteDao().getById("i2-lying-flag")!!
        assertFalse(dbRow.hasScan)
        assertNull(dbRow.encryptedScanPath)

        val unlocked = (repository.unlockAndMigrateNote("i2-lying-flag", "Pass!7") as NoteUnlockOutcome.Success).unlockedNote
        assertFalse(unlocked.hasScan)
        assertNull(unlocked.scanDataUrl)
    }

    @Test
    fun `8_unlock V1 note with valid scan and 9_unlock V1 note without recoverable scan`() = runBlocking {
        val validBytes = validJpegBytes(8)
        val validFile = File(scanDir(), "i2_valid_8.jpg").apply { writeBytes(validBytes) }
        val eValid = createV1Entity("i2-8", "Pass!8", true, validFile.absolutePath)
        val eMissing = createV1Entity("i2-9", "Pass!9", true, File(scanDir(), "absent_9.jpg").absolutePath)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(eValid, eMissing),
            profile = UserProfile(),
            password = "Backup89!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(validFile.delete())

        val bFile = File(context.cacheDir, "i2_89.json").apply { writeText((built as BackupBuildResult.Success).json) }
        val parsed = (BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(bFile), "Backup89!1".toCharArray()) as BackupParseResult.Success).data
        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId)

        val u8 = (repository.unlockAndMigrateNote("i2-8", "Pass!8") as NoteUnlockOutcome.Success).unlockedNote
        val u9 = (repository.unlockAndMigrateNote("i2-9", "Pass!9") as NoteUnlockOutcome.Success).unlockedNote

        assertTrue(u8.hasScan)
        assertNotNull(ImageUtils.decodeSampledBitmap(u8.scanDataUrl, 800))
        assertFalse(u9.hasScan)
        assertNull(u9.scanDataUrl)
    }

    @Test
    fun `10_remove password after restore keeps valid scan and never reintroduces unrecoverable scan`(): Unit = runBlocking {
        val bytes = validJpegBytes(10)
        val validFile = File(scanDir(), "i2_10.jpg").apply { writeBytes(bytes) }
        val otherValidFile = File(scanDir(), "i2_other_note.jpg").apply { writeBytes(validJpegBytes(99)) }
        val eValid = createV1Entity("i2-10-ok", "Pass!10a", true, validFile.absolutePath)
        val eBad = createV1Entity("i2-10-bad", "Pass!10b", true, File(scanDir(), "gone_10.jpg").absolutePath)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(eValid, eBad),
            profile = UserProfile(),
            password = "Backup10!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(validFile.delete())

        val bFile = File(context.cacheDir, "i2_10.json").apply { writeText((built as BackupBuildResult.Success).json) }
        val parsed = (BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(bFile), "Backup10!1".toCharArray()) as BackupParseResult.Success).data
        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId)

        val remOk = (repository.verifyAndRemoveNoteLockWithOutcome("i2-10-ok", "Pass!10a") as NoteLockRemovalOutcome.Success).unlockedNote
        val remBad = (repository.verifyAndRemoveNoteLockWithOutcome("i2-10-bad", "Pass!10b") as NoteLockRemovalOutcome.Success).unlockedNote

        assertTrue(remOk.hasScan)
        assertNotNull(remOk.scanDataUrl)
        assertEquals(sha256(bytes), sha256(File(remOk.scanDataUrl!!).readBytes()))

        assertFalse(remBad.hasScan)
        assertNull(remBad.scanDataUrl)
        assertNull(db.noteDao().getById("i2-10-bad")!!.encryptedScanPath)
        assertTrue("Arquivo de outra nota deve permanecer intacto", otherValidFile.exists())
        otherValidFile.delete()
        Unit
    }

    @Test
    fun `11_reopening note after simulated app restart preserves consistent scan state`() = runBlocking {
        val bytes = validJpegBytes(11)
        val validFile = File(scanDir(), "i2_11.jpg").apply { writeBytes(bytes) }
        val eValid = createV1Entity("i2-11-ok", "Pass!11a", true, validFile.absolutePath)
        val eGone = createV1Entity("i2-11-gone", "Pass!11b", true, File(scanDir(), "missing_11.jpg").absolutePath)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(eValid, eGone),
            profile = UserProfile(),
            password = "Backup11!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        assertTrue(validFile.delete())

        val bFile = File(context.cacheDir, "i2_11.json").apply { writeText((built as BackupBuildResult.Success).json) }
        val parsed = (BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(bFile), "Backup11!1".toCharArray()) as BackupParseResult.Success).data
        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId)

        // Simula reinício do app: fecha repositório/vault e cria nova instância sobre o mesmo banco persistido
        repository.closeSessionVault()
        val restartedRepo = NotesRepository(
            context = context,
            db = db,
            prefs = NotesPreferences(context),
            sessionVault = NoteSessionVault(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        val uOk = (restartedRepo.unlockAndMigrateNote("i2-11-ok", "Pass!11a") as NoteUnlockOutcome.Success).unlockedNote
        val uGone = (restartedRepo.unlockAndMigrateNote("i2-11-gone", "Pass!11b") as NoteUnlockOutcome.Success).unlockedNote

        assertTrue(uOk.hasScan)
        assertEquals(sha256(bytes), sha256(File(uOk.scanDataUrl!!).readBytes()))
        assertFalse(uGone.hasScan)
        assertNull(uGone.scanDataUrl)
    }
}
