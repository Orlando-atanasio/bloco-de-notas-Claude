package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.NoteFormat
import com.example.data.model.TableData
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.LockUtils
import com.example.utils.NoteProtectionError
import com.example.utils.NoteSessionClosedException
import com.example.utils.NoteSessionVault
import com.example.utils.NoteSessionVaultClosedException
import com.example.utils.NoteUnlockOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoteMigrationIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: NotesPreferences
    private lateinit var vault: NoteSessionVault
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("anote_voce.db")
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
                    FolderEntity(id = "custom", name = "Cofre Pessoal", sortOrder = 2)
                )
            )
        }
    }

    @After
    fun tearDown() {
        runCatching { vault.close() }
        db.close()
        File(context.filesDir, "media").deleteRecursively()
        File(context.cacheDir, "shared_files").deleteRecursively()
        context.deleteDatabase("anote_voce.db")
    }

    private fun seedLegacyLockedEntity(
        id: String = "legacy-note-1",
        folderId: String = "custom",
        password: String = "SenhaForte!2026",
        title: String = "Título Secreto",
        body: String = "Corpo confidencial com acentuação: éàçõ",
        subtitle: String? = "Subtítulo confidencial",
        passwordHint: String? = "Dica confidencial da senha",
        checklistJson: String? = """[{"id":"c1","text":"Item 1","checked":false},{"id":"c2","text":"Item 2","checked":true}]""",
        tableJson: String? = """[{"id":"table_0","headers":["Banco","Agência"],"rows":[["001","1234-5"]],"position":5,"beforeChecklist":true}]""",
        formatJson: String? = """{"hierarchy":"heading","bold":true,"italic":false,"underline":true,"strikethrough":false,"checklistPosition":12,"tablePosition":5,"tableBeforeChecklist":true}""",
        bodySpansJson: String? = """[{"text":"Corpo ","bold":true,"color":"#112233"},{"text":"confidencial","bg":"#FFFF00","italic":true}]""",
        pageBackground: String? = "lines",
        pageColor: String? = "#FACC15",
        hasScan: Boolean = false,
        scanDataUrl: String? = null,
        drawingDataUrl: String? = null,
        isPinned: Boolean = true,
        deletedAt: String? = null
    ): NoteEntity {
        val salt = LockUtils.generateSalt()
        val hash = LockUtils.hashPassword(password, salt)
        val entity = NoteEntity(
            id = id,
            folderId = folderId,
            title = title,
            body = body,
            updatedAt = "2026-12-06T12:00:00Z",
            timeFormatted = "12:00",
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
            deletedAt = deletedAt,
            formatJson = formatJson,
            bodySpansJson = bodySpansJson,
            pageBackground = pageBackground,
            pageColor = pageColor,
            cryptoVersion = 0,
            encryptedEnvelopeJson = null,
            encryptedScanPath = null
        )
        runBlocking { db.noteDao().upsert(entity) }
        return entity
    }

    @Test
    fun `01_legacy unlock migrates on demand to V1 clears cleartext and registers DEK`() = runBlocking {
        val legacy = seedLegacyLockedEntity(password = "segredo-2026")

        val outcome = repository.unlockAndMigrateNote(legacy.id, "segredo-2026")
        assertTrue(outcome is NoteUnlockOutcome.Success)
        val success = outcome as NoteUnlockOutcome.Success
        assertTrue(success.migratedFromLegacy)
        assertEquals("Título Secreto", success.unlockedNote.title)
        assertEquals(1, success.unlockedNote.cryptoVersion)
        assertTrue(success.unlockedNote.isUnlockedTemp)

        val persisted = db.noteDao().getById(legacy.id)
        assertNotNull(persisted)
        persisted!!
        assertEquals(CryptoConfig.CRYPTO_VERSION_V1, persisted.cryptoVersion)
        assertTrue(persisted.isLocked)
        assertNull(persisted.lockSalt)
        assertNull(persisted.lockHash)
        assertNull(persisted.passwordHint)
        assertEquals("", persisted.title)
        assertEquals("", persisted.body)
        assertNull(persisted.subtitle)
        assertNull(persisted.checklistJson)
        assertNull(persisted.tableJson)
        assertNull(persisted.formatJson)
        assertNull(persisted.bodySpansJson)
        assertNull(persisted.pageBackground)
        assertNull(persisted.pageColor)
        assertNull(persisted.scanDataUrl)
        assertNull(persisted.drawingDataUrl)
        assertNotNull(persisted.encryptedEnvelopeJson)

        val parsedEnvelope = CryptoManager.parseEncryptedNoteEnvelopeJson(persisted.encryptedEnvelopeJson!!)
        CryptoManager.validateEncryptedNoteEnvelope(parsedEnvelope)
        assertTrue(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `02_incorrect legacy password is rejected without modifying DB or opening vault session`() = runBlocking {
        val legacy = seedLegacyLockedEntity(password = "SenhaCorreta!")

        val outcome = repository.unlockAndMigrateNote(legacy.id, "SenhaErrada!")
        assertTrue(outcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.IncorrectLegacyPassword, (outcome as NoteUnlockOutcome.Failure).error)

        val after = db.noteDao().getById(legacy.id)!!
        assertEquals(0, after.cryptoVersion)
        assertNull(after.encryptedEnvelopeJson)
        assertEquals(legacy.lockSalt, after.lockSalt)
        assertEquals(legacy.lockHash, after.lockHash)
        assertEquals("Título Secreto", after.title)
        assertEquals("Corpo confidencial com acentuação: éàçõ", after.body)
        assertFalse(vault.hasActiveSession(legacy.id))
        assertEquals(0, vault.activeSessionCount())
    }

    @Test
    fun `03_constant time LockUtils verifyPassword handles valid, wrong, uppercase, and malformed hex`() {
        val salt = LockUtils.generateSalt()
        val hash = LockUtils.hashPassword("abc123", salt)
        assertTrue(LockUtils.verifyPassword("abc123", salt, hash))
        assertTrue(LockUtils.verifyPassword("abc123", salt, hash.uppercase()))
        assertFalse(LockUtils.verifyPassword("abc124", salt, hash))
        assertFalse(LockUtils.verifyPassword("abc123", "zz", hash))
        assertFalse(LockUtils.verifyPassword("abc123", salt, "odd"))
        assertFalse(LockUtils.verifyPassword("abc123", salt, "not-hex-zzzz"))
        assertFalse(LockUtils.verifyPassword("abc123", null, hash))
        assertFalse(LockUtils.verifyPassword("abc123", salt, null))
    }

    @Test
    fun `04_only unlocked legacy note is migrated while other legacy notes and startup remain untouched`() = runBlocking {
        val target = seedLegacyLockedEntity(id = "legacy-target", password = "p1")
        val untouched = seedLegacyLockedEntity(id = "legacy-untouched", password = "p2", title = "Outra Legada")

        // Inicialização nunca faz migração em lote automática.
        repository.initializeIfNeeded()
        assertEquals(0, db.noteDao().getById(target.id)!!.cryptoVersion)
        assertEquals(0, db.noteDao().getById(untouched.id)!!.cryptoVersion)

        val outcome = repository.unlockAndMigrateNote(target.id, "p1")
        assertTrue(outcome is NoteUnlockOutcome.Success)

        val targetAfter = db.noteDao().getById(target.id)!!
        val untouchedAfter = db.noteDao().getById(untouched.id)!!
        assertEquals(1, targetAfter.cryptoVersion)
        assertNotNull(targetAfter.encryptedEnvelopeJson)

        assertEquals(0, untouchedAfter.cryptoVersion)
        assertNull(untouchedAfter.encryptedEnvelopeJson)
        assertEquals("Outra Legada", untouchedAfter.title)
        assertNotNull(untouchedAfter.lockSalt)
        assertNotNull(untouchedAfter.lockHash)
        assertFalse(vault.hasActiveSession(untouched.id))
    }

    @Test
    fun `05_full note content checklist tables format spans colors hint and attachments round trip faithfully`() = runBlocking {
        val mediaDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val attachmentFile = File(mediaDir, "scan_mig_test.jpg").apply {
            writeBytes(byteArrayOf(10, 20, 30, 40, 50))
        }

        val legacy = seedLegacyLockedEntity(
            id = "rich-legacy",
            password = "RichPassword#99",
            hasScan = true,
            scanDataUrl = attachmentFile.absolutePath,
            drawingDataUrl = "data:image/png;base64,QUJDREVGRw=="
        )

        val outcome = repository.unlockAndMigrateNote(legacy.id, "RichPassword#99")
        assertTrue(outcome is NoteUnlockOutcome.Success)
        val unlocked = (outcome as NoteUnlockOutcome.Success).unlockedNote

        assertEquals("Título Secreto", unlocked.title)
        assertEquals("Corpo confidencial com acentuação: éàçõ", unlocked.body)
        assertEquals("Subtítulo confidencial", unlocked.subtitle)
        assertEquals("Dica confidencial da senha", unlocked.passwordHint)
        assertEquals("lines", unlocked.pageBackground)
        assertEquals("#FACC15", unlocked.pageColor)
        assertTrue(unlocked.hasScan)
        assertEquals(attachmentFile.absolutePath, unlocked.scanDataUrl)
        assertEquals("data:image/png;base64,QUJDREVGRw==", unlocked.drawingDataUrl)

        // Checklist
        assertEquals(2, unlocked.checklist?.size)
        assertEquals("Item 1", unlocked.checklist?.get(0)?.text)
        assertFalse(unlocked.checklist?.get(0)?.checked ?: true)
        assertEquals("Item 2", unlocked.checklist?.get(1)?.text)
        assertTrue(unlocked.checklist?.get(1)?.checked ?: false)

        // Tables & Format & Spans
        val tables = unlocked.resolvedTables()
        assertEquals(1, tables.size)
        assertEquals(listOf("Banco", "Agência"), tables[0].headers)
        assertEquals(listOf(listOf("001", "1234-5")), tables[0].rows)
        assertEquals("heading", unlocked.format?.hierarchy)
        assertEquals(true, unlocked.format?.bold)
        assertEquals(true, unlocked.format?.underline)
        assertEquals(12, unlocked.format?.checklistPosition)
        assertEquals(2, unlocked.bodySpans?.size)
        assertEquals("#112233", unlocked.bodySpans?.get(0)?.color)
        assertEquals("#FFFF00", unlocked.bodySpans?.get(1)?.bg)

        // Arquivo físico do anexo preservado intacto em disco.
        assertTrue(attachmentFile.exists())
        assertEquals(5, attachmentFile.readBytes().size)

        // Entidade no DB não contém nenhum campo sensível em claro, incluindo passwordHint e scanDataUrl.
        val entity = db.noteDao().getById(legacy.id)!!
        assertNull(entity.passwordHint)
        assertNull(entity.scanDataUrl)
        assertNull(entity.drawingDataUrl)
        assertNull(entity.checklistJson)
        assertNull(entity.tableJson)
        assertNull(entity.formatJson)
        assertNull(entity.bodySpansJson)
    }

    @Test
    fun `06_transaction rollback preserves legacy entity and leaves zero active session`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "rollback-note", password = "pass-rollback")
        repository.onInsideMigrationTransactionBeforeWriteForTest = {
            throw SQLiteException("Simulated disk write failure inside transaction")
        }

        val outcome = repository.unlockAndMigrateNote(legacy.id, "pass-rollback")
        assertTrue(outcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.PersistenceFailed, (outcome as NoteUnlockOutcome.Failure).error)

        val persisted = db.noteDao().getById(legacy.id)!!
        assertEquals(0, persisted.cryptoVersion)
        assertNull(persisted.encryptedEnvelopeJson)
        assertEquals("Título Secreto", persisted.title)
        assertEquals("Corpo confidencial com acentuação: éàçõ", persisted.body)
        assertEquals(legacy.lockSalt, persisted.lockSalt)
        assertEquals(legacy.lockHash, persisted.lockHash)
        assertFalse(vault.hasActiveSession(legacy.id))
        assertEquals(0, vault.activeSessionCount())
    }

    @Test
    fun `07_failure before commit preserves legacy entity and registers no session`() = runBlocking {
        // Caso A: payload acima do limite seguro (1.6 MB -> cabe na entidade legada <2MB, mas excede MAX_PROTECTED_PAYLOAD_BYTES antes do commit)
        val oversized = "A".repeat(1_600_000)
        val legacy = seedLegacyLockedEntity(id = "precommit-fail", password = "pass-pre", body = oversized)

        val outcome = repository.unlockAndMigrateNote(legacy.id, "pass-pre")
        assertTrue(outcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.MigrationFailed, (outcome as NoteUnlockOutcome.Failure).error)

        val persisted = db.noteDao().getById(legacy.id)!!
        assertEquals(0, persisted.cryptoVersion)
        assertNull(persisted.encryptedEnvelopeJson)
        assertEquals(oversized, persisted.body)
        assertFalse(vault.hasActiveSession(legacy.id))

        // Caso B: falha inesperada antes do commit também preserva nota legada sem registrar sessão
        val legacy2 = seedLegacyLockedEntity(id = "precommit-hook-fail", password = "pass-pre2")
        repository.onAfterLegacyVerifiedBeforeCryptoForTest = {
            throw IllegalStateException("Falha simulada antes do commit")
        }
        val outcome2 = repository.unlockAndMigrateNote(legacy2.id, "pass-pre2")
        assertTrue(outcome2 is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.MigrationFailed, (outcome2 as NoteUnlockOutcome.Failure).error)
        val persisted2 = db.noteDao().getById(legacy2.id)!!
        assertEquals(0, persisted2.cryptoVersion)
        assertNull(persisted2.encryptedEnvelopeJson)
        assertFalse(vault.hasActiveSession(legacy2.id))
    }

    @Test
    fun `08_failure in registerSession after commit keeps valid V1 envelope and allows future unlock`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "postcommit-fail", password = "pass-post")
        repository.onAfterMigrationCommitBeforeSessionRegisterForTest = {
            vault.close()
        }

        val firstOutcome = repository.unlockAndMigrateNote(legacy.id, "pass-post")
        assertTrue(firstOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.SessionClosed, (firstOutcome as NoteUnlockOutcome.Failure).error)

        // Envelope V1 foi commitado com sucesso e campos em claro foram limpos.
        val persisted = db.noteDao().getById(legacy.id)!!
        assertEquals(1, persisted.cryptoVersion)
        assertNotNull(persisted.encryptedEnvelopeJson)
        assertNull(persisted.lockSalt)
        assertNull(persisted.lockHash)
        assertEquals("", persisted.title)
        assertEquals("", persisted.body)

        // Nova instância de cofre/repositório em sessão futura abre normalmente usando apenas o envelope V1.
        val nextVault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val nextRepo = NotesRepository(context, db, prefs, nextVault)
        try {
            val secondOutcome = nextRepo.unlockAndMigrateNote(legacy.id, "pass-post")
            assertTrue(secondOutcome is NoteUnlockOutcome.Success)
            val success = secondOutcome as NoteUnlockOutcome.Success
            assertFalse(success.migratedFromLegacy)
            assertEquals("Título Secreto", success.unlockedNote.title)
            assertEquals("Dica confidencial da senha", success.unlockedNote.passwordHint)
            assertTrue(nextVault.hasActiveSession(legacy.id))
        } finally {
            nextVault.close()
        }
    }

    @Test
    fun `09_second unlock of migrated note uses V1 envelope exclusively and rejects wrong password`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "v1-reopen", password = "MySecretV1")
        assertTrue(repository.unlockAndMigrateNote(legacy.id, "MySecretV1") is NoteUnlockOutcome.Success)

        repository.lockAllNotes()
        assertFalse(vault.hasActiveSession(legacy.id))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest(legacy.id))

        // Confirmar que não existe mais hash legado no banco.
        val entityBeforeReopen = db.noteDao().getById(legacy.id)!!
        assertEquals(1, entityBeforeReopen.cryptoVersion)
        assertNull(entityBeforeReopen.lockSalt)
        assertNull(entityBeforeReopen.lockHash)

        // Senha incorreta falha pela autenticação AES-GCM sem fallback.
        val wrongOutcome = repository.unlockAndMigrateNote(legacy.id, "WrongV1Pass")
        assertTrue(wrongOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.AuthenticationFailed, (wrongOutcome as NoteUnlockOutcome.Failure).error)
        assertFalse(vault.hasActiveSession(legacy.id))

        // Senha correta desbloqueia a partir do envelope V1.
        val okOutcome = repository.unlockAndMigrateNote(legacy.id, "MySecretV1")
        assertTrue(okOutcome is NoteUnlockOutcome.Success)
        val ok = okOutcome as NoteUnlockOutcome.Success
        assertFalse(ok.migratedFromLegacy)
        assertEquals("Título Secreto", ok.unlockedNote.title)
        assertEquals("Corpo confidencial com acentuação: éàçõ", ok.unlockedNote.body)
        assertTrue(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `10_tampered envelope or missing envelope JSON fails safely without leaking plaintext`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "tamper-test", password = "TamperPass")
        assertTrue(repository.unlockAndMigrateNote(legacy.id, "TamperPass") is NoteUnlockOutcome.Success)
        repository.lockAllNotes()

        val valid = db.noteDao().getById(legacy.id)!!
        val originalEnvelope = CryptoManager.parseEncryptedNoteEnvelopeJson(valid.encryptedEnvelopeJson!!)

        // Caso A: adulteração de authTagBase64 do conteúdo (Base64 válido com byte alterado)
        val tagBytes = java.util.Base64.getDecoder().decode(originalEnvelope.authTagBase64)
        tagBytes[0] = (tagBytes[0].toInt() xor 0xFF).toByte()
        val tamperedTagBase64 = java.util.Base64.getEncoder().encodeToString(tagBytes)
        val badTagEnvelope = originalEnvelope.copy(authTagBase64 = tamperedTagBase64)
        db.noteDao().upsert(valid.copy(encryptedEnvelopeJson = CryptoManager.toJson(badTagEnvelope)))
        val badTagOutcome = repository.unlockAndMigrateNote(legacy.id, "TamperPass")
        assertTrue(badTagOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.AuthenticationFailed, (badTagOutcome as NoteUnlockOutcome.Failure).error)

        // Caso B: JSON malformado
        db.noteDao().upsert(valid.copy(encryptedEnvelopeJson = "{bad-json"))
        val malformedOutcome = repository.unlockAndMigrateNote(legacy.id, "TamperPass")
        assertTrue(malformedOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.InvalidEnvelope, (malformedOutcome as NoteUnlockOutcome.Failure).error)

        // Caso C: envelope ausente em nota V1
        db.noteDao().upsert(valid.copy(encryptedEnvelopeJson = null))
        val nullOutcome = repository.unlockAndMigrateNote(legacy.id, "TamperPass")
        assertTrue(nullOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.InvalidEnvelope, (nullOutcome as NoteUnlockOutcome.Failure).error)
        assertFalse(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `11_copied envelope from another noteId fails AAD verification`() = runBlocking {
        val noteA = seedLegacyLockedEntity(id = "note-aad-A", password = "SamePassword")
        val noteB = seedLegacyLockedEntity(id = "note-aad-B", password = "SamePassword")
        assertTrue(repository.unlockAndMigrateNote(noteA.id, "SamePassword") is NoteUnlockOutcome.Success)
        repository.lockAllNotes()

        val migratedA = db.noteDao().getById(noteA.id)!!
        // Copia envelope da nota A para nota B (AAD de note-aad-A != note-aad-B)
        db.noteDao().upsert(
            noteB.copy(
                cryptoVersion = 1,
                encryptedEnvelopeJson = migratedA.encryptedEnvelopeJson,
                lockSalt = null,
                lockHash = null
            )
        )

        val outcome = repository.unlockAndMigrateNote(noteB.id, "SamePassword")
        assertTrue(outcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.AuthenticationFailed, (outcome as NoteUnlockOutcome.Failure).error)
        assertFalse(vault.hasActiveSession(noteB.id))
    }

    @Test
    fun `12_unsupported cryptoVersion is rejected cleanly`() = runBlocking {
        val entity = seedLegacyLockedEntity(id = "future-ver", password = "p")
        db.noteDao().upsert(entity.copy(cryptoVersion = 99))

        val futureOutcome = repository.unlockAndMigrateNote(entity.id, "p")
        assertTrue(futureOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.UnsupportedCryptoVersion, (futureOutcome as NoteUnlockOutcome.Failure).error)

        db.noteDao().upsert(entity.copy(cryptoVersion = -1))
        val negOutcome = repository.unlockAndMigrateNote(entity.id, "p")
        assertTrue(negOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.UnsupportedCryptoVersion, (negOutcome as NoteUnlockOutcome.Failure).error)

        val missingOutcome = repository.unlockAndMigrateNote("non-existent-id", "p")
        assertTrue(missingOutcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.NoteNotFound, (missingOutcome as NoteUnlockOutcome.Failure).error)
    }

    @Test
    fun `13_concurrent unlock and migration on same note serializes cleanly with single envelope`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "concurrent-same", password = "ConcurrentPass")
        val startGate = CountDownLatch(1)

        val outcomes = coroutineScope {
            val job1 = async(Dispatchers.Default) {
                startGate.await()
                repository.unlockAndMigrateNote(legacy.id, "ConcurrentPass")
            }
            val job2 = async(Dispatchers.Default) {
                startGate.await()
                repository.unlockAndMigrateNote(legacy.id, "ConcurrentPass")
            }
            startGate.countDown()
            listOf(job1, job2).awaitAll()
        }

        assertTrue(outcomes.all { it is NoteUnlockOutcome.Success })
        val migratedCount = outcomes.count { (it as NoteUnlockOutcome.Success).migratedFromLegacy }
        assertEquals(1, migratedCount)

        val persisted = db.noteDao().getById(legacy.id)!!
        assertEquals(1, persisted.cryptoVersion)
        assertNotNull(persisted.encryptedEnvelopeJson)
        assertTrue(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `14_concurrent migration and lockAllNotes preserves migrated envelope without leaving unlocked session`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "concurrent-lockall", password = "LockPass")
        val verifiedLatch = CountDownLatch(1)
        val resumeMigration = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = {
            verifiedLatch.countDown()
            resumeMigration.await()
        }

        val outcomeDeferred = coroutineScope {
            val unlockJob = async(Dispatchers.Default) {
                repository.unlockAndMigrateNote(legacy.id, "LockPass")
            }
            assertTrue(verifiedLatch.await(5, TimeUnit.SECONDS))
            repository.lockAllNotes()
            resumeMigration.complete(Unit)
            unlockJob.await()
        }

        assertTrue(outcomeDeferred is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.SessionClosed, (outcomeDeferred as NoteUnlockOutcome.Failure).error)
        assertFalse(vault.hasActiveSession(legacy.id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(legacy.id))
    }

    @Test
    fun `15_concurrent migration and permanent purgeNote never resurrects deleted note or leaks session`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "concurrent-purge", password = "PurgePass")
        val inPreCrypto = CountDownLatch(1)
        val proceedAfterPurgeTriggered = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = {
            inPreCrypto.countDown()
            proceedAfterPurgeTriggered.await()
        }

        coroutineScope {
            val unlockJob = async(Dispatchers.Default) {
                repository.unlockAndMigrateNote(legacy.id, "PurgePass")
            }
            assertTrue(inPreCrypto.await(5, TimeUnit.SECONDS))

            val purgeJob = async(Dispatchers.IO) {
                repository.purgeNote(legacy.id)
            }
            // purgeNote aguarda noteMutex(legacy.id); liberamos a continuação da migração.
            proceedAfterPurgeTriggered.complete(Unit)

            unlockJob.await()
            purgeJob.await()
        }

        // Nota apagada definitivamente nunca ressuscita no banco nem mantém sessão no cofre.
        assertNull(db.noteDao().getById(legacy.id))
        assertFalse(vault.hasActiveSession(legacy.id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(legacy.id))
    }

    @Test
    fun `16_concurrent deleteById before DB transaction aborts migration with NoteNotFound`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "race-dao-delete", password = "RacePass")
        val afterCrypto = CountDownLatch(1)
        val allowContinue = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = {
            afterCrypto.countDown()
            allowContinue.await()
        }

        val outcome = coroutineScope {
            val job = async(Dispatchers.Default) {
                repository.unlockAndMigrateNote(legacy.id, "RacePass")
            }
            assertTrue(afterCrypto.await(5, TimeUnit.SECONDS))
            db.noteDao().deleteById(legacy.id)
            allowContinue.complete(Unit)
            job.await()
        }

        assertTrue(outcome is NoteUnlockOutcome.Failure)
        assertEquals(NoteProtectionError.NoteNotFound, (outcome as NoteUnlockOutcome.Failure).error)
        assertNull(db.noteDao().getById(legacy.id))
        assertFalse(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `17_individual lock, global lock, background, and purge invalidate vault sessions and zero buffers`() = runBlocking {
        val n1 = seedLegacyLockedEntity(id = "sess-1", password = "p1")
        val n2 = seedLegacyLockedEntity(id = "sess-2", password = "p2")

        assertTrue(repository.unlockAndMigrateNote(n1.id, "p1") is NoteUnlockOutcome.Success)
        assertTrue(repository.unlockAndMigrateNote(n2.id, "p2") is NoteUnlockOutcome.Success)
        assertTrue(vault.hasActiveSession(n1.id))
        assertTrue(vault.hasActiveSession(n2.id))

        // Bloqueio individual invalida apenas n1 e zera o buffer interno.
        repository.lockNote(n1.id)
        assertFalse(vault.hasActiveSession(n1.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(n1.id))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest(n1.id))
        assertTrue(vault.hasActiveSession(n2.id))

        // Bloqueio global invalida n2 e zera seu buffer interno, mantendo cofre reutilizável.
        repository.lockAllNotes()
        assertFalse(vault.hasActiveSession(n2.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(n2.id))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest(n2.id))

        // Cofre permanece reutilizável após invalidateAll()
        assertTrue(repository.unlockAndMigrateNote(n1.id, "p1") is NoteUnlockOutcome.Success)
        assertTrue(vault.hasActiveSession(n1.id))

        // Exclusão definitiva invalida e zera a sessão correspondente.
        repository.purgeNote(n1.id)
        assertFalse(vault.hasActiveSession(n1.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(n1.id))
    }

    @Test
    fun `18_viewModel lifecycle close terminates NoteSessionVault and locks unlocked migrated notes`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.lockNoteWithPassword(noteId, "SenhaVM123", "Dica VM")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            val lockedNote = vm.notes.value.first { it.id == noteId }
            vm.openNote(lockedNote)
            vm.submitUnlockPendingNote("SenhaVM123")
            waitUntilMainLooperIdle(timeoutMs = 10_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.hasUnlockedNotes.value
            }

            val vmVault = vm.getSessionVaultForTest()
            assertTrue(vmVault.hasActiveSession(noteId))

            // Background invalida sessões sem encerrar o cofre definitivamente.
            vm.onAppBackground()
            assertFalse(vmVault.hasActiveSession(noteId))
            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)

            // Reabre após background.
            val migratedLocked = vm.notes.value.first { it.id == noteId }
            assertEquals(1, migratedLocked.cryptoVersion)
            vm.openNote(migratedLocked)
            vm.submitUnlockPendingNote("SenhaVM123")
            waitUntilMainLooperIdle(timeoutMs = 10_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.hasUnlockedNotes.value
            }
            assertTrue(vmVault.hasActiveSession(noteId))

            // Encerramento do ViewModel chama close() no cofre.
            vm.clearForTest()
            assertFalse(vmVault.hasActiveSession(noteId))
            try {
                vmVault.registerSession("any-note", CryptoManager.generateDek())
                fail("Esperava NoteSessionVaultClosedException após onCleared()")
            } catch (_: NoteSessionVaultClosedException) {
                // Esperado
            }
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `19_removing lock on migrated V1 note restores content and clears envelope cleanly`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "remove-lock-v1", password = "UnlockToRemove")
        assertTrue(repository.unlockAndMigrateNote(legacy.id, "UnlockToRemove") is NoteUnlockOutcome.Success)

        // Senha incorreta não remove bloqueio.
        assertFalse(repository.verifyAndRemoveNoteLock(legacy.id, "WrongPass"))
        val stillMigrated = db.noteDao().getById(legacy.id)!!
        assertTrue(stillMigrated.isLocked)
        assertEquals(1, stillMigrated.cryptoVersion)
        assertNotNull(stillMigrated.encryptedEnvelopeJson)

        // Senha correta remove bloqueio e restaura conteúdo completo.
        assertTrue(repository.verifyAndRemoveNoteLock(legacy.id, "UnlockToRemove"))
        val restored = db.noteDao().getById(legacy.id)!!
        assertFalse(restored.isLocked)
        assertEquals(0, restored.cryptoVersion)
        assertNull(restored.encryptedEnvelopeJson)
        assertNull(restored.lockSalt)
        assertNull(restored.lockHash)
        assertEquals("Título Secreto", restored.title)
        assertEquals("Corpo confidencial com acentuação: éàçõ", restored.body)
        assertFalse(vault.hasActiveSession(legacy.id))
    }

    @Test
    fun `20_common unlocked notes remain unaffected and backup barrier + V1 import remain functional`() = runBlocking {
        val common = repository.createNote("notas", title = "Nota Normal", body = "Conteúdo comum")
        repository.updateNote(common.copy(body = "Conteúdo comum editado"))
        val loadedCommon = repository.notesFlow.first().first { it.id == common.id }
        assertEquals("Conteúdo comum editado", loadedCommon.body)
        assertFalse(loadedCommon.isLocked)
        assertEquals(0, loadedCommon.cryptoVersion)

        // Migra uma nota protegida e comprova que barreira de backup continua bloqueando.
        val legacy = seedLegacyLockedEntity(id = "barrier-v1", password = "BarrierPass")
        assertTrue(repository.unlockAndMigrateNote(legacy.id, "BarrierPass") is NoteUnlockOutcome.Success)
        val currentNotes = repository.notesFlow.first()
        val migratedNoteOpen = currentNotes.first { it.id == legacy.id }
        assertEquals(1, migratedNoteOpen.cryptoVersion)
        assertTrue(migratedNoteOpen.isUnlockedTemp)
        assertTrue(BackupManager.hasLockedNotes(currentNotes))
        val blockedOpen = BackupManager.tryBuildBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            notes = currentNotes,
            profile = UserProfile()
        )
        assertTrue(blockedOpen is BackupBuildResult.Blocked)

        repository.lockAllNotes()
        val closedNotes = repository.notesFlow.first()
        assertTrue(BackupManager.hasLockedNotes(closedNotes))
        val blockedClosed = BackupManager.tryBuildBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            notes = closedNotes,
            profile = UserProfile()
        )
        assertTrue(blockedClosed is BackupBuildResult.Blocked)

        // Importação de backup V1 continua funcionando e nota importada pode ser desbloqueada com migração sob demanda.
        val impSalt = LockUtils.generateSalt()
        val impHash = LockUtils.hashPassword("ImportedPass", impSalt)
        val v1BackupJson = """
            {
              "app": "AnoteVocê",
              "version": 1,
              "exportedAt": "2026-12-06T12:00:00Z",
              "folders": [{"id": "notas", "name": "Notas", "isSmart": false, "isSystemRoot": false}],
              "notes": [
                {
                  "id": "imported-legacy-1",
                  "folderId": "notas",
                  "title": "Importada V1",
                  "body": "Segredo importado",
                  "updatedAt": "2026-12-06T12:00:00Z",
                  "timeFormatted": "12:00",
                  "dateCategory": "Hoje",
                  "isPinned": false,
                  "isLocked": true,
                  "lockSalt": "$impSalt",
                  "lockHash": "$impHash",
                  "passwordHint": "Dica importada"
                }
              ]
            }
        """.trimIndent()
        val tmpFile = File(context.cacheDir, "v1_compat_import.json").apply { writeText(v1BackupJson) }
        try {
            val parseRes = BackupManager.parseBackupFromUri(context, Uri.fromFile(tmpFile))
            assertTrue(parseRes is BackupParseResult.Success)
            val data = (parseRes as BackupParseResult.Success).data
            val (_, addedNotes, _) = repository.importBackup(data.folders, data.notes, data.profile)
            assertEquals(1, addedNotes)

            val unlockImported = repository.unlockAndMigrateNote("imported-legacy-1", "ImportedPass")
            assertTrue(unlockImported is NoteUnlockOutcome.Success)
            val unlocked = (unlockImported as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Importada V1", unlocked.title)
            assertEquals("Segredo importado", unlocked.body)
            assertEquals(1, unlocked.cryptoVersion)
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun `21_metadata ops preserve V1 envelope and unlocked content update reencrypts without cleartext DB leak`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "v1-meta-safe", password = "MetaPass")
        val unlockOutcome = repository.unlockAndMigrateNote(legacy.id, "MetaPass") as NoteUnlockOutcome.Success
        val unlocked = unlockOutcome.unlockedNote

        val originalEntity = db.noteDao().getById(legacy.id)!!
        assertTrue(repository.moveNoteFolder(legacy.id, "notas"))
        assertTrue(repository.togglePin(legacy.id))

        val entityAfterMeta = db.noteDao().getById(legacy.id)!!
        assertEquals(1, entityAfterMeta.cryptoVersion)
        assertEquals(originalEntity.encryptedEnvelopeJson, entityAfterMeta.encryptedEnvelopeJson)
        assertEquals("", entityAfterMeta.title)
        assertEquals("", entityAfterMeta.body)
        assertEquals("notas", entityAfterMeta.folderId)
        assertFalse(entityAfterMeta.isPinned)

        // updateNote por snapshot não deve alterar nota V1
        repository.updateNote(unlocked.copy(isPinned = true, title = "Ignorado", folderId = "outra"))
        assertEquals(originalEntity.encryptedEnvelopeJson, db.noteDao().getById(legacy.id)!!.encryptedEnvelopeJson)

        val editRes = repository.editProtectedNoteV1(
            noteId = legacy.id,
            expectedSessionGeneration = unlockOutcome.sessionGeneration
        ) { current ->
            current.copy(title = "Editado em memória")
        }
        assertTrue(editRes is com.example.utils.ProtectedNoteSaveOutcome.Success)
        val entityAfterContentEdit = db.noteDao().getById(legacy.id)!!
        assertEquals(1, entityAfterContentEdit.cryptoVersion)
        assertNotEquals(originalEntity.encryptedEnvelopeJson, entityAfterContentEdit.encryptedEnvelopeJson)
        assertEquals("notas", entityAfterContentEdit.folderId)
        assertFalse(entityAfterContentEdit.isPinned)
        assertEquals("", entityAfterContentEdit.title)
        assertEquals("", entityAfterContentEdit.body)
        assertNull(entityAfterContentEdit.passwordHint)

        repository.lockAllNotes()
        val reopened = (repository.unlockAndMigrateNote(legacy.id, "MetaPass") as NoteUnlockOutcome.Success).unlockedNote
        assertEquals("Editado em memória", reopened.title)
    }

    private fun waitUntilMainLooperIdle(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
}
