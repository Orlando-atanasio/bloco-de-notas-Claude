package com.example

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.UserProfile
import com.example.ui.viewmodel.NotesViewModel
import com.example.utils.BackupActionResult
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupMediaStoreGateway
import com.example.utils.BackupParseResult
import com.example.utils.BackupShareResult
import com.example.utils.LockedNotesBackupBlockedException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupManagerBarrierTest {

    private lateinit var context: Context

    private val testFolders = listOf(
        Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true),
        Folder(id = "notas", name = "Notas")
    )

    private val unlockedNote = Note(
        id = "n-unlocked",
        folderId = "notas",
        title = "Nota Comum",
        body = "Texto visível sem bloqueio",
        updatedAt = "2026-12-06T10:00:00Z",
        timeFormatted = "10:00",
        isLocked = false
    )

    private val legacyLockedNote = Note(
        id = "n-locked-legacy",
        folderId = "notas",
        title = "Segredo Legado",
        body = "Conteúdo legado protegido",
        updatedAt = "2026-12-06T10:05:00Z",
        timeFormatted = "10:05",
        isLocked = true,
        isUnlockedTemp = false,
        lockSalt = "salt123",
        lockHash = "hash456",
        passwordHint = "dica"
    )

    private class FakeMediaStoreGateway(
        private val onInsert: (Uri, ContentValues) -> Uri? = { _, _ ->
            Uri.parse("content://media/external_primary/file/42")
        },
        private val onOpenStream: (Uri, ByteArrayOutputStream, () -> Unit) -> OutputStream? = { _, buffer, onClose ->
            object : OutputStream() {
                private var closed = false

                override fun write(b: Int) {
                    buffer.write(b)
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    buffer.write(b, off, len)
                }

                override fun close() {
                    if (!closed) {
                        closed = true
                        onClose()
                    }
                }
            }
        },
        private val onPublish: (Uri, ContentValues) -> Int = { _, _ -> 1 },
        private val onDelete: (Uri) -> Int = { _ -> 1 }
    ) : BackupMediaStoreGateway {
        val operations = mutableListOf<String>()
        val insertedCollections = mutableListOf<Uri>()
        val insertedValues = mutableListOf<ContentValues>()
        val openedUris = mutableListOf<Uri>()
        val publishedEntries = mutableListOf<Pair<Uri, ContentValues>>()
        val deletedUris = mutableListOf<Uri>()
        val writtenBytesByUri = mutableMapOf<Uri, ByteArray>()
        var streamClosed: Boolean = false
            private set
        var streamClosedBeforePublish: Boolean? = null
            private set

        override fun insertPending(collection: Uri, values: ContentValues): Uri? {
            operations.add("insertPending")
            insertedCollections.add(collection)
            insertedValues.add(ContentValues(values))
            return onInsert(collection, values)
        }

        override fun openOutputStream(uri: Uri): OutputStream? {
            operations.add("openOutputStream")
            openedUris.add(uri)
            val buffer = ByteArrayOutputStream()
            return onOpenStream(uri, buffer) {
                streamClosed = true
                operations.add("streamClose")
                writtenBytesByUri[uri] = buffer.toByteArray()
            }
        }

        override fun publish(uri: Uri, values: ContentValues): Int {
            streamClosedBeforePublish = streamClosed
            operations.add("publish")
            publishedEntries.add(uri to ContentValues(values))
            return onPublish(uri, values)
        }

        override fun delete(uri: Uri): Int {
            operations.add("delete")
            deletedUris.add(uri)
            return onDelete(uri)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("anote_voce.db")
        cleanBackupDirs()
    }

    @After
    fun tearDown() {
        cleanBackupDirs()
        context.deleteDatabase("anote_voce.db")
    }

    private fun waitUntilIdle(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun cleanBackupDirs() {
        File(context.cacheDir, "shared_files").deleteRecursively()
        val backupsPath = File(context.filesDir, "backups")
        if (backupsPath.exists()) {
            backupsPath.deleteRecursively()
        }
        File(context.filesDir, "media").deleteRecursively()
    }

    private fun parseBytesViaBackupManager(bytes: ByteArray, tempName: String): BackupParseResult {
        val tempFile = File(context.cacheDir, tempName).apply { writeBytes(bytes) }
        return try {
            BackupManager.parseBackupFromUri(context, Uri.fromFile(tempFile))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `export with only unlocked notes succeeds across build, save, share, and V1 import`() {
        val profile = UserProfile(name = "Ana")
        val json = BackupManager.buildBackupJson(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = profile
        )
        assertTrue(json.contains("\"version\":1") || json.contains("\"version\": 1"))
        assertTrue(json.contains("Nota Comum"))

        val pendingUri = Uri.parse("content://media/external_primary/file/101")
        val gateway = FakeMediaStoreGateway(onInsert = { _, _ -> pendingUri })
        val saveResult = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = profile,
            name = "ok-backup",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )
        assertEquals(BackupActionResult(true, "Backup salvo em Documentos/AnoteVocê."), saveResult)
        val savedBytes = gateway.writtenBytesByUri[pendingUri]
        assertNotNull(savedBytes)
        val parsedSaved = parseBytesViaBackupManager(savedBytes!!, "saved_ok_verify.json")
        assertTrue(parsedSaved is BackupParseResult.Success)
        assertEquals("Nota Comum", (parsedSaved as BackupParseResult.Success).data.notes.first().title)

        val shareResult = BackupManager.prepareShareBackup(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = profile,
            name = "ok-backup"
        )
        assertTrue(shareResult is BackupShareResult.Ready)
        val shareDir = File(context.cacheDir, "shared_files")
        assertTrue(File(shareDir, "ok-backup.json").exists())

        val importUri = Uri.fromFile(File(shareDir, "ok-backup.json"))
        val parsed = BackupManager.parseBackupFromUri(context, importUri)
        assertTrue(parsed is BackupParseResult.Success)
        val data = (parsed as BackupParseResult.Success).data
        assertEquals(1, data.notes.size)
        assertEquals("Nota Comum", data.notes.first().title)
    }

    @Test
    fun `T1 normal save inserts pending writes full json closes stream before publish and accepts update`() {
        val pendingUri = Uri.parse("content://media/external_primary/file/201")
        val gateway = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUri },
            onPublish = { _, _ -> 1 }
        )
        val profile = UserProfile(name = "Ana")

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = profile,
            name = "t1-normal",
            folderName = "PastaTeste",
            mediaStoreGateway = gateway
        )

        assertEquals(BackupActionResult(true, "Backup salvo em Documentos/PastaTeste."), result)
        assertEquals(
            listOf("insertPending", "openOutputStream", "streamClose", "publish"),
            gateway.operations
        )
        assertEquals(true, gateway.streamClosedBeforePublish)
        assertTrue(gateway.deletedUris.isEmpty())

        assertEquals(1, gateway.insertedValues.size)
        val insertValues = gateway.insertedValues.first()
        assertEquals("t1-normal.json", insertValues.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))
        assertEquals("application/json", insertValues.getAsString(MediaStore.MediaColumns.MIME_TYPE))
        assertEquals(
            "${Environment.DIRECTORY_DOCUMENTS}/PastaTeste",
            insertValues.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)
        )
        assertEquals(1, insertValues.getAsInteger(MediaStore.MediaColumns.IS_PENDING))

        assertEquals(1, gateway.publishedEntries.size)
        assertEquals(pendingUri, gateway.publishedEntries.first().first)
        assertEquals(0, gateway.publishedEntries.first().second.getAsInteger(MediaStore.MediaColumns.IS_PENDING))

        val savedBytes = gateway.writtenBytesByUri[pendingUri]
        assertNotNull(savedBytes)
        val parsed = parseBytesViaBackupManager(savedBytes!!, "t1_verify.json")
        assertTrue(parsed is BackupParseResult.Success)
        val parsedData = (parsed as BackupParseResult.Success).data
        assertEquals(1, parsedData.notes.size)
        assertEquals("Nota Comum", parsedData.notes.first().title)
        assertEquals("Ana", parsedData.profile?.name)

        val internalBackup = File(File(context.filesDir, "backups"), "t1-normal.json")
        assertFalse(internalBackup.exists())
    }

    @Test
    fun `T2 null output stream rejects mediastore cleans pending uri and falls back to internal storage`() {
        val pendingUri = Uri.parse("content://media/external_primary/file/202")
        val gateway = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUri },
            onOpenStream = { _, _, _ -> null }
        )

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t2-null-stream",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), result)
        assertFalse(result.message.contains("Documentos"))
        assertTrue(gateway.publishedEntries.isEmpty())
        assertEquals(listOf(pendingUri), gateway.deletedUris)
        assertEquals(listOf("insertPending", "openOutputStream", "delete"), gateway.operations)

        val fallbackFile = File(File(context.filesDir, "backups"), "t2-null-stream.json")
        assertTrue(fallbackFile.exists())
        assertTrue(fallbackFile.isFile)
        assertFalse(File("${fallbackFile.path}.new").exists())
        assertFalse(File("${fallbackFile.path}.bak").exists())

        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(fallbackFile))
        assertTrue(parsed is BackupParseResult.Success)
        assertEquals("Nota Comum", (parsed as BackupParseResult.Success).data.notes.first().title)
    }

    @Test
    fun `T3 exception during write closes stream cleans pending uri and falls back without partial data`() {
        val pendingUri = Uri.parse("content://media/external_primary/file/203")
        val gateway = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUri },
            onOpenStream = { _, buffer, onClose ->
                object : OutputStream() {
                    private var bytesWritten = 0
                    private var closed = false

                    override fun write(b: Int) {
                        if (bytesWritten >= 24) {
                            throw IOException("Falha simulada após escrita parcial")
                        }
                        buffer.write(b)
                        bytesWritten++
                    }

                    override fun write(b: ByteArray, off: Int, len: Int) {
                        val partial = minOf(len, 24)
                        if (partial > 0) {
                            buffer.write(b, off, partial)
                            bytesWritten += partial
                        }
                        throw IOException("Falha simulada durante gravação do JSON")
                    }

                    override fun close() {
                        if (!closed) {
                            closed = true
                            onClose()
                        }
                    }
                }
            }
        )

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t3-write-exception",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), result)
        assertTrue(gateway.streamClosed)
        assertTrue(gateway.publishedEntries.isEmpty())
        assertEquals(listOf(pendingUri), gateway.deletedUris)
        assertEquals(
            listOf("insertPending", "openOutputStream", "streamClose", "delete"),
            gateway.operations
        )

        val fallbackFile = File(File(context.filesDir, "backups"), "t3-write-exception.json")
        assertTrue(fallbackFile.exists())
        assertTrue(fallbackFile.isFile)
        assertFalse(File("${fallbackFile.path}.new").exists())
        assertFalse(File("${fallbackFile.path}.bak").exists())

        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(fallbackFile))
        assertTrue(parsed is BackupParseResult.Success)
        val parsedData = (parsed as BackupParseResult.Success).data
        assertEquals("Nota Comum", parsedData.notes.first().title)
        assertEquals("Ana", parsedData.profile?.name)
    }

    @Test
    fun `T4 rejected publish returning zero cleans pending uri and falls back to internal storage`() {
        val pendingUri = Uri.parse("content://media/external_primary/file/204")
        val gateway = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUri },
            onPublish = { _, _ -> 0 }
        )

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t4-publish-zero",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), result)
        assertFalse(result.message.contains("Documentos"))
        assertEquals(listOf(pendingUri), gateway.deletedUris)
        assertEquals(
            listOf("insertPending", "openOutputStream", "streamClose", "publish", "delete"),
            gateway.operations
        )

        val fallbackFile = File(File(context.filesDir, "backups"), "t4-publish-zero.json")
        assertTrue(fallbackFile.exists())
        assertTrue(fallbackFile.isFile)
        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(fallbackFile))
        assertTrue(parsed is BackupParseResult.Success)
        assertEquals("Nota Comum", (parsed as BackupParseResult.Success).data.notes.first().title)
    }

    @Test
    fun `T5 exception during publish cleans pending uri and falls back to internal storage`() {
        val pendingUri = Uri.parse("content://media/external_primary/file/205")
        val gateway = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUri },
            onPublish = { _, _ -> throw IllegalStateException("Falha ao atualizar IS_PENDING") }
        )

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t5-publish-exception",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), result)
        assertFalse(result.message.contains("Documentos"))
        assertEquals(listOf(pendingUri), gateway.deletedUris)
        assertEquals(
            listOf("insertPending", "openOutputStream", "streamClose", "publish", "delete"),
            gateway.operations
        )

        val fallbackFile = File(File(context.filesDir, "backups"), "t5-publish-exception.json")
        assertTrue(fallbackFile.exists())
        assertTrue(fallbackFile.isFile)
        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(fallbackFile))
        assertTrue(parsed is BackupParseResult.Success)
        assertEquals("Nota Comum", (parsed as BackupParseResult.Success).data.notes.first().title)
    }

    @Test
    fun `T6 cleanup delete failure does not abort fallback or report mediastore success`() {
        val pendingUriThrow = Uri.parse("content://media/external_primary/file/206")
        val gatewayThrowsDelete = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUriThrow },
            onOpenStream = { _, _, _ -> null },
            onDelete = { _ -> throw SecurityException("Erro ao excluir registro pendente") }
        )

        val resultAfterThrow = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t6-delete-throws",
            folderName = "AnoteVocê",
            mediaStoreGateway = gatewayThrowsDelete
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), resultAfterThrow)
        assertFalse(resultAfterThrow.message.contains("Documentos"))
        assertEquals(listOf(pendingUriThrow), gatewayThrowsDelete.deletedUris)
        val fileAfterThrow = File(File(context.filesDir, "backups"), "t6-delete-throws.json")
        assertTrue(fileAfterThrow.exists())
        assertTrue(BackupManager.parseBackupFromUri(context, Uri.fromFile(fileAfterThrow)) is BackupParseResult.Success)

        val pendingUriZero = Uri.parse("content://media/external_primary/file/207")
        val gatewayZeroDelete = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUriZero },
            onPublish = { _, _ -> 0 },
            onDelete = { _ -> 0 }
        )

        val resultAfterZero = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t6-delete-zero",
            folderName = "AnoteVocê",
            mediaStoreGateway = gatewayZeroDelete
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), resultAfterZero)
        assertFalse(resultAfterZero.message.contains("Documentos"))
        assertEquals(listOf(pendingUriZero), gatewayZeroDelete.deletedUris)
        val fileAfterZero = File(File(context.filesDir, "backups"), "t6-delete-zero.json")
        assertTrue(fileAfterZero.exists())
        assertTrue(BackupManager.parseBackupFromUri(context, Uri.fromFile(fileAfterZero)) is BackupParseResult.Success)

        // Also ensure delete failure does not mask original failure when fallback is also blocked
        File(File(context.filesDir, "backups"), "t6-both-fail.json").mkdirs()
        val gatewayBothFail = FakeMediaStoreGateway(
            onInsert = { _, _ -> pendingUriThrow },
            onOpenStream = { _, _, _ -> null },
            onDelete = { _ -> throw SecurityException("Erro secundário na limpeza") }
        )
        val bothFailResult = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t6-both-fail",
            folderName = "AnoteVocê",
            mediaStoreGateway = gatewayBothFail
        )
        assertEquals(BackupActionResult(false, "Não foi possível salvar o backup."), bothFailResult)
    }

    @Test
    fun `T7 internal fallback failure returns ok false with error message and no partial file`() {
        val backupsPath = File(context.filesDir, "backups")
        backupsPath.writeText("blocker-file")
        val gateway = FakeMediaStoreGateway(onInsert = { _, _ -> null })

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t7-fail",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertFalse(result.ok)
        assertEquals("Não foi possível salvar o backup.", result.message)
        assertFalse(backupsPath.isDirectory)

        // Case 2: backups dir exists, but target path is blocked by a directory
        backupsPath.delete()
        backupsPath.mkdirs()
        val targetAsDir = File(backupsPath, "t7-target-blocked.json").apply { mkdirs() }
        val resultDirBlock = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t7-target-blocked",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertFalse(resultDirBlock.ok)
        assertEquals("Não foi possível salvar o backup.", resultDirBlock.message)
        assertFalse(targetAsDir.isFile)
        assertFalse(File("${targetAsDir.path}.new").exists())
        assertFalse(File("${targetAsDir.path}.bak").exists())
    }

    @Test
    fun `T8 existing backup is preserved when replacement attempt fails`() {
        val backupsDir = File(context.filesDir, "backups").apply { mkdirs() }
        val existingFile = File(backupsDir, "t8-existente.json")
        val previousContent = """{"app":"AnoteVocê","version":1,"folders":[{"id":"notas","name":"Notas"}],"notes":[{"id":"old","folderId":"notas","title":"Backup Anterior Válido","body":"Intacto","updatedAt":"2026-12-01T10:00:00Z","timeFormatted":"10:00","dateCategory":"Hoje"}]}"""
        existingFile.writeText(previousContent, Charsets.UTF_8)

        // Block AtomicFile's .new temp target with a non-empty directory so replacement fails
        val tempNewBlocker = File("${existingFile.path}.new").apply {
            mkdirs()
            File(this, "keep").writeText("blocker")
        }
        val gateway = FakeMediaStoreGateway(onInsert = { _, _ -> null })

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t8-existente",
            folderName = "AnoteVocê",
            mediaStoreGateway = gateway
        )

        assertFalse(result.ok)
        assertEquals("Não foi possível salvar o backup.", result.message)
        assertTrue(existingFile.exists())
        assertTrue(existingFile.isFile)
        assertEquals(previousContent, existingFile.readText(Charsets.UTF_8))
        tempNewBlocker.deleteRecursively()

        // Also validate atomic rollback when a write fails mid-stream after startWrite()
        val rollbackOk = BackupManager.writeBytesAtomically(
            targetFile = existingFile,
            payloadBytes = "NOVO_CONTEUDO_COMPLETO".toByteArray(Charsets.UTF_8)
        ) { out, _ ->
            out.write("PARCIAL_CORROMPIDO".toByteArray(Charsets.UTF_8))
            throw IOException("Falha simulada durante substituição")
        }

        assertFalse(rollbackOk)
        assertTrue(existingFile.exists())
        assertTrue(existingFile.isFile)
        assertEquals(previousContent, existingFile.readText(Charsets.UTF_8))
        assertFalse(File("${existingFile.path}.new").exists())
        assertFalse(File("${existingFile.path}.bak").exists())
    }

    @Test
    fun `export is blocked when a locked note exists regardless of unlockedTemp state`() {
        val tempUnlockedLockedNote = unlockedNote.copy(
            id = "n-locked-temp-open",
            title = "Protegida Temporariamente Aberta",
            isLocked = true,
            isUnlockedTemp = true
        )

        val buildResult = BackupManager.tryBuildBackupJson(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote, tempUnlockedLockedNote),
            profile = UserProfile()
        )
        assertTrue(buildResult is BackupBuildResult.Blocked)
        assertEquals(
            BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE,
            (buildResult as BackupBuildResult.Blocked).message
        )

        try {
            BackupManager.buildBackupJson(
                context = context,
                folders = testFolders,
                notes = listOf(unlockedNote, tempUnlockedLockedNote),
                profile = UserProfile()
            )
            fail("Esperava LockedNotesBackupBlockedException")
        } catch (ex: LockedNotesBackupBlockedException) {
            assertEquals(BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE, ex.message)
        }
    }

    @Test
    fun `T10 export is blocked for legacy locked notes and locked notes in trash with zero residual files`() {
        val trashedLockedNote = legacyLockedNote.copy(
            id = "n-locked-trashed",
            deletedAt = "2026-12-06T08:00:00Z"
        )

        listOf(legacyLockedNote, trashedLockedNote).forEach { locked ->
            cleanBackupDirs()
            val gateway = FakeMediaStoreGateway()

            val saveRes = BackupManager.saveBackupToDevice(
                context = context,
                folders = testFolders,
                notes = listOf(unlockedNote, locked),
                profile = UserProfile(),
                name = "blocked-save",
                folderName = "AnoteVocê",
                mediaStoreGateway = gateway
            )
            assertFalse(saveRes.ok)
            assertEquals(BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE, saveRes.message)
            assertTrue(gateway.operations.isEmpty())
            assertFalse(File(context.filesDir, "backups").exists())

            val shareRes = BackupManager.prepareShareBackup(
                context = context,
                folders = testFolders,
                notes = listOf(unlockedNote, locked),
                profile = UserProfile(),
                name = "blocked-share"
            )
            assertTrue(shareRes is BackupShareResult.Blocked)
            assertEquals(
                BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE,
                (shareRes as BackupShareResult.Blocked).message
            )

            val shareIntent = BackupManager.prepareShareBackupIntent(
                context = context,
                folders = testFolders,
                notes = listOf(unlockedNote, locked),
                profile = UserProfile(),
                name = "blocked-share-intent"
            )
            assertNull(shareIntent)
            val sharedDir = File(context.cacheDir, "shared_files")
            assertTrue(!sharedDir.exists() || sharedDir.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun `import of legacy V1 backup containing locked note remains functional`() {
        val legacyJson = """
            {
              "app": "AnoteVocê",
              "version": 1,
              "exportedAt": "2026-12-05T12:00:00Z",
              "folders": [
                {"id": "notas", "name": "Notas", "isSmart": false, "isSystemRoot": false}
              ],
              "notes": [
                {
                  "id": "legacy-1",
                  "folderId": "notas",
                  "title": "Nota V1 Bloqueada",
                  "body": "Segredo V1",
                  "updatedAt": "2026-12-05T12:00:00Z",
                  "timeFormatted": "12:00",
                  "dateCategory": "Hoje",
                  "isPinned": false,
                  "isLocked": true,
                  "lockSalt": "v1salt",
                  "lockHash": "v1hash",
                  "passwordHint": "dica v1"
                }
              ]
            }
        """.trimIndent()
        val tmp = File(context.cacheDir, "legacy_v1_import.json").apply { writeText(legacyJson) }
        try {
            val result = BackupManager.parseBackupFromUri(context, Uri.fromFile(tmp))
            assertTrue(result is BackupParseResult.Success)
            val parsed = (result as BackupParseResult.Success).data
            assertEquals(1, parsed.notes.size)
            val imported = parsed.notes.first()
            assertTrue(imported.isLocked)
            assertFalse(imported.isUnlockedTemp)
            assertEquals("v1salt", imported.lockSalt)
            assertEquals("v1hash", imported.lockHash)
            assertEquals("Nota V1 Bloqueada", imported.title)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `viewModel surfaces controlled message and blocks share callback when locked note exists`() {
        val app = context.applicationContext as Application
        val viewModel = NotesViewModel(app)
        waitUntilIdle { viewModel.folders.value.isNotEmpty() }

        viewModel.createNewNote("notas")
        waitUntilIdle { viewModel.currentNoteId.value != null }
        val createdId = viewModel.currentNoteId.value
        assertNotNull(createdId)

        viewModel.lockNoteWithPassword(createdId!!, "1234", "dica")
        waitUntilIdle { viewModel.notes.value.any { it.isLocked } }
        assertTrue(viewModel.notes.value.any { it.isLocked })

        viewModel.clearToast()
        viewModel.saveBackupToDevice("teste-bloqueado", "AnoteVocê")
        waitUntilIdle { viewModel.toastMessage.value != null }
        assertEquals(BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE, viewModel.toastMessage.value)

        viewModel.clearToast()
        var shareCallbackIntent: Intent? = null
        var callbackInvoked = false
        viewModel.createShareBackupIntent("teste-share-bloqueado") { intent ->
            callbackInvoked = true
            shareCallbackIntent = intent
        }
        waitUntilIdle { viewModel.toastMessage.value != null }
        assertFalse(callbackInvoked)
        assertNull(shareCallbackIntent)
        assertEquals(BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE, viewModel.toastMessage.value)
        assertTrue(!File(context.cacheDir, "shared_files").exists() || File(context.cacheDir, "shared_files").listFiles().isNullOrEmpty())
    }

    @Test
    fun `fileProvider xml restricts paths strictly to cache shared_files and rejects files media`() {
        val parser = context.resources.getXml(R.xml.file_paths)
        val declaredTags = mutableListOf<Triple<String, String?, String?>>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name != "paths") {
                declaredTags.add(
                    Triple(
                        parser.name,
                        parser.getAttributeValue(null, "name"),
                        parser.getAttributeValue(null, "path")
                    )
                )
            }
            event = parser.next()
        }
        assertEquals(listOf(Triple("cache-path", "shared_files", "shared_files/")), declaredTags)

        val authority = "${context.packageName}.fileprovider"
        val mediaDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val privateMediaFile = File(mediaDir, "scan_private.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        try {
            FileProvider.getUriForFile(context, authority, privateMediaFile)
            fail("FileProvider não deveria expor files/media/")
        } catch (_: IllegalArgumentException) {
            // Esperado após remoção de <files-path name="media_files" path="media/" />
        }
    }
}
