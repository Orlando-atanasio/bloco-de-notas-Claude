package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.TableData
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.ui.components.ApplePromptDialog
import com.example.ui.components.TableEditorCard
import com.example.ui.theme.AnoteVoceTheme
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoException
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.InNoteSearch
import com.example.utils.InNoteSearchMatch
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteLockUpdateOutcome
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ProtectedScanStorage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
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
class AuditRound2ProofTest {

    @get:Rule
    val composeRule = createComposeRule()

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

    private fun createRealJpeg(r: Int, g: Int, b: Int): ByteArray {
        val bmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.rgb(r, g, b))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `A2 protectNoteWithPasswordV1 encrypts scan at rest, decrypts in memory, and materializes on lock removal`() = runBlocking {
        val noteId = "a2-scan-protect"
        val pass = "SenhaForte!A2"
        val scanBytes = createRealJpeg(220, 90, 40)
        val scanSha = sha256(scanBytes)
        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val plainFile = File(scanDir, "a2_plain_input.jpg").apply { writeBytes(scanBytes) }

        db.noteDao().insertAll(
            listOf(
                NoteEntity(
                    id = noteId,
                    folderId = "notas",
                    title = "Nota com Scan",
                    body = "Texto secreto",
                    updatedAt = "2026-12-18T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    hasScan = true,
                    scanDataUrl = plainFile.absolutePath
                )
            )
        )

        val lockRes = repository.protectNoteWithPasswordV1(noteId, pass.toCharArray(), "dica")
        assertTrue("Expected lock success but got $lockRes", lockRes is NoteLockUpdateOutcome.Success)

        val lockedEntity = db.noteDao().getById(noteId)!!
        assertTrue(lockedEntity.isLocked)
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, lockedEntity.cryptoVersion)
        assertNull("scanDataUrl em texto claro deve ser nulo", lockedEntity.scanDataUrl)
        assertNotNull("encryptedScanPath deve apontar para o .enc", lockedEntity.encryptedScanPath)
        assertFalse("JPEG original em texto claro deve ser apagado", plainFile.exists())

        val encFile = File(lockedEntity.encryptedScanPath!!)
        assertTrue(encFile.exists())
        assertTrue("Extensão deve ser .enc", encFile.name.endsWith(".enc"))
        val diskBytes = encFile.readBytes()
        assertTrue(ProtectedScanStorage.isEncryptedScanBytes(diskBytes))
        assertFalse(
            "Arquivo cifrado não pode conter cabeçalho JPEG FF D8 FF",
            diskBytes[0] == 0xFF.toByte() && diskBytes[1] == 0xD8.toByte() && diskBytes[2] == 0xFF.toByte()
        )
        assertNull("ImageUtils não pode validar ciphertext em repouso como imagem", ImageUtils.validateImageBytes(diskBytes))
        assertFalse("Imagem original em texto claro não pode estar gravada no container", ImageUtils.isValidInternalMediaImageFile(context, encFile.absolutePath))

        // Desbloquear: deve decifrar em memória como data URL sem criar JPEG em disco
        val unlockRes = repository.unlockAndMigrateNote(noteId, pass)
        assertTrue(unlockRes is NoteUnlockOutcome.Success)
        val unlockedNote = (unlockRes as NoteUnlockOutcome.Success).unlockedNote
        assertTrue(unlockedNote.hasScan)
        val url = unlockedNote.scanDataUrl!!
        assertTrue(url.startsWith("data:image/"))
        val decodedInMemory = Base64.getDecoder().decode(url.substringAfter(','))
        assertEquals(scanSha, sha256(decodedInMemory))
        assertNotNull(ImageUtils.decodeSampledBitmap(url, 800))

        // Lock: deve manter .enc em disco
        repository.lockNote(noteId)
        assertTrue(encFile.exists())

