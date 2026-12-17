package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteSessionVault
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1Item3RestoreStagingTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "media").deleteRecursively()
        BackupManager.simulateProcessDeathClearActiveStagingForTest()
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
        BackupManager.simulateProcessDeathClearActiveStagingForTest()
        File(context.filesDir, "media").deleteRecursively()
        db.close()
    }

    private fun scanDir(): File = File(context.filesDir, "media/scan")
    private fun stagingRoot(): File = ImageUtils.restoreStagingRoot(context)

    private fun validJpegBytes(r: Int, g: Int = 90, b: Int = 180): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.rgb(r, g, b))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun createLockedV1WithScan(
        id: String,
        password: String,
        jpegBytes: ByteArray
    ): NoteEntity {
        val scanFile = File(scanDir().apply { mkdirs() }, "${id}_orig.jpg").apply {
            writeBytes(jpegBytes)
        }
        val plain = NoteEntity(
            id = id,
            folderId = "notas",
            title = "Nota $id",
            body = "Corpo $id",
            updatedAt = "2026-12-16T12:00:00Z",
            timeFormatted = "12:00",
            dateCategory = "Hoje",
            isLocked = true,
            lockSalt = "salt",
            lockHash = "hash",
            hasScan = true,
            scanDataUrl = scanFile.absolutePath
        )
        val prep = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = plain,
            passwordChars = password.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        CryptoManager.wipe(prep.dek)
        return NoteProtectionCoordinator.buildMigratedEntity(plain, prep.envelopeJson).copy(
            hasScan = true,
            encryptedScanPath = scanFile.absolutePath
        )
    }

    private fun writeEncryptedBackupFile(
        fileName: String,
        entities: List<NoteEntity>,
        password: String,
        profile: UserProfile = UserProfile()
    ): File {
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder(id = "notas", name = "Notas", isSystemRoot = true)),
            noteEntities = entities,
            profile = profile,
            password = password.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        ) as BackupBuildResult.Success
        return File(context.cacheDir, fileName).apply { writeText(built.json, Charsets.UTF_8) }
    }

    @Test
    fun `1 parse followed by confirmation promotes to definitive and deletes staging`(): Unit = runBlocking {
        val imgBytes = validJpegBytes(25)
        val srcEntity = createLockedV1WithScan("v1-confirm", "SenhaForte!1", imgBytes)
        val backupFile = writeEncryptedBackupFile("item3_confirm.json", listOf(srcEntity), "BackupPass!1")

        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data

        val opId = parsed.restoreOperationId!!
        val stagedPath = parsed.notes.single().scanDataUrl!!
        assertTrue(File(stagedPath).isFile)
        assertTrue(ImageUtils.isInsideRestoreStaging(context, File(stagedPath)))
        assertTrue(BackupManager.isRestoreOperationActive(opId))

        repository.importBackup(
            parsed.folders,
            parsed.notes,
            parsed.profile,
            parsed.encryptedEnvelopesByNoteId,
            opId
        )

        assertFalse(File(stagedPath).exists())
        assertFalse(File(stagingRoot(), opId).exists())
        assertFalse(BackupManager.isRestoreOperationActive(opId))

        val restored = db.noteDao().getById("v1-confirm")!!
        val defPath = restored.encryptedScanPath!!
        assertFalse(ImageUtils.isInsideRestoreStaging(context, File(defPath)))
        assertTrue(defPath.contains("${File.separator}media${File.separator}scan${File.separator}") || defPath.contains("/media/scan/"))
        assertTrue(File(defPath).isFile)
        assertEquals(sha256(imgBytes), sha256(File(defPath).readBytes()))
    }

    @Test
    fun `2 parse followed by explicit cancel removes staging without promoting`(): Unit = runBlocking {
        val srcEntity = createLockedV1WithScan("v1-cancel", "SenhaForte!1", validJpegBytes(40))
        val backupFile = writeEncryptedBackupFile("item3_cancel.json", listOf(srcEntity), "BackupPass!1")
        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data

        val opId = parsed.restoreOperationId!!
        val stagedPath = parsed.notes.single().scanDataUrl!!
        assertTrue(File(stagedPath).isFile)

        BackupManager.releaseRestoreStaging(context, opId)

        assertFalse(File(stagedPath).exists())
        assertFalse(File(stagingRoot(), opId).exists())
        assertFalse(BackupManager.isRestoreOperationActive(opId))
        assertEquals(0, scanDir().listFiles()?.size ?: 0)
    }

    @Test
    fun `3 parse followed by import exception cleans promoted and staged files`(): Unit = runBlocking {
        val srcEntity = createLockedV1WithScan("v1-fail-import", "SenhaForte!1", validJpegBytes(60))
        val backupFile = writeEncryptedBackupFile("item3_fail_import.json", listOf(srcEntity), "BackupPass!1")
        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data

        val opId = parsed.restoreOperationId!!
        // Inject SQLite failure right after promoting scan by closing/failing or using trigger on folder
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_note_insert BEFORE INSERT ON notes
            BEGIN
                SELECT RAISE(ABORT, 'simulated-import-failure');
            END;
            """.trimIndent()
        )

        var threw = false
        try {
            repository.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId,
                opId
            )
        } catch (_: Throwable) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(File(stagingRoot(), opId).exists())
        assertFalse(BackupManager.isRestoreOperationActive(opId))
        assertEquals(0, scanDir().listFiles()?.count { it.isFile } ?: 0)
    }

    @Test
    fun `4 parse followed by mid-transaction sqlite rollback removes promoted files and staging`(): Unit = runBlocking {
        db.folderDao().upsert(FolderEntity(id = "notas", name = "Notas", isSystemRoot = true, sortOrder = 0))
        val existing = createLockedV1WithScan("existing-note", "SenhaForte!1", validJpegBytes(10))
        db.noteDao().upsert(existing)
        val existingScanPath = existing.encryptedScanPath!!
        assertTrue(File(existingScanPath).isFile)

        val n1 = createLockedV1WithScan("mid-1", "SenhaForte!1", validJpegBytes(70))
        val n2 = createLockedV1WithScan("mid-2-abort", "SenhaForte!1", validJpegBytes(80))
        val backupFile = writeEncryptedBackupFile("item3_midtx.json", listOf(n1, n2), "BackupPass!1")

        // Delete n1/n2 originals so only existingScanPath remains on disk before restore
        File(n1.encryptedScanPath!!).delete()
        File(n2.encryptedScanPath!!).delete()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val opId = parsed.restoreOperationId!!

        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER abort_on_second BEFORE INSERT ON notes
            WHEN NEW.id = 'mid-2-abort'
            BEGIN
                SELECT RAISE(ABORT, 'mid-transaction-abort');
            END;
            """.trimIndent()
        )

        var threw = false
        try {
            repository.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId,
                opId
            )
        } catch (_: Throwable) {
            threw = true
        }
        assertTrue(threw)

        // DB rolled back completely; existing note still intact
        val notesInDb = db.noteDao().getAllOnce()
        assertEquals(listOf("existing-note"), notesInDb.map { it.id })
        assertTrue(File(existingScanPath).isFile)

        // Neither promoted mid-1/mid-2 nor staging directory remain
        val remainingScans = scanDir().listFiles()?.map { it.absolutePath } ?: emptyList()
        assertEquals(listOf(existingScanPath), remainingScans)
        assertFalse(File(stagingRoot(), opId).exists())
    }

    @Test
    fun `5 simulated process death leaves abandoned staging cleaned up on restart`(): Unit = runBlocking {
        val srcEntity = createLockedV1WithScan("v1-procdeath", "SenhaForte!1", validJpegBytes(95))
        val backupFile = writeEncryptedBackupFile("item3_procdeath.json", listOf(srcEntity), "BackupPass!1")
        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val opId = parsed.restoreOperationId!!
        val stagedPath = parsed.notes.single().scanDataUrl!!
        assertTrue(File(stagedPath).isFile)

        // Simulate abrupt OS process kill before confirm or cancel
        BackupManager.simulateProcessDeathClearActiveStagingForTest()
        assertTrue(File(stagedPath).isFile)
        assertFalse(BackupManager.isRestoreOperationActive(opId))

        // App restarts and runs repository startup sequence
        repository.initializeIfNeeded()

        assertFalse(File(stagedPath).exists())
        assertFalse(File(stagingRoot(), opId).exists())
    }

    @Test
    fun `6 restart cleanup cleans abandoned op without touching other active restore op`(): Unit = runBlocking {
        val e1 = createLockedV1WithScan("v1-abandoned", "SenhaForte!1", validJpegBytes(110))
        val b1 = writeEncryptedBackupFile("item3_op1.json", listOf(e1), "BackupPass!1")
        val e2 = createLockedV1WithScan("v1-active", "SenhaForte!1", validJpegBytes(120))
        val b2 = writeEncryptedBackupFile("item3_op2.json", listOf(e2), "BackupPass!1")
        File(context.filesDir, "media").deleteRecursively()

        val p1 = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(b1), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val op1 = p1.restoreOperationId!!
        val staged1 = p1.notes.single().scanDataUrl!!

        // Simulate process death clearing active set, then start a fresh active restore op2
        BackupManager.simulateProcessDeathClearActiveStagingForTest()

        val p2 = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(b2), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val op2 = p2.restoreOperationId!!
        val staged2 = p2.notes.single().scanDataUrl!!

        assertFalse(BackupManager.isRestoreOperationActive(op1))
        assertTrue(BackupManager.isRestoreOperationActive(op2))

        repository.cleanupAbandonedRestoreStaging()

        assertFalse(File(staged1).exists())
        assertFalse(File(stagingRoot(), op1).exists())
        assertTrue(File(staged2).isFile)
        assertTrue(BackupManager.isRestoreOperationActive(op2))

        // op2 can still be confirmed normally afterwards
        repository.importBackup(p2.folders, p2.notes, p2.profile, p2.encryptedEnvelopesByNoteId, op2)
        val restored2 = db.noteDao().getById("v1-active")!!
        assertTrue(File(restored2.encryptedScanPath!!).isFile)
    }

    @Test
    fun `7 cleanup preserves definitive scan files referenced by existing notes`(): Unit = runBlocking {
        db.folderDao().upsert(FolderEntity(id = "notas", name = "Notas", isSystemRoot = true, sortOrder = 0))
        val existingBytes = validJpegBytes(130)
        val existing = createLockedV1WithScan("v1-keep", "SenhaForte!1", existingBytes)
        db.noteDao().upsert(existing)
        val existingPath = existing.encryptedScanPath!!

        // Also plant an unreferenced stale staging directory manually
        val staleOpDir = File(stagingRoot(), "stale-op-manual/scan").apply { mkdirs() }
        val staleFile = File(staleOpDir, "leftover.jpg").apply { writeBytes(validJpegBytes(5)) }

        repository.cleanupAbandonedRestoreStaging()

        assertTrue(File(existingPath).isFile)
        assertEquals(sha256(existingBytes), sha256(File(existingPath).readBytes()))
        assertFalse(staleFile.exists())
        assertFalse(File(stagingRoot(), "stale-op-manual").exists())
    }

    @Test
    fun `8 multiple scanners across V1 and plain notes promote accurately and leave zero staging`(): Unit = runBlocking {
        val bytes1 = validJpegBytes(150)
        val bytes2 = validJpegBytes(175)
        val bytes3 = validJpegBytes(200)

        val v1One = createLockedV1WithScan("multi-v1-1", "SenhaForte!1", bytes1)
        val v1Two = createLockedV1WithScan("multi-v1-2", "SenhaForte!1", bytes2)
        val plainScan = File(scanDir().apply { mkdirs() }, "plain_orig.jpg").apply { writeBytes(bytes3) }
        val plainThree = NoteEntity(
            id = "multi-plain-3",
            folderId = "notas",
            title = "Comum",
            body = "Corpo comum",
            updatedAt = "2026-12-16T12:00:00Z",
            timeFormatted = "12:00",
            dateCategory = "Hoje",
            hasScan = true,
            scanDataUrl = plainScan.absolutePath
        )

        val backupFile = writeEncryptedBackupFile(
            "item3_multi.json",
            listOf(v1One, v1Two, plainThree),
            "BackupPass!1"
        )
        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val opId = parsed.restoreOperationId!!

        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId, opId)

        val r1 = db.noteDao().getById("multi-v1-1")!!
        val r2 = db.noteDao().getById("multi-v1-2")!!
        val r3 = db.noteDao().getById("multi-plain-3")!!

        assertEquals(sha256(bytes1), sha256(File(r1.encryptedScanPath!!).readBytes()))
        assertEquals(sha256(bytes2), sha256(File(r2.encryptedScanPath!!).readBytes()))
        assertEquals(sha256(bytes3), sha256(File(r3.scanDataUrl!!).readBytes()))
        assertFalse(File(stagingRoot(), opId).exists())
        assertEquals(0, stagingRoot().listFiles()?.size ?: 0)
    }

    @Test
    fun `9 retry restore after prior transaction failure succeeds cleanly`(): Unit = runBlocking {
        val imgBytes = validJpegBytes(220)
        val srcEntity = createLockedV1WithScan("v1-retry", "SenhaForte!1", imgBytes)
        val backupFile = writeEncryptedBackupFile("item3_retry.json", listOf(srcEntity), "BackupPass!1")
        File(context.filesDir, "media").deleteRecursively()

        // First attempt: fails mid-transaction
        val firstParsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val op1 = firstParsed.restoreOperationId!!

        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER abort_once BEFORE INSERT ON notes
            BEGIN
                SELECT RAISE(ABORT, 'transient-failure');
            END;
            """.trimIndent()
        )
        var firstThrew = false
        try {
            repository.importBackup(
                firstParsed.folders,
                firstParsed.notes,
                firstParsed.profile,
                firstParsed.encryptedEnvelopesByNoteId,
                op1
            )
        } catch (_: Throwable) {
            firstThrew = true
        }
        assertTrue(firstThrew)
        assertFalse(File(stagingRoot(), op1).exists())
        assertEquals(0, scanDir().listFiles()?.size ?: 0)

        // Second attempt after transient DB error clears
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER abort_once;")
        val secondParsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val op2 = secondParsed.restoreOperationId!!
        assertNotEquals(op1, op2)

        val (_, addedNotes, _) = repository.importBackup(
            secondParsed.folders,
            secondParsed.notes,
            secondParsed.profile,
            secondParsed.encryptedEnvelopesByNoteId,
            op2
        )
        assertEquals(1, addedNotes)
        val restored = db.noteDao().getById("v1-retry")!!
        assertTrue(restored.hasScan)
        assertEquals(sha256(imgBytes), sha256(File(restored.encryptedScanPath!!).readBytes()))
        assertFalse(File(stagingRoot(), op2).exists())
    }

    @Test
    fun `10 staging promotes profile photo when current profile is empty and deletes staging`(): Unit = runBlocking {
        val profileBytes = validJpegBytes(240, 120, 60)
        val profileFile = File(File(context.filesDir, "media/profile").apply { mkdirs() }, "prof_orig.jpg").apply {
            writeBytes(profileBytes)
        }
        val v1Entity = createLockedV1WithScan("v1-with-prof", "SenhaForte!1", validJpegBytes(33))
        val backupFile = writeEncryptedBackupFile(
            "item3_profile.json",
            listOf(v1Entity),
            "BackupPass!1",
            profile = UserProfile(
                name = "Orlando",
                phone = "11999999999",
                email = "teste@example.com",
                photo = profileFile.absolutePath
            )
        )
        File(context.filesDir, "media").deleteRecursively()

        val parsed = (BackupManager.parseEncryptedBackupFromUri(
            context, Uri.fromFile(backupFile), "BackupPass!1".toCharArray()
        ) as BackupParseResult.Success).data
        val opId = parsed.restoreOperationId!!
        val stagedPhoto = parsed.profile?.photo
        assertNotNull(stagedPhoto)
        assertTrue(ImageUtils.isInsideRestoreStaging(context, File(stagedPhoto!!)))

        repository.importBackup(parsed.folders, parsed.notes, parsed.profile, parsed.encryptedEnvelopesByNoteId, opId)

        assertFalse(File(stagingRoot(), opId).exists())
        val savedProfile = NotesPreferences(context).userProfileFlow.first()
        assertEquals("Orlando", savedProfile.name)
        assertNotNull(savedProfile.photo)
        assertFalse(ImageUtils.isInsideRestoreStaging(context, File(savedProfile.photo!!)))
        assertEquals(sha256(profileBytes), sha256(File(savedProfile.photo).readBytes()))
    }
}
