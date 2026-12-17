package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.MultiInstanceInvalidationService
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.Note
import com.example.data.repository.NotesRepository
import com.example.ui.components.ChangePasswordDialog
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.theme.AnoteVoceTheme
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.LockUtils
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteProtectionError
import com.example.utils.NoteProtectionFailureException
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ProtectedNotePasswordChangeOutcome
import com.example.utils.ProtectedNoteSaveOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class Etapa2B4PasswordRotationTest {

    @get:Rule
    val composeRule = createComposeRule()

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
        context.deleteDatabase("etapa2b4_wal.db")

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
        context.deleteDatabase("etapa2b4_wal.db")
    }

    private fun seedLegacyLockedEntity(
        id: String,
        folderId: String = "notas",
        password: String = "SenhaAtual!2026",
        title: String = "Título Protegido V1",
        body: String = "Corpo confidencial integral",
        subtitle: String? = "Subtítulo sigiloso",
        passwordHint: String? = "Dica original preservada",
        isPinned: Boolean = true,
        hasScan: Boolean = true,
        scanDataUrl: String? = "/data/user/0/com.example/files/media/scan/scan_2b4.jpg"
    ): NoteEntity {
        val salt = LockUtils.generateSalt()
        val hash = LockUtils.hashPassword(password, salt)
        val entity = NoteEntity(
            id = id,
            folderId = folderId,
            title = title,
            body = body,
            updatedAt = "2026-12-08T09:15:00Z",
            timeFormatted = "09:15",
            dateCategory = "Hoje",
            isPinned = isPinned,
            isLocked = true,
            lockSalt = salt,
            lockHash = hash,
            passwordHint = passwordHint,
            checklistJson = """[{"id":"chk_1","text":"Item confidencial","checked":true}]""",
            tableJson = """[{"id":"tbl_1","headers":["Campo","Valor"],"rows":[["Conta","9988"]],"position":4,"beforeChecklist":true}]""",
            formatJson = """{"hierarchy":"heading","bold":true,"italic":false,"underline":true,"strikethrough":false,"checklistPosition":2,"tablePosition":4,"tableBeforeChecklist":true}""",
            bodySpansJson = """[{"text":"Corpo confidencial integral","color":"#1D4ED8","bg":"#FEF08A","bold":true,"italic":false,"underline":false,"strikethrough":false}]""",
            pageBackground = "lines",
            pageColor = "#FFFBEB",
            subtitle = subtitle,
            hasScan = hasScan,
            scanDataUrl = scanDataUrl,
            drawingDataUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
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

    private fun waitUntilMainLooperIdle(timeoutMs: Long = 15_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // -------------------------------------------------------------------------
    // Grupo B — Integração Repository + Room + Vault
    // -------------------------------------------------------------------------

    @Test
    fun `B1_changeProtectedNoteV1Password rotates DEK wrap keeps content ciphertext zero cleartext and default 600k iterations`() = runBlocking {
        val id = "b1-rotate-v1"
        val oldPass = "SenhaAtual!B1"
        val newPass = "NovaSenhaForte!B1"
        seedLegacyLockedEntity(id, password = oldPass)

        val unlocked = repository.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
        val entityBefore = db.noteDao().getById(id)!!
        assertZeroCleartextInV1Entity(entityBefore)
        val envBefore = CryptoManager.parseEncryptedNoteEnvelopeJson(entityBefore.encryptedEnvelopeJson!!)

        val outcome = repository.changeProtectedNoteV1Password(
            noteId = id,
            currentPassword = oldPass,
            newPassword = newPass,
            expectedSessionGeneration = unlocked.sessionGeneration
        )
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Success(
                sessionGeneration = unlocked.sessionGeneration,
                sessionPreserved = true
            ),
            outcome
        )

        val entityAfter = db.noteDao().getById(id)!!
        assertZeroCleartextInV1Entity(entityAfter)
        val rawEnvAfter = entityAfter.encryptedEnvelopeJson!!
        assertFalse(rawEnvAfter.contains("Título Protegido V1"))
        assertFalse(rawEnvAfter.contains("Corpo confidencial integral"))
        assertFalse(rawEnvAfter.contains("Dica original preservada"))
        assertFalse(rawEnvAfter.contains(oldPass))
        assertFalse(rawEnvAfter.contains(newPass))

        val envAfter = CryptoManager.parseEncryptedNoteEnvelopeJson(rawEnvAfter)
        // Conteúdo cifrado idêntico bit a bit
        assertEquals(envBefore.cryptoVersion, envAfter.cryptoVersion)
        assertEquals(envBefore.payloadSchemaVersion, envAfter.payloadSchemaVersion)
        assertEquals(envBefore.nonceBase64, envAfter.nonceBase64)
        assertEquals(envBefore.ciphertextBase64, envAfter.ciphertextBase64)
        assertEquals(envBefore.authTagBase64, envAfter.authTagBase64)
        assertEquals(CryptoConfig.DEFAULT_PBKDF2_ITERATIONS, envAfter.iterations)

        // Proteção da DEK renovada
        assertNotEquals(envBefore.saltBase64, envAfter.saltBase64)
        assertNotEquals(envBefore.dekNonceBase64, envAfter.dekNonceBase64)
        assertNotEquals(envBefore.dekAuthTagBase64, envAfter.dekAuthTagBase64)
        assertNotEquals(envBefore.wrappedDekBase64, envAfter.wrappedDekBase64)
    }

    @Test
    fun `B2_after password rotation and lock old password fails and new password unlocks complete rich payload`() = runBlocking {
        val id = "b2-reunlock-new-pass"
        val oldPass = "SenhaAntiga!B2"
        val newPass = "SenhaNova!B2"
        seedLegacyLockedEntity(id, password = oldPass)

        val u1 = repository.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
        val changeRes = repository.changeProtectedNoteV1Password(
            noteId = id,
            currentPassword = oldPass,
            newPassword = newPass,
            expectedSessionGeneration = u1.sessionGeneration
        )
        assertTrue(changeRes is ProtectedNotePasswordChangeOutcome.Success)

        repository.lockNote(id)
        assertFalse(repository.isSessionActiveForNote(id))

        val oldAttempt = repository.unlockAndMigrateNote(id, oldPass)
        assertEquals(NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed), oldAttempt)
        assertFalse(repository.isSessionActiveForNote(id))

        val newAttempt = repository.unlockAndMigrateNote(id, newPass) as NoteUnlockOutcome.Success
        assertFalse(newAttempt.migratedFromLegacy)
        val restored = newAttempt.unlockedNote
        assertEquals("Título Protegido V1", restored.title)
        assertEquals("Corpo confidencial integral", restored.body)
        assertEquals("Subtítulo sigiloso", restored.subtitle)
        assertEquals("Dica original preservada", restored.passwordHint)
        assertEquals("lines", restored.pageBackground)
        assertEquals("#FFFBEB", restored.pageColor)
        assertTrue(restored.hasScan)
        assertEquals("/data/user/0/com.example/files/media/scan/scan_2b4.jpg", restored.scanDataUrl)
        assertEquals("Item confidencial", restored.checklist?.firstOrNull()?.text)
        assertEquals("9988", restored.resolvedTables().firstOrNull()?.rows?.firstOrNull()?.getOrNull(1))
        assertEquals(1, restored.bodySpans?.size)
    }

    @Test
    fun `B3_password rotation keeps active session generation DEK updates fingerprint and allows subsequent V1 edits`() = runBlocking {
        val id = "b3-session-coherent"
        val oldPass = "SenhaAtual!B3"
        val newPass = "NovaSenha!B3"
        seedLegacyLockedEntity(id, password = oldPass)

        val u1 = repository.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)
        val dekBefore = vault.withDekIfActive(id) { it.copyOf() }!!

        try {
            val change = repository.changeProtectedNoteV1Password(
                noteId = id,
                currentPassword = oldPass,
                newPassword = newPass,
                expectedSessionGeneration = u1.sessionGeneration
            )
            assertEquals(
                ProtectedNotePasswordChangeOutcome.Success(
                    sessionGeneration = u1.sessionGeneration,
                    sessionPreserved = true
                ),
                change
            )

            assertTrue(repository.isSessionActiveForNote(id))
            assertTrue(vault.hasActiveSession(id))
            assertEquals(u1.sessionGeneration, repository.getCurrentSessionGenerationForTest(id))
            val fpAfter = repository.getSessionEnvelopeFingerprintForTest(id)
            assertNotNull(fpAfter)
            assertNotEquals(fpBefore, fpAfter)
            assertEquals(repository.getPersistedEnvelopeFingerprintForTest(id), fpAfter)

            val dekAfter = vault.withDekIfActive(id) { it.copyOf() }!!
            try {
                assertTrue(dekBefore.contentEquals(dekAfter))
            } finally {
                CryptoManager.wipe(dekAfter)
            }

            // Leitura imediata no flow segue desbloqueada sem invalidação indevida
            val fromFlow = repository.notesFlow.first().first { it.id == id }
            assertTrue(fromFlow.isUnlockedTemp)
            assertEquals("Título Protegido V1", fromFlow.title)

            // Edição subsequente com a mesma geração funciona e grava sob a nova senha
            val saveAfter = repository.editProtectedNoteV1(
                noteId = id,
                expectedSessionGeneration = u1.sessionGeneration
            ) { cur ->
                cur.copy(title = "Editado Após Troca De Senha")
            }
            assertTrue(saveAfter is ProtectedNoteSaveOutcome.Success)

            repository.lockNote(id)
            assertTrue(repository.unlockAndMigrateNote(id, oldPass) is NoteUnlockOutcome.Failure)
            val reopened = repository.unlockAndMigrateNote(id, newPass) as NoteUnlockOutcome.Success
            assertEquals("Editado Após Troca De Senha", reopened.unlockedNote.title)
        } finally {
            CryptoManager.wipe(dekBefore)
        }
    }

    @Test
    fun `B4_wrong current password keeps persisted envelope unchanged and keeps active session valid`() = runBlocking {
        val id = "b4-wrong-cur-pass"
        val realPass = "SenhaCorreta!B4"
        seedLegacyLockedEntity(id, password = realPass)

        val u1 = repository.unlockAndMigrateNote(id, realPass) as NoteUnlockOutcome.Success
        val envBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)

        val wrongOutcome = repository.changeProtectedNoteV1Password(
            noteId = id,
            currentPassword = "SenhaAtualErrada!B4",
            newPassword = "NovaSenhaValida!B4",
            expectedSessionGeneration = u1.sessionGeneration
        )
        assertEquals(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.AuthenticationFailed), wrongOutcome)

        assertEquals(envBefore, db.noteDao().getById(id)!!.encryptedEnvelopeJson)
        assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
        assertTrue(repository.isSessionActiveForNote(id))
        assertEquals(u1.sessionGeneration, repository.getCurrentSessionGenerationForTest(id))

        // Sessão segue totalmente utilizável
        val editRes = repository.editProtectedNoteV1(id, u1.sessionGeneration) { it.copy(body = "Editado Pós Erro") }
        assertTrue(editRes is ProtectedNoteSaveOutcome.Success)

        repository.lockNote(id)
        val reopened = repository.unlockAndMigrateNote(id, realPass) as NoteUnlockOutcome.Success
        assertEquals("Editado Pós Erro", reopened.unlockedNote.body)
    }

    @Test
    fun `B5_password rotation preserves all non-crypto metadata updatedAt timeFormatted folder pin trash scan and hint`() = runBlocking {
        val id = "b5-preserve-meta"
        val oldPass = "SenhaAtual!B5"
        val newPass = "NovaSenha!B5"
        seedLegacyLockedEntity(
            id = id,
            folderId = "cofre",
            password = oldPass,
            passwordHint = "Dica B5",
            isPinned = true,
            hasScan = true
        )

        val u1 = repository.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
        // Marca soft delete para validar preservação de deletedAt também
        repository.softDeleteNote(id)
        val before = db.noteDao().getById(id)!!
        assertNotNull(before.deletedAt)

        val outcome = repository.changeProtectedNoteV1Password(
            noteId = id,
            currentPassword = oldPass,
            newPassword = newPass,
            expectedSessionGeneration = u1.sessionGeneration
        )
        assertTrue(outcome is ProtectedNotePasswordChangeOutcome.Success)

        val after = db.noteDao().getById(id)!!
        assertEquals(before.folderId, after.folderId)
        assertEquals(before.isPinned, after.isPinned)
        assertEquals(before.deletedAt, after.deletedAt)
        assertEquals(before.hasScan, after.hasScan)
        assertEquals(before.updatedAt, after.updatedAt)
        assertEquals(before.timeFormatted, after.timeFormatted)
        assertEquals(before.dateCategory, after.dateCategory)
        assertZeroCleartextInV1Entity(after)
        assertNotEquals(before.encryptedEnvelopeJson, after.encryptedEnvelopeJson)

        val noteInMemory = repository.getNoteById(id)!!
        assertEquals("Dica B5", noteInMemory.passwordHint)
        assertEquals("cofre", noteInMemory.folderId)
        assertTrue(noteInMemory.isPinned)
        assertTrue(noteInMemory.hasScan)
        assertEquals(before.updatedAt, noteInMemory.updatedAt)
    }

    @Test
    fun `B_guards_rejects V0 unlocked unknown cryptoVersion closed session wrong generation and missing note`() = runBlocking {
        // ID vazio -> NoteNotFound; nota inexistente sem sessão ativa -> SessionClosed
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.NoteNotFound),
            repository.changeProtectedNoteV1Password("", "123456", "abcdef")
        )
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.changeProtectedNoteV1Password("inexistente", "123456", "abcdef")
        )

        // Nota desbloqueada
        val unlockedNote = repository.createNote("notas", "Livre", "Texto")
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.changeProtectedNoteV1Password(unlockedNote.id, "123456", "abcdef")
        )

        // Nota V0 legada
        val v0Id = "guard-v0"
        seedLegacyLockedEntity(v0Id, password = "SenhaV0!2026")
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.changeProtectedNoteV1Password(v0Id, "SenhaV0!2026", "NovaV0!2026")
        )

        // Nota V1 fechada -> SessionClosed; geração divergente -> SessionClosed
        val v1Id = "guard-v1"
        seedLegacyLockedEntity(v1Id, password = "SenhaV1!2026")
        val u1 = repository.unlockAndMigrateNote(v1Id, "SenhaV1!2026") as NoteUnlockOutcome.Success
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.changeProtectedNoteV1Password(v1Id, "SenhaV1!2026", "NovaV1!2026", expectedSessionGeneration = u1.sessionGeneration + 99)
        )
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidNewPassword),
            repository.changeProtectedNoteV1Password(v1Id, "SenhaV1!2026", "", expectedSessionGeneration = u1.sessionGeneration)
        )
        repository.lockNote(v1Id)
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed),
            repository.changeProtectedNoteV1Password(v1Id, "SenhaV1!2026", "NovaV1!2026")
        )

        // Versão criptográfica desconhecida -> UnsupportedCryptoVersion
        val u2 = repository.unlockAndMigrateNote(v1Id, "SenhaV1!2026") as NoteUnlockOutcome.Success
        val v1Entity = db.noteDao().getById(v1Id)!!
        db.noteDao().upsert(v1Entity.copy(cryptoVersion = 99))
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion),
            repository.changeProtectedNoteV1Password(v1Id, "SenhaV1!2026", "NovaV1!2026", expectedSessionGeneration = u2.sessionGeneration)
        )

        // Nota removida do banco enquanto sessão ativa existia -> NoteNotFound
        db.noteDao().deleteById(v1Id)
        assertEquals(
            ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.NoteNotFound),
            repository.changeProtectedNoteV1Password(v1Id, "SenhaV1!2026", "NovaV1!2026", expectedSessionGeneration = u2.sessionGeneration)
        )
    }

    @Test
    fun `B6_repositoryAndCoordinatorRejectNewPasswordWithOneOrFiveCharsPreservingEnvelopeSessionAndDekAndAcceptSixChars`() = runBlocking {
        assertEquals(6, NoteProtectionCoordinator.MIN_PROTECTED_PASSWORD_LENGTH)

        val id = "b6-min-password-policy"
        val oldPass = "SenhaAtual!B6"
        seedLegacyLockedEntity(id, password = oldPass, title = "Título B6", body = "Corpo íntegro B6")

        val u1 = repository.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
        val envBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
        val fpBefore = repository.getSessionEnvelopeFingerprintForTest(id)
        val dekBefore = vault.withDekIfActive(id) { it.copyOf() }!!

        try {
            // 1. Nova senha com 1 caractere -> rejeitada diretamente pelo repositório sem alterar envelope, sessão ou DEK
            val oneCharOutcome = repository.changeProtectedNoteV1Password(
                noteId = id,
                currentPassword = oldPass,
                newPassword = "a",
                expectedSessionGeneration = u1.sessionGeneration
            )
            assertEquals(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidNewPassword), oneCharOutcome)
            assertEquals(envBefore, db.noteDao().getById(id)!!.encryptedEnvelopeJson)
            assertTrue(repository.isSessionActiveForNote(id))
            assertTrue(vault.hasActiveSession(id))
            assertEquals(u1.sessionGeneration, repository.getCurrentSessionGenerationForTest(id))
            assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
            val dekAfterOneChar = vault.withDekIfActive(id) { it.copyOf() }!!
            try {
                assertArrayEquals(dekBefore, dekAfterOneChar)
            } finally {
                CryptoManager.wipe(dekAfterOneChar)
            }

            // 2. Nova senha com 5 caracteres -> rejeitada diretamente pelo repositório sem alterar envelope, sessão ou DEK
            val fiveCharOutcome = repository.changeProtectedNoteV1Password(
                noteId = id,
                currentPassword = oldPass,
                newPassword = "12345",
                expectedSessionGeneration = u1.sessionGeneration
            )
            assertEquals(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidNewPassword), fiveCharOutcome)
            assertEquals(envBefore, db.noteDao().getById(id)!!.encryptedEnvelopeJson)
            assertTrue(repository.isSessionActiveForNote(id))
            assertTrue(vault.hasActiveSession(id))
            assertEquals(u1.sessionGeneration, repository.getCurrentSessionGenerationForTest(id))
            assertEquals(fpBefore, repository.getSessionEnvelopeFingerprintForTest(id))
            val dekAfterFiveChar = vault.withDekIfActive(id) { it.copyOf() }!!
            try {
                assertArrayEquals(dekBefore, dekAfterFiveChar)
            } finally {
                CryptoManager.wipe(dekAfterFiveChar)
            }

            // 3. Coordenador também rejeita 1 e 5 caracteres e aceita 6 caracteres
            val oldChars = oldPass.toCharArray()
            val oneChar = "x".toCharArray()
            val fiveChars = "12345".toCharArray()
            val sixChars = "123456".toCharArray()
            try {
                val exOne = try {
                    NoteProtectionCoordinator.rewrapV1EnvelopePassword(
                        noteId = id,
                        existingEnvelopeJson = envBefore,
                        currentPasswordChars = oldChars,
                        newPasswordChars = oneChar,
                        newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
                    )
                    null
                } catch (e: NoteProtectionFailureException) {
                    e
                }
                assertEquals(NoteProtectionError.InvalidNewPassword, exOne?.error)

                val exFive = try {
                    NoteProtectionCoordinator.rewrapV1EnvelopePassword(
                        noteId = id,
                        existingEnvelopeJson = envBefore,
                        currentPasswordChars = oldChars,
                        newPasswordChars = fiveChars,
                        newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
                    )
                    null
                } catch (e: NoteProtectionFailureException) {
                    e
                }
                assertEquals(NoteProtectionError.InvalidNewPassword, exFive?.error)

                val coordSixJson = NoteProtectionCoordinator.rewrapV1EnvelopePassword(
                    noteId = id,
                    existingEnvelopeJson = envBefore,
                    currentPasswordChars = oldChars,
                    newPasswordChars = sixChars,
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
                )
                assertNotEquals(envBefore, coordSixJson)
            } finally {
                CryptoManager.wipeChars(oldChars, oneChar, fiveChars, sixChars)
            }

            // 4. Nova senha com exatamente 6 caracteres -> aceita diretamente no repositório preservando sessão e DEK
            val sixCharPass = "123456"
            val sixCharOutcome = repository.changeProtectedNoteV1Password(
                noteId = id,
                currentPassword = oldPass,
                newPassword = sixCharPass,
                expectedSessionGeneration = u1.sessionGeneration
            )
            assertEquals(
                ProtectedNotePasswordChangeOutcome.Success(
                    sessionGeneration = u1.sessionGeneration,
                    sessionPreserved = true
                ),
                sixCharOutcome
            )

            val envAfter = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!
            assertNotEquals(envBefore, envAfter)
            assertTrue(repository.isSessionActiveForNote(id))
            assertEquals(u1.sessionGeneration, repository.getCurrentSessionGenerationForTest(id))
            val dekAfterSixChar = vault.withDekIfActive(id) { it.copyOf() }!!
            try {
                assertArrayEquals(dekBefore, dekAfterSixChar)
            } finally {
                CryptoManager.wipe(dekAfterSixChar)
            }

            repository.lockNote(id)
            assertEquals(
                NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed),
                repository.unlockAndMigrateNote(id, oldPass)
            )
            val reopened = repository.unlockAndMigrateNote(id, sixCharPass) as NoteUnlockOutcome.Success
            assertEquals("Título B6", reopened.unlockedNote.title)
            assertEquals("Corpo íntegro B6", reopened.unlockedNote.body)
        } finally {
            CryptoManager.wipe(dekBefore)
        }
    }

    // -------------------------------------------------------------------------
    // Grupo C — Concorrência, ciclo de vida e atomicidade
    // -------------------------------------------------------------------------

    @Test
    fun `C1_concurrent external envelope change aborts password rotation with ConcurrentModification and invalidates stale session`() = runBlocking {
        val walDb = Room.databaseBuilder(context, AppDatabase::class.java, "etapa2b4_wal.db")
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .allowMainThreadQueries()
            .build()
        val vaultA = NoteSessionVault(trackRetiredBuffersForTest = true)
        val vaultB = NoteSessionVault(trackRetiredBuffersForTest = true)
        val repoA = NotesRepository(context, walDb, prefs, vaultA, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val repoB = NotesRepository(context, walDb, prefs, vaultB, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        try {
            walDb.folderDao().insertAll(
                listOf(
                    FolderEntity(id = "all", name = "Todas no Meu Phone", isSystemRoot = true, sortOrder = 0),
                    FolderEntity(id = "notas", name = "Notas", sortOrder = 1)
                )
            )
            val id = "c1-concurrent-wal"
            val pass = "SenhaInicial!C1"
            val salt = LockUtils.generateSalt()
            val hash = LockUtils.hashPassword(pass, salt)
            walDb.noteDao().upsert(
                NoteEntity(
                    id = id,
                    folderId = "notas",
                    title = "Título C1",
                    body = "Corpo C1",
                    updatedAt = "2026-12-08T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    isLocked = true,
                    lockSalt = salt,
                    lockHash = hash,
                    cryptoVersion = 0
                )
            )

            val uA = repoA.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
            val uB = repoB.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success

            // Repositório A altera conteúdo antes de B gravar troca de senha
            val saveA = repoA.editProtectedNoteV1(id, uA.sessionGeneration) { it.copy(title = "Salvo Por A C1") }
            assertTrue(saveA is ProtectedNoteSaveOutcome.Success)
            val envFromA = walDb.noteDao().getById(id)!!.encryptedEnvelopeJson!!

            // Repositório B tenta trocar senha com sessão obsoleta
            val staleRotate = repoB.changeProtectedNoteV1Password(
                noteId = id,
                currentPassword = pass,
                newPassword = "NovaSenhaSobrescrita!C1",
                expectedSessionGeneration = uB.sessionGeneration
            )
            assertEquals(
                ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.ConcurrentModification),
                staleRotate
            )

            // Envelope de A não foi sobrescrito e sessão de B foi invalidada
            assertEquals(envFromA, walDb.noteDao().getById(id)!!.encryptedEnvelopeJson)
            assertFalse(repoB.isSessionActiveForNote(id))
            assertFalse(vaultB.hasActiveSession(id))
            assertNull(repoB.getSessionEnvelopeFingerprintForTest(id))
            assertTrue(vaultB.isOwnedKeyBufferZeroedForTest(id))

            // Novo desbloqueio com senha antiga recupera edição de A
            val reopenedB = repoB.unlockAndMigrateNote(id, pass) as NoteUnlockOutcome.Success
            assertEquals("Salvo Por A C1", reopenedB.unlockedNote.title)
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
            runCatching { walDb.close() }
            context.deleteDatabase("etapa2b4_wal.db")
        }
    }

    @Test
    fun `C2_concurrent changeProtectedNoteV1Password and editProtectedNoteV1 serialize safely preserving both new password and edited content`() = runBlocking {
        val fastVault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val fastRepo = NotesRepository(context, db, prefs, fastVault, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        try {
            val id = "c2-concurrent-edit-rotate"
            val oldPass = "SenhaAtual!C2"
            val newPass = "NovaSenha!C2"
            seedLegacyLockedEntity(id, password = oldPass, title = "Inicial C2", body = "Corpo Inicial C2")
            val unlocked = fastRepo.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success

            coroutineScope {
                val rotateJob = async(Dispatchers.Default) {
                    fastRepo.changeProtectedNoteV1Password(
                        noteId = id,
                        currentPassword = oldPass,
                        newPassword = newPass,
                        expectedSessionGeneration = unlocked.sessionGeneration
                    )
                }
                val editJob = async(Dispatchers.Default) {
                    fastRepo.editProtectedNoteV1(
                        noteId = id,
                        expectedSessionGeneration = unlocked.sessionGeneration
                    ) { cur ->
                        cur.copy(title = "Título Concorrente C2", body = "Corpo Concorrente C2")
                    }
                }
                assertTrue(rotateJob.await() is ProtectedNotePasswordChangeOutcome.Success)
                assertTrue(editJob.await() is ProtectedNoteSaveOutcome.Success)
            }

            fastRepo.lockNote(id)
            assertEquals(
                NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed),
                fastRepo.unlockAndMigrateNote(id, oldPass)
            )
            val reopened = fastRepo.unlockAndMigrateNote(id, newPass) as NoteUnlockOutcome.Success
            assertEquals("Título Concorrente C2", reopened.unlockedNote.title)
            assertEquals("Corpo Concorrente C2", reopened.unlockedNote.body)
        } finally {
            runCatching { fastVault.close() }
        }
    }

    @Test
    fun `C3_session closure pre-commit aborts without DB mutation and post-commit reports committed change without reopening session`() = runBlocking {
        val fastVault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val fastRepo = NotesRepository(context, db, prefs, fastVault, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        try {
            // Parte 1: Fechamento pré-commit (entre rewrap e gravação)
            val preId = "c3-pre-commit"
            val oldPass = "SenhaAtual!C3"
            val newPassPre = "NovaPre!C3"
            seedLegacyLockedEntity(preId, password = oldPass, title = "C3 Pre")
            val uPre = fastRepo.unlockAndMigrateNote(preId, oldPass) as NoteUnlockOutcome.Success
            val envBeforePre = db.noteDao().getById(preId)!!.encryptedEnvelopeJson!!

            val enteredPre = CountDownLatch(1)
            val releasePre = CompletableDeferred<Unit>()
            fastRepo.onAfterPasswordRewrapBeforeTransactionForTest = { noteId ->
                if (noteId == preId) {
                    enteredPre.countDown()
                    releasePre.await()
                }
            }
            val preJob = async(Dispatchers.Default) {
                fastRepo.changeProtectedNoteV1Password(preId, oldPass, newPassPre, uPre.sessionGeneration)
            }
            assertTrue(enteredPre.await(5, TimeUnit.SECONDS))
            fastRepo.lockNote(preId)
            releasePre.complete(Unit)

            val preOutcome = preJob.await()
            assertEquals(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed), preOutcome)
            assertEquals(envBeforePre, db.noteDao().getById(preId)!!.encryptedEnvelopeJson)
            assertFalse(fastRepo.isSessionActiveForNote(preId))
            assertFalse(fastVault.hasActiveSession(preId))

            // Parte 2: Fechamento pós-commit (depois que a transação confirmou no banco)
            fastRepo.onAfterPasswordRewrapBeforeTransactionForTest = null
            val postId = "c3-post-commit"
            val newPassPost = "NovaPost!C3"
            seedLegacyLockedEntity(postId, password = oldPass, title = "C3 Post")
            val uPost = fastRepo.unlockAndMigrateNote(postId, oldPass) as NoteUnlockOutcome.Success

            fastRepo.onAfterPasswordChangeCommitBeforeSessionUpdateForTest = { noteId ->
                if (noteId == postId) {
                    fastRepo.lockAllNotes()
                }
            }
            val postOutcome = fastRepo.changeProtectedNoteV1Password(postId, oldPass, newPassPost, uPost.sessionGeneration)
            assertEquals(
                ProtectedNotePasswordChangeOutcome.Success(
                    sessionGeneration = uPost.sessionGeneration,
                    sessionPreserved = false
                ),
                postOutcome
            )
            // Sessão NÃO é reaberta após lockAllNotes
            assertFalse(fastRepo.isSessionActiveForNote(postId))
            assertFalse(fastVault.hasActiveSession(postId))
            assertNull(fastRepo.getSessionEnvelopeFingerprintForTest(postId))
            // Banco já possui a nova senha efetivada
            assertEquals(
                NoteUnlockOutcome.Failure(NoteProtectionError.AuthenticationFailed),
                fastRepo.unlockAndMigrateNote(postId, oldPass)
            )
            val reopenedPost = fastRepo.unlockAndMigrateNote(postId, newPassPost) as NoteUnlockOutcome.Success
            assertEquals("C3 Post", reopenedPost.unlockedNote.title)
        } finally {
            runCatching { fastVault.close() }
        }
    }

    @Test
    fun `C3_SQLite exception inside transaction rolls back preserves original password and active session`() = runBlocking {
        val fastVault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val fastRepo = NotesRepository(context, db, prefs, fastVault, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        try {
            val id = "c3-sqlite-error"
            val oldPass = "SenhaAtual!Sql"
            seedLegacyLockedEntity(id, password = oldPass, title = "Intacto Sql")
            val u1 = fastRepo.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
            val envBefore = db.noteDao().getById(id)!!.encryptedEnvelopeJson!!

            fastRepo.onInsidePasswordChangeTransactionBeforeWriteForTest = { noteId ->
                if (noteId == id) throw SQLiteException("Simulated I/O failure")
            }

            val outcome = fastRepo.changeProtectedNoteV1Password(id, oldPass, "NovaSql!Fail", u1.sessionGeneration)
            assertEquals(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.PersistenceFailed), outcome)
            assertEquals(envBefore, db.noteDao().getById(id)!!.encryptedEnvelopeJson)
            assertTrue(fastRepo.isSessionActiveForNote(id))

            fastRepo.lockNote(id)
            val reopened = fastRepo.unlockAndMigrateNote(id, oldPass) as NoteUnlockOutcome.Success
            assertEquals("Intacto Sql", reopened.unlockedNote.title)
        } finally {
            runCatching { fastVault.close() }
        }
    }

    @Test
    fun `C4_cross note isolation ensures rotating note A never impacts note B password envelope or session`() = runBlocking {
        val fastVault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val fastRepo = NotesRepository(context, db, prefs, fastVault, kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        try {
            val idA = "c4-note-a"
            val idB = "c4-note-b"
            val passA = "SenhaNotaA!C4"
            val passB = "SenhaNotaB!C4"
            val newPassA = "NovaSenhaA!C4"

            seedLegacyLockedEntity(idA, password = passA, title = "Nota A")
            seedLegacyLockedEntity(idB, password = passB, title = "Nota B")

            val uA = fastRepo.unlockAndMigrateNote(idA, passA) as NoteUnlockOutcome.Success
            val uB = fastRepo.unlockAndMigrateNote(idB, passB) as NoteUnlockOutcome.Success
            val envBBefore = db.noteDao().getById(idB)!!.encryptedEnvelopeJson!!
            val fpBBefore = fastRepo.getSessionEnvelopeFingerprintForTest(idB)

            val changeA = fastRepo.changeProtectedNoteV1Password(idA, passA, newPassA, uA.sessionGeneration)
            assertTrue(changeA is ProtectedNotePasswordChangeOutcome.Success)

            assertEquals(envBBefore, db.noteDao().getById(idB)!!.encryptedEnvelopeJson)
            assertEquals(fpBBefore, fastRepo.getSessionEnvelopeFingerprintForTest(idB))
            assertTrue(fastRepo.isSessionActiveForNote(idB))
            assertEquals(uB.sessionGeneration, fastRepo.getCurrentSessionGenerationForTest(idB))

            fastRepo.lockAllNotes()
            assertEquals("Nota A", (fastRepo.unlockAndMigrateNote(idA, newPassA) as NoteUnlockOutcome.Success).unlockedNote.title)
            assertEquals("Nota B", (fastRepo.unlockAndMigrateNote(idB, passB) as NoteUnlockOutcome.Success).unlockedNote.title)
        } finally {
            runCatching { fastVault.close() }
        }
    }

    // -------------------------------------------------------------------------
    // Grupo D — UI e ViewModel (Compose + Robolectric)
    // -------------------------------------------------------------------------

    private fun renderEditorForNote(note: Note) {
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                NoteEditorScreen(
                    note = note,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = {},
                    onUpdateBodyAndSpans = { _, _, _, _, _ -> },
                    onUpdateFormat = {},
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { false },
                    onDeleteNote = {},
                    onMoveNote = {},
                    onNewNote = {},
                    onUndo = {},
                    onRedo = {},
                    onShowToast = {}
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `D1_changePasswordMenuVisibleForUnlockedV1_andHiddenForClosedV1_V0_andUnlockedNote`() {
        val base = Note(
            id = "ui-d1",
            folderId = "notas",
            title = "Nota Teste",
            body = "Corpo",
            updatedAt = "2026-12-08T10:00:00Z",
            timeFormatted = "10:00"
        )

        // V1 desbloqueada -> opção visível
        val unlockedV1 = base.copy(isLocked = true, isUnlockedTemp = true, cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1)
        renderEditorForNote(unlockedV1)
        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_menu_change_password").assertIsDisplayed()
        composeRule.onNodeWithText("Alterar senha").assertIsDisplayed()
    }

    @Test
    fun `D1b_changePasswordMenuHiddenForClosedV1_V0_andUnlockedNotes`() {
        val base = Note(
            id = "ui-d1b",
            folderId = "notas",
            title = "Nota",
            body = "Corpo",
            updatedAt = "2026-12-08T10:00:00Z",
            timeFormatted = "10:00"
        )

        // V1 fechada -> oculta
        renderEditorForNote(base.copy(isLocked = true, isUnlockedTemp = false, cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1))
        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_menu_change_password").assertDoesNotExist()
    }

    @Test
    fun `D1c_changePasswordMenuHiddenForLegacyV0Note`() {
        val v0LockedUnlocked = Note(
            id = "ui-v0",
            folderId = "notas",
            title = "V0",
            body = "Corpo",
            updatedAt = "2026-12-08T10:00:00Z",
            timeFormatted = "10:00",
            isLocked = true,
            isUnlockedTemp = true,
            cryptoVersion = 0
        )
        renderEditorForNote(v0LockedUnlocked)
        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_menu_change_password").assertDoesNotExist()
    }

    @Test
    fun `D1d_changePasswordMenuHiddenForUnlockedNote`() {
        val unlocked = Note(
            id = "ui-unlocked",
            folderId = "notas",
            title = "Livre",
            body = "Corpo",
            updatedAt = "2026-12-08T10:00:00Z",
            timeFormatted = "10:00",
            isLocked = false,
            isUnlockedTemp = false,
            cryptoVersion = 0
        )
        renderEditorForNote(unlocked)
        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_menu_change_password").assertDoesNotExist()
    }

    @Test
    fun `D2_changePasswordDialog_validatesRequiredFieldsMismatchSamePasswordAndBlocksDuplicateSubmits`() {
        val submitCount = AtomicInteger(0)
        val pendingGate = CompletableDeferred<ProtectedNotePasswordChangeOutcome>()

        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                ChangePasswordDialog(
                    onDismiss = {},
                    onChangePassword = { _, _ ->
                        submitCount.incrementAndGet()
                        pendingGate.await()
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("change_password_submit_button").assertIsNotEnabled()

        // Nova senha igual à atual
        composeRule.onNodeWithTag("change_password_current_input").performTextReplacement("Senha123!")
        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("Senha123!")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("Senha123!")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("A nova senha deve ser diferente da senha atual.").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_submit_button").assertIsNotEnabled()

        // Nova senha curta
        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("12345")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("12345")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Use pelo menos 6 caracteres na nova senha.").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_submit_button").assertIsNotEnabled()

        // Confirmação divergente
        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("NovaSenha!456")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("As novas senhas não coincidem.").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_submit_button").assertIsNotEnabled()

        // Confirmação igual e senha válida -> habilita envio e bloqueia cliques repetidos enquanto processa
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("NovaSenha!456")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("change_password_submit_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        // Durante processamento em andamento, botão fica desabilitado e não aceita novo disparo
        composeRule.onNodeWithTag("change_password_submit_button").assertIsNotEnabled()
        assertEquals(1, submitCount.get())

        // Erro retornado é exibido com clareza no formulário
        pendingGate.complete(ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.AuthenticationFailed))
        composeRule.waitForIdle()
        composeRule.onNodeWithText(NoteProtectionError.AuthenticationFailed.userMessage).assertIsDisplayed()
    }

    @Test
    fun `D2b_changePasswordDialog_displaysClearMessagesForPersistenceConflictAndSessionClosed`() {
        var nextError: NoteProtectionError = NoteProtectionError.PersistenceFailed
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                ChangePasswordDialog(
                    onDismiss = {},
                    onChangePassword = { _, _ ->
                        ProtectedNotePasswordChangeOutcome.Failure(nextError)
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("change_password_current_input").performTextReplacement("SenhaAtual!1")
        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("NovaSenha!2")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("NovaSenha!2")
        composeRule.waitForIdle()

        for (error in listOf(
            NoteProtectionError.PersistenceFailed,
            NoteProtectionError.ConcurrentModification,
            NoteProtectionError.SessionClosed
        )) {
            nextError = error
            composeRule.onNodeWithTag("change_password_submit_button").assertIsEnabled().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(error.userMessage).assertIsDisplayed()
        }
    }

    @Test
    fun `D2c_changePasswordDialog_resetsSubmittingViaTryFinallyOnUnexpectedExceptionAndDisplaysControlledError`() {
        val attempts = AtomicInteger(0)
        var dismissed = false
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                ChangePasswordDialog(
                    onDismiss = { dismissed = true },
                    onChangePassword = { _, _ ->
                        if (attempts.incrementAndGet() == 1) {
                            throw IllegalStateException("Falha interna segredo-nao-vazar")
                        }
                        ProtectedNotePasswordChangeOutcome.Success(sessionGeneration = 1L, sessionPreserved = true)
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("change_password_current_input").performTextReplacement("SenhaAtual!1")
        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("NovaSenha!2")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("NovaSenha!2")
        composeRule.waitForIdle()

        // 1a tentativa lança exceção inesperada -> finally libera isSubmitting e exibe mensagem controlada
        composeRule.onNodeWithTag("change_password_submit_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertFalse(dismissed)
        composeRule.onNodeWithTag("change_password_error").assertIsDisplayed()
        composeRule.onNodeWithText("Não foi possível concluir a alteração de senha. Tente novamente.").assertIsDisplayed()
        composeRule.onNodeWithText("segredo-nao-vazar", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("change_password_submit_button").assertIsEnabled()
        composeRule.onNodeWithTag("change_password_cancel_button").assertIsEnabled()
        composeRule.onNodeWithTag("change_password_current_input").assertIsEnabled()

        // 2a tentativa após recuperação funciona normalmente
        composeRule.onNodeWithTag("change_password_submit_button").performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
        assertEquals(2, attempts.get())
    }

    @Test
    fun `D3_endToEndViewModelAndUI_changesV1Password_keepsEditorUnlocked_andPersistsNewPassword`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!
            vm.updateNoteTitle(noteId, "Nota UI 2B4")
            vm.updateNoteBodyAndSpans(noteId, "Conteúdo UI 2B4", null)
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.title == "Nota UI 2B4"
            }

            val oldPass = "SenhaVm!2B4Old"
            val newPass = "SenhaVm!2B4New"
            vm.lockNoteWithPassword(noteId, oldPass, "Dica VM 2B4")
            waitUntilMainLooperIdle {
                vm.notes.value.any { it.id == noteId && it.isLocked && it.isV1ProtectedClosed }
            }

            // Desbloqueia migrando para V1
            vm.openNote(vm.notes.value.first { it.id == noteId })
            vm.submitUnlockPendingNote(oldPass)
            waitUntilMainLooperIdle {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.isUnlockedTemp == true &&
                    vm.currentNote.value?.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1
            }

            // Renderiza NoteEditorScreen conectada ao ViewModel real
            composeRule.setContent {
                AnoteVoceTheme(darkTheme = false) {
                    val active = vm.currentNote.value
                    if (active != null) {
                        NoteEditorScreen(
                            note = active,
                            folderName = "Notas",
                            movableFolders = emptyList(),
                            canUndo = false,
                            canRedo = false,
                            editorRevision = 0,
                            onBack = {},
                            onUpdateTitle = { vm.updateNoteTitle(active.id, it) },
                            onUpdateBodyAndSpans = { _, _, _, _, _ -> },
                            onUpdateFormat = {},
                            onUpdatePageBackground = {},
                            onUpdatePageColor = {},
                            onUpdateChecklist = { _, _ -> },
                            onUpdateTable = { _, _, _, _ -> },
                            onAttachScan = {},
                            onTogglePin = {},
                            onLockNoteWithPassword = { _, _ -> },
                            onVerifyAndRemoveLock = { false },
                            onChangeProtectedNotePassword = { cur, next ->
                                vm.changeProtectedNoteV1Password(active.id, cur, next)
                            },
                            onDeleteNote = {},
                            onMoveNote = {},
                            onNewNote = {},
                            onUndo = {},
                            onRedo = {},
                            onShowToast = { vm.showToast(it) }
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // Abre menu e aciona Alterar senha
            composeRule.onNodeWithTag("editor_more_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("editor_menu_change_password").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // Primeiro testa senha atual incorreta -> mantém modal aberto com mensagem clara
            composeRule.onNodeWithTag("change_password_current_input").performTextInput("SenhaErrada!2B4")
            composeRule.onNodeWithTag("change_password_new_input").performTextInput(newPass)
            composeRule.onNodeWithTag("change_password_confirm_input").performTextInput(newPass)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("change_password_submit_button").performClick()
            waitUntilMainLooperIdle { false }
            composeRule.waitForIdle()
            composeRule.onNodeWithText(NoteProtectionError.AuthenticationFailed.userMessage).assertIsDisplayed()

            // Corrige com senha atual correta -> conclui troca, fecha diálogo, exibe toast e mantém editor aberto
            // Limpa e reinsere senha atual através do estado abrindo novo input via seleção/substituição no nó?
            // Mais limpo: fecha/reabre ou edita com current input existente não tem clear — reabrimos para preencher limpo.
            composeRule.onNodeWithTag("change_password_cancel_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("editor_more_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("editor_menu_change_password").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("change_password_current_input").performTextInput(oldPass)
            composeRule.onNodeWithTag("change_password_new_input").performTextInput(newPass)
            composeRule.onNodeWithTag("change_password_confirm_input").performTextInput(newPass)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("change_password_submit_button").performClick()

            waitUntilMainLooperIdle {
                vm.toastMessage.value == "Senha alterada com sucesso."
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("change_password_dialog").assertDoesNotExist()
            assertEquals(ViewMode.NOTE_EDITOR, vm.viewMode.value)
            assertTrue(vm.currentNote.value?.isUnlockedTemp == true)

            // Editor permanece funcional após troca de senha
            vm.updateNoteTitle(noteId, "Nota Editada Pós Troca")
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.title == "Nota Editada Pós Troca"
            }

            // Bloqueia tudo e valida que senha antiga falha e senha nova abre com conteúdo editado
            vm.lockAllNotes()
            waitUntilMainLooperIdle {
                vm.viewMode.value == ViewMode.NOTES_LIST && !vm.getRepositoryForTest().isSessionActiveForNote(noteId)
            }

            val closed = vm.notes.value.first { it.id == noteId }
            vm.openNote(closed)
            vm.submitUnlockPendingNote(oldPass)
            waitUntilMainLooperIdle { vm.unlockError.value }
            assertEquals(NoteProtectionError.AuthenticationFailed.userMessage, vm.unlockErrorMessage.value)

            vm.submitUnlockPendingNote(newPass)
            waitUntilMainLooperIdle {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.currentNote.value?.isUnlockedTemp == true
            }
            assertEquals("Nota Editada Pós Troca", vm.currentNote.value?.title)
            assertEquals("Conteúdo UI 2B4", vm.currentNote.value?.body)
            assertEquals("Dica VM 2B4", vm.currentNote.value?.passwordHint)
        } finally {
            vm.clearForTest()
        }
    }
}
