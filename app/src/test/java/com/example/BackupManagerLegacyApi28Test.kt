package com.example

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.UserProfile
import com.example.utils.BackupActionResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupManagerLegacyApi28Test {

    private lateinit var context: Context

    private val testFolders = listOf(
        Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true),
        Folder(id = "notas", name = "Notas")
    )

    private val unlockedNote = Note(
        id = "n-unlocked-28",
        folderId = "notas",
        title = "Nota Android 9",
        body = "Conteúdo salvo antes do Android 10",
        updatedAt = "2026-12-06T10:00:00Z",
        timeFormatted = "10:00",
        isLocked = false
    )

    private val lockedNote = unlockedNote.copy(
        id = "n-locked-28",
        title = "Nota Bloqueada Android 9",
        isLocked = true
    )

    @Suppress("DEPRECATION")
    private fun documentsFolder(folderName: String = BackupManager.DEFAULT_BACKUP_FOLDER): File {
        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        return File(docsDir, folderName)
    }

    private fun cleanStorage() {
        File(context.filesDir, "backups").deleteRecursively()
        val docsFolder = documentsFolder()
        if (docsFolder.exists()) {
            docsFolder.deleteRecursively()
        }
        val customDocsFolder = documentsFolder("PastaApi28")
        if (customDocsFolder.exists()) {
            customDocsFolder.deleteRecursively()
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cleanStorage()
    }

    @After
    fun tearDown() {
        cleanStorage()
    }

    @Test
    fun `T9 api 28 saves atomically to public documents when available`() {
        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t9-docs",
            folderName = "PastaApi28"
        )

        assertEquals(BackupActionResult(true, "Backup salvo em Documentos/PastaApi28."), result)
        val docsFile = File(documentsFolder("PastaApi28"), "t9-docs.json")
        assertTrue(docsFile.exists())
        assertTrue(docsFile.isFile)
        assertFalse(File("${docsFile.path}.new").exists())
        assertFalse(File("${docsFile.path}.bak").exists())

        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(docsFile))
        assertTrue(parsed is BackupParseResult.Success)
        val parsedData = (parsed as BackupParseResult.Success).data
        assertEquals("Nota Android 9", parsedData.notes.first().title)
        assertEquals("Ana", parsedData.profile?.name)
        assertFalse(File(context.filesDir, "backups").exists())
    }

    @Test
    fun `T9 api 28 falls back to internal storage when public documents path fails`() {
        val docsFolder = documentsFolder("PastaApi28")
        docsFolder.parentFile?.mkdirs()
        docsFolder.writeText("blocker-file")

        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote),
            profile = UserProfile(name = "Ana"),
            name = "t9-fallback",
            folderName = "PastaApi28"
        )

        assertEquals(BackupActionResult(true, "Backup salvo no armazenamento do app."), result)
        val fallbackFile = File(File(context.filesDir, "backups"), "t9-fallback.json")
        assertTrue(fallbackFile.exists())
        assertTrue(fallbackFile.isFile)
        assertFalse(File("${fallbackFile.path}.new").exists())
        assertFalse(File("${fallbackFile.path}.bak").exists())

        val parsed = BackupManager.parseBackupFromUri(context, Uri.fromFile(fallbackFile))
        assertTrue(parsed is BackupParseResult.Success)
        assertEquals("Nota Android 9", (parsed as BackupParseResult.Success).data.notes.first().title)
    }

    @Test
    fun `T9 api 28 preserves existing backup when atomic replacement fails`() {
        val docsFolder = documentsFolder("PastaApi28").apply { mkdirs() }
        val existingDocsFile = File(docsFolder, "t9-existente.json")
        val previousContent = """{"app":"AnoteVocê","version":1,"folders":[{"id":"notas","name":"Notas"}],"notes":[{"id":"old28","folderId":"notas","title":"Backup API 28 Íntegro","body":"Preservado","updatedAt":"2026-12-01T10:00:00Z","timeFormatted":"10:00","dateCategory":"Hoje"}]}"""
        existingDocsFile.writeText(previousContent, Charsets.UTF_8)

        val ok = BackupManager.writeBytesAtomically(
            targetFile = existingDocsFile,
            payloadBytes = "NOVO_CONTEUDO_QUE_FALHA".toByteArray(Charsets.UTF_8)
        ) { out, _ ->
            out.write("DADOS_PARCIAIS".toByteArray(Charsets.UTF_8))
            throw IOException("Falha simulada na API 28")
        }

        assertFalse(ok)
        assertTrue(existingDocsFile.exists())
        assertTrue(existingDocsFile.isFile)
        assertEquals(previousContent, existingDocsFile.readText(Charsets.UTF_8))
        assertFalse(File("${existingDocsFile.path}.new").exists())
        assertFalse(File("${existingDocsFile.path}.bak").exists())
    }

    @Test
    fun `T9 api 28 blocks locked notes without creating documents or internal files`() {
        val result = BackupManager.saveBackupToDevice(
            context = context,
            folders = testFolders,
            notes = listOf(unlockedNote, lockedNote),
            profile = UserProfile(),
            name = "t9-blocked",
            folderName = "PastaApi28"
        )

        assertFalse(result.ok)
        assertEquals(BackupManager.LOCKED_NOTES_BACKUP_BLOCKED_MESSAGE, result.message)
        assertFalse(documentsFolder("PastaApi28").exists())
        assertFalse(File(context.filesDir, "backups").exists())
    }
}
