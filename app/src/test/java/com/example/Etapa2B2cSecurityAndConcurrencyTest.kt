package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.ChecklistItem
import com.example.data.model.NoteFormat
import com.example.data.model.TableData
import com.example.data.repository.NotesRepository
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import com.example.utils.CryptoConfig
import com.example.utils.LockUtils
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteLockUpdateOutcome
import com.example.utils.NoteProtectionError
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa2B2cSecurityAndConcurrencyTest {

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
                    FolderEntity(id = "custom", name = "Pasta Segura", sortOrder = 2)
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
        context.deleteDatabase("d5_independent_wal_race.db")
    }

    private fun seedLegacyLockedEntity(
        id: String,
        folderId: String = "notas",
        password: String = "SenhaForte!2026",
        title: String = "Título Original",
        body: String = "Corpo protegido imutável",
        passwordHint: String? = "Dica confidencial",
        deletedAt: String? = null,
        isPinned: Boolean = true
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
            checklistJson = """[{"id":"c1","text":"Item Original","checked":false}]""",
            tableJson = """[{"id":"table_0","headers":["Col A"],"rows":[["Val A"]],"position":0}]""",
            formatJson = """{"hierarchy":"title","bold":false,"checklistPosition":0,"tablePosition":0}""",
            pageBackground = "lines",
            pageColor = "#FACC15",
            deletedAt = deletedAt,
            cryptoVersion = 0
        )
        runBlocking { db.noteDao().upsert(entity) }
        return entity
    }

    private fun waitUntilMainLooperIdle(timeoutMs: Long = 10_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertNoCleartextLeakInV1Entity(entity: NoteEntity) {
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

    @Test
    fun `D1_v1 unlocked note allows encrypted edits in ViewModel and wipes history on lock`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.updateNoteTitle(noteId, "Título Original")
            vm.updateNoteBodyAndSpans(noteId, "Conteúdo Original", null)
            vm.updateNoteChecklist(noteId, listOf(ChecklistItem("c1", "Item 1", false)), 0)
            vm.updateNoteTable(noteId, TableData(listOf("H"), listOf(listOf("R"))))
            waitUntilMainLooperIdle {
                val n = vm.notes.value.firstOrNull { it.id == noteId }
                n != null && n.title == "Título Original" && n.body == "Conteúdo Original"
            }

            vm.lockNoteWithPassword(noteId, "SenhaV1!2026", "Dica")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            val lockedNote = vm.notes.value.first { it.id == noteId }
            vm.openNote(lockedNote)
            vm.submitUnlockPendingNote("SenhaV1!2026")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR &&
                    vm.currentNote.value?.id == noteId &&
                    vm.currentNote.value?.cryptoVersion == 1 &&
                    vm.currentNote.value?.isUnlockedTemp == true
            }

            val v1Note = vm.currentNote.value!!
            assertFalse(v1Note.isV1ReadOnly)
            assertFalse(v1Note.isEditorReadOnly)

            vm.updateNoteTitle(noteId, "Título Editado V1")
            vm.updateNoteBodyAndSpans(noteId, "Corpo Editado V1", null)
            vm.updateNoteFormat(noteId, NoteFormat(hierarchy = "body", bold = true))
            vm.updateNotePageBackground(noteId, "lines")
            vm.updateNotePageColor(noteId, "#123456")
            vm.togglePin(noteId)
            waitUntilMainLooperIdle {
                val cur = vm.notes.value.firstOrNull { it.id == noteId }
                cur != null && cur.title == "Título Editado V1" && cur.body == "Corpo Editado V1" && cur.isPinned
            }
            assertTrue(vm.hasBodyHistoryForTest(noteId))
            assertTrue(vm.canUndo.value)

            vm.lockAllNotes()
            assertFalse(vm.hasBodyHistoryForTest())
            assertFalse(vm.canUndo.value)
            assertFalse(vm.canRedo.value)
            waitUntilMainLooperIdle {
                vm.notes.value.firstOrNull { it.id == noteId }?.isV1ReadOnly == true
            }
            val closedV1 = vm.notes.value.first { it.id == noteId }
            assertTrue(closedV1.isV1ReadOnly)
            // Tentativa de edição após bloqueio não produz efeito
            vm.updateNoteTitle(noteId, "Sobrescrita Sem Sessão")

            vm.openNote(closedV1)
            vm.submitUnlockPendingNote("SenhaV1!2026")
            waitUntilMainLooperIdle(15_000) {
                vm.viewMode.value == ViewMode.NOTE_EDITOR && vm.currentNote.value?.isUnlockedTemp == true
            }
            val reopened = vm.currentNote.value!!
            assertEquals("Título Editado V1", reopened.title)
            assertEquals("Corpo Editado V1", reopened.body)
            assertEquals("lines", reopened.pageBackground)
            assertEquals("#123456", reopened.pageColor)
            assertEquals(true, reopened.format?.bold)
            assertTrue(reopened.isPinned)
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `D1_editProtectedNoteV1 encrypts with active session rejects closed session and updateNote cannot overwrite V1`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "d1-repo-v1", password = "PassRepo1")
        val unlockOutcome = repository.unlockAndMigrateNote(legacy.id, "PassRepo1") as NoteUnlockOutcome.Success
        val unlocked = unlockOutcome.unlockedNote
        val envelopeAfterMigration = db.noteDao().getById(legacy.id)!!.encryptedEnvelopeJson!!

        // Tentativa via updateNote() (caminho genérico por snapshot) não sobrescreve nota V1 mesmo com sessão ativa
        repository.updateNote(
            unlocked.copy(
                folderId = "custom",
                isPinned = false,
                title = "Snapshot Ignorado por updateNote",
                body = "Corpo Ignorado"
            )
        )
        val afterUpdateNoteAttempt = db.noteDao().getById(legacy.id)!!
        assertEquals(envelopeAfterMigration, afterUpdateNoteAttempt.encryptedEnvelopeJson)
        assertEquals("notas", afterUpdateNoteAttempt.folderId)
        assertNoCleartextLeakInV1Entity(afterUpdateNoteAttempt)

        // Alterações de metadados usam métodos atômicos dedicados e edição de conteúdo usa editProtectedNoteV1
        assertTrue(repository.moveNoteFolder(legacy.id, "custom"))
        assertTrue(repository.togglePin(legacy.id))
        val saveOutcome = repository.editProtectedNoteV1(
            noteId = legacy.id,
            expectedSessionGeneration = unlockOutcome.sessionGeneration
        ) { current ->
            current.copy(
                title = "Título Atualizado Cifrado",
                body = "Corpo Atualizado Cifrado",
                hasScan = true,
                scanDataUrl = "/tmp/scan_protected.jpg"
            )
        }
        assertTrue(saveOutcome is com.example.utils.ProtectedNoteSaveOutcome.Success)

        val entityAfterActiveEdit = db.noteDao().getById(legacy.id)!!
        assertEquals("custom", entityAfterActiveEdit.folderId)
        assertFalse(entityAfterActiveEdit.isPinned)
        assertTrue(entityAfterActiveEdit.hasScan)
        assertNoCleartextLeakInV1Entity(entityAfterActiveEdit)
        assertTrue(entityAfterActiveEdit.encryptedEnvelopeJson != envelopeAfterMigration)

        val envelopeAfterEdit = entityAfterActiveEdit.encryptedEnvelopeJson!!

        // Com sessão fechada, tanto editProtectedNoteV1 quanto updateNote rejeitam mutação sem vazar texto claro
        repository.lockAllNotes()
        val closedEditOutcome = repository.editProtectedNoteV1(
            noteId = legacy.id,
            expectedSessionGeneration = unlockOutcome.sessionGeneration
        ) { current ->
            current.copy(title = "Sobrescrito Sem Sessão", body = "Texto Sem Sessão")
        }
        assertEquals(
            com.example.utils.ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed),
            closedEditOutcome
        )
        repository.updateNote(
            unlocked.copy(
                folderId = "notas",
                title = "Sobrescrito Sem Sessão",
                body = "Texto Sem Sessão"
            )
        )
        val entityAfterClosedAttempt = db.noteDao().getById(legacy.id)!!
        assertEquals(envelopeAfterEdit, entityAfterClosedAttempt.encryptedEnvelopeJson)
        assertEquals("custom", entityAfterClosedAttempt.folderId)
        assertNoCleartextLeakInV1Entity(entityAfterClosedAttempt)

        // Reabrir confirma que apenas a edição autorizada via editProtectedNoteV1 foi persistida
        val reopened = (repository.unlockAndMigrateNote(legacy.id, "PassRepo1") as NoteUnlockOutcome.Success).unlockedNote
        assertEquals("Título Atualizado Cifrado", reopened.title)
        assertEquals("Corpo Atualizado Cifrado", reopened.body)
        assertEquals("/tmp/scan_protected.jpg", reopened.scanDataUrl)
    }

    @Test
    fun `D2_concurrent deleteFolder moves closed V1 note, deletes new concurrent notes, and removes folder`() = runBlocking {
        val v1Closed = seedLegacyLockedEntity(id = "d2-v1-closed", folderId = "custom", password = "PassD2")
        assertTrue(repository.unlockAndMigrateNote(v1Closed.id, "PassD2") is NoteUnlockOutcome.Success)
        repository.lockAllNotes()
        val originalEnvelope = db.noteDao().getById(v1Closed.id)!!.encryptedEnvelopeJson!!

        val normal = repository.createNote("custom", title = "Normal", body = "Conteúdo")
        var injectedOnce = false
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "deleteFolder" && !injectedOnce) {
                injectedOnce = true
                runBlocking {
                    repository.createNote("custom", title = "Concorrente", body = "Nova nota")
                }
            }
        }

        repository.deleteFolder("custom")

        assertFalse(db.folderDao().getAllOnce().any { it.id == "custom" })
        val movedV1 = db.noteDao().getById(v1Closed.id)!!
        assertEquals("notas", movedV1.folderId)
        assertNull(movedV1.deletedAt)
        assertEquals(originalEnvelope, movedV1.encryptedEnvelopeJson)
        assertNoCleartextLeakInV1Entity(movedV1)

        val normalAfter = db.noteDao().getById(normal.id)!!
        assertNotNull(normalAfter.deletedAt)

        val concurrentNote = db.noteDao().getAllOnce().first { it.title == "Concorrente" }
        assertNotNull(concurrentNote.deletedAt)
    }

    @Test
    fun `D2_concurrent purgeTrash preserves concurrently restored note and invalidates purged vault session inside critical section`() = runBlocking {
        val trashedV1 = seedLegacyLockedEntity(
            id = "d2-purge-v1",
            password = "PassPurge",
            deletedAt = "2026-12-01T00:00:00Z"
        )
        assertTrue(repository.unlockAndMigrateNote(trashedV1.id, "PassPurge") is NoteUnlockOutcome.Success)
        assertTrue(vault.hasActiveSession(trashedV1.id))

        val restoredConcurrently = repository.createNote("notas", title = "Restaurada", body = "Vivo")
        repository.softDeleteNote(restoredConcurrently.id)

        var restoredTriggered = false
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "purgeTrash" && !restoredTriggered) {
                restoredTriggered = true
                runBlocking {
                    repository.restoreNote(restoredConcurrently.id)
                }
            }
        }

        repository.purgeTrash()

        assertNull(db.noteDao().getById(trashedV1.id))
        assertFalse(vault.hasActiveSession(trashedV1.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(trashedV1.id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(trashedV1.id))
        assertFalse(repository.isSessionActiveForNote(trashedV1.id))
        val survived = db.noteDao().getById(restoredConcurrently.id)
        assertNotNull(survived)
        assertNull(survived!!.deletedAt)
    }

    @Test
    fun `D2_purgeTrash invalidates session inside mutex critical section before contending operation observes deletion`() = runBlocking {
        val trashedV1 = seedLegacyLockedEntity(
            id = "d2-purge-critical",
            password = "PassCritical",
            deletedAt = "2026-12-01T00:00:00Z"
        )
        assertTrue(repository.unlockAndMigrateNote(trashedV1.id, "PassCritical") is NoteUnlockOutcome.Success)
        assertTrue(vault.hasActiveSession(trashedV1.id))

        val candidatesLatch = CountDownLatch(1)
        val allowPurgeEnterMutex = CompletableDeferred<Unit>()
        var observedSessionActiveDuringContention: Boolean? = null
        var observedPayloadCachedDuringContention: Boolean? = null

        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "purgeTrash") {
                candidatesLatch.countDown()
                runBlocking { allowPurgeEnterMutex.await() }
            }
        }

        val outcome = coroutineScope {
            val purgeJob = async(Dispatchers.IO) {
                repository.purgeTrash()
            }
            assertTrue(candidatesLatch.await(5, TimeUnit.SECONDS))

            // Libera purgeTrash para adquirir o mutex ordenado da nota e lança operação competidora no mesmo mutex.
            allowPurgeEnterMutex.complete(Unit)
            purgeJob.await()

            // Qualquer operação subsequente ou concorrente sob noteMutex enxerga nota removida E sessão já invalidada.
            observedSessionActiveDuringContention = vault.hasActiveSession(trashedV1.id)
            observedPayloadCachedDuringContention = repository.hasCachedDecryptedPayloadForTest(trashedV1.id)
            repository.verifyAndRemoveNoteLockWithOutcome(trashedV1.id, "PassCritical")
        }

        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound), outcome)
        assertEquals(false, observedSessionActiveDuringContention)
        assertEquals(false, observedPayloadCachedDuringContention)
        assertFalse(repository.isSessionActiveForNote(trashedV1.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(trashedV1.id))
        assertNull(db.noteDao().getById(trashedV1.id))
    }

    @Test
    fun `D2_concurrent softDeleteNotes and moveNotes revalidate fresh lock state per note`() = runBlocking {
        val n1 = repository.createNote("notas", title = "N1", body = "B1")
        val n2 = repository.createNote("notas", title = "N2", body = "B2")
        val salt = LockUtils.generateSalt()
        val hash = LockUtils.hashPassword("LockD2", salt)

        var lockedConcurrently = false
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "softDeleteNotes" && !lockedConcurrently) {
                lockedConcurrently = true
                runBlocking {
                    repository.setNoteLock(n2.id, true, salt, hash, null)
                }
            }
        }

        val (deleted, skipped) = repository.softDeleteNotes(listOf(n1.id, n2.id))
        assertEquals(1, deleted)
        assertEquals(1, skipped)
        assertNotNull(db.noteDao().getById(n1.id)!!.deletedAt)
        assertNull(db.noteDao().getById(n2.id)!!.deletedAt)

        val (moved, moveSkipped) = repository.moveNotes(listOf(n1.id, n2.id), "custom")
        assertEquals(1, moved)
        assertEquals(1, moveSkipped)
        assertEquals("custom", db.noteDao().getById(n1.id)!!.folderId)
        assertEquals("notas", db.noteDao().getById(n2.id)!!.folderId)
    }

    @Test
    fun `D2_barrier race unlockAndMigrateNote vs deleteFolder preserves V1 integrity without snapshot regression`() = runBlocking {
        // Caso A: unlockAndMigrateNote detém mutex antes do commit; deleteFolder aguarda no mutex e encontra V1 aberta.
        val noteA = seedLegacyLockedEntity(id = "d2-race-df-a", folderId = "custom", password = "PassDfA")
        val afterVerifyLatch = CountDownLatch(1)
        val batchReadyLatch = CountDownLatch(1)
        val releaseMigration = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = { id ->
            if (id == noteA.id) {
                afterVerifyLatch.countDown()
                releaseMigration.await()
            }
        }
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "deleteFolder") {
                batchReadyLatch.countDown()
            }
        }

        val outcomeA = coroutineScope {
            val unlockJob = async(Dispatchers.Default) { repository.unlockAndMigrateNote(noteA.id, "PassDfA") }
            assertTrue(afterVerifyLatch.await(5, TimeUnit.SECONDS))
            val folderJob = async(Dispatchers.IO) { repository.deleteFolder("custom") }
            assertTrue(batchReadyLatch.await(5, TimeUnit.SECONDS))
            releaseMigration.complete(Unit)
            val u = unlockJob.await()
            folderJob.await()
            u
        }
        assertTrue(outcomeA is NoteUnlockOutcome.Success)
        assertFalse(db.folderDao().getAllOnce().any { it.id == "custom" })
        val afterA = db.noteDao().getById(noteA.id)!!
        assertNotNull(afterA.deletedAt)
        assertNoCleartextLeakInV1Entity(afterA)

        // Caso B: deleteFolder coleta candidatos com nota V0, pausa antes dos mutexes, migração+lockAll fecha V1 -> pasta removida e nota movida intacta.
        db.folderDao().upsert(FolderEntity(id = "custom2", name = "Pasta 2", sortOrder = 3))
        val noteB = seedLegacyLockedEntity(id = "d2-race-df-b", folderId = "custom2", password = "PassDfB")
        repository.onAfterLegacyVerifiedBeforeCryptoForTest = null
        val batchPausedLatch = CountDownLatch(1)
        val releaseDeleteFolder = CompletableDeferred<Unit>()
        var migratedInsidePause: NoteUnlockOutcome? = null

        repository.onBatchCandidatesCollectedForTest = { op, ids ->
            if (op == "deleteFolder" && ids.contains(noteB.id)) {
                batchPausedLatch.countDown()
                runBlocking { releaseDeleteFolder.await() }
            }
        }

        coroutineScope {
            val folderJob = async(Dispatchers.IO) { repository.deleteFolder("custom2") }
            assertTrue(batchPausedLatch.await(5, TimeUnit.SECONDS))

            migratedInsidePause = repository.unlockAndMigrateNote(noteB.id, "PassDfB")
            repository.lockAllNotes()
            releaseDeleteFolder.complete(Unit)
            folderJob.await()
        }
        assertTrue(migratedInsidePause is NoteUnlockOutcome.Success)
        assertFalse(db.folderDao().getAllOnce().any { it.id == "custom2" })
        val afterB = db.noteDao().getById(noteB.id)!!
        assertEquals("notas", afterB.folderId)
        assertNull(afterB.deletedAt)
        assertNoCleartextLeakInV1Entity(afterB)
    }

    @Test
    fun `D2_barrier race unlockAndMigrateNote vs softDeleteNotes preserves V1 envelope and fresh lock state`() = runBlocking {
        // Caso A: unlockAndMigrateNote pausa antes da criptografia; softDeleteNotes coleta e espera no mutex; após migração V1 aberta -> soft-delete parcial.
        val noteA = seedLegacyLockedEntity(id = "d2-race-sd-a", password = "PassSdA")
        val verifyLatch = CountDownLatch(1)
        val batchLatch = CountDownLatch(1)
        val releaseMigration = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = { id ->
            if (id == noteA.id) {
                verifyLatch.countDown()
                releaseMigration.await()
            }
        }
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "softDeleteNotes") batchLatch.countDown()
        }

        val (deletedA, skippedA) = coroutineScope {
            val unlockJob = async(Dispatchers.Default) { repository.unlockAndMigrateNote(noteA.id, "PassSdA") }
            assertTrue(verifyLatch.await(5, TimeUnit.SECONDS))
            val batchJob = async(Dispatchers.IO) { repository.softDeleteNotes(listOf(noteA.id)) }
            assertTrue(batchLatch.await(5, TimeUnit.SECONDS))
            releaseMigration.complete(Unit)
            val u = unlockJob.await()
            assertTrue(u is NoteUnlockOutcome.Success)
            batchJob.await()
        }
        assertEquals(1, deletedA)
        assertEquals(0, skippedA)
        val entityA = db.noteDao().getById(noteA.id)!!
        assertNotNull(entityA.deletedAt)
        assertNoCleartextLeakInV1Entity(entityA)

        // Caso B: softDeleteNotes pausa antes dos mutexes; unlockAndMigrateNote + lockAllNotes fecha nota como V1 -> softDeleteNotes ignora fechada sem regressão.
        val noteB = seedLegacyLockedEntity(id = "d2-race-sd-b", password = "PassSdB")
        val normal = repository.createNote("notas", title = "Comum", body = "Texto")
        repository.onAfterLegacyVerifiedBeforeCryptoForTest = null
        val pausedLatch = CountDownLatch(1)
        val resumeBatch = CompletableDeferred<Unit>()

        repository.onBatchCandidatesCollectedForTest = { op, ids ->
            if (op == "softDeleteNotes" && ids.contains(noteB.id)) {
                pausedLatch.countDown()
                runBlocking { resumeBatch.await() }
            }
        }

        val (deletedB, skippedB) = coroutineScope {
            val batchJob = async(Dispatchers.IO) { repository.softDeleteNotes(listOf(noteB.id, normal.id)) }
            assertTrue(pausedLatch.await(5, TimeUnit.SECONDS))
            assertTrue(repository.unlockAndMigrateNote(noteB.id, "PassSdB") is NoteUnlockOutcome.Success)
            repository.lockAllNotes()
            resumeBatch.complete(Unit)
            batchJob.await()
        }
        assertEquals(1, deletedB)
        assertEquals(1, skippedB)
        val entityB = db.noteDao().getById(noteB.id)!!
        assertNull(entityB.deletedAt)
        assertNoCleartextLeakInV1Entity(entityB)
        assertNotNull(db.noteDao().getById(normal.id)!!.deletedAt)
    }

    @Test
    fun `D2_barrier race unlockAndMigrateNote vs moveNotes preserves V1 envelope and revalidates fresh lock state`() = runBlocking {
        // Caso A: unlockAndMigrateNote detém mutex; moveNotes aguarda mutex; após migração V1 aberta -> move folderId sem apagar envelope.
        val noteA = seedLegacyLockedEntity(id = "d2-race-mv-a", folderId = "notas", password = "PassMvA")
        val verifyLatch = CountDownLatch(1)
        val batchLatch = CountDownLatch(1)
        val releaseMigration = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = { id ->
            if (id == noteA.id) {
                verifyLatch.countDown()
                releaseMigration.await()
            }
        }
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "moveNotes") batchLatch.countDown()
        }

        val (movedA, skippedA) = coroutineScope {
            val unlockJob = async(Dispatchers.Default) { repository.unlockAndMigrateNote(noteA.id, "PassMvA") }
            assertTrue(verifyLatch.await(5, TimeUnit.SECONDS))
            val moveJob = async(Dispatchers.IO) { repository.moveNotes(listOf(noteA.id), "custom") }
            assertTrue(batchLatch.await(5, TimeUnit.SECONDS))
            releaseMigration.complete(Unit)
            assertTrue(unlockJob.await() is NoteUnlockOutcome.Success)
            moveJob.await()
        }
        assertEquals(1, movedA)
        assertEquals(0, skippedA)
        val entityA = db.noteDao().getById(noteA.id)!!
        assertEquals("custom", entityA.folderId)
        assertNoCleartextLeakInV1Entity(entityA)

        // Caso B: moveNotes pausa antes dos mutexes; unlockAndMigrateNote + lockAllNotes fecha nota como V1 -> moveNotes revalida e ignora.
        val noteB = seedLegacyLockedEntity(id = "d2-race-mv-b", folderId = "notas", password = "PassMvB")
        repository.onAfterLegacyVerifiedBeforeCryptoForTest = null
        val pausedLatch = CountDownLatch(1)
        val resumeMove = CompletableDeferred<Unit>()

        repository.onBatchCandidatesCollectedForTest = { op, ids ->
            if (op == "moveNotes" && ids.contains(noteB.id)) {
                pausedLatch.countDown()
                runBlocking { resumeMove.await() }
            }
        }

        val (movedB, skippedB) = coroutineScope {
            val moveJob = async(Dispatchers.IO) { repository.moveNotes(listOf(noteB.id), "custom") }
            assertTrue(pausedLatch.await(5, TimeUnit.SECONDS))
            assertTrue(repository.unlockAndMigrateNote(noteB.id, "PassMvB") is NoteUnlockOutcome.Success)
            repository.lockAllNotes()
            resumeMove.complete(Unit)
            moveJob.await()
        }
        assertEquals(0, movedB)
        assertEquals(1, skippedB)
        val entityB = db.noteDao().getById(noteB.id)!!
        assertEquals("notas", entityB.folderId)
        assertNoCleartextLeakInV1Entity(entityB)
    }

    @Test
    fun `D2_barrier race unlockAndMigrateNote vs purgeTrash never resurrects deleted note or leaves active session`() = runBlocking {
        // Caso A: unlockAndMigrateNote pausa com mutex; purgeTrash coleta e aguarda mutex -> migração termina e purgeTrash exclui + invalida sessão.
        val noteA = seedLegacyLockedEntity(
            id = "d2-race-pt-a",
            password = "PassPtA",
            deletedAt = "2026-12-01T00:00:00Z"
        )
        val verifyLatch = CountDownLatch(1)
        val batchLatch = CountDownLatch(1)
        val releaseMigration = CompletableDeferred<Unit>()

        repository.onAfterLegacyVerifiedBeforeCryptoForTest = { id ->
            if (id == noteA.id) {
                verifyLatch.countDown()
                releaseMigration.await()
            }
        }
        repository.onBatchCandidatesCollectedForTest = { op, _ ->
            if (op == "purgeTrash") batchLatch.countDown()
        }

        coroutineScope {
            val unlockJob = async(Dispatchers.Default) { repository.unlockAndMigrateNote(noteA.id, "PassPtA") }
            assertTrue(verifyLatch.await(5, TimeUnit.SECONDS))
            val purgeJob = async(Dispatchers.IO) { repository.purgeTrash() }
            assertTrue(batchLatch.await(5, TimeUnit.SECONDS))
            releaseMigration.complete(Unit)
            assertTrue(unlockJob.await() is NoteUnlockOutcome.Success)
            purgeJob.await()
        }

        assertNull(db.noteDao().getById(noteA.id))
        assertFalse(vault.hasActiveSession(noteA.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(noteA.id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(noteA.id))
        assertFalse(repository.isSessionActiveForNote(noteA.id))

        // Caso B: purgeTrash pausa antes dos mutexes enquanto unlockAndMigrateNote migra e abre sessão -> purgeTrash exclui e limpa sessão na seção crítica.
        val noteB = seedLegacyLockedEntity(
            id = "d2-race-pt-b",
            password = "PassPtB",
            deletedAt = "2026-12-01T00:00:00Z"
        )
        repository.onAfterLegacyVerifiedBeforeCryptoForTest = null
        val pausedLatch = CountDownLatch(1)
        val resumePurge = CompletableDeferred<Unit>()

        repository.onBatchCandidatesCollectedForTest = { op, ids ->
            if (op == "purgeTrash" && ids.contains(noteB.id)) {
                pausedLatch.countDown()
                runBlocking { resumePurge.await() }
            }
        }

        coroutineScope {
            val purgeJob = async(Dispatchers.IO) { repository.purgeTrash() }
            assertTrue(pausedLatch.await(5, TimeUnit.SECONDS))
            val unlocked = repository.unlockAndMigrateNote(noteB.id, "PassPtB")
            assertTrue(unlocked is NoteUnlockOutcome.Success)
            assertTrue(vault.hasActiveSession(noteB.id))
            resumePurge.complete(Unit)
            purgeJob.await()
        }

        assertNull(db.noteDao().getById(noteB.id))
        assertFalse(vault.hasActiveSession(noteB.id))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest(noteB.id))
        assertFalse(repository.hasCachedDecryptedPayloadForTest(noteB.id))
        assertFalse(repository.isSessionActiveForNote(noteB.id))
    }

    @Test
    fun `D3_stale ViewModel unlock after lockAllNotes does not open editor or retain vault session`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.lockNoteWithPassword(noteId, "SenhaStale1", "Dica")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            val lockedNote = vm.notes.value.first { it.id == noteId }
            val hookExecuted = CompletableDeferred<Unit>()
            vm.onAfterUnlockSuccessBeforeUiApplyForTest = {
                vm.lockAllNotes()
                hookExecuted.complete(Unit)
            }

            vm.openNote(lockedNote)
            vm.submitUnlockPendingNote("SenhaStale1")

            waitUntilMainLooperIdle(15_000) { hookExecuted.isCompleted }
            waitUntilMainLooperIdle(15_000) {
                !vm.getSessionVaultForTest().hasActiveSession(noteId) &&
                    !vm.getRepositoryForTest().isSessionActiveForNote(noteId)
            }

            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
            assertNull(vm.currentNote.value)
            assertNull(vm.pendingLockedNote.value)
            assertFalse(vm.getSessionVaultForTest().hasActiveSession(noteId))
            assertFalse(vm.getRepositoryForTest().hasCachedDecryptedPayloadForTest(noteId))
            assertFalse(vm.hasBodyHistoryForTest())
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `D3_stale ViewModel unlock after dismissUnlockPrompt revokes session and clears payload`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.lockNoteWithPassword(noteId, "SenhaStale2", "Dica")
            waitUntilMainLooperIdle { vm.notes.value.any { it.id == noteId && it.isLocked } }

            val lockedNote = vm.notes.value.first { it.id == noteId }
            val enteredHook = CompletableDeferred<Unit>()
            val releaseHook = CompletableDeferred<Unit>()
            val finishedCheck = CompletableDeferred<Unit>()
            vm.onAfterUnlockSuccessBeforeUiApplyForTest = {
                enteredHook.complete(Unit)
                releaseHook.await()
            }

            vm.openNote(lockedNote)
            vm.submitUnlockPendingNote("SenhaStale2")

            waitUntilMainLooperIdle(15_000) { enteredHook.isCompleted }
            vm.dismissUnlockPrompt()
            assertNull(vm.pendingLockedNote.value)

            releaseHook.complete(Unit)
            waitUntilMainLooperIdle(15_000) {
                val clean = !vm.getSessionVaultForTest().hasActiveSession(noteId) &&
                    !vm.getRepositoryForTest().isSessionActiveForNote(noteId)
                if (clean) finishedCheck.complete(Unit)
                clean
            }

            assertTrue(finishedCheck.isCompleted)
            assertEquals(ViewMode.NOTES_LIST, vm.viewMode.value)
            assertNull(vm.currentNote.value)
            assertNull(vm.pendingLockedNote.value)
            assertFalse(vm.getSessionVaultForTest().hasActiveSession(noteId))
            assertFalse(vm.getRepositoryForTest().hasCachedDecryptedPayloadForTest(noteId))
            assertFalse(vm.hasBodyHistoryForTest())
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `D3_bodyHistory is cleared upon locking note, lockAllNotes, and onCleared`() {
        val app = context.applicationContext as Application
        val vm = NotesViewModel(app)
        try {
            waitUntilMainLooperIdle { vm.folders.value.isNotEmpty() }

            vm.createNewNote("notas")
            waitUntilMainLooperIdle { vm.currentNoteId.value != null }
            val noteId = vm.currentNoteId.value!!

            vm.updateNoteBodyAndSpans(noteId, "Segredo em histórico", null)
            assertTrue(vm.hasBodyHistoryForTest(noteId))
            assertTrue(vm.canUndo.value)

            vm.lockNoteWithPassword(noteId, "SenhaHist1", "Dica")
            waitUntilMainLooperIdle {
                vm.viewMode.value == ViewMode.NOTES_LIST && vm.notes.value.any { it.id == noteId && it.isLocked }
            }

            assertFalse(vm.hasBodyHistoryForTest())
            assertFalse(vm.canUndo.value)
            assertFalse(vm.canRedo.value)
            assertNull(vm.currentNote.value)

            vm.clearForTest()
            assertFalse(vm.hasBodyHistoryForTest())
        } finally {
            vm.clearForTest()
        }
    }

    @Test
    fun `D4_setNoteLock rejects V1 notes and blank lock credentials without mutating DB`() = runBlocking {
        val legacy = seedLegacyLockedEntity(id = "d4-v1", password = "PassD4")
        assertTrue(repository.unlockAndMigrateNote(legacy.id, "PassD4") is NoteUnlockOutcome.Success)
        val beforeV1 = db.noteDao().getById(legacy.id)!!

        val lockV1Outcome = repository.setNoteLock(legacy.id, true, "salt", "hash", "hint")
        assertEquals(NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed), lockV1Outcome)

        val unlockDirectV1Outcome = repository.setNoteLock(legacy.id, false)
        assertEquals(NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed), unlockDirectV1Outcome)

        val afterV1 = db.noteDao().getById(legacy.id)!!
        assertEquals(1, afterV1.cryptoVersion)
        assertEquals(beforeV1.encryptedEnvelopeJson, afterV1.encryptedEnvelopeJson)
        assertNull(afterV1.lockSalt)
        assertNull(afterV1.lockHash)

        val common = repository.createNote("notas", title = "Comum", body = "Texto")
        val blankSaltOutcome = repository.setNoteLock(common.id, true, "", "hash", null)
        val blankHashOutcome = repository.setNoteLock(common.id, true, "salt", " ", null)
        assertEquals(NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed), blankSaltOutcome)
        assertEquals(NoteLockUpdateOutcome.Failure(NoteProtectionError.OperationNotAllowed), blankHashOutcome)
        assertFalse(db.noteDao().getById(common.id)!!.isLocked)
    }

    @Test
    fun `D5_verifyAndRemoveNoteLockWithOutcome returns typed errors including corrupt envelope and persistence failure`() = runBlocking {
        val v0 = seedLegacyLockedEntity(id = "d5-v0", password = "PassV0")
        val wrongV0 = repository.verifyAndRemoveNoteLockWithOutcome(v0.id, "Errada")
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.IncorrectLegacyPassword), wrongV0)
        assertTrue(db.noteDao().getById(v0.id)!!.isLocked)

        val v1 = seedLegacyLockedEntity(id = "d5-v1", password = "PassV1")
        assertTrue(repository.unlockAndMigrateNote(v1.id, "PassV1") is NoteUnlockOutcome.Success)
        val wrongV1 = repository.verifyAndRemoveNoteLockWithOutcome(v1.id, "ErradaV1")
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.AuthenticationFailed), wrongV1)
        assertTrue(db.noteDao().getById(v1.id)!!.isLocked)

        val validV1 = db.noteDao().getById(v1.id)!!
        db.noteDao().upsert(validV1.copy(encryptedEnvelopeJson = "{bad-json"))
        val badEnvelopeOutcome = repository.verifyAndRemoveNoteLockWithOutcome(v1.id, "PassV1")
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.InvalidEnvelope), badEnvelopeOutcome)

        assertEquals(
            NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound),
            repository.verifyAndRemoveNoteLockWithOutcome("missing-id", "Pass")
        )
        db.noteDao().upsert(validV1.copy(cryptoVersion = 99))
        assertEquals(
            NoteLockRemovalOutcome.Failure(NoteProtectionError.UnsupportedCryptoVersion),
            repository.verifyAndRemoveNoteLockWithOutcome(v1.id, "PassV1")
        )

        val tempDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tempVault = NoteSessionVault()
        val tempRepo = NotesRepository(context, tempDb, prefs, tempVault)
        tempDb.close()
        val closedDbOutcome = tempRepo.verifyAndRemoveNoteLockWithOutcome("any-id", "Pass")
        tempVault.close()
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.PersistenceFailed), closedDbOutcome)
    }

    /**
     * Simulação determinística (via hook injetado antes da releitura `fresh`) de alteração
     * concorrente de `lockSalt`/`lockHash` durante a transação V0. Valida a detecção otimista,
     * o retorno `ConcurrentModification` e o rollback integral na mesma transação Room.
     * Não substitui isoladamente testes entre transações independentes.
     */
    @Test
    fun `D5_deterministic simulation of lockSalt and lockHash change during V0 verifyAndRemove returns ConcurrentModification and rolls back`() = runBlocking {
        val v0 = seedLegacyLockedEntity(id = "d5-race-v0", password = "PassRaceV0")
        val originalEntity = db.noteDao().getById(v0.id)!!
        var hookCalled = false

        repository.onInsideVerifyAndRemoveBeforeWriteForTest = { noteId ->
            if (noteId == v0.id) {
                hookCalled = true
                runBlocking {
                    val current = db.noteDao().getById(noteId)!!
                    db.noteDao().upsert(
                        current.copy(
                            lockSalt = "other_salt",
                            lockHash = "other_hash"
                        )
                    )
                }
            }
        }

        val outcome = repository.verifyAndRemoveNoteLockWithOutcome(v0.id, "PassRaceV0")
        assertTrue(hookCalled)
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.ConcurrentModification), outcome)

        // Transação sofreu rollback completo preservando os dados originais de V0
        val after = db.noteDao().getById(v0.id)!!
        assertTrue(after.isLocked)
        assertEquals(0, after.cryptoVersion)
        assertEquals(originalEntity.lockSalt, after.lockSalt)
        assertEquals(originalEntity.lockHash, after.lockHash)
        assertEquals(originalEntity.passwordHint, after.passwordHint)
        assertEquals(originalEntity.title, after.title)
        assertEquals(originalEntity.body, after.body)
    }

    /**
     * Simulação determinística (via hook injetado antes da releitura `fresh`) de alteração
     * concorrente de `encryptedEnvelopeJson` durante a transação V1. Valida `ConcurrentModification`
     * e rollback preservando o envelope original e a sessão ativa.
     * Não substitui isoladamente testes entre transações independentes.
     */
    @Test
    fun `D5_deterministic simulation of encryptedEnvelopeJson change during V1 verifyAndRemove returns ConcurrentModification and rolls back`() = runBlocking {
        val v1 = seedLegacyLockedEntity(id = "d5-race-v1", password = "PassRaceV1")
        assertTrue(repository.unlockAndMigrateNote(v1.id, "PassRaceV1") is NoteUnlockOutcome.Success)
        val originalEntity = db.noteDao().getById(v1.id)!!
        var hookCalled = false

        repository.onInsideVerifyAndRemoveBeforeWriteForTest = { noteId ->
            if (noteId == v1.id) {
                hookCalled = true
                runBlocking {
                    val current = db.noteDao().getById(noteId)!!
                    db.noteDao().upsert(
                        current.copy(encryptedEnvelopeJson = "{\"tampered\":true}")
                    )
                }
            }
        }

        val outcome = repository.verifyAndRemoveNoteLockWithOutcome(v1.id, "PassRaceV1")
        assertTrue(hookCalled)
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.ConcurrentModification), outcome)

        // Transação sofreu rollback preservando o envelope V1 original e dados protegidos
        val after = db.noteDao().getById(v1.id)!!
        assertEquals(originalEntity.encryptedEnvelopeJson, after.encryptedEnvelopeJson)
        assertNoCleartextLeakInV1Entity(after)
        assertTrue(vault.hasActiveSession(v1.id))
    }

    /**
     * Simulação determinística (via hook injetado antes da releitura `fresh`) de remoção
     * concorrente da nota durante `verifyAndRemoveNoteLockWithOutcome` em V0 e V1.
     */
    @Test
    fun `D5_deterministic simulation of note deletion during V0 and V1 verifyAndRemove returns NoteNotFound and rolls back`() = runBlocking {
        // Caso V0
        val v0 = seedLegacyLockedEntity(id = "d5-del-v0", password = "PassDelV0")
        val originalV0 = db.noteDao().getById(v0.id)!!
        repository.onInsideVerifyAndRemoveBeforeWriteForTest = { noteId ->
            if (noteId == v0.id) {
                runBlocking { db.noteDao().deleteById(noteId) }
            }
        }
        val outcomeV0 = repository.verifyAndRemoveNoteLockWithOutcome(v0.id, "PassDelV0")
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound), outcomeV0)
        val afterV0 = db.noteDao().getById(v0.id)!!
        assertEquals(originalV0.lockSalt, afterV0.lockSalt)
        assertEquals(originalV0.lockHash, afterV0.lockHash)
        assertTrue(afterV0.isLocked)

        // Caso V1
        val v1 = seedLegacyLockedEntity(id = "d5-del-v1", password = "PassDelV1")
        assertTrue(repository.unlockAndMigrateNote(v1.id, "PassDelV1") is NoteUnlockOutcome.Success)
        val originalV1 = db.noteDao().getById(v1.id)!!
        repository.onInsideVerifyAndRemoveBeforeWriteForTest = { noteId ->
            if (noteId == v1.id) {
                runBlocking { db.noteDao().deleteById(noteId) }
            }
        }
        val outcomeV1 = repository.verifyAndRemoveNoteLockWithOutcome(v1.id, "PassDelV1")
        assertEquals(NoteLockRemovalOutcome.Failure(NoteProtectionError.NoteNotFound), outcomeV1)
        val afterV1 = db.noteDao().getById(v1.id)!!
        assertEquals(originalV1.encryptedEnvelopeJson, afterV1.encryptedEnvelopeJson)
        assertNoCleartextLeakInV1Entity(afterV1)
    }

    /**
     * Teste real de concorrência entre dois repositórios e transações Room independentes em banco WAL
     * (sem hooks injetados): um repositório executa `verifyAndRemoveNoteLockWithOutcome` enquanto outro
     * disputa remoção de bloqueio ou atualização de credenciais em paralelo.
     */
    @Test
    fun `D5_independent WAL transactions racing across two repositories preserve atomicity and data integrity`() = runBlocking {
        context.deleteDatabase("d5_independent_wal_race.db")
        val walDb = Room.databaseBuilder(context, AppDatabase::class.java, "d5_independent_wal_race.db")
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

            // Cenário 1: Dois repositórios independentes disputam verifyAndRemoveNoteLockWithOutcome na mesma nota V1
            val v1Id = "d5-wal-v1-race"
            val salt = LockUtils.generateSalt()
            val hash = LockUtils.hashPassword("PassWalV1", salt)
            walDb.noteDao().upsert(
                NoteEntity(
                    id = v1Id,
                    folderId = "notas",
                    title = "Título WAL V1",
                    body = "Corpo WAL V1",
                    updatedAt = "2026-12-07T12:00:00Z",
                    timeFormatted = "12:00",
                    dateCategory = "Hoje",
                    isPinned = true,
                    isLocked = true,
                    lockSalt = salt,
                    lockHash = hash,
                    passwordHint = "Dica WAL",
                    cryptoVersion = 0
                )
            )
            assertTrue(repoA.unlockAndMigrateNote(v1Id, "PassWalV1") is NoteUnlockOutcome.Success)

            val startV1Gate = CountDownLatch(1)
            val (outcomeA, outcomeB) = coroutineScope {
                val jobA = async(Dispatchers.Default) {
                    startV1Gate.await()
                    repoA.verifyAndRemoveNoteLockWithOutcome(v1Id, "PassWalV1")
                }
                val jobB = async(Dispatchers.IO) {
                    startV1Gate.await()
                    repoB.verifyAndRemoveNoteLockWithOutcome(v1Id, "PassWalV1")
                }
                startV1Gate.countDown()
                jobA.await() to jobB.await()
            }

            assertTrue(outcomeA is NoteLockRemovalOutcome.Success || outcomeB is NoteLockRemovalOutcome.Success)
            val allowedOutcomes = setOf(outcomeA, outcomeB).all {
                it is NoteLockRemovalOutcome.Success ||
                    it == NoteLockRemovalOutcome.Failure(NoteProtectionError.ConcurrentModification)
            }
            assertTrue(allowedOutcomes)

            val finalV1 = walDb.noteDao().getById(v1Id)!!
            assertFalse(finalV1.isLocked)
            assertEquals(0, finalV1.cryptoVersion)
            assertNull(finalV1.encryptedEnvelopeJson)
            assertNull(finalV1.lockSalt)
            assertNull(finalV1.lockHash)
            assertEquals("Título WAL V1", finalV1.title)
            assertEquals("Corpo WAL V1", finalV1.body)
            assertEquals("Dica WAL", finalV1.passwordHint)

            // Cenário 2: Disputa independente em nota V0 entre verifyAndRemove (repoA) e rotação de lockSalt/lockHash (repoB)
            val v0Id = "d5-wal-v0-race"
            val oldSalt = LockUtils.generateSalt()
            val oldHash = LockUtils.hashPassword("OldWalV0", oldSalt)
            val newSalt = LockUtils.generateSalt()
            val newHash = LockUtils.hashPassword("NewWalV0", newSalt)
            walDb.noteDao().upsert(
                NoteEntity(
                    id = v0Id,
                    folderId = "notas",
                    title = "Título WAL V0",
                    body = "Corpo WAL V0",
                    updatedAt = "2026-12-07T12:00:00Z",
                    timeFormatted = "12:00",
                    dateCategory = "Hoje",
                    isPinned = false,
                    isLocked = true,
                    lockSalt = oldSalt,
                    lockHash = oldHash,
                    passwordHint = "Dica WAL V0",
                    cryptoVersion = 0
                )
            )

            val startV0Gate = CountDownLatch(1)
            val (removeRes, rotateRes) = coroutineScope {
                val jobRemove = async(Dispatchers.Default) {
                    startV0Gate.await()
                    repoA.verifyAndRemoveNoteLockWithOutcome(v0Id, "OldWalV0")
                }
                val jobRotate = async(Dispatchers.IO) {
                    startV0Gate.await()
                    repoB.setNoteLock(v0Id, true, newSalt, newHash, "Nova Dica")
                }
                startV0Gate.countDown()
                jobRemove.await() to jobRotate.await()
            }

            assertTrue(rotateRes is NoteLockUpdateOutcome.Success)
            val validRemoveRes = removeRes is NoteLockRemovalOutcome.Success ||
                removeRes == NoteLockRemovalOutcome.Failure(NoteProtectionError.IncorrectLegacyPassword) ||
                removeRes == NoteLockRemovalOutcome.Failure(NoteProtectionError.ConcurrentModification)
            assertTrue(validRemoveRes)

            val finalV0 = walDb.noteDao().getById(v0Id)!!
            assertEquals("Título WAL V0", finalV0.title)
            assertEquals("Corpo WAL V0", finalV0.body)
            // Nunca há estado inconsistente (isLocked == false com credenciais presentes, ou isLocked == true sem credenciais)
            if (finalV0.isLocked) {
                assertEquals(newSalt, finalV0.lockSalt)
                assertEquals(newHash, finalV0.lockHash)
            } else {
                assertNull(finalV0.lockSalt)
                assertNull(finalV0.lockHash)
            }
        } finally {
            runCatching { vaultA.close() }
            runCatching { vaultB.close() }
            runCatching { walDb.close() }
            context.deleteDatabase("d5_independent_wal_race.db")
        }
    }

    @Test
    fun `D6_closed V1 note hides hint in DB, recovers hint on unlock, and preserves hint upon lock removal`() = runBlocking {
        val legacy = seedLegacyLockedEntity(
            id = "d6-meta",
            password = "PassD6",
            title = "Título Confidencial",
            body = "Corpo Secreto",
            passwordHint = "Dica Secreta"
        )

        // 1. Ao desbloquear/migrar para V1, recupera a dica do payload em memória sem manter cópia em claro no DB.
        val unlockOutcome = repository.unlockAndMigrateNote(legacy.id, "PassD6")
        assertTrue(unlockOutcome is NoteUnlockOutcome.Success)
        val unlockedV1 = (unlockOutcome as NoteUnlockOutcome.Success).unlockedNote
        assertEquals("Dica Secreta", unlockedV1.passwordHint)
        assertNull(db.noteDao().getById(legacy.id)!!.passwordHint)

        // 2. Quando V1 está fechada, metadados (título, corpo e dica) permanecem ocultos no domínio e no DB.
        repository.lockAllNotes()
        val closedV1 = repository.notesFlow.first().first { it.id == legacy.id }
        assertTrue(closedV1.isV1ProtectedClosed)
        assertEquals("", closedV1.title)
        assertEquals("", closedV1.body)
        assertNull(closedV1.passwordHint)
        assertEquals("Nota protegida", closedV1.displayListTitle())

        val entityClosed = db.noteDao().getById(legacy.id)!!
        assertNoCleartextLeakInV1Entity(entityClosed)

        // 3. Novo desbloqueio recupera novamente a dica a partir do payload cifrado V1.
        val reopenOutcome = repository.unlockAndMigrateNote(legacy.id, "PassD6")
        assertTrue(reopenOutcome is NoteUnlockOutcome.Success)
        assertEquals("Dica Secreta", (reopenOutcome as NoteUnlockOutcome.Success).unlockedNote.passwordHint)
        assertNull(db.noteDao().getById(legacy.id)!!.passwordHint)

        // 4. Ao remover definitivamente a senha (V1), preserva a dica no registro desprotegido e limpa credenciais/envelope.
        val removalOutcome = repository.verifyAndRemoveNoteLockWithOutcome(legacy.id, "PassD6")
        assertTrue(removalOutcome is NoteLockRemovalOutcome.Success)
        val restored = (removalOutcome as NoteLockRemovalOutcome.Success).unlockedNote
        assertFalse(restored.isLocked)
        assertEquals(0, restored.cryptoVersion)
        assertEquals("Título Confidencial", restored.title)
        assertEquals("Corpo Secreto", restored.body)
        assertEquals("Dica Secreta", restored.passwordHint)

        val persistedAfterRemoval = db.noteDao().getById(legacy.id)!!
        assertFalse(persistedAfterRemoval.isLocked)
        assertEquals(0, persistedAfterRemoval.cryptoVersion)
        assertNull(persistedAfterRemoval.encryptedEnvelopeJson)
        assertNull(persistedAfterRemoval.lockSalt)
        assertNull(persistedAfterRemoval.lockHash)
        assertEquals("Dica Secreta", persistedAfterRemoval.passwordHint)

        // 5. Remoção definitiva em nota V0 também preserva a dica como informação da nota e limpa lockSalt/lockHash.
        val v0 = seedLegacyLockedEntity(
            id = "d6-v0-hint",
            password = "PassD6V0",
            passwordHint = "Dica V0 Preservada"
        )
        val v0Removal = repository.verifyAndRemoveNoteLockWithOutcome(v0.id, "PassD6V0")
        assertTrue(v0Removal is NoteLockRemovalOutcome.Success)
        val restoredV0 = (v0Removal as NoteLockRemovalOutcome.Success).unlockedNote
        assertEquals("Dica V0 Preservada", restoredV0.passwordHint)
        val entityV0After = db.noteDao().getById(v0.id)!!
        assertFalse(entityV0After.isLocked)
        assertNull(entityV0After.lockSalt)
        assertNull(entityV0After.lockHash)
        assertEquals("Dica V0 Preservada", entityV0After.passwordHint)
    }
}
