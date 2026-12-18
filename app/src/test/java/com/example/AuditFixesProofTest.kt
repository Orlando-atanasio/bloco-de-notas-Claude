package com.example

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NotesPreferences
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.BackupShareResult
import com.example.utils.CryptoConfig
import com.example.utils.ImageUtils
import com.example.utils.NoteLockUpdateOutcome
import com.example.utils.NoteUnlockOutcome
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuditFixesProofTest {

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var prefs: NotesPreferences
    private lateinit var repository: NotesRepository

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase("anote_voce.db")
        File(app.filesDir, "media").deleteRecursively()
        File(app.cacheDir, "shared_files").deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = NotesPreferences(app)
        repository = NotesRepository(app, db, prefs)
    }

    @After
    fun teardown() {
        repository.closeSessionVault()
        db.close()
        app.deleteDatabase("anote_voce.db")
        File(app.filesDir, "media").deleteRecursively()
        File(app.cacheDir, "shared_files").deleteRecursively()
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(15L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    private fun createValidScanFile(name: String, width: Int = 64, height: Int = 64): File {
        val dir = File(app.filesDir, "media/scan").apply { mkdirs() }
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 120, 200))
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun `A1_protectNoteWithPasswordV1 immediately encrypts note in SQLite with no plaintext or legacy hash`() = runBlocking {
        val created = repository.createNote("notas", "Segredo Bancário", "PIN 987654")
        val outcome = repository.protectNoteWithPasswordV1(
            id = created.id,
            passwordChars = "SenhaForte!2026".toCharArray(),
            hint = "Meu banco"
        )
        assertTrue(outcome is NoteLockUpdateOutcome.Success)

        val stored = db.noteDao().getById(created.id)!!
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, stored.cryptoVersion)
        assertTrue(stored.isLocked)
        assertEquals("", stored.title)
        assertEquals("", stored.body)
        assertNull(stored.passwordHint)
        assertNull(stored.lockSalt)
        assertNull(stored.lockHash)
        val env = requireNotNull(stored.encryptedEnvelopeJson)
        assertFalse(env.contains("Segredo Bancário"))
        assertFalse(env.contains("PIN 987654"))

        val unlock = repository.unlockAndMigrateNote(created.id, "SenhaForte!2026")
        assertTrue(unlock is NoteUnlockOutcome.Success)
        val unlocked = (unlock as NoteUnlockOutcome.Success).unlockedNote
        assertEquals("Segredo Bancário", unlocked.title)
        assertEquals("PIN 987654", unlocked.body)
        assertEquals("Meu banco", unlocked.passwordHint)
    }

    @Test
    fun `A3_purgeNote and purgeTrash delete orphaned scan files while preserving shared scan files`() = runBlocking {
        val soloScan = createValidScanFile("solo_scan.jpg")
        val sharedScan = createValidScanFile("shared_scan.jpg")
        assertTrue(soloScan.exists())
        assertTrue(sharedScan.exists())

        val nSolo = repository.createNote("notas", "Solo", "Corpo")
        repository.updateNote(nSolo.copy(hasScan = true, scanDataUrl = soloScan.absolutePath))

        val nShared1 = repository.createNote("notas", "Shared 1", "Corpo")
        val nShared2 = repository.createNote("notas", "Shared 2", "Corpo")
        repository.updateNote(nShared1.copy(hasScan = true, scanDataUrl = sharedScan.absolutePath))
        repository.updateNote(nShared2.copy(hasScan = true, scanDataUrl = sharedScan.absolutePath))

        // Purge solo -> deletes solo file
        assertTrue(repository.purgeNote(nSolo.id))
        assertFalse(soloScan.exists())

        // Purge shared1 -> shared file MUST still exist because shared2 references it
        assertTrue(repository.purgeNote(nShared1.id))
        assertTrue(sharedScan.exists())

        // Soft-delete shared2 and purgeTrash -> returns 1 and deletes shared file
        assertTrue(repository.softDeleteNote(nShared2.id))
        assertEquals(1, repository.purgeTrash())
        assertFalse(sharedScan.exists())
    }

    @Test
    fun `A4_onAppBackground flushes pending debounced V1 edits before synchronously locking vault`() {
        val vm = NotesViewModel(app)
        try {
            vm.createNewNote("notas")
            waitUntil { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.updateNoteTitle(noteId, "Diário Secreto")
            vm.updateNoteBodyAndSpans(noteId, "Texto inicial", null)
            waitUntil {
                vm.notes.value.firstOrNull { it.id == noteId }?.body == "Texto inicial"
            }

            vm.lockNoteWithPassword(noteId, "SenhaFlush!2026", "Dica")
            val deadline1 = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < deadline1) {
                shadowOf(Looper.getMainLooper()).idle()
                if (vm.notes.value.any { it.id == noteId && it.isLocked && it.isV1ProtectedClosed }) break
                Thread.sleep(15L)
            }
            val afterLock = vm.notes.value.firstOrNull { it.id == noteId }
            assertTrue(
                "Expected V1 locked note; got=$afterLock toast=${vm.toastMessage.value}",
                afterLock != null && afterLock.isLocked && afterLock.isV1ProtectedClosed
            )

            // Reopen V1 note
            val locked = vm.notes.value.first { it.id == noteId }
            vm.openNote(locked)
            vm.submitUnlockPendingNote("SenhaFlush!2026")
            waitUntil(15_000L) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.isUnlockedTemp == true
            }

            // Type edit (debounced!) and IMMEDIATELY send app to background
            vm.updateNoteBodyAndSpans(noteId, "Texto inicial + última tecla!", null)
            vm.onAppBackground()

            // Vault session MUST be closed synchronously
            assertFalse(vm.getSessionVaultForTest().hasActiveSession(noteId))
            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
            waitUntil { !vm.hasUnlockedNotes.value }

            // Re-unlock and verify last keystrokes were NOT lost
            val relocked = vm.notes.value.first { it.id == noteId }
            vm.openNote(relocked)
            vm.submitUnlockPendingNote("SenhaFlush!2026")
            waitUntil(15_000L) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.isUnlockedTemp == true
            }
            assertEquals("Texto inicial + última tecla!", vm.currentNote.value?.body)
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `A5_parseBackupFromUri rejects oversized file above 25MB without OOM`() {
        val oversized = File(app.cacheDir, "huge_backup.json")
        try {
            val chunk = ByteArray(1024 * 1024) { 'a'.code.toByte() }
            FileOutputStream(oversized).use { out ->
                repeat(26) { out.write(chunk) }
            }
            val res = BackupManager.parseBackupFromUri(app, Uri.fromFile(oversized))
            assertTrue(res is BackupParseResult.Error)
            assertTrue((res as BackupParseResult.Error).message.contains("muito grande"))
        } finally {
            oversized.delete()
        }
    }

    @Test
    fun `A8_prepareShareBackup prunes older cached json backups`() {
        val cacheDir = File(app.cacheDir, "shared_files").apply { mkdirs() }
        val stale = File(cacheDir, "backup_antigo.json").apply { writeText("{\"stale\":true}") }
        assertTrue(stale.exists())

        val result = BackupManager.prepareShareBackup(
            context = app,
            folders = listOf(Folder("notas", "Notas")),
            notes = emptyList(),
            profile = UserProfile(),
            name = "backup_novo"
        )
        assertTrue(result is BackupShareResult.Ready)
        assertFalse(stale.exists())
        val remaining = cacheDir.listFiles()?.map { it.name } ?: emptyList()
        assertEquals(1, remaining.size)
        assertTrue(remaining.single().startsWith("backup_novo"))
    }

    @Test
    fun `A6_ImageUtils downsamples large files and base64 data URLs`() {
        val largeFile = File(app.cacheDir, "large_cam.jpg")
        try {
            val big = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.GREEN)
            }
            FileOutputStream(largeFile).use { out ->
                big.compress(Bitmap.CompressFormat.JPEG, 80, out)
            }
            val baos = ByteArrayOutputStream()
            big.compress(Bitmap.CompressFormat.JPEG, 80, baos)
            val dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            big.recycle()

            val savedPath = ImageUtils.saveResizedFileToInternalFile(app, largeFile, "scan", 400, 80)
            assertNotNull(savedPath)
            val resizedBmp = ImageUtils.decodeSampledBitmap(savedPath, 1024)
            assertNotNull(resizedBmp)
            assertTrue(maxOf(resizedBmp!!.width, resizedBmp.height) <= 400)
            resizedBmp.recycle()

            val sampledFromDataUrl = ImageUtils.decodeSampledBitmap(dataUrl, 200)
            assertNotNull(sampledFromDataUrl)
            assertTrue(
                "Expected downsampled data URL bitmap, got ${sampledFromDataUrl!!.width}x${sampledFromDataUrl.height}",
                maxOf(sampledFromDataUrl.width, sampledFromDataUrl.height) <= 400
            )
            sampledFromDataUrl.recycle()
        } finally {
            largeFile.delete()
        }
    }

    @Test
    @Config(sdk = [28])
    fun `A7_manifest declares WRITE_EXTERNAL_STORAGE for API 26-28 backup export`() {
        val pkgInfo = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val perms = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        assertTrue(perms.contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    @Test
    fun `B1_ViewModel reports honest messages when delete restore purge target missing or empty`() {
        val vm = NotesViewModel(app)
        try {
            vm.softDeleteNote("missing-id")
            waitUntil { vm.toastMessage.value != null }
            assertEquals("Não foi possível mover a nota para Apagadas.", vm.toastMessage.value)

            vm.clearToast()
            vm.restoreNote("missing-id")
            waitUntil { vm.toastMessage.value != null }
            assertEquals("Nota não encontrada para restauração.", vm.toastMessage.value)

            vm.clearToast()
            vm.purgeNote("missing-id")
            waitUntil { vm.toastMessage.value != null }
            assertEquals("Nota não encontrada para exclusão.", vm.toastMessage.value)

            vm.clearToast()
            vm.purgeTrash()
            waitUntil { vm.toastMessage.value != null }
            assertEquals("A lixeira já está vazia.", vm.toastMessage.value)
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `B4_importBackup rejects V1 notes with missing or corrupt envelope instead of inserting plaintext`() = runBlocking {
        val scan = createValidScanFile("bad_v1_scan.jpg")
        val validOpen = Note(
            id = "open-valid",
            folderId = "notas",
            title = "Aberta válida",
            body = "Conteúdo",
            updatedAt = "2026-12-18T12:00:00Z",
            timeFormatted = "12:00",
            dateCategory = "Hoje",
            cryptoVersion = 0
        )
        val v1MissingEnvelope = Note(
            id = "v1-missing-env",
            folderId = "notas",
            title = "",
            body = "",
            updatedAt = "2026-12-18T12:00:00Z",
            timeFormatted = "12:00",
            dateCategory = "Hoje",
            isLocked = true,
            hasScan = true,
            scanDataUrl = scan.absolutePath,
            cryptoVersion = 1
        )
        val v1CorruptEnvelope = v1MissingEnvelope.copy(id = "v1-corrupt-env")

        val (addedFolders, addedNotes, skipped) = repository.importBackup(
            inFolders = emptyList(),
            inNotes = listOf(validOpen, v1MissingEnvelope, v1CorruptEnvelope),
            inProfile = null,
            encryptedEnvelopesByNoteId = mapOf("v1-corrupt-env" to "{not valid json")
        )
        assertEquals(0, addedFolders)
        assertEquals(1, addedNotes)
        assertEquals(2, skipped)
        assertNotNull(db.noteDao().getById("open-valid"))
        assertNull(db.noteDao().getById("v1-missing-env"))
        assertNull(db.noteDao().getById("v1-corrupt-env"))
    }

    @Test
    fun `B7_enqueueIncomingShare accepts identical text again after discarding previous share`() {
        val vm = NotesViewModel(app)
        try {
            vm.enqueueIncomingShare("Mesmo Título", "Mesmo texto compartilhado")
            assertEquals(1, vm.shareQueue.value.size)

            vm.discardPendingShare()
            assertTrue(vm.shareQueue.value.isEmpty())

            vm.enqueueIncomingShare("Mesmo Título", "Mesmo texto compartilhado")
            assertEquals(1, vm.shareQueue.value.size)
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `P3_on_this_phone string uses natural Portuguese`() {
        assertEquals("Neste celular", app.getString(R.string.on_this_phone))
    }
}
