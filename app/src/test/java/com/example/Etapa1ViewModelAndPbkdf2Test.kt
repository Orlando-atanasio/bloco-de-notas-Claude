package com.example

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.room.MultiInstanceInvalidationService
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NotesPreferences
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.BackupManager
import com.example.utils.CryptoConfig
import com.example.utils.ImageUtils
import com.example.utils.NoteLockRemovalOutcome
import com.google.gson.JsonParser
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1ViewModelAndPbkdf2Test {

    private lateinit var context: Context
    private lateinit var app: Application
    private lateinit var mediaProvider: TestMediaStoreProvider

    private class TestMediaStoreProvider(private val rootDir: File) : ContentProvider() {
        private val seq = AtomicLong(1L)
        private val filesById = ConcurrentHashMap<Long, Pair<String, File>>()

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = seq.getAndIncrement()
            val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: "file_$id.json"
            rootDir.mkdirs()
            val target = File(rootDir, "${id}_$name").apply { createNewFile() }
            filesById[id] = name to target
            return Uri.parse("content://media/external_primary/file/$id")
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val id = ContentUris.parseId(uri)
            val file = filesById[id]?.second ?: throw java.io.FileNotFoundException(uri.toString())
            val pfdMode = if (mode.contains("w")) {
                ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
            } else {
                ParcelFileDescriptor.MODE_READ_ONLY
            }
            return ParcelFileDescriptor.open(file, pfdMode)
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = ContentUris.parseId(uri)
            return if (filesById.containsKey(id)) 1 else 0
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = ContentUris.parseId(uri)
            val removed = filesById.remove(id)
            removed?.second?.delete()
            return if (removed != null) 1 else 0
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val targetName = selectionArgs?.firstOrNull()
            val cursor = MatrixCursor(arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME))
            filesById.entries
                .filter { targetName == null || it.value.first == targetName }
                .sortedByDescending { it.key }
                .forEach { (id, pair) -> cursor.addRow(arrayOf<Any>(id, pair.first)) }
            return cursor
        }

        override fun getType(uri: Uri): String = "application/json"
    }

    @OptIn(androidx.room.ExperimentalRoomApi::class)
    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        app = context.applicationContext as Application
        mediaProvider = TestMediaStoreProvider(File(context.cacheDir, "test_mediastore"))
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, mediaProvider)
        val invalidationService = Robolectric.buildService(MultiInstanceInvalidationService::class.java).create().get()
        val invalidationIntent = Intent(context, MultiInstanceInvalidationService::class.java)
        val invalidationBinder = invalidationService.onBind(invalidationIntent)
        val invalidationComponent = ComponentName(context, MultiInstanceInvalidationService::class.java)
        Shadows.shadowOf(app)
            .setComponentNameAndServiceForBindService(invalidationComponent, invalidationBinder)
        cleanupAllAppState()
    }

    @After
    fun tearDown() {
        cleanupAllAppState()
    }

    private fun cleanupAllAppState() {
        BackupManager.simulateProcessDeathClearActiveStagingForTest()
        runBlocking { NotesPreferences(context).clearForTest() }
        context.deleteDatabase("anote_voce.db")
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        @Suppress("DEPRECATION")
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "AnoteVocê").deleteRecursively()
        File(context.cacheDir, "shared_files").deleteRecursively()
        File(context.cacheDir, "vm_backups").deleteRecursively()
        context.getSharedPreferences("anote_voce_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun readSavedBackupAndCopy(baseName: String, destFile: File, toast: String? = null): String {
        val fileName = BackupManager.sanitizeBackupName(baseName)
        @Suppress("DEPRECATION")
        val docsDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "AnoteVocê")
        val internalDir = File(app.filesDir, "backups")
        val ctxInternalDir = File(context.filesDir, "backups")
        val directFile = listOf(
            File(docsDir, fileName),
            File(internalDir, fileName),
            File(ctxInternalDir, fileName)
        ).firstOrNull { it.isFile }
        if (directFile != null) {
            val text = directFile.readText(Charsets.UTF_8)
            destFile.parentFile?.mkdirs()
            destFile.writeText(text, Charsets.UTF_8)
            return text
        }
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(fileName),
            "${MediaStore.MediaColumns._ID} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(idIdx))
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
                if (!text.isNullOrBlank()) {
                    destFile.parentFile?.mkdirs()
                    destFile.writeText(text, Charsets.UTF_8)
                    return text
                }
            }
        }
        // In Robolectric SDK 35, MediaStore insert() creates sequential content://media/external_primary/file/<id> URIs
        // while query(DISPLAY_NAME = ?) may return null. Scan recent IDs directly via ContentResolver.
        for (id in 20L downTo 1L) {
            val candidateUri = ContentUris.withAppendedId(collection, id)
            val text = runCatching {
                context.contentResolver.openInputStream(candidateUri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                destFile.parentFile?.mkdirs()
                destFile.writeText(text, Charsets.UTF_8)
                return text
            }
        }
        throw IllegalStateException("Saved backup not found for $fileName (toast=$toast)")
    }

    private fun scanDir(): File = File(context.filesDir, "media/scan")
    private fun stagingRoot(): File = ImageUtils.restoreStagingRoot(context)

    private fun waitUntilMainLooperIdle(timeoutMs: Long = 20_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting after ${timeoutMs}ms", condition())
    }

    private fun validJpegBytes(r: Int, g: Int = 80, b: Int = 210): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.rgb(r, g, b))
        bmp.setPixel(8, 8, Color.rgb(255 - r, g, 255 - b))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun prepareV1NoteWithScanInViewModel(
        vm: NotesViewModel,
        title: String,
        body: String,
        scanBytes: ByteArray,
        notePassword: String
    ): Pair<String, String> {
        waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }
        vm.createNewNote("notas")
        waitUntilMainLooperIdle { vm.currentNoteId.value != null }
        val noteId = vm.currentNoteId.value!!

        vm.updateNoteTitle(noteId, title)
        vm.updateNoteBodyAndSpans(noteId, body, null)
        val origScanFile = File(scanDir().apply { mkdirs() }, "vm_src_${System.nanoTime()}.jpg").apply {
            writeBytes(scanBytes)
        }
        vm.attachScanToNote(noteId, origScanFile.absolutePath)
        waitUntilMainLooperIdle {
            val n = vm.notes.value.firstOrNull { it.id == noteId }
            n?.title == title && n.body == body && n.scanDataUrl == origScanFile.absolutePath
        }

        // Lock, unlock once (migrates to V1 with encrypted envelope), then lock again
        vm.lockNoteWithPassword(noteId, notePassword, "dica vm")
        waitUntilMainLooperIdle { vm.notes.value.firstOrNull { it.id == noteId }?.isLocked == true }

        vm.openNote(vm.notes.value.first { it.id == noteId })
        vm.submitUnlockPendingNote(notePassword)
        waitUntilMainLooperIdle(25_000L) {
            vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                vm.currentNote.value?.id == noteId &&
                vm.currentNote.value?.isUnlockedTemp == true &&
                vm.currentNote.value?.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1
        }

        vm.lockNote(noteId)
        waitUntilMainLooperIdle {
            val n = vm.notes.value.firstOrNull { it.id == noteId }
            n != null && n.isLocked && !n.isUnlockedTemp && n.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1
        }
        return noteId to origScanFile.absolutePath
    }

    @Test
    fun `Item4 full NotesViewModel encrypted backup roundtrip share cancel unlock and remove password`() {
        val scanBytes = validJpegBytes(35, 160, 220)
        val origSha = sha256(scanBytes)
        val notePass = "NotaVmForte!1"
        val backupPass = "BackupVmForte!9"
        val secretTitle = "Segredo VM Exclusivo 42"
        val secretBody = "Conteúdo ultra confidencial da nota V1"

        val vm1 = NotesViewModel(app)
        val externalBackupCopy = File(File(context.cacheDir, "vm_backups").apply { mkdirs() }, "vm_device_backup.json")
        val noteId: String
        val origScanPath: String
        try {
            val created = prepareV1NoteWithScanInViewModel(
                vm = vm1,
                title = secretTitle,
                body = secretBody,
                scanBytes = scanBytes,
                notePassword = notePass
            )
            noteId = created.first
            origScanPath = created.second

            // 1. Export via ViewModel saveEncryptedBackupToDevice (default 600k iterations)
            vm1.clearToast()
            vm1.saveEncryptedBackupToDevice("vm_device_backup", "AnoteVocê", backupPass.toCharArray())
            waitUntilMainLooperIdle(25_000L) {
                vm1.toastMessage.value?.startsWith("Backup salvo") == true
            }
            val savedJsonText = readSavedBackupAndCopy("vm_device_backup", externalBackupCopy, vm1.toastMessage.value)

            // Verify outer JSON does not expose plaintext, scan bytes or internal path
            assertFalse(savedJsonText.contains(secretTitle))
            assertFalse(savedJsonText.contains(secretBody))
            assertFalse(savedJsonText.contains(origScanPath))
            assertFalse(savedJsonText.contains(Base64.getEncoder().encodeToString(scanBytes)))
            val envObj = JsonParser.parseString(savedJsonText).asJsonObject
            assertTrue(envObj.get("encrypted").asBoolean)
            assertEquals(2, envObj.get("version").asInt)
            assertEquals(
                CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
                envObj.getAsJsonObject("kdfParams").get("iterations").asInt
            )

            // 2. Export via ViewModel createShareEncryptedBackupIntent
            val shareLatch = CountDownLatch(1)
            val shareIntentRef = AtomicReference<Intent?>()
            val shareInvoked = AtomicBoolean(false)
            vm1.createShareEncryptedBackupIntent("vm_share_backup", backupPass.toCharArray()) { intent ->
                shareIntentRef.set(intent)
                shareInvoked.set(true)
                shareLatch.countDown()
            }
            waitUntilMainLooperIdle(25_000L) { shareInvoked.get() }
            assertTrue(shareLatch.await(1, TimeUnit.SECONDS))
            val sharedJsonFile = File(File(context.cacheDir, "shared_files"), "vm_share_backup.json")
            assertTrue("Share backup JSON must be generated on disk", sharedJsonFile.isFile)
            val sharedJsonText = sharedJsonFile.readText(Charsets.UTF_8)
            assertFalse(sharedJsonText.contains(secretTitle))
            assertFalse(sharedJsonText.contains(secretBody))
            assertFalse(sharedJsonText.contains(origScanPath))
            // Note: on Robolectric Windows, FileProvider.getUriForFile may return null via BackupShareResult.Error
            println("Item4 share callback intent=${shareIntentRef.get()}")
        } finally {
            vm1.clearForTest()
        }

        // Simulate fresh device / reinstall (wipe DB, media, backups, prefs, keeping only exported externalBackupCopy)
        runBlocking { NotesPreferences(context).clearForTest() }
        assertTrue(context.deleteDatabase("anote_voce.db"))
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        context.getSharedPreferences("anote_voce_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        val vm2 = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm2.folders.value.isNotEmpty() }
            assertNull(vm2.notes.value.firstOrNull { it.id == noteId })
            val uri = Uri.fromFile(externalBackupCopy)

            // 3. Parse -> PasswordRequired -> Cancel path first
            vm2.parseBackupUri(uri)
            waitUntilMainLooperIdle { vm2.pendingEncryptedRestoreUri.value == uri }

            vm2.unlockEncryptedBackup(uri, backupPass.toCharArray())
            waitUntilMainLooperIdle(25_000L) {
                vm2.pendingRestore.value != null && vm2.pendingEncryptedRestoreUri.value == null
            }
            val stagedScanCancel = vm2.pendingRestore.value!!.notes.first { it.id == noteId }.scanDataUrl!!
            assertTrue(File(stagedScanCancel).isFile)
            assertTrue(ImageUtils.isInsideRestoreStaging(context, File(stagedScanCancel)))

            vm2.cancelRestoreBackup()
            waitUntilMainLooperIdle {
                vm2.pendingRestore.value == null && !File(stagedScanCancel).exists()
            }
            assertFalse(File(stagedScanCancel).exists())
            assertNull(vm2.notes.value.firstOrNull { it.id == noteId })
            assertEquals(0, scanDir().listFiles()?.count { it.isFile } ?: 0)

            // 4. Parse -> Unlock -> Confirm Restore
            vm2.clearToast()
            vm2.parseBackupUri(uri)
            waitUntilMainLooperIdle { vm2.pendingEncryptedRestoreUri.value == uri }

            vm2.unlockEncryptedBackup(uri, backupPass.toCharArray())
            waitUntilMainLooperIdle(25_000L) { vm2.pendingRestore.value != null }
            val opId = vm2.pendingRestore.value!!.restoreOperationId!!
            assertTrue(BackupManager.isRestoreOperationActive(opId))

            vm2.confirmRestoreBackup()
            waitUntilMainLooperIdle {
                vm2.notes.value.any { it.id == noteId } && !File(stagingRoot(), opId).exists()
            }

            assertFalse(BackupManager.isRestoreOperationActive(opId))
            assertFalse(File(stagingRoot(), opId).exists())
            val restoredLocked = vm2.notes.value.first { it.id == noteId }
            assertTrue(restoredLocked.isLocked)
            assertTrue(restoredLocked.isV1ProtectedClosed)
            assertTrue(restoredLocked.hasScan)
            assertEquals(CryptoConfig.CRYPTO_VERSION_V1, restoredLocked.cryptoVersion)

            val persistedEntity = runBlocking {
                vm2.getRepositoryForTest().getAllNoteEntitiesOnce().first { it.id == noteId }
            }
            val restoredDefinitivePath = persistedEntity.encryptedScanPath!!
            assertFalse(restoredDefinitivePath == origScanPath)
            assertFalse(ImageUtils.isInsideRestoreStaging(context, File(restoredDefinitivePath)))
            assertTrue(File(restoredDefinitivePath).isFile)
            assertEquals(origSha, sha256(File(restoredDefinitivePath).readBytes()))

            // 5. Unlock restored V1 note via ViewModel & decode scanner bitmap
            vm2.openNote(restoredLocked)
            vm2.submitUnlockPendingNote(notePass)
            waitUntilMainLooperIdle(25_000L) {
                vm2.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm2.currentNote.value?.id == noteId &&
                    vm2.currentNote.value?.isUnlockedTemp == true
            }
            val unlocked = vm2.currentNote.value!!
            assertEquals(secretTitle, unlocked.title)
            assertEquals(secretBody, unlocked.body)
            assertTrue(unlocked.hasScan)
            assertEquals(restoredDefinitivePath, unlocked.scanDataUrl)

            val decoded = BitmapFactory.decodeFile(unlocked.scanDataUrl)
            assertNotNull("Restored scanner must decode into a valid Bitmap", decoded)
            assertEquals(16, decoded.width)
            assertEquals(16, decoded.height)
            decoded.recycle()

            // 6. Remove note password via ViewModel and verify attachment stays intact
            val removalOutcome = runBlocking {
                vm2.verifyAndRemoveNoteLockWithOutcome(unlocked, notePass)
            }
            assertTrue(removalOutcome is NoteLockRemovalOutcome.Success)
            waitUntilMainLooperIdle {
                val n = vm2.notes.value.firstOrNull { it.id == noteId }
                n != null && !n.isLocked
            }
            val unprotectedNote = vm2.notes.value.first { it.id == noteId }
            assertFalse(unprotectedNote.isLocked)
            assertTrue(unprotectedNote.hasScan)
            assertEquals(restoredDefinitivePath, unprotectedNote.scanDataUrl)
            assertTrue(File(restoredDefinitivePath).isFile)
            assertEquals(origSha, sha256(File(restoredDefinitivePath).readBytes()))
        } finally {
            vm2.clearForTest()
        }
    }

    @Test
    fun `Item4 NotesViewModel confirmRestoreBackup failure cleans staging and preserves existing data`() {
        val scanBytes = validJpegBytes(99, 111, 44)
        val vm1 = NotesViewModel(app)
        val externalBackupCopy = File(File(context.cacheDir, "vm_backups").apply { mkdirs() }, "vm_fail_backup.json")
        val noteId: String
        try {
            noteId = prepareV1NoteWithScanInViewModel(
                vm = vm1,
                title = "Nota Para Falha VM",
                body = "Corpo falha VM",
                scanBytes = scanBytes,
                notePassword = "PassVmFail!1"
            ).first

            vm1.clearToast()
            vm1.saveEncryptedBackupToDevice("vm_fail_backup", "AnoteVocê", "BackupFailPass!1".toCharArray())
            waitUntilMainLooperIdle(25_000L) {
                vm1.toastMessage.value?.startsWith("Backup salvo") == true
            }
            readSavedBackupAndCopy("vm_fail_backup", externalBackupCopy)
        } finally {
            vm1.clearForTest()
        }

        // Fresh device DB with trigger that aborts insertion of noteId on confirm
        runBlocking { NotesPreferences(context).clearForTest() }
        assertTrue(context.deleteDatabase("anote_voce.db"))
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        context.getSharedPreferences("anote_voce_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        val setupDb = Room.databaseBuilder(app, AppDatabase::class.java, "anote_voce.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        setupDb.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER vm_abort_note_insert BEFORE INSERT ON notes
            WHEN NEW.id = '$noteId'
            BEGIN
                SELECT RAISE(ABORT, 'vm-simulated-confirm-failure');
            END;
            """.trimIndent()
        )
        setupDb.close()

        val vm2 = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm2.folders.value.isNotEmpty() }
            val baselineCount = vm2.notes.value.size
            val uri = Uri.fromFile(externalBackupCopy)

            vm2.parseBackupUri(uri)
            waitUntilMainLooperIdle { vm2.pendingEncryptedRestoreUri.value == uri }

            vm2.unlockEncryptedBackup(uri, "BackupFailPass!1".toCharArray())
            waitUntilMainLooperIdle(25_000L) { vm2.pendingRestore.value != null }
            val opId = vm2.pendingRestore.value!!.restoreOperationId!!

            vm2.clearToast()
            vm2.confirmRestoreBackup()
            waitUntilMainLooperIdle {
                vm2.toastMessage.value == "Não foi possível concluir a restauração do backup."
            }

            assertNull(vm2.pendingRestore.value)
            assertFalse(File(stagingRoot(), opId).exists())
            assertFalse(BackupManager.isRestoreOperationActive(opId))
            assertEquals(baselineCount, vm2.notes.value.size)
            assertNull(vm2.notes.value.firstOrNull { it.id == noteId })
            assertEquals(0, scanDir().listFiles()?.count { it.isFile } ?: 0)
        } finally {
            vm2.clearForTest()
        }
    }

    @Test
    fun `Item5 real 600000 PBKDF2 iterations full flow validates right password wrong password tampered and truncated`() {
        assertEquals(600_000, CryptoConfig.DEFAULT_PBKDF2_ITERATIONS)

        val scanBytes = validJpegBytes(210, 45, 90)
        val origSha = sha256(scanBytes)
        val notePass = "Nota600k!Pass"
        val backupPass = "Backup600k!Forte"

        val vmExport = NotesViewModel(app)
        val exportedCopy = File(File(context.cacheDir, "vm_backups").apply { mkdirs() }, "pbkdf2_600k.json")
        val noteId: String
        val exportDurationMs: Long
        try {
            noteId = prepareV1NoteWithScanInViewModel(
                vm = vmExport,
                title = "Nota 600k Iterações",
                body = "Teste real de PBKDF2 padrão",
                scanBytes = scanBytes,
                notePassword = notePass
            ).first

            val t0 = System.nanoTime()
            vmExport.clearToast()
            vmExport.saveEncryptedBackupToDevice("pbkdf2_600k", "AnoteVocê", backupPass.toCharArray())
            waitUntilMainLooperIdle(30_000L) {
                vmExport.toastMessage.value?.startsWith("Backup salvo") == true
            }
            exportDurationMs = (System.nanoTime() - t0) / 1_000_000L

            val savedJsonText = readSavedBackupAndCopy("pbkdf2_600k", exportedCopy)
            val outer = JsonParser.parseString(savedJsonText).asJsonObject
            assertEquals(600_000, outer.getAsJsonObject("kdfParams").get("iterations").asInt)
        } finally {
            vmExport.clearForTest()
        }

        // Prepare tampered and truncated copies
        val validJsonText = exportedCopy.readText(Charsets.UTF_8)
        val outerObj = JsonParser.parseString(validJsonText).asJsonObject
        val cipherB64 = outerObj.get("ciphertextBase64").asString
        val cipherRaw = Base64.getDecoder().decode(cipherB64)
        cipherRaw[cipherRaw.size - 1] = (cipherRaw[cipherRaw.size - 1].toInt() xor 0x01).toByte()
        outerObj.addProperty("ciphertextBase64", Base64.getEncoder().encodeToString(cipherRaw))
        val tamperedFile = File(context.cacheDir, "vm_backups/pbkdf2_600k_tampered.json").apply {
            writeText(outerObj.toString(), Charsets.UTF_8)
        }
        val truncatedFile = File(context.cacheDir, "vm_backups/pbkdf2_600k_truncated.json").apply {
            writeText(validJsonText.take(validJsonText.length / 2), Charsets.UTF_8)
        }

        // Wipe device storage cleanly
        runBlocking { NotesPreferences(context).clearForTest() }
        assertTrue(context.deleteDatabase("anote_voce.db"))
        File(context.filesDir, "media").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        context.getSharedPreferences("anote_voce_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        val vmImport = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vmImport.folders.value.isNotEmpty() }
            assertNull(vmImport.notes.value.firstOrNull { it.id == noteId })

            // 1. Truncated backup rejected cleanly
            vmImport.clearToast()
            vmImport.parseBackupUri(Uri.fromFile(truncatedFile))
            waitUntilMainLooperIdle { vmImport.toastMessage.value != null }
            assertNull(vmImport.pendingEncryptedRestoreUri.value)
            assertNull(vmImport.pendingRestore.value)
            assertEquals(0, stagingRoot().listFiles()?.size ?: 0)
            assertEquals(0, scanDir().listFiles()?.size ?: 0)

            // 2. Tampered 600k backup prompts for password then rejects on unlock
            val tamperedUri = Uri.fromFile(tamperedFile)
            vmImport.parseBackupUri(tamperedUri)
            waitUntilMainLooperIdle { vmImport.pendingEncryptedRestoreUri.value == tamperedUri }
            vmImport.clearToast()
            vmImport.unlockEncryptedBackup(tamperedUri, backupPass.toCharArray())
            waitUntilMainLooperIdle(30_000L) { vmImport.toastMessage.value != null }
            assertNull(vmImport.pendingRestore.value)
            assertEquals(tamperedUri, vmImport.pendingEncryptedRestoreUri.value)
            assertEquals(0, stagingRoot().listFiles()?.size ?: 0)
            assertEquals(0, scanDir().listFiles()?.size ?: 0)

            // 3. Wrong password with 600k backup leaves 0 staging/definitive files and consistent VM state
            vmImport.cancelEncryptedRestore()
            assertNull(vmImport.pendingEncryptedRestoreUri.value)

            val validUri = Uri.fromFile(exportedCopy)
            vmImport.parseBackupUri(validUri)
            waitUntilMainLooperIdle { vmImport.pendingEncryptedRestoreUri.value == validUri }

            val tWrong0 = System.nanoTime()
            vmImport.clearToast()
            vmImport.unlockEncryptedBackup(validUri, "SenhaErrada600k!".toCharArray())
            waitUntilMainLooperIdle(30_000L) { vmImport.toastMessage.value != null }
            val wrongPassDurationMs = (System.nanoTime() - tWrong0) / 1_000_000L
            assertEquals("Senha incorreta ou arquivo de backup inválido.", vmImport.toastMessage.value)
            assertNull(vmImport.pendingRestore.value)
            assertEquals(validUri, vmImport.pendingEncryptedRestoreUri.value)
            assertEquals(0, stagingRoot().listFiles()?.size ?: 0)
            assertEquals(0, scanDir().listFiles()?.size ?: 0)

            // 4. Right password with 600k iterations unlocks & restores intact
            val tUnlock0 = System.nanoTime()
            vmImport.clearToast()
            vmImport.unlockEncryptedBackup(validUri, backupPass.toCharArray())
            waitUntilMainLooperIdle(30_000L) {
                vmImport.pendingRestore.value != null && vmImport.pendingEncryptedRestoreUri.value == null
            }
            val unlockDurationMs = (System.nanoTime() - tUnlock0) / 1_000_000L

            vmImport.confirmRestoreBackup()
            waitUntilMainLooperIdle { vmImport.notes.value.any { it.id == noteId } }
            val restoredEntity = runBlocking {
                vmImport.getRepositoryForTest().getAllNoteEntitiesOnce().first { it.id == noteId }
            }
            assertEquals(origSha, sha256(File(restoredEntity.encryptedScanPath!!).readBytes()))
            assertEquals(0, stagingRoot().listFiles()?.size ?: 0)

            println("PBKDF2_600K_TIMING exportMs=$exportDurationMs wrongPassMs=$wrongPassDurationMs unlockMs=$unlockDurationMs")
        } finally {
            vmImport.clearForTest()
        }
    }
}
