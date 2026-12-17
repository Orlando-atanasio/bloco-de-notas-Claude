package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.room.MultiInstanceInvalidationService
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.NoteFormat
import com.example.data.model.TableData
import com.example.data.repository.NotesRepository
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.CryptoConfig
import com.example.utils.CryptoException
import com.example.utils.CryptoManager
import com.example.utils.LockUtils
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteProtectionError
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ProtectedNotePayloadV1
import com.example.utils.ProtectedNoteSaveOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa2B3ProtectedEditingTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: NotesPreferences
    private lateinit var vault: NoteSessionVault
    private lateinit var repository: NotesRepository

    @OptIn(androidx.room.ExperimentalRoomApi::class)
    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val invalidationService = Robolectric.buildService(MultiInstanceInvalidationService::class.java).create().get()
        val invalidationIntent = Intent(context, MultiInstanceInvalidationService::class.java)
        val invalidationBinder = invalidationService.onBind(invalidationIntent)
        val invalidationComponent = ComponentName(context, MultiInstanceInvalidationService::class.java)
        Shadows.shadowOf(context as Application)
            .setComponentNameAndServiceForBindService(invalidationComponent, invalidationBinder)
        context.deleteDatabase("anote_voce.db")
        context.deleteDatabase("etapa2b3_wal_race.db")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = NotesPreferences(context)
        vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        repository = NotesRepository(
            context = context,
            db = db,
            prefs = prefs,
            sessionVault = vault,
            kdfIterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
        )
        runBlocking {
            db.folderDao().insertAll(
                listOf(
                    FolderEntity(id = "all", name = "Todas no Meu Phone", isSystemRoot = true, sortOrder = 0),
                    FolderEntity(id = "notas", name = "Notas", sortOrder = 1),
                    FolderEntity(id = "cofre", name = "Cofre", sortOrder = 2)
                )
            )
        }
    }

    @After
    fun tearDown() {
        runCatching { vault.close() }
        runCatching { db.close() }
        File(context.filesDir, "media").deleteRecursively()
        File(context.cacheDir, "shared_files").deleteRecursively()
        context.deleteDatabase("anote_voce.db")
        context.deleteDatabase("etapa2b3_wal_race.db")
    }

    private fun seedLegacyRichLockedEntity(
        id: String,
        folderId: String = "notas",
        password: String = "SenhaForte!2026",
        title: String = "Título Confidencial",
        body: String = "Corpo secreto inicial",
        subtitle: String? = "Subtítulo confidencial",
        passwordHint: String? = "Dica ultra secreta",
        checklistJson: String? = """[{"id":"chk1","text":"Revisar contrato","checked":true}]""",
        tableJson: String? = """[{"id":"tbl_1","headers":["Col1","Col2"],"rows":[["A1","B1"]],"position":5,"beforeChecklist":true},{"id":"tbl_2","headers":["Extra"],"rows":[["E1"]],"position":10}]""",
        formatJson: String? = """{"hierarchy":"heading","bold":true,"italic":true,"underline":false,"strikethrough":true,"checklistPosition":3,"tablePosition":5,"tableBeforeChecklist":true}""",
        bodySpansJson: String? = """[{"text":"Corpo secreto inicial","color":"#DC2626","bg":"#FEF08A","bold":true,"italic":false,"underline":true,"strikethrough":false}]""",
        pageBackground: String? = "grid",
        pageColor: String? = "#E0F2FE",
        hasScan: Boolean = true,
        scanDataUrl: String? = "/data/user/0/com.example/files/media/scan/doc_01.jpg",
        drawingDataUrl: String? = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
        isPinned: Boolean = true
    ): NoteEntity {
        val salt = LockUtils.generateSalt()
        val hash = LockUtils.hashPassword(password, salt)
        val entity = NoteEntity(
            id = id,
            folderId = folderId,
            title = title,
            body = body,
            updatedAt = "2026-12-08T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            isPinned = isPinned,
            isLocked = true,
            lockSalt = salt,
            lockHash = hash,
            passwordHint = passwordHint,
            checklistJson = checklistJson,
            tableJson = tableJson,
            subtitle = subtitle,
            hasScan = hasScan,
            scanDataUrl = scanDataUrl,
            drawingDataUrl = drawingDataUrl,
            formatJson = formatJson,
            bodySpansJson = bodySpansJson,
            pageBackground = pageBackground,
            pageColor = pageColor,
            cryptoVersion = 0
        )
        runBlocking { db.noteDao().upsert(entity) }
        return entity
    }

    private fun assertZeroCleartextInV1Entity(entity: NoteEntity) {
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, entity.cryptoVersion)
        assertTrue(entity.isLocked)
        assertNotNull(entity.encryptedEnvelopeJson)
        assertNull(entity.lockSalt)
        assertNull(entity.lockHash)
        assertNull(entity.passwordHint)
        assertEquals("", entity.title)
        assertEquals("", entity.body)
        assertNull(entity.subtitle)
        assertNull(entity.checklistJson)
        assertNull(entity.tableJson)
        assertNull(entity.formatJson)
        assertNull(entity.bodySpansJson)
        assertNull(entity.pageBackground)
        assertNull(entity.pageColor)
        assertNull(entity.scanDataUrl)
        assertNull(entity.drawingDataUrl)
    }

    private fun waitUntilMainLooperIdle(timeoutMs: Long = 12_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // -------------------------------------------------------------------------
    // A. Edição e persistência cifrada
    // -------------------------------------------------------------------------

    @Test
    fun `A1_edit unlocked V1 note rotates nonce ciphertext and tag preserves wrapped DEK leaks zero cleartext and recovers on reopen`() = runBlocking {
        val noteId = "a1-v1-edit"
        val pass = "SenhaForte!A1"
        seedLegacyRichLockedEntity(id = noteId, password = pass)

        val unlock1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertTrue(unlock1.migratedFromLegacy)
        assertTrue(unlock1.sessionGeneration > 0L)

        val entityBefore = db.noteDao().getById(noteId)!!
        assertZeroCleartextInV1Entity(entityBefore)
        val envBefore = CryptoManager.parseEncryptedNoteEnvelopeJson(entityBefore.encryptedEnvelopeJson!!)

        val saveOutcome = repository.editProtectedNoteV1(
            noteId = noteId,
            expectedSessionGeneration = unlock1.sessionGeneration
        ) { cur ->
            cur.copy(
                title = "Título Atualizado 2B.3",
                body = "Conteúdo sigiloso editado pós-desbloqueio"
            )
        }
        assertTrue(saveOutcome is ProtectedNoteSaveOutcome.Success)
        val savedSuccess = saveOutcome as ProtectedNoteSaveOutcome.Success
        assertEquals("Título Atualizado 2B.3", savedSuccess.savedNote.title)
        assertEquals("Conteúdo sigiloso editado pós-desbloqueio", savedSuccess.savedNote.body)

        val entityAfter = db.noteDao().getById(noteId)!!
        assertZeroCleartextInV1Entity(entityAfter)
        val rawEnvAfter = entityAfter.encryptedEnvelopeJson!!
        assertFalse(rawEnvAfter.contains("Título Atualizado 2B.3"))
        assertFalse(rawEnvAfter.contains("Conteúdo sigiloso editado pós-desbloqueio"))
        assertFalse(rawEnvAfter.contains("Dica ultra secreta"))

        val envAfter = CryptoManager.parseEncryptedNoteEnvelopeJson(rawEnvAfter)
        // Novo nonce GCM, novo ciphertext e nova tag
        assertNotEquals(envBefore.nonceBase64, envAfter.nonceBase64)
        assertNotEquals(envBefore.ciphertextBase64, envAfter.ciphertextBase64)
        assertNotEquals(envBefore.authTagBase64, envAfter.authTagBase64)
        // Metadados da DEK protegida e KDF preservados integralmente
        assertEquals(envBefore.cryptoVersion, envAfter.cryptoVersion)
        assertEquals(envBefore.payloadSchemaVersion, envAfter.payloadSchemaVersion)
        assertEquals(envBefore.kdfId, envAfter.kdfId)
        assertEquals(envBefore.iterations, envAfter.iterations)
        assertEquals(envBefore.saltBase64, envAfter.saltBase64)
        assertEquals(envBefore.wrappedDekBase64, envAfter.wrappedDekBase64)
        assertEquals(envBefore.dekNonceBase64, envAfter.dekNonceBase64)
        assertEquals(envBefore.dekAuthTagBase64, envAfter.dekAuthTagBase64)

        // Bloqueia e confirma ocultação no domínio e no SQLite
        repository.lockNote(noteId)
        val closedDomain = repository.notesFlow.first().first { it.id == noteId }
        assertTrue(closedDomain.isV1ProtectedClosed)
        assertEquals("", closedDomain.title)
        assertEquals("", closedDomain.body)
        assertNull(closedDomain.passwordHint)
        assertFalse(vault.hasActiveSession(noteId))

        // Reabre com a senha original e confirma recuperação exata
        val unlock2 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertFalse(unlock2.migratedFromLegacy)
        assertEquals("Título Atualizado 2B.3", unlock2.unlockedNote.title)
        assertEquals("Conteúdo sigiloso editado pós-desbloqueio", unlock2.unlockedNote.body)
    }

    @Test
    fun `A2_multiple sequential edits generate distinct nonces and survive lock cycle`() = runBlocking {
        val noteId = "a2-multi-edit"
        val pass = "SenhaMulti!2026"
        seedLegacyLockedForTest(noteId, pass)

        val unlock = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val nonces = mutableSetOf<String>()
        nonces.add(
            CryptoManager.parseEncryptedNoteEnvelopeJson(
                db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
            ).nonceBase64
        )

        repeat(4) { step ->
            val outcome = repository.editProtectedNoteV1(
                noteId = noteId,
                expectedSessionGeneration = unlock.sessionGeneration
            ) { current ->
                current.copy(
                    title = "Versão $step",
                    body = "Texto etapa $step"
                )
            }
            assertTrue(outcome is ProtectedNoteSaveOutcome.Success)
            val env = CryptoManager.parseEncryptedNoteEnvelopeJson(
                db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
            )
            assertTrue("Nonce repetido no passo $step", nonces.add(env.nonceBase64))
            assertZeroCleartextInV1Entity(db.noteDao().getById(noteId)!!)
        }

        repository.lockAllNotes()
        val reopened = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertEquals("Versão 3", reopened.unlockedNote.title)
        assertEquals("Texto etapa 3", reopened.unlockedNote.body)
    }

    private fun seedLegacyLockedForTest(id: String, pass: String): NoteEntity =
        seedLegacyRichLockedEntity(id = id, password = pass)

    // -------------------------------------------------------------------------
    // B. Preservação integral do payload (campos ricos, anexo de scan e remoção)
    // -------------------------------------------------------------------------

    @Test
    fun `B1_partial edit preserves subtitle hint checklist tables format spans colors drawing and scan attachment`() = runBlocking {
        val noteId = "b1-preserve"
        val pass = "SenhaRica!2026"
        val expectedScanPath = "/data/user/0/com.example/files/media/scan/scan_b1.jpg"
        val expectedDrawing = "data:image/png;base64,AAAA_B1_DRAWING"
        seedLegacyRichLockedEntity(
            id = noteId,
            password = pass,
            scanDataUrl = expectedScanPath,
            drawingDataUrl = expectedDrawing
        )

        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        // Edição parcial altera apenas o título
        val editRes = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) { cur ->
            cur.copy(title = "Apenas Título Alterado")
        }
        assertTrue(editRes is ProtectedNoteSaveOutcome.Success)
        assertZeroCleartextInV1Entity(db.noteDao().getById(noteId)!!)

        repository.lockNote(noteId)
        val u2 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val note = u2.unlockedNote
        assertEquals("Apenas Título Alterado", note.title)
        assertEquals("Corpo secreto inicial", note.body)
        assertEquals("Subtítulo confidencial", note.subtitle)
        assertEquals("Dica ultra secreta", note.passwordHint)
        assertEquals("grid", note.pageBackground)
        assertEquals("#E0F2FE", note.pageColor)
        assertEquals(expectedDrawing, note.drawingDataUrl)
        assertTrue(note.hasScan)
        assertEquals(expectedScanPath, note.scanDataUrl)
        assertEquals(1, note.checklist?.size)
        assertEquals("Revisar contrato", note.checklist?.first()?.text)
        assertEquals(true, note.checklist?.first()?.checked)
        assertEquals(2, note.resolvedTables().size)
        assertEquals("tbl_1", note.resolvedTables()[0].id)
        assertEquals("tbl_2", note.resolvedTables()[1].id)
        assertEquals("heading", note.format?.hierarchy)
        assertEquals(true, note.format?.bold)
        assertEquals(true, note.format?.strikethrough)
        assertEquals("#DC2626", note.bodySpans?.firstOrNull()?.color)
    }

    @Test
    fun `B2_editing rich fields and scan attachment persists encrypted and restores intact on lock removal`() = runBlocking {
        val noteId = "b2-rich-scan"
        val pass = "SenhaScan!2026"
        seedLegacyRichLockedEntity(
            id = noteId,
            password = pass,
            hasScan = false,
            scanDataUrl = null
        )

        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val newChecklist = listOf(
            ChecklistItem("c1", "Passo 1", true),
            ChecklistItem("c2", "Passo 2", false)
        )
        val newTables = listOf(
            TableData(headers = listOf("Item", "Valor"), rows = listOf(listOf("Item X", "99")), id = "t_new", position = 0)
        )
        val newSpans = listOf(
            BodySpan(text = "Texto rico novo", color = "#2563EB", bg = "#DBEAFE", bold = true, italic = true)
        )
        val newFormat = NoteFormat(hierarchy = "subheading", bold = true, italic = true, checklistPosition = 4, tablePosition = 0)
        val scanPath = "/data/user/0/com.example/files/media/scan/scan_novo.jpg"

        val attachRes = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) { cur ->
            cur.copy(
                subtitle = "Subtítulo Novo",
                body = "Texto rico novo",
                checklist = newChecklist,
                table = newTables.first(),
                tables = newTables,
                format = newFormat,
                bodySpans = newSpans,
                pageBackground = "dots",
                pageColor = "#DCFCE7",
                hasScan = true,
                scanDataUrl = scanPath
            )
        }
        assertTrue(attachRes is ProtectedNoteSaveOutcome.Success)
        val entityWithScan = db.noteDao().getById(noteId)!!
        assertZeroCleartextInV1Entity(entityWithScan)
        assertTrue(entityWithScan.hasScan)
        assertNull(entityWithScan.scanDataUrl)

        // Agora remove o scan em nova edição protegida
        val removeScanRes = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) { cur ->
            cur.copy(hasScan = false, scanDataUrl = null)
        }
        assertTrue(removeScanRes is ProtectedNoteSaveOutcome.Success)
        val entityNoScan = db.noteDao().getById(noteId)!!
        assertFalse(entityNoScan.hasScan)
        assertZeroCleartextInV1Entity(entityNoScan)

        // Bloqueia e reanexa scan via novo desbloqueio, depois remove senha para validar restauração completa
        repository.lockAllNotes()
        val u2 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertFalse(u2.unlockedNote.hasScan)
        assertNull(u2.unlockedNote.scanDataUrl)

        val reattach = repository.editProtectedNoteV1(noteId, u2.sessionGeneration) { cur ->
            cur.copy(hasScan = true, scanDataUrl = scanPath)
        }
        assertTrue(reattach is ProtectedNoteSaveOutcome.Success)

        val removal = repository.verifyAndRemoveNoteLockWithOutcome(noteId, pass)
        assertTrue(removal is NoteLockRemovalOutcome.Success)
        val restored = (removal as NoteLockRemovalOutcome.Success).unlockedNote
        assertFalse(restored.isLocked)
        assertEquals(0, restored.cryptoVersion)
        assertEquals("Subtítulo Novo", restored.subtitle)
        assertEquals("Texto rico novo", restored.body)
        assertEquals("Dica ultra secreta", restored.passwordHint)
        assertEquals(2, restored.checklist?.size)
        assertEquals("t_new", restored.resolvedTables().firstOrNull()?.id)
        assertEquals("dots", restored.pageBackground)
        assertEquals("#DCFCE7", restored.pageColor)
        assertEquals("#2563EB", restored.bodySpans?.firstOrNull()?.color)
        assertTrue(restored.hasScan)
        assertEquals(scanPath, restored.scanDataUrl)
    }

    // -------------------------------------------------------------------------
    // C. Integridade criptográfica
    // -------------------------------------------------------------------------

    @Test
    fun `C1_edited envelope decrypts directly rejects tampered ciphertext tag wrong password and wrong noteId AAD`() = runBlocking {
        val noteId = "c1-crypto-integrity"
        val pass = "SenhaCripto!C1"
        seedLegacyRichLockedEntity(id = noteId, password = pass)

        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val saveRes = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) {
            it.copy(title = "Validado C1", body = "Payload autenticado")
        }
        assertTrue(saveRes is ProtectedNoteSaveOutcome.Success)

        val entity = db.noteDao().getById(noteId)!!
        val envJson = entity.encryptedEnvelopeJson!!
        val parsed = CryptoManager.parseEncryptedNoteEnvelopeJson(envJson)

        // 1. Decifragem direta com CryptoManager usando senha correta
        val dek = CryptoManager.unwrapDekWithPassword(noteId, parsed.toProtectedDekEnvelope(), pass)
        try {
            val decryptedJson = CryptoManager.decryptTextWithDek(
                noteId = noteId,
                dek = dek,
                ciphertext = parsed.toContentCiphertext(),
                cryptoVersion = parsed.cryptoVersion,
                payloadSchemaVersion = parsed.payloadSchemaVersion
            )
            val payload = NoteProtectionCoordinator.parsePayloadJsonStrict(decryptedJson)
            assertEquals("Validado C1", payload.title)
            assertEquals("Payload autenticado", payload.body)

            // 2. Tag adulterada deve falhar na autenticação
            val tagBytes = java.util.Base64.getDecoder().decode(parsed.authTagBase64)
            tagBytes[0] = (tagBytes[0].toInt() xor 0xFF).toByte()
            val tamperedTagEnv = parsed.copy(authTagBase64 = java.util.Base64.getEncoder().encodeToString(tagBytes))
            try {
                CryptoManager.decryptTextWithDek(
                    noteId = noteId,
                    dek = dek,
                    ciphertext = tamperedTagEnv.toContentCiphertext()
                )
                fail("Tag adulterada deveria falhar na decifragem")
            } catch (_: CryptoException.InvalidPasswordOrCorruptedDataException) {
                // Esperado
            }

            // 3. Ciphertext adulterado deve falhar na autenticação
            val ctBytes = java.util.Base64.getDecoder().decode(parsed.ciphertextBase64)
            ctBytes[0] = (ctBytes[0].toInt() xor 0x0F).toByte()
            val tamperedCtEnv = parsed.copy(ciphertextBase64 = java.util.Base64.getEncoder().encodeToString(ctBytes))
            try {
                CryptoManager.decryptTextWithDek(
                    noteId = noteId,
                    dek = dek,
                    ciphertext = tamperedCtEnv.toContentCiphertext()
                )
                fail("Ciphertext adulterado deveria falhar")
            } catch (_: CryptoException.InvalidPasswordOrCorruptedDataException) {
                // Esperado
            }
        } finally {
            CryptoManager.wipe(dek)
        }

        // 4. Senha errada e transferência do envelope para outro noteId (AAD mismatch) devem falhar no repositório
        repository.lockAllNotes()
        assertEquals(
            NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed),
            repository.unlockAndMigrateNote(noteId, "SenhaIncorreta")
        )

        val foreignId = "c1-foreign-note"
        db.noteDao().upsert(entity.copy(id = foreignId))
        assertEquals(
            NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed),
            repository.unlockAndMigrateNote(foreignId, pass)
        )

        // Corrupção persistida no banco é rejeitada ao tentar reabrir
        db.noteDao().upsert(entity.copy(encryptedEnvelopeJson = CryptoManager.toJson(parsed.copy(authTagBase64 = parsed.dekAuthTagBase64))))
        val corruptedReopen = repository.unlockAndMigrateNote(noteId, pass)
        assertTrue(corruptedReopen is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.AuthenticationFailed, (corruptedReopen as NoteUnlockOutcome.Failure).error)
    }

    @Test
    fun `C2_oversized payload fails cleanly without mutating envelope or downgrading cryptoVersion`() = runBlocking {
        val noteId = "c2-oversize"
        val pass = "SenhaLimite!C2"
        seedLegacyRichLockedEntity(id = noteId, password = pass)

        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val envBefore = db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!

        // Valida limite direto no coordinator
        val dek = CryptoManager.unwrapDekWithPassword(
            noteId,
            CryptoManager.parseEncryptedNoteEnvelopeJson(envBefore).toProtectedDekEnvelope(),
            pass
        )
        try {
            val oversizedPayload = ProtectedNotePayloadV1(
                title = "Grande",
                body = "X".repeat(2048)
            )
            try {
                NoteProtectionCoordinator.reencryptEnvelopeWithSessionDek(
                    noteId = noteId,
                    existingEnvelopeJson = envBefore,
                    updatedPayload = oversizedPayload,
                    dek = dek,
                    maxPayloadBytes = 512
                )
                fail("Payload acima do limite deveria lançar PayloadTooLarge")
            } catch (ex: com.example.utils.NoteProtectionFailureException) {
                assertEquals(NoteProtectionError.PayloadTooLarge, ex.error)
            }
        } finally {
            CryptoManager.wipe(dek)
        }

        // Também testa via repositório com payload > MAX_PROTECTED_PAYLOAD_BYTES
        val hugeBody = "A".repeat(NoteProtectionCoordinator.MAX_PROTECTED_PAYLOAD_BYTES + 1024)
        val repoOutcome = repository.editProtectedNoteV1(
            noteId = noteId,
            expectedSessionGeneration = u1.sessionGeneration
        ) { cur ->
            cur.copy(body = hugeBody)
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PayloadTooLarge), repoOutcome)

        val entityAfter = db.noteDao().getById(noteId)!!
        assertEquals(envBefore, entityAfter.encryptedEnvelopeJson)
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, entityAfter.cryptoVersion)
        assertTrue(entityAfter.isLocked)
        assertZeroCleartextInV1Entity(entityAfter)
        // Sessão permanece intacta para edições válidas subsequentes
        assertTrue(repository.isSessionActiveForNote(noteId))
        val validRetry = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) {
            it.copy(body = "Tamanho normal")
        }
        assertTrue(validRetry is ProtectedNoteSaveOutcome.Success)
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, db.noteDao().getById(noteId)!!.cryptoVersion)
    }

    // -------------------------------------------------------------------------
    // D. Segurança de sessão e gerações
    // -------------------------------------------------------------------------

    @Test
    fun `D1_save enforces active session generation vault close lockNote lockAllNotes and cross-note isolation`() = runBlocking {
        val noteA = "d1-note-a"
        val noteB = "d1-note-b"
        val passA = "PassA!2026"
        val passB = "PassB!2026"
        seedLegacyRichLockedEntity(id = noteA, password = passA, title = "Nota A")
        seedLegacyRichLockedEntity(id = noteB, password = passB, title = "Nota B")

        // Nota A desbloqueada, Nota B fechada -> tentar salvar Nota B deve falhar com SessionClosed
        val uA1 = repository.unlockAndMigrateNote(noteA, passA) as NoteUnlockOutcome.Success
        val saveBWhileLocked = repository.editProtectedNoteV1(
            noteId = noteB,
            expectedSessionGeneration = uA1.sessionGeneration
        ) {
            it.copy(title = "Invasão Nota B")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), saveBWhileLocked)

        // Desbloqueia Nota B e tenta salvar Nota B usando geração da Nota A -> SessionClosed
        val uB = repository.unlockAndMigrateNote(noteB, passB) as NoteUnlockOutcome.Success
        assertNotEquals(uA1.sessionGeneration, uB.sessionGeneration)
        val crossGenAttempt = repository.editProtectedNoteV1(noteB, uA1.sessionGeneration) {
            it.copy(title = "Geração errada")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), crossGenAttempt)

        // Bloqueia e reabre Nota A -> geração obsoleta (uA1) falha com SessionClosed, nova geração (uA2) funciona
        repository.lockNote(noteA)
        val saveAfterLockNote = repository.editProtectedNoteV1(noteA, uA1.sessionGeneration) {
            it.copy(title = "Após lockNote")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), saveAfterLockNote)

        val uA2 = repository.unlockAndMigrateNote(noteA, passA) as NoteUnlockOutcome.Success
        assertTrue(uA2.sessionGeneration > uA1.sessionGeneration)
        val staleGenAfterReopen = repository.editProtectedNoteV1(noteA, uA1.sessionGeneration) {
            it.copy(title = "Sessão antiga A1")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), staleGenAfterReopen)

        val currentGenOk = repository.editProtectedNoteV1(noteA, uA2.sessionGeneration) {
            it.copy(title = "Sessão atual A2")
        }
        assertTrue(currentGenOk is ProtectedNoteSaveOutcome.Success)

        // lockAllNotes invalida ambas
        repository.lockAllNotes()
        assertEquals(
            ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.editProtectedNoteV1(noteA, uA2.sessionGeneration) { it.copy(title = "X") }
        )
        assertEquals(
            ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.editProtectedNoteV1(noteB, uB.sessionGeneration) { it.copy(title = "Y") }
        )

        // closeSessionVault bloqueia definitivamente
        val uA3 = repository.unlockAndMigrateNote(noteA, passA) as NoteUnlockOutcome.Success
        repository.closeSessionVault()
        assertEquals(
            ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.editProtectedNoteV1(noteA, uA3.sessionGeneration) { it.copy(title = "Pós closeVault") }
        )
        assertFalse(vault.hasActiveSession(noteA))
    }

    @Test
    fun `D2_ViewModel rejects edit with obsolete sessionGeneration cleanly without overwriting persisted V1 data`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!
            vm.updateNoteTitle(noteId, "Original VM")
            vm.updateNoteBodyAndSpans(noteId, "Corpo VM", null)
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.title == "Original VM"
            }

            vm.lockNoteWithPassword(noteId, "SenhaVm!D2", "Dica")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            vm.openNote(vm.notes.value.first { it.id == noteId })
            vm.submitUnlockPendingNote("SenhaVm!D2")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.currentNote.value?.isUnlockedTemp == true
            }

            // Troca a geração da sessão diretamente no repositório sem atualizar activeV1SessionGenerations do VM,
            // simulando edição pendente com sessão obsoleta.
            val repo = vm.getRepositoryForTest()
            val gen1 = repo.getCurrentSessionGenerationForTest(noteId)
            assertNotNull(gen1)
            runBlocking {
                repo.lockNote(noteId)
                val reopened = repo.unlockAndMigrateNote(noteId, "SenhaVm!D2") as NoteUnlockOutcome.Success
                assertTrue(reopened.sessionGeneration > gen1!!)
            }

            vm.updateNoteTitle(noteId, "Edição Obsoleta Rejeitada")
            waitUntilMainLooperIdle(10_000) {
                vm.viewMode.value == ViewMode.NOTES_LIST && vm.toastMessage.value != null
            }

            assertEquals(
                "A sessão protegida foi encerrada ou a nota foi atualizada em outra operação. Desbloqueie novamente antes de editar.",
                vm.toastMessage.value
            )
            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
            assertNull(vm.currentNote.value)
            assertFalse(vm.hasBodyHistoryForTest())

            val persisted = runBlocking { repo.getNoteById(noteId)!! }
            assertEquals("Original VM", persisted.title)
        } finally {
            vm.clearForTest()
        }
    }

    // -------------------------------------------------------------------------
    // E. Concorrência e atomicidade
    // -------------------------------------------------------------------------

    @Test
    fun `E1_barrier race edit vs lockNote and lockAllNotes never commits or leaks active payload after lock`() = runBlocking {
        val noteId = "e1-edit-lock"
        val pass = "PassE1!Lock"
        seedLegacyRichLockedEntity(id = noteId, password = pass, title = "Inicial E1")

        // Cenário 1: lockNote dispara antes da cifragem com DEK
        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val env1 = db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
        val beforeEncryptLatch = CountDownLatch(1)
        val resumeEncrypt = CompletableDeferred<Unit>()
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = { id ->
            if (id == noteId) {
                beforeEncryptLatch.countDown()
                resumeEncrypt.await()
            }
        }

        val outcome1 = coroutineScope {
            val saveJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(noteId, u1.sessionGeneration) { it.copy(title = "Race Lock 1") }
            }
            assertTrue(beforeEncryptLatch.await(5, TimeUnit.SECONDS))
            repository.lockNote(noteId)
            resumeEncrypt.complete(Unit)
            saveJob.await()
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), outcome1)
        assertEquals(env1, db.noteDao().getById(noteId)!!.encryptedEnvelopeJson)
        assertFalse(vault.hasActiveSession(noteId))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(noteId))

        // Cenário 2: lockAllNotes dispara dentro da transação antes da escrita -> rollback
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = null
        val u2 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val env2 = db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
        val insideTxLatch = CountDownLatch(1)
        repository.onInsideV1SaveTransactionBeforeWriteForTest = { id ->
            if (id == noteId) {
                insideTxLatch.countDown()
                repository.lockAllNotes()
            }
        }
        val outcome2 = repository.editProtectedNoteV1(noteId, u2.sessionGeneration) { it.copy(title = "Race Lock 2") }
        assertTrue(insideTxLatch.await(5, TimeUnit.SECONDS))
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), outcome2)
        assertEquals(env2, db.noteDao().getById(noteId)!!.encryptedEnvelopeJson)
        assertFalse(vault.hasActiveSession(noteId))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(noteId))

        // Cenário 3: lockNote após commit, antes de atualizar cache em memória -> cache não ressuscita sessão fechada
        repository.onInsideV1SaveTransactionBeforeWriteForTest = null
        val u3 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        repository.onAfterV1SaveCommitBeforeCacheUpdateForTest = { id ->
            if (id == noteId) {
                repository.lockNote(id)
            }
        }
        val outcome3 = repository.editProtectedNoteV1(noteId, u3.sessionGeneration) { it.copy(title = "Post Commit Lock") }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), outcome3)
        assertFalse(vault.hasActiveSession(noteId))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(noteId))
    }

    @Test
    fun `E2_barrier race edit vs softDeleteNote and purgeNote never resurrects purged note or leaves active session`() = runBlocking {
        // Parte 1: Edit pausado antes da transação + softDeleteNote concorrente -> edit aplica sem ressuscitar deletedAt ou softDelete preserva
        val softId = "e2-soft-del"
        val pass = "PassE2!Del"
        seedLegacyRichLockedEntity(id = softId, password = pass, title = "E2 Soft")
        val uSoft = repository.unlockAndMigrateNote(softId, pass) as NoteUnlockOutcome.Success
        val afterEncryptLatch = CountDownLatch(1)
        val allowTx = CompletableDeferred<Unit>()
        repository.onAfterV1EncryptBeforeTransactionForTest = { id ->
            if (id == softId) {
                afterEncryptLatch.countDown()
                allowTx.await()
            }
        }

        val softRes = coroutineScope {
            val editJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(softId, uSoft.sessionGeneration) { it.copy(title = "Editado E2") }
            }
            assertTrue(afterEncryptLatch.await(5, TimeUnit.SECONDS))
            val delJob = async(Dispatchers.IO) {
                repository.softDeleteNote(softId)
            }
            // Dá pequeno intervalo para delJob enfileirar no noteMutex(softId) e libera editJob
            Thread.sleep(50)
            allowTx.complete(Unit)
            val e = editJob.await()
            delJob.await()
            e
        }
        assertTrue(softRes is ProtectedNoteSaveOutcome.Success)
        val softEntity = db.noteDao().getById(softId)!!
        assertNotNull(softEntity.deletedAt)
        assertZeroCleartextInV1Entity(softEntity)

        // Parte 2: Edit pausado antes da transação vs purgeNote (e após purgeNote)
        val purgeId = "e2-purge"
        seedLegacyRichLockedEntity(id = purgeId, password = pass, title = "E2 Purge")
        val uPurge = repository.unlockAndMigrateNote(purgeId, pass) as NoteUnlockOutcome.Success
        val purgeLatch = CountDownLatch(1)
        val allowPurgeTx = CompletableDeferred<Unit>()
        repository.onAfterV1EncryptBeforeTransactionForTest = { id ->
            if (id == purgeId) {
                purgeLatch.countDown()
                allowPurgeTx.await()
            }
        }
        val purgeOutcome = coroutineScope {
            val editJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(purgeId, uPurge.sessionGeneration) { it.copy(title = "Nunca Ressuscitada") }
            }
            assertTrue(purgeLatch.await(5, TimeUnit.SECONDS))
            val purgeJob = async(Dispatchers.IO) {
                repository.purgeNote(purgeId)
            }
            Thread.sleep(50)
            allowPurgeTx.complete(Unit)
            val e = editJob.await()
            purgeJob.await()
            e
        }
        assertTrue(purgeOutcome is ProtectedNoteSaveOutcome.Success)
        // purgeNote rodou em seguida sob mutex e excluiu definitivamente a nota + sessão
        assertNull(db.noteDao().getById(purgeId))
        assertFalse(vault.hasActiveSession(purgeId))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(purgeId))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(purgeId))

        // Qualquer edição após purgeNote falha sem recriar linha em SQLite
        repository.onAfterV1EncryptBeforeTransactionForTest = null
        val staleSave = repository.editProtectedNoteV1(purgeId, uPurge.sessionGeneration) {
            it.copy(title = "Fantasma")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed), staleSave)
        assertNull(db.noteDao().getById(purgeId))
    }

    @Test
    fun `E3_barrier race edit vs verifyAndRemoveNoteLockWithOutcome yields single consistent outcome`() = runBlocking {
        // Caso 1: edit detém mutex primeiro; verifyAndRemove espera no mutex -> edit salva, remoção vê novo envelope ou requer nova leitura; estado final consistente
        val id1 = "e3-edit-then-remove"
        val pass = "PassE3!Mix"
        seedLegacyRichLockedEntity(id1, password = pass, title = "Original E3")
        val u1 = repository.unlockAndMigrateNote(id1, pass) as NoteUnlockOutcome.Success

        val prepLatch = CountDownLatch(1)
        val releaseEdit = CompletableDeferred<Unit>()
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = { id ->
            if (id == id1) {
                prepLatch.countDown()
                releaseEdit.await()
            }
        }
        val (editOut1, remOut1) = coroutineScope {
            val editJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(id1, u1.sessionGeneration) { it.copy(title = "Editado Antes da Remoção") }
            }
            assertTrue(prepLatch.await(5, TimeUnit.SECONDS))
            val remJob = async(Dispatchers.IO) {
                repository.verifyAndRemoveNoteLockWithOutcome(id1, pass)
            }
            Thread.sleep(50)
            releaseEdit.complete(Unit)
            editJob.await() to remJob.await()
        }
        assertTrue(editOut1 is ProtectedNoteSaveOutcome.Success)
        assertTrue(remOut1 is NoteLockRemovalOutcome.Success)
        val final1 = db.noteDao().getById(id1)!!
        assertFalse(final1.isLocked)
        assertEquals(0, final1.cryptoVersion)
        assertNull(final1.encryptedEnvelopeJson)
        assertEquals("Editado Antes da Remoção", final1.title)
        assertEquals("Dica ultra secreta", final1.passwordHint)

        // Caso 2: verifyAndRemove detém mutex antes da escrita; edição concorrente espera no mutex e falha limpo sem vazar ou corromper
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = null
        val id2 = "e3-remove-then-edit"
        seedLegacyRichLockedEntity(id2, password = pass, title = "Original E3-2")
        val u2 = repository.unlockAndMigrateNote(id2, pass) as NoteUnlockOutcome.Success

        val remLatch = CountDownLatch(1)
        val releaseRem = CompletableDeferred<Unit>()
        repository.onInsideVerifyAndRemoveBeforeWriteForTest = { id ->
            if (id == id2) {
                remLatch.countDown()
                runBlocking { releaseRem.await() }
            }
        }
        val (remOut2, concurrentEditOutcome) = coroutineScope {
            val remJob = async(Dispatchers.Default) {
                repository.verifyAndRemoveNoteLockWithOutcome(id2, pass)
            }
            assertTrue(remLatch.await(15, TimeUnit.SECONDS))
            val editJob = async(Dispatchers.IO) {
                repository.editProtectedNoteV1(id2, u2.sessionGeneration) {
                    it.copy(title = "Tentativa Pós-Remoção")
                }
            }
            Thread.sleep(50)
            releaseRem.complete(Unit)
            remJob.await() to editJob.await()
        }
        assertTrue(remOut2 is NoteLockRemovalOutcome.Success)
        assertTrue(
            concurrentEditOutcome == ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed) ||
                concurrentEditOutcome == ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed)
        )
        val final2 = db.noteDao().getById(id2)!!
        assertFalse(final2.isLocked)
        assertEquals(0, final2.cryptoVersion)
        assertNull(final2.encryptedEnvelopeJson)
        assertEquals("Original E3-2", final2.title)
    }

    @Test
    fun `E4_deterministic two-repository WAL sequence prevents silent lost update invalidates stale session and allows re-unlock merge`() = runBlocking {
        // Parte 1: Duas edições concorrentes independentes de campos distintos no mesmo repositório
        // usando editProtectedNoteV1 (sem perda de atualização).
        val id = "e4-concurrent-deltas"
        val pass = "PassE4!Race"
        seedLegacyRichLockedEntity(id, password = pass, title = "Título Inicial", body = "Corpo Inicial")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        val startGate = CountDownLatch(1)
        val (outTitle, outBody) = coroutineScope {
            val j1 = async(Dispatchers.Default) {
                startGate.await()
                repository.editProtectedNoteV1(id, u.sessionGeneration) { cur ->
                    cur.copy(title = "Título Concorrente")
                }
            }
            val j2 = async(Dispatchers.IO) {
                startGate.await()
                repository.editProtectedNoteV1(id, u.sessionGeneration) { cur ->
                    cur.copy(body = "Corpo Concorrente")
                }
            }
            startGate.countDown()
            j1.await() to j2.await()
        }
        assertTrue(outTitle is ProtectedNoteSaveOutcome.Success)
        assertTrue(outBody is ProtectedNoteSaveOutcome.Success)

        repository.lockAllNotes()
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("Título Concorrente", reopened.unlockedNote.title)
        assertEquals("Corpo Concorrente", reopened.unlockedNote.body)

        // Parte 2: Sequência determinística obrigatória com 2 repositórios e 2 cofres independentes em banco WAL
        context.deleteDatabase("etapa2b3_wal_race.db")
        val walDb = Room.databaseBuilder(context, AppDatabase::class.java, "etapa2b3_wal_race.db")
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .allowMainThreadQueries()
            .build()
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, walDb, prefs, vaultA)
        val repoB = NotesRepository(context, walDb, prefs, vaultB)
        try {
            walDb.folderDao().insertAll(
                listOf(
                    FolderEntity(id = "all", name = "Todas no Meu Phone", isSystemRoot = true, sortOrder = 0),
                    FolderEntity(id = "notas", name = "Notas", sortOrder = 1)
                )
            )
            // 1. Criar nota V0 protegida
            val walId = "e4-wal-deterministic"
            val salt = LockUtils.generateSalt()
            val hash = LockUtils.hashPassword(pass, salt)
            walDb.noteDao().upsert(
                NoteEntity(
                    id = walId,
                    folderId = "notas",
                    title = "Título WAL Inicial",
                    body = "Corpo WAL Inicial",
                    updatedAt = "2026-12-08T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    isPinned = false,
                    isLocked = true,
                    lockSalt = salt,
                    lockHash = hash,
                    passwordHint = "Dica WAL",
                    cryptoVersion = 0
                )
            )

            // 2-4. Desbloqueia em A (migra V0 -> V1)
            val uWalA = repoA.unlockAndMigrateNote(walId, pass) as NoteUnlockOutcome.Success
            assertTrue(uWalA.migratedFromLegacy)
            val envelopeAfterMigration = walDb.noteDao().getById(walId)!!.encryptedEnvelopeJson!!

            // 5-6. Desbloqueia em B e confirma mesma origem de envelope (fingerprint idêntico)
            val uWalB = repoB.unlockAndMigrateNote(walId, pass) as NoteUnlockOutcome.Success
            assertFalse(uWalB.migratedFromLegacy)
            val fpAInitial = repoA.getSessionEnvelopeFingerprintForTest(walId)
            val fpBInitial = repoB.getSessionEnvelopeFingerprintForTest(walId)
            assertNotNull(fpAInitial)
            assertEquals(fpAInitial, fpBInitial)

            // 7-9. Em A, altera somente o título e salva com sucesso; confirma novo envelope
            val saveA = repoA.editProtectedNoteV1(walId, uWalA.sessionGeneration) { cur ->
                cur.copy(title = "Título Editado Por A")
            }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)
            val envelopeAfterA = walDb.noteDao().getById(walId)!!.encryptedEnvelopeJson!!
            assertNotEquals(envelopeAfterMigration, envelopeAfterA)
            assertNotEquals(fpAInitial, repoA.getSessionEnvelopeFingerprintForTest(walId))

            // 10-16. Em B (sem novo desbloqueio), tenta alterar somente o corpo -> falha ConcurrentModification e invalida B
            val saveBStale = repoB.editProtectedNoteV1(walId, uWalB.sessionGeneration) { cur ->
                cur.copy(body = "Corpo Antigo Sobrescrito")
            }
            assertEquals(
                ProtectedNoteSaveOutcome.Failure(NoteProtectionError.ConcurrentModification),
                saveBStale
            )
            val entityAfterStaleB = walDb.noteDao().getById(walId)!!
            assertEquals(envelopeAfterA, entityAfterStaleB.encryptedEnvelopeJson)
            assertZeroCleartextInV1Entity(entityAfterStaleB)
            assertFalse(repoB.isSessionActiveForNote(walId))
            assertFalse(vaultB.hasActiveSession(walId))
            assertNull(repoB.getSessionEnvelopeFingerprintForTest(walId))
            assertFalse(repoB.hasCachedDecryptedPayloadForTest(walId))

            // 17-18. Novo desbloqueio em B recupera o título salvo por A
            val uWalB2 = repoB.unlockAndMigrateNote(walId, pass) as NoteUnlockOutcome.Success
            assertEquals("Título Editado Por A", uWalB2.unlockedNote.title)
            assertEquals("Corpo WAL Inicial", uWalB2.unlockedNote.body)

            // 19-21. Em B, altera o corpo, salva, bloqueia e reabre confirmando título de A + corpo de B
            val saveB2 = repoB.editProtectedNoteV1(walId, uWalB2.sessionGeneration) { cur ->
                cur.copy(body = "Corpo Editado Por B")
            }
            assertTrue(saveB2 is ProtectedNoteSaveOutcome.Success)

            repoA.lockAllNotes()
            repoB.lockAllNotes()
            val finalVerify = repoB.unlockAndMigrateNote(walId, pass) as NoteUnlockOutcome.Success
            assertEquals("Título Editado Por A", finalVerify.unlockedNote.title)
            assertEquals("Corpo Editado Por B", finalVerify.unlockedNote.body)
            assertEquals("Dica WAL", finalVerify.unlockedNote.passwordHint)
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
            runCatching { walDb.close() }
            context.deleteDatabase("etapa2b3_wal_race.db")
        }
    }

    @Test
    fun `E5_envelope modified between initial read and transaction write returns ConcurrentModification rolls back and invalidates old session`() = runBlocking {
        val id = "e5-stale-envelope"
        val pass = "PassE5!Stale"
        seedLegacyRichLockedEntity(id, password = pass, title = "E5 Base")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        val originalEntity = db.noteDao().getById(id)!!

        // Modifica o envelope no banco entre a leitura inicial e a entrada na transação de gravação
        val externalEnvelope = originalEntity.encryptedEnvelopeJson!! + " "
        var hookFired = false
        repository.onAfterV1EncryptBeforeTransactionForTest = { noteId ->
            if (noteId == id) {
                hookFired = true
                val cur = db.noteDao().getById(noteId)!!
                db.noteDao().upsert(cur.copy(encryptedEnvelopeJson = externalEnvelope))
            }
        }

        val outcome = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Tentativa E5")
        }
        assertTrue(hookFired)
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.ConcurrentModification), outcome)

        // Transação revertida preservando envelope externo e sessão antiga invalidada
        val after = db.noteDao().getById(id)!!
        assertEquals(externalEnvelope, after.encryptedEnvelopeJson)
        assertZeroCleartextInV1Entity(after)
        assertFalse(repository.isSessionActiveForNote(id))
        assertFalse(vault.hasActiveSession(id))
        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(id))
        assertEquals("", repository.getNoteById(id)!!.title)
    }

    @Test
    fun `E6_SQLite failure inside save transaction rolls back preserves prior envelope and caches zero cleartext`() = runBlocking {
        val id = "e6-db-failure"
        val pass = "PassE6!Fail"
        seedLegacyRichLockedEntity(id, password = pass, title = "Intacto E6", body = "Corpo Intacto E6")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        val envBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)

        repository.onInsideV1SaveTransactionBeforeWriteForTest = { noteId ->
            if (noteId == id) {
                throw SQLiteException("Simulated disk full during V1 save")
            }
        }

        val outcome = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Falha Persistência", body = "Não deve persistir")
        }
        assertEquals(ProtectedNoteSaveOutcome.Failure(NoteProtectionError.PersistenceFailed), outcome)

        val entityAfter = db.noteDao().getById(id)!!
        assertEquals(envBefore, entityAfter.encryptedEnvelopeJson)
        assertZeroCleartextInV1Entity(entityAfter)
        assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))

        // Payload em memória não foi contaminado pela edição que falhou
        val activeNote = repository.getNoteById(id)!!
        assertEquals("Intacto E6", activeNote.title)
        assertEquals("Corpo Intacto E6", activeNote.body)

        // Nova tentativa sem falha continua funcionando normalmente
        repository.onInsideV1SaveTransactionBeforeWriteForTest = null
        val retry = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Recuperado E6")
        }
        assertTrue(retry is ProtectedNoteSaveOutcome.Success)
        assertNotEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
        repository.lockNote(id)
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("Recuperado E6", reopened.unlockedNote.title)
    }

    // -------------------------------------------------------------------------
    // F. Preservação de metadados concorrentes e atomicidade do DAO
    // -------------------------------------------------------------------------

    @Test
    fun `F1_folder move during V1 content save preserves new folderId`() = runBlocking {
        val id = "f1-folder-preserve"
        val pass = "PassF1!Meta"
        seedLegacyRichLockedEntity(id, folderId = "notas", password = pass, title = "Inicial F1")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        repository.onAfterV1EncryptBeforeTransactionForTest = { noteId ->
            if (noteId == id) {
                // Simula atualização parcial independente de pasta no banco antes da transação de conteúdo
                assertEquals(1, db.noteDao().updateFolderId(noteId, "cofre"))
            }
        }

        val save = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Conteúdo Editado F1")
        }
        assertTrue(save is ProtectedNoteSaveOutcome.Success)
        assertEquals("cofre", (save as ProtectedNoteSaveOutcome.Success).savedNote.folderId)
        val entity = db.noteDao().getById(id)!!
        assertEquals("cofre", entity.folderId)
        assertZeroCleartextInV1Entity(entity)

        // Também confirma execução concorrente segura via repository.moveNoteFolder + editProtectedNoteV1
        repository.onAfterV1EncryptBeforeTransactionForTest = null
        coroutineScope {
            val editJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(id, u.sessionGeneration) { it.copy(body = "Corpo Concorrente F1") }
            }
            val moveJob = async(Dispatchers.IO) {
                repository.moveNoteFolder(id, "notas")
            }
            assertTrue(editJob.await() is ProtectedNoteSaveOutcome.Success)
            assertTrue(moveJob.await())
        }
        assertEquals("notas", db.noteDao().getById(id)!!.folderId)

        repository.lockNote(id)
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("Conteúdo Editado F1", reopened.unlockedNote.title)
        assertEquals("Corpo Concorrente F1", reopened.unlockedNote.body)
        assertEquals("notas", reopened.unlockedNote.folderId)
    }

    @Test
    fun `F2_atomic togglePin during V1 content save preserves updated isPinned`() = runBlocking {
        val id = "f2-pin-preserve"
        val pass = "PassF2!Pin"
        seedLegacyRichLockedEntity(id, password = pass, title = "Inicial F2", isPinned = true)
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        repository.onAfterV1EncryptBeforeTransactionForTest = { noteId ->
            if (noteId == id) {
                assertEquals(1, db.noteDao().togglePinned(noteId))
            }
        }

        val save = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Conteúdo Editado F2")
        }
        assertTrue(save is ProtectedNoteSaveOutcome.Success)
        assertFalse((save as ProtectedNoteSaveOutcome.Success).savedNote.isPinned)
        val entity = db.noteDao().getById(id)!!
        assertFalse(entity.isPinned)
        assertZeroCleartextInV1Entity(entity)

        // Também confirma execução concorrente entre repository.togglePin e editProtectedNoteV1
        repository.onAfterV1EncryptBeforeTransactionForTest = null
        coroutineScope {
            val editJob = async(Dispatchers.Default) {
                repository.editProtectedNoteV1(id, u.sessionGeneration) { it.copy(body = "Corpo Concorrente F2") }
            }
            val pinJob = async(Dispatchers.IO) {
                repository.togglePin(id)
            }
            assertTrue(editJob.await() is ProtectedNoteSaveOutcome.Success)
            assertTrue(pinJob.await())
        }
        assertTrue(db.noteDao().getById(id)!!.isPinned)

        repository.lockNote(id)
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("Conteúdo Editado F2", reopened.unlockedNote.title)
        assertEquals("Corpo Concorrente F2", reopened.unlockedNote.body)
        assertTrue(reopened.unlockedNote.isPinned)
    }

    @Test
    fun `F3_softDelete during V1 content save keeps note in trash without accidental restore`() = runBlocking {
        val id = "f3-trash-preserve"
        val pass = "PassF3!Trash"
        seedLegacyRichLockedEntity(id, password = pass, title = "Inicial F3")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        repository.onAfterV1EncryptBeforeTransactionForTest = { noteId ->
            if (noteId == id) {
                assertEquals(1, db.noteDao().markSoftDeletedIfActive(noteId, "2026-12-08T12:00:00Z"))
            }
        }

        val save = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "Conteúdo Editado F3")
        }
        assertTrue(save is ProtectedNoteSaveOutcome.Success)
        val entity = db.noteDao().getById(id)!!
        assertNotNull(entity.deletedAt)
        assertZeroCleartextInV1Entity(entity)
    }

    @Test
    fun `F4_editProtectedNoteV1 does not overwrite metadata even when transform returns stale metadata fields`() = runBlocking {
        val id = "f4-stale-meta-ignored"
        val pass = "PassF4!Snap"
        seedLegacyRichLockedEntity(id, folderId = "notas", password = pass, title = "Inicial F4", isPinned = false)
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        assertTrue(repository.moveNoteFolder(id, "cofre"))
        assertTrue(repository.togglePin(id))
        repository.softDeleteNote(id)
        val entityBeforeSave = db.noteDao().getById(id)!!
        assertEquals("cofre", entityBeforeSave.folderId)
        assertTrue(entityBeforeSave.isPinned)
        assertNotNull(entityBeforeSave.deletedAt)

        // Mesmo que a transformação devolva metadados desatualizados, apenas o payload cifrado é atualizado no DAO
        val save = repository.editProtectedNoteV1(
            noteId = id,
            expectedSessionGeneration = u.sessionGeneration
        ) { current ->
            current.copy(
                folderId = "notas",
                isPinned = false,
                deletedAt = null,
                title = "Novo Título F4"
            )
        }
        assertTrue(save is ProtectedNoteSaveOutcome.Success)
        val entityAfterSave = db.noteDao().getById(id)!!
        assertNotEquals(entityBeforeSave.encryptedEnvelopeJson, entityAfterSave.encryptedEnvelopeJson)
        assertEquals("cofre", entityAfterSave.folderId)
        assertTrue(entityAfterSave.isPinned)
        assertEquals(entityBeforeSave.deletedAt, entityAfterSave.deletedAt)
        assertZeroCleartextInV1Entity(entityAfterSave)
    }

    @Test
    fun `F5_togglePin mutates only isPinned without touching envelope or cryptoVersion`() = runBlocking {
        val id = "f5-toggle-pin-isolated"
        val pass = "PassF5!OnlyPin"
        seedLegacyRichLockedEntity(id, password = pass, title = "Pinado", isPinned = false)
        assertTrue(repository.unlockAndMigrateNote(id, pass) is NoteUnlockOutcome.Success)
        val before = db.noteDao().getById(id)!!

        assertTrue(repository.togglePin(id))
        val toggled1 = db.noteDao().getById(id)!!
        assertTrue(toggled1.isPinned)
        assertEquals(before.encryptedEnvelopeJson, toggled1.encryptedEnvelopeJson)
        assertEquals(before.cryptoVersion, toggled1.cryptoVersion)
        assertEquals(before.folderId, toggled1.folderId)
        assertZeroCleartextInV1Entity(toggled1)

        assertTrue(repository.togglePin(id))
        val toggled2 = db.noteDao().getById(id)!!
        assertFalse(toggled2.isPinned)
        assertEquals(before.encryptedEnvelopeJson, toggled2.encryptedEnvelopeJson)
        assertEquals(before.cryptoVersion, toggled2.cryptoVersion)
        assertZeroCleartextInV1Entity(toggled2)
    }

    // -------------------------------------------------------------------------
    // G. Regressão: ciclo do fingerprint, cancelamento, conflito no ViewModel e bloqueio de updateNote
    // -------------------------------------------------------------------------

    @Test
    fun `G1_envelope fingerprint registers on V0 migration and V1 unlock updates on save and clears on all invalidations`() = runBlocking {
        val id = "g1-fp-lifecycle"
        val pass = "PassG1!Fp"
        seedLegacyRichLockedEntity(id, password = pass, title = "Lifecycle FP")

        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))

        // Migração V0 -> V1 registra fingerprint correspondente
        val u1 = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        val fp1 = repository.getSessionEnvelopeFingerprintForTest(id)
        assertNotNull(fp1)
        assertEquals(64, fp1!!.length)

        // Salvamento válido atualiza fingerprint
        val edit = repository.editProtectedNoteV1(id, u1.sessionGeneration) { it.copy(title = "FP Editado") }
        assertTrue(edit is ProtectedNoteSaveOutcome.Success)
        val fp2 = repository.getSessionEnvelopeFingerprintForTest(id)
        assertNotNull(fp2)
        assertNotEquals(fp1, fp2)

        // Bloqueio individual limpa fingerprint
        repository.lockNote(id)
        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))

        // Desbloqueio de V1 existente registra o fingerprint atual (fp2)
        val u2 = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals(fp2, repository.getSessionEnvelopeFingerprintForTest(id))

        // Bloqueio global limpa fingerprint
        repository.lockAllNotes()
        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))

        // Fechamento definitivo do cofre limpa fingerprint
        repository.unlockAndMigrateNote(id, pass)
        assertNotNull(repository.getSessionEnvelopeFingerprintForTest(id))
        repository.closeSessionVault()
        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))
    }

    @Test
    fun `G2_cancellation during save never resurrects invalidated session and preserves consistent state`() = runBlocking {
        val id = "g2-cancel-save"
        val pass = "PassG2!Cancel"
        seedLegacyRichLockedEntity(id, password = pass, title = "Antes Cancel")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        val envBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)

        val hookEntered = CountDownLatch(1)
        val releaseHook = CompletableDeferred<Unit>()
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = { noteId ->
            if (noteId == id) {
                hookEntered.countDown()
                releaseHook.await()
            }
        }

        val job = async(Dispatchers.Default) {
            repository.editProtectedNoteV1(id, u.sessionGeneration) { it.copy(title = "Cancelado") }
        }
        assertTrue(hookEntered.await(5, TimeUnit.SECONDS))
        repository.lockNote(id)
        job.cancel()
        runCatching { job.await() }

        assertEquals(envBefore, db.noteDao().getById(id)!!.encryptedEnvelopeJson)
        assertFalse(repository.isSessionActiveForNote(id))
        assertFalse(vault.hasActiveSession(id))
        assertNull(repository.getSessionEnvelopeFingerprintForTest(id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(id))

        // Sessão pode ser reaberta normalmente mantendo dados originais e fingerprint pré-cancelamento
        repository.onAfterV1PayloadPreparedBeforeEncryptForTest = null
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("Antes Cancel", reopened.unlockedNote.title)
        assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
    }

    @Test
    fun `G3_ViewModel handles ConcurrentModification by invalidating session clearing fallback and returning to notes list`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!
            vm.updateNoteTitle(noteId, "Título Inicial VM")
            vm.updateNoteBodyAndSpans(noteId, "Corpo Inicial VM", null)
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.title == "Título Inicial VM"
            }

            vm.lockNoteWithPassword(noteId, "SenhaVm!G3", "Dica")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            vm.openNote(vm.notes.value.first { it.id == noteId })
            vm.submitUnlockPendingNote("SenhaVm!G3")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.currentNote.value?.isUnlockedTemp == true
            }

            // Outro repositório independente em outra instância Room com invalidação multi-instância
            val repoVm = vm.getRepositoryForTest()
            val dbExternal = Room.databaseBuilder(app, AppDatabase::class.java, "anote_voce.db")
                .addMigrations(AppDatabase.MIGRATION_1_2)
                .enableMultiInstanceInvalidation()
                .allowMainThreadQueries()
                .build()
            val vaultExternal = NoteSessionVault(trackRetiredBuffersForTest = true)
            val repoExternal = NotesRepository(app, dbExternal, prefs, vaultExternal)
            try {
                // Garante abertura de dbExternal e conclusão do bind do serviço multi-instância no MainLooper
                val uExt = runBlocking(Dispatchers.IO) {
                    repoExternal.unlockAndMigrateNote(noteId, "SenhaVm!G3") as NoteUnlockOutcome.Success
                }
                waitUntilMainLooperIdle(1_500) { false }

                runBlocking(Dispatchers.IO) {
                    val extSave = repoExternal.editProtectedNoteV1(noteId, uExt.sessionGeneration) {
                        it.copy(title = "Editado Externamente")
                    }
                    assertTrue(extSave is ProtectedNoteSaveOutcome.Success)
                    assertTrue(repoExternal.togglePin(noteId))
                }

                // Aguardar propagação multi-instância e encerramento automático seguro no ViewModel
                val expectedToast =
                    "A sessão protegida foi encerrada ou a nota foi atualizada em outra operação. Desbloqueie novamente antes de editar."
                waitUntilMainLooperIdle(15_000) {
                    val vmNote = vm.notes.value.firstOrNull { it.id == noteId }
                    vmNote != null &&
                        vmNote.isPinned &&
                        vmNote.isV1ProtectedClosed &&
                        vm.viewMode.value == ViewMode.NOTES_LIST &&
                        vm.currentNoteId.value == null &&
                        vm.currentNote.value == null &&
                        !vm.hasBodyHistoryForTest() &&
                        !repoVm.isSessionActiveForNote(noteId) &&
                        vm.toastMessage.value == expectedToast
                }

                assertEquals(expectedToast, vm.toastMessage.value)
                assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
                assertNull(vm.currentNoteId.value)
                assertNull(vm.currentNote.value)
                assertFalse(vm.hasBodyHistoryForTest())
                assertFalse(repoVm.isSessionActiveForNote(noteId))
                assertFalse(vm.getSessionVaultForTest().hasActiveSession(noteId))
                assertNull(repoVm.getSessionEnvelopeFingerprintForTest(noteId))
                assertFalse(repoVm.hasCachedDecryptedPayloadForTest(noteId))

                // Novo desbloqueio pelo fluxo do usuário recupera o conteúdo atualizado por A e metadados
                val closedInVm = vm.notes.value.first { it.id == noteId }
                assertEquals("", closedInVm.title)
                assertEquals("", closedInVm.body)
                assertTrue(closedInVm.isPinned)
                assertTrue(closedInVm.isV1ProtectedClosed)

                vm.openNote(closedInVm)
                vm.submitUnlockPendingNote("SenhaVm!G3")
                waitUntilMainLooperIdle(15_000) {
                    vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.currentNote.value?.isUnlockedTemp == true
                }
                assertEquals("Editado Externamente", vm.currentNote.value?.title)
                assertEquals("Corpo Inicial VM", vm.currentNote.value?.body)
                assertTrue(vm.currentNote.value?.isPinned == true)
                assertTrue(repoVm.isSessionActiveForNote(noteId))
                val sessionFp = repoVm.getSessionEnvelopeFingerprintForTest(noteId)
                val persistedFp = runBlocking { repoVm.getPersistedEnvelopeFingerprintForTest(noteId) }
                assertNotNull(sessionFp)
                assertEquals(persistedFp, sessionFp)
            } finally {
                runCatching { vaultExternal.close() }
                runCatching { dbExternal.close() }
            }
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `G4_updateNote cannot overwrite V1 content using stale or active snapshots`() = runBlocking {
        val id = "g4-block-update-note"
        val pass = "PassG4!Block"
        seedLegacyRichLockedEntity(id, password = pass, title = "V1 Original", body = "Corpo V1 Original")
        val u = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

        val edit1 = repository.editProtectedNoteV1(id, u.sessionGeneration) {
            it.copy(title = "V1 Atualizado", body = "Corpo V1 Atualizado")
        }
        assertTrue(edit1 is ProtectedNoteSaveOutcome.Success)
        val envelopeBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)

        // Mesmo com sessão ativa, updateNote com snapshot antigo é ignorado
        repository.updateNote(u.unlockedNote.copy(title = "Snapshot Antigo", body = "Sobrescrita Indevida"))
        val entityAfter = db.noteDao().getById(id)!!
        assertEquals(envelopeBefore, entityAfter.encryptedEnvelopeJson)
        assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
        assertZeroCleartextInV1Entity(entityAfter)

        repository.lockAllNotes()
        val reopened = repository.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
        assertEquals("V1 Atualizado", reopened.unlockedNote.title)
        assertEquals("Corpo V1 Atualizado", reopened.unlockedNote.body)
    }

    @Test
    fun `G6_viewModel_handlesConcurrentModification_clearsFallbackAndPreservesExternalUpdate`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        var dbExternal: AppDatabase? = null
        var vaultExternal: NoteSessionVault? = null
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!
            vm.updateNoteTitle(noteId, "Título Inicial G6")
            vm.updateNoteBodyAndSpans(noteId, "Corpo Inicial G6", null)
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.let {
                    it.title == "Título Inicial G6" && it.body == "Corpo Inicial G6"
                } == true
            }

            vm.lockNoteWithPassword(noteId, "SenhaVm!G6", "Dica G6")
            waitUntilMainLooperIdle {
                vm.notes.value.any { it.id == noteId && it.isLocked && it.isV1ProtectedClosed }
            }

            vm.openNote(vm.notes.value.first { it.id == noteId })
            vm.submitUnlockPendingNote("SenhaVm!G6")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.isUnlockedTemp == true &&
                    vm.currentNote.value?.title == "Título Inicial G6"
            }

            val repoVm = vm.getRepositoryForTest()
            assertTrue(repoVm.isSessionActiveForNote(noteId))

            // Segunda instância Room no mesmo arquivo SEM enableMultiInstanceInvalidation()
            dbExternal = Room.databaseBuilder(app, AppDatabase::class.java, "anote_voce.db")
                .addMigrations(AppDatabase.MIGRATION_1_2)
                .allowMainThreadQueries()
                .build()
            vaultExternal = NoteSessionVault(trackRetiredBuffersForTest = true)
            val repoExternal = NotesRepository(app, dbExternal, prefs, vaultExternal)

            val externalEnvelopeJson = runBlocking(Dispatchers.IO) {
                val uExt = repoExternal.unlockAndMigrateNote(noteId, "SenhaVm!G6") as NoteUnlockOutcome.Success
                val extSave = repoExternal.editProtectedNoteV1(noteId, uExt.sessionGeneration) { cur ->
                    cur.copy(title = "Editado Externamente G6")
                }
                assertTrue(extSave is ProtectedNoteSaveOutcome.Success)
                dbExternal.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
            }

            // Drena MainLooper e confirma que, sem invalidação multi-instância, editor e sessão original seguem ativos
            waitUntilMainLooperIdle(500) { false }
            assertEquals(ViewMode.NOTE_EDITOR, vm.viewMode.value)
            assertEquals(noteId, vm.currentNoteId.value)
            assertTrue(vm.currentNote.value?.isUnlockedTemp == true)
            assertTrue(repoVm.isSessionActiveForNote(noteId))
            assertTrue(vm.getSessionVaultForTest().hasActiveSession(noteId))

            // Tentativa de salvamento obsoleto pelo ViewModel deve falhar por ConcurrentModification e fechar editor/sessão
            vm.updateNoteBodyAndSpans(noteId, "Tentativa Obsoleta G6", null)

            val expectedToast =
                "A sessão protegida foi encerrada ou a nota foi atualizada em outra operação. Desbloqueie novamente antes de editar."
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTES_LIST &&
                    vm.currentNoteId.value == null &&
                    vm.currentNote.value == null &&
                    !vm.hasBodyHistoryForTest() &&
                    !repoVm.isSessionActiveForNote(noteId) &&
                    !vm.getSessionVaultForTest().hasActiveSession(noteId) &&
                    vm.toastMessage.value == expectedToast
            }

            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
            assertNull(vm.currentNoteId.value)
            assertNull(vm.currentNote.value)
            assertFalse(vm.hasBodyHistoryForTest())
            assertFalse(repoVm.isSessionActiveForNote(noteId))
            assertFalse(vm.getSessionVaultForTest().hasActiveSession(noteId))
            assertNull(repoVm.getSessionEnvelopeFingerprintForTest(noteId))
            assertFalse(repoVm.hasCachedDecryptedPayloadForTest(noteId))
            assertEquals(expectedToast, vm.toastMessage.value)

            val persistedAfterAttempt = runBlocking(Dispatchers.IO) {
                dbExternal.noteDao().getById(noteId)!!.encryptedEnvelopeJson
            }
            assertEquals(externalEnvelopeJson, persistedAfterAttempt)

            // Reabrir e desbloquear novamente pelo fluxo normal do ViewModel recupera edição externa
            val closedNote = vm.notes.value.first { it.id == noteId }
            assertTrue(closedNote.isV1ProtectedClosed)
            assertEquals("", closedNote.title)
            assertEquals("", closedNote.body)

            vm.openNote(closedNote)
            vm.submitUnlockPendingNote("SenhaVm!G6")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.isUnlockedTemp == true &&
                    vm.currentNote.value?.title == "Editado Externamente G6"
            }

            assertEquals("Editado Externamente G6", vm.currentNote.value?.title)
            assertEquals("Corpo Inicial G6", vm.currentNote.value?.body)
            assertTrue(vm.currentNote.value?.isUnlockedTemp == true)
            assertTrue(repoVm.isSessionActiveForNote(noteId))
            val sessionFp = repoVm.getSessionEnvelopeFingerprintForTest(noteId)
            val persistedFp = runBlocking(Dispatchers.IO) { repoVm.getPersistedEnvelopeFingerprintForTest(noteId) }
            assertNotNull(sessionFp)
            assertEquals(persistedFp, sessionFp)
        } finally {
            runCatching { vaultExternal?.close() }
            runCatching { dbExternal?.close() }
            vm.clearForTest()
        }
    }

    // -------------------------------------------------------------------------
    // H. Validação de fingerprint nas leituras e bloqueio de snapshot V1
    // -------------------------------------------------------------------------

    @Test
    fun `H1_getNoteById detects external envelope change invalidates divergent session and recovers on re-unlock`() = runBlocking {
        context.deleteDatabase("etapa2b3_h1_wal.db")
        val walDb = Room.databaseBuilder(context, AppDatabase::class.java, "etapa2b3_h1_wal.db")
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .allowMainThreadQueries()
            .build()
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, walDb, prefs, vaultA)
        val repoB = NotesRepository(context, walDb, prefs, vaultB)
        try {
            walDb.folderDao().insertAll(
                listOf(
                    FolderEntity(id = "all", name = "Todas no Meu Phone", isSystemRoot = true, sortOrder = 0),
                    FolderEntity(id = "notas", name = "Notas", sortOrder = 1)
                )
            )

            val noteId = "h1-read-getbyid"
            val pass = "PassH1!Read"
            val salt = LockUtils.generateSalt()
            val hash = LockUtils.hashPassword(pass, salt)
            walDb.noteDao().upsert(
                NoteEntity(
                    id = noteId,
                    folderId = "notas",
                    title = "Título Inicial H1",
                    body = "Corpo Secreto Inicial H1",
                    updatedAt = "2026-12-08T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    isPinned = false,
                    isLocked = true,
                    lockSalt = salt,
                    lockHash = hash,
                    passwordHint = "Dica H1",
                    cryptoVersion = 0
                )
            )

            // 2. Desbloqueia e migra no repositório A
            val uA = repoA.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertTrue(uA.migratedFromLegacy)

            // 3. Desbloqueia a mesma nota no repositório B
            val uB = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertFalse(uB.migratedFromLegacy)
            assertNotNull(repoB.getSessionEnvelopeFingerprintForTest(noteId))

            // 4. Altera o título e salva no repositório A
            val saveA = repoA.editProtectedNoteV1(noteId, uA.sessionGeneration) { cur ->
                cur.copy(title = "Título Atualizado Por A H1")
            }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)

            // 5. Sem tentar salvar em B, lê via getNoteById() em B
            val readInB = repoB.getNoteById(noteId)!!

            // 6-10. B não apresenta conteúdo antigo, retorna protegida fechada e invalida sessão B
            assertTrue(readInB.isLocked)
            assertTrue(readInB.isV1ProtectedClosed)
            assertFalse(readInB.isUnlockedTemp)
            assertEquals("", readInB.title)
            assertEquals("", readInB.body)
            assertFalse(repoB.isSessionActiveForNote(noteId))
            assertFalse(vaultB.hasActiveSession(noteId))
            assertNull(repoB.getCurrentSessionGenerationForTest(noteId))
            assertNull(repoB.getSessionEnvelopeFingerprintForTest(noteId))
            assertFalse(repoB.hasCachedDecryptedPayloadForTest(noteId))
            assertTrue(vaultB.isOwnedKeyBufferZeroedForTest(noteId))

            // 11-12. Novo desbloqueio em B recupera conteúdo atualizado por A
            val uB2 = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertEquals("Título Atualizado Por A H1", uB2.unlockedNote.title)
            assertEquals("Corpo Secreto Inicial H1", uB2.unlockedNote.body)
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
            runCatching { walDb.close() }
            context.deleteDatabase("etapa2b3_h1_wal.db")
        }
    }

    @Test
    fun `H2_notesFlow detects external envelope change via observeAll invalidates session and never restores stale payload`() = runBlocking {
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, db, prefs, vaultA)
        val repoB = NotesRepository(context, db, prefs, vaultB)
        val noteId = "h2-notesflow-external"
        val pass = "PassH2!Flow"
        seedLegacyRichLockedEntity(
            id = noteId,
            password = pass,
            title = "Título Inicial H2",
            body = "Corpo Inicial H2"
        )

        val uA = repoA.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val uB = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertTrue(uA.migratedFromLegacy)
        assertFalse(uB.migratedFromLegacy)

        val initialUnlockedSeen = CompletableDeferred<Unit>()
        val closedAfterExternalWriteSeen = CompletableDeferred<Unit>()
        val externalSaveTriggered = AtomicBoolean(false)
        val postWriteEmissions = CopyOnWriteArrayList<Pair<Boolean, String>>()

        val collectorJob = launch(Dispatchers.Default) {
            repoB.notesFlow.collect { notes ->
                val target = notes.firstOrNull { it.id == noteId } ?: return@collect
                if (!externalSaveTriggered.get()) {
                    if (target.isUnlockedTemp && target.title == "Título Inicial H2") {
                        initialUnlockedSeen.complete(Unit)
                    }
                } else {
                    postWriteEmissions.add(target.isUnlockedTemp to target.title)
                    if (!target.isUnlockedTemp && target.isV1ProtectedClosed && target.title.isEmpty()) {
                        closedAfterExternalWriteSeen.complete(Unit)
                    }
                }
            }
        }

        try {
            withTimeout(5_000L) { initialUnlockedSeen.await() }

            // 4. Alteração e gravação real pelo repositório A dispara noteDao.observeAll() em B
            externalSaveTriggered.set(true)
            val saveA = repoA.editProtectedNoteV1(noteId, uA.sessionGeneration) { cur ->
                cur.copy(title = "Título Salvo Por A H2", body = "Corpo Salvo Por A H2")
            }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)

            // 5. Aguarda emissão correspondente à alteração no banco
            withTimeout(5_000L) { closedAfterExternalWriteSeen.await() }
            delay(80)

            // 6-9. Confirma estado fechado em B, ausência de payload antigo e invalidação da sessão B
            assertTrue(postWriteEmissions.isNotEmpty())
            assertTrue(postWriteEmissions.all { !it.first && it.second.isEmpty() })
            val currentInFlow = repoB.notesFlow.first().first { it.id == noteId }
            assertTrue(currentInFlow.isLocked)
            assertTrue(currentInFlow.isV1ProtectedClosed)
            assertFalse(currentInFlow.isUnlockedTemp)
            assertEquals("", currentInFlow.title)
            assertEquals("", currentInFlow.body)
            assertFalse(repoB.isSessionActiveForNote(noteId))
            assertFalse(vaultB.hasActiveSession(noteId))
            assertNull(repoB.getCurrentSessionGenerationForTest(noteId))
            assertNull(repoB.getSessionEnvelopeFingerprintForTest(noteId))
            assertFalse(repoB.hasCachedDecryptedPayloadForTest(noteId))
            assertTrue(vaultB.isOwnedKeyBufferZeroedForTest(noteId))
        } finally {
            collectorJob.cancel()
        }

        try {
            // 10. Novo desbloqueio em B recupera o conteúdo atualizado por A
            val uB2 = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertEquals("Título Salvo Por A H2", uB2.unlockedNote.title)
            assertEquals("Corpo Salvo Por A H2", uB2.unlockedNote.body)
            val flowAfterReunlock = repoB.notesFlow.first().first { it.id == noteId }
            assertTrue(flowAfterReunlock.isUnlockedTemp)
            assertEquals("Título Salvo Por A H2", flowAfterReunlock.title)
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
        }
    }

    @Test
    fun `H3_saveProtectedNoteV1 rejects stale full snapshot with OperationNotAllowed without modifying V1 envelope`() = runBlocking {
        val noteId = "h3-reject-snapshot"
        val pass = "PassH3!Snap"
        seedLegacyRichLockedEntity(
            id = noteId,
            password = pass,
            title = "Título Inicial H3",
            body = "Corpo Inicial H3"
        )

        // 1-3. Desbloqueia (migra para V1) e guarda objeto Note inicial
        val u1 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        val staleInitialNote = u1.unlockedNote
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, staleInitialNote.cryptoVersion)

        // 4-6. Edita título e corpo via editProtectedNoteV1 e guarda envelope atualizado
        val editRes = repository.editProtectedNoteV1(noteId, u1.sessionGeneration) { cur ->
            cur.copy(title = "Título Atualizado H3", body = "Corpo Atualizado H3")
        }
        assertTrue(editRes is ProtectedNoteSaveOutcome.Success)
        val updatedEnvelope = db.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
        val updatedFingerprint = repository.getSessionEnvelopeFingerprintForTest(noteId)

        // 7-9. Tenta gravar snapshot antigo via saveProtectedNoteV1 -> OperationNotAllowed e envelope intocado
        val snapshotOutcome = repository.saveProtectedNoteV1(
            editedNote = staleInitialNote,
            expectedSessionGeneration = u1.sessionGeneration
        )
        assertEquals(
            ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed),
            snapshotOutcome
        )
        val mutatedSnapshotOutcome = repository.saveProtectedNoteV1(
            editedNote = staleInitialNote.copy(title = "Sobrescrita H3", body = "Perda de Atualização"),
            expectedSessionGeneration = u1.sessionGeneration
        )
        assertEquals(
            ProtectedNoteSaveOutcome.Failure(NoteProtectionError.OperationNotAllowed),
            mutatedSnapshotOutcome
        )
        val entityAfterRejectedSnapshot = db.noteDao().getById(noteId)!!
        assertEquals(updatedEnvelope, entityAfterRejectedSnapshot.encryptedEnvelopeJson)
        assertEquals(updatedFingerprint, repository.getSessionEnvelopeFingerprintForTest(noteId))
        assertZeroCleartextInV1Entity(entityAfterRejectedSnapshot)

        // 10-11. Bloqueia e desbloqueia novamente, confirmando preservação integral da edição autorizada
        repository.lockNote(noteId)
        val u2 = repository.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
        assertEquals("Título Atualizado H3", u2.unlockedNote.title)
        assertEquals("Corpo Atualizado H3", u2.unlockedNote.body)
    }

    @Test
    fun `H4_delayed read invalidation for old generation never invalidates newer active session`() = runBlocking {
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, db, prefs, vaultA)
        val repoB = NotesRepository(context, db, prefs, vaultB)
        val noteId = "h4-generation-guard"
        val pass = "PassH4!Gen"
        seedLegacyRichLockedEntity(
            id = noteId,
            password = pass,
            title = "Título Inicial H4",
            body = "Corpo Inicial H4"
        )

        try {
            // 1-2. Cria V1 e abre sessão antiga em B
            val uA = repoA.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            val uOldB = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            val oldGeneration = uOldB.sessionGeneration

            // Repositório A atualiza o envelope no banco para provocar divergência na leitura da sessão antiga de B
            val saveA = repoA.editProtectedNoteV1(noteId, uA.sessionGeneration) { cur ->
                cur.copy(title = "Título Novo H4", body = "Corpo Novo H4")
            }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)

            // 3. Prepara leitura em B com referência à geração antiga, pausada antes da invalidação condicional
            val hookEntered = CountDownLatch(1)
            val releaseRead = CountDownLatch(1)
            repoB.onBeforeConditionalReadInvalidationForTest = { id, gen ->
                if (id == noteId && gen == oldGeneration) {
                    hookEntered.countDown()
                    releaseRead.await(10, TimeUnit.SECONDS)
                }
            }

            val delayedReadJob = async(Dispatchers.IO) {
                repoB.getNoteById(noteId)
            }
            assertTrue(hookEntered.await(5, TimeUnit.SECONDS))

            // 4. Invalida sessão antiga
            repoB.lockNote(noteId)
            assertFalse(repoB.isSessionActiveForNote(noteId))

            // 5. Abre nova sessão válida
            repoB.onBeforeConditionalReadInvalidationForTest = null
            val uNewB = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertTrue(uNewB.sessionGeneration > oldGeneration)
            val newFingerprint = repoB.getSessionEnvelopeFingerprintForTest(noteId)
            assertNotNull(newFingerprint)

            // 6. Libera execução atrasada da invalidação condicional referente à geração antiga
            releaseRead.countDown()
            val delayedReadNote = delayedReadJob.await()!!
            assertTrue(delayedReadNote.isV1ProtectedClosed)
            assertFalse(repoB.lockNoteIfSessionMatches(noteId, oldGeneration))

            // 7-9. Sessão nova, fingerprint novo e payload novo permanecem intactos
            assertTrue(repoB.isSessionActiveForNote(noteId))
            assertEquals(uNewB.sessionGeneration, repoB.getCurrentSessionGenerationForTest(noteId))
            assertTrue(vaultB.hasActiveSession(noteId))
            assertEquals(newFingerprint, repoB.getSessionEnvelopeFingerprintForTest(noteId))
            assertTrue(repoB.hasCachedDecryptedPayloadForTest(noteId))

            val freshRead = repoB.getNoteById(noteId)!!
            assertTrue(freshRead.isUnlockedTemp)
            assertEquals("Título Novo H4", freshRead.title)
            assertEquals("Corpo Novo H4", freshRead.body)
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
        }
    }

    @Test
    fun `H5_multiInstanceInvalidation propagates external V1 envelope update to another Room instance`() = runBlocking {
        val dbName = "etapa2b3_h5_multi.db"
        context.deleteDatabase(dbName)
        val dbA = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .enableMultiInstanceInvalidation()
            .allowMainThreadQueries()
            .build()
        val dbB = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .enableMultiInstanceInvalidation()
            .allowMainThreadQueries()
            .build()
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, dbA, prefs, vaultA)
        val repoB = NotesRepository(context, dbB, prefs, vaultB)
        var collectorJob: kotlinx.coroutines.Job? = null
        try {
            dbA.folderDao().insertAll(
                listOf(
                    FolderEntity(id = "all", name = "Todas no Meu Phone", isSystemRoot = true, sortOrder = 0),
                    FolderEntity(id = "notas", name = "Notas", sortOrder = 1)
                )
            )
            val noteId = "h5-multi-room"
            val pass = "PassH5!Multi"
            val salt = LockUtils.generateSalt()
            val hash = LockUtils.hashPassword(pass, salt)
            dbA.noteDao().upsert(
                NoteEntity(
                    id = noteId,
                    folderId = "notas",
                    title = "Título Inicial H5",
                    body = "Corpo Original H5 Preserved",
                    updatedAt = "2026-12-08T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    isPinned = false,
                    isLocked = true,
                    lockSalt = salt,
                    lockHash = hash,
                    passwordHint = "Dica H5",
                    cryptoVersion = 0
                )
            )

            // 7-8. Desbloqueia e migra em A; depois desbloqueia mesma nota em B
            val uA = repoA.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertTrue(uA.migratedFromLegacy)
            val uB = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertFalse(uB.migratedFromLegacy)

            // 9. Coletor real de dbB.noteDao().observeAll()
            val initialBSawNote = CompletableDeferred<Unit>()
            val expectedEnvelopeRef = AtomicReference<String?>(null)
            val observedEntities = CopyOnWriteArrayList<NoteEntity>()
            val updatedSeenInB = CompletableDeferred<NoteEntity>()
            collectorJob = launch(Dispatchers.Default) {
                dbB.noteDao().observeAll().collect { entities ->
                    val found = entities.firstOrNull { it.id == noteId } ?: return@collect
                    observedEntities.add(found)
                    if (!initialBSawNote.isCompleted) {
                        initialBSawNote.complete(Unit)
                    }
                    val target = expectedEnvelopeRef.get()
                    if (target != null && found.encryptedEnvelopeJson == target) {
                        updatedSeenInB.complete(found)
                    }
                }
            }
            withTimeout(10_000L) { initialBSawNote.await() }
            // Permite conclusão do bind do serviço de invalidação multi-instância no MainLooper do Robolectric
            waitUntilMainLooperIdle(1_500) { false }

            // 10-12. A altera título por editProtectedNoteV1 e captura novo envelope persistido
            val saveA = repoA.editProtectedNoteV1(noteId, uA.sessionGeneration) { cur ->
                cur.copy(title = "Título Propagado H5")
            }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)
            val newEnvelope = dbA.noteDao().getById(noteId)!!.encryptedEnvelopeJson!!
            expectedEnvelopeRef.set(newEnvelope)
            observedEntities.firstOrNull { it.encryptedEnvelopeJson == newEnvelope }?.let {
                updatedSeenInB.complete(it)
            }

            // 13. Aguarda emissão real de observeAll() no banco B contendo o novo envelope
            waitUntilMainLooperIdle(10_000) {
                updatedSeenInB.isCompleted || observedEntities.any { it.encryptedEnvelopeJson == newEnvelope }
            }
            val emittedInB = observedEntities.firstOrNull { it.encryptedEnvelopeJson == newEnvelope }
                ?: withTimeout(5_000L) { updatedSeenInB.await() }
            assertEquals(newEnvelope, emittedInB.encryptedEnvelopeJson)

            // 14-15. B não apresenta payload antigo e invalida sessão B
            val noteInB = repoB.notesFlow.first().first { it.id == noteId }
            assertTrue(noteInB.isV1ProtectedClosed)
            assertFalse(noteInB.isUnlockedTemp)
            assertEquals("", noteInB.title)
            assertEquals("", noteInB.body)
            assertFalse(repoB.isSessionActiveForNote(noteId))
            assertFalse(vaultB.hasActiveSession(noteId))
            assertNull(repoB.getSessionEnvelopeFingerprintForTest(noteId))
            assertFalse(repoB.hasCachedDecryptedPayloadForTest(noteId))
            assertTrue(vaultB.isOwnedKeyBufferZeroedForTest(noteId))

            // 16-18. Novo desbloqueio em B recupera novo título e corpo original integral
            val uB2 = repoB.unlockAndMigrateNote(noteId, pass) as NoteUnlockOutcome.Success
            assertEquals("Título Propagado H5", uB2.unlockedNote.title)
            assertEquals("Corpo Original H5 Preserved", uB2.unlockedNote.body)
        } finally {
            runCatching { collectorJob?.cancel() }
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
            runCatching { dbA.close() }
            runCatching { dbB.close() }
            context.deleteDatabase(dbName)
        }
    }
}