        // Remoção permanente da senha: deve rematerializar JPEG comum e apagar .enc
        val removal = repository.verifyAndRemoveNoteLockWithOutcome(noteId, pass)
        assertTrue(removal is NoteLockRemovalOutcome.Success)
        val unlockedPermanent = (removal as NoteLockRemovalOutcome.Success).unlockedNote
        assertFalse(unlockedPermanent.isLocked)
        assertFalse(".enc antigo deve ser removido após desproteger", encFile.exists())
        assertNotNull(unlockedPermanent.scanDataUrl)
        val restoredPlainFile = File(unlockedPermanent.scanDataUrl!!)
        assertTrue(restoredPlainFile.exists())
        assertEquals(scanSha, sha256(restoredPlainFile.readBytes()))
        assertNotNull(BitmapFactory.decodeFile(restoredPlainFile.absolutePath))
    }

    @Test
    fun `A2 encrypted AVS1 scan rejects tampering and wrong noteId AAD`() {
        val dek = CryptoManager.generateDek()
        try {
            val plain = createRealJpeg(10, 140, 220)
            val container = ProtectedScanStorage.encryptScanBytes("note-1", dek, plain)
            assertTrue(ProtectedScanStorage.isValidEncryptedScanContainer(container))
            assertTrue(plain.contentEquals(ProtectedScanStorage.decryptScanBytes("note-1", dek, container)))

            // Wrong noteId AAD must fail closed
            try {
                ProtectedScanStorage.decryptScanBytes("note-2", dek, container)
                fail("AAD com noteId diferente deveria falhar")
            } catch (_: CryptoException) {
            }

            // Single bit flip must fail closed
            val tampered = container.copyOf()
            tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0x01).toByte()
            try {
                ProtectedScanStorage.decryptScanBytes("note-1", dek, tampered)
                fail("Adulteração de ciphertext deveria falhar")
            } catch (_: CryptoException) {
            }
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `A2 encrypted AVS1 scan round-trips through encrypted backup without note password`() = runBlocking {
        val noteId = "a2-backup-enc-scan"
        val notePass = "NotaBackup!A2"
        val backupPass = "BackupSenha!A2"
        val scanBytes = createRealJpeg(55, 200, 110)
        val scanSha = sha256(scanBytes)
        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val plainFile = File(scanDir, "a2_bk_plain.jpg").apply { writeBytes(scanBytes) }

        db.noteDao().insertAll(
            listOf(
                NoteEntity(
                    id = noteId,
                    folderId = "notas",
                    title = "Backup Scan Cifrado",
                    body = "Confidencial",
                    updatedAt = "2026-12-18T11:00:00Z",
                    timeFormatted = "11:00",
                    dateCategory = "Hoje",
                    hasScan = true,
                    scanDataUrl = plainFile.absolutePath
                )
            )
        )
        assertTrue(repository.protectNoteWithPasswordV1(noteId, notePass.toCharArray(), null) is NoteLockUpdateOutcome.Success)
        val lockedEntity = db.noteDao().getById(noteId)!!
        val originalEncFile = File(lockedEntity.encryptedScanPath!!)
        assertTrue(ProtectedScanStorage.isEncryptedScanFile(context, originalEncFile.absolutePath))

        // Exportar backup criptografado sem desbloquear a nota
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(lockedEntity),
            profile = UserProfile(),
            password = backupPass.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json
        assertTrue(originalEncFile.delete())

        val backupFile = File(context.cacheDir, "a2_enc_scan_backup.json").apply { writeText(encryptedJson, Charsets.UTF_8) }
        val parsedRes = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(backupFile), backupPass.toCharArray())
        assertTrue("Expected parse success but was $parsedRes", parsedRes is BackupParseResult.Success)
        val parsed = (parsedRes as BackupParseResult.Success).data

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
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
            assertEquals(1, added)
            val restored = freshDb.noteDao().getById(noteId)!!
            assertTrue(ProtectedScanStorage.isEncryptedScanFile(context, restored.encryptedScanPath))

            val unlocked = freshRepo.unlockAndMigrateNote(noteId, notePass)
            assertTrue(unlocked is NoteUnlockOutcome.Success)
            val url = (unlocked as NoteUnlockOutcome.Success).unlockedNote.scanDataUrl!!
            assertEquals(scanSha, sha256(Base64.getDecoder().decode(url.substringAfter(','))))
            assertNotNull(ImageUtils.decodeSampledBitmap(url, 800))
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `B6 InNoteSearch finds hits in title, body, checklist, table headers and cells and highlights non-mutating`() {
        val note = Note(
            id = "b6-note",
            folderId = "notas",
            title = "Projeto Cafe",
            body = "Comprar cafe hoje e testar CAFE novamente.",
            updatedAt = "2026-12-18T12:00:00Z",
            timeFormatted = "12:00",
            dateCategory = "Hoje",
            checklist = listOf(
                ChecklistItem(id = "c1", text = "Moer cafe", checked = false),
                ChecklistItem(id = "c2", text = "Agua quente", checked = false)
            ),
            tables = listOf(
                TableData(
                    id = "t1",
                    headers = listOf("Item Cafe", "Preco"),
                    rows = listOf(listOf("Expresso", "Cafezinho 5 reais"))
                )
            )
        )

        val matches = InNoteSearch.findMatches(note, "cafe")
        assertEquals(6, matches.size)
        assertTrue(matches[0] is InNoteSearchMatch.Title)
        assertTrue(matches[1] is InNoteSearchMatch.Body)
        assertTrue(matches[2] is InNoteSearchMatch.Body)
        assertTrue(matches[3] is InNoteSearchMatch.Checklist)
        assertEquals("c1", (matches[3] as InNoteSearchMatch.Checklist).itemId)
        assertTrue(matches[4] is InNoteSearchMatch.TableHeader)
        assertTrue(matches[5] is InNoteSearchMatch.TableCell)

        // Respeita limite maxMatches
        assertEquals(2, InNoteSearch.findMatches(note, "cafe", maxMatches = 2).size)

        // Realce visual não altera o texto original
        val src = AnnotatedString(note.body)
        val bodyRanges = matches.filterIsInstance<InNoteSearchMatch.Body>().map { it.globalStart until it.globalEnd }
        val highlighted = InNoteSearch.applyHighlights(
            source = src,
            ranges = bodyRanges,
            activeRange = bodyRanges.first(),
            highlightColor = androidx.compose.ui.graphics.Color.Yellow.copy(alpha = 0.25f),
            activeHighlightColor = androidx.compose.ui.graphics.Color.Yellow.copy(alpha = 0.6f)
        )
        assertEquals(src.text, highlighted.text)
        assertEquals(2, highlighted.spanStyles.size)
    }

    @Test
    fun `B9 ApplePromptDialog renders loading spinner, blocks double submit, and shows errorMessage`() {
        var confirmCalls = 0
        val isLoading = mutableStateOf(false)
        val errorMessage = mutableStateOf<String?>(null)

        composeRule.setContent {
            AnoteVoceTheme {
                ApplePromptDialog(
                    title = "Backup criptografado",
                    subtitle = "Digite a senha",
                    initialValue = "abc123",
                    confirmText = "Desbloquear",
                    cancelText = "Cancelar",
                    isPassword = true,
                    isLoading = isLoading.value,
                    errorMessage = errorMessage.value,
                    onConfirm = { confirmCalls++ },
                    onCancel = {}
                )
            }
        }

        // Estado de erro visível
        composeRule.runOnIdle { errorMessage.value = "Senha incorreta." }
        composeRule.onNodeWithTag("prompt_dialog_error").assertIsDisplayed()
        composeRule.onNodeWithText("Senha incorreta.").assertIsDisplayed()

        // Estado de loading exibe spinner e bloqueia clique duplo
        composeRule.runOnIdle { isLoading.value = true }
        composeRule.onNodeWithTag("prompt_dialog_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("prompt_dialog_ok").performClick()
        assertEquals(0, confirmCalls)
    }

    @Test
    fun `TableEditorCard isolated cells preserve sibling values and emit typing vs discrete history kinds`() {
        val tableState = mutableStateOf(
            TableData(
                id = "tbl-opt",
                headers = listOf("ColA", "ColB"),
                rows = listOf(listOf("Val1", "Val2"))
            )
        )
        val kinds = mutableListOf<String>()

        composeRule.setContent {
            AnoteVoceTheme {
                TableEditorCard(
                    table = tableState.value,
                    onChange = { updated, kind ->
                        tableState.value = updated
                        kinds.add(kind)
                    },
                    onRemove = {}
                )
            }
        }

        composeRule.onNodeWithTag("table_cell_input_0_0").performTextInput("X")
        composeRule.waitForIdle()
        assertTrue(tableState.value.rows[0][0].contains("X"))
        assertEquals("Val2", tableState.value.rows[0][1])
        assertEquals("typing", if (kinds.last() == "table_typing") "typing" else kinds.last())

        composeRule.onNodeWithTag("table_add_row").performClick()
        composeRule.waitForIdle()
        assertEquals(2, tableState.value.rows.size)
        assertEquals("discrete", kinds.last())

        composeRule.onNodeWithTag("table_add_col").performClick()
        composeRule.waitForIdle()
        assertEquals(3, tableState.value.headers.size)
        assertEquals("discrete", kinds.last())
        composeRule.onNodeWithTag("table_cell_input_0_1").assertTextContains("Val2")
    }
}
