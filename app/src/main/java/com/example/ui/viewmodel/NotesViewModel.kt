package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.example.data.local.AppDatabase
import com.example.data.local.NotesPreferences
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.NoteFormat
import com.example.data.model.ShareDraft
import com.example.data.model.TableData
import com.example.data.model.UserProfile
import com.example.data.model.sortedAlphabeticallyPtBr
import com.example.data.repository.NotesRepository
import androidx.annotation.VisibleForTesting
import com.example.utils.BackupActionResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.BackupShareResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.LockUtils
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteLockUpdateOutcome
import com.example.utils.NoteProtectionError
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.example.utils.ParsedBackup
import com.example.utils.ProtectedNotePasswordChangeOutcome
import com.example.utils.ProtectedNoteSaveOutcome
import com.example.utils.SmartSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class ViewMode {
    NOTES_LIST,
    NOTE_EDITOR
}

data class BodyHistoryEntry(
    val body: String,
    val bodySpans: List<BodySpan>?,
    val table: TableData? = null,
    val tables: List<TableData>? = null,
    val checklistPosition: Int? = null,
    val tablePosition: Int? = null,
    val tableBeforeChecklist: Boolean? = null,
    val kind: String // "base" | "typing" | "table_typing" | "discrete"
)

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val db = Room.databaseBuilder(
        application,
        AppDatabase::class.java,
        "anote_voce.db"
    )
        .addMigrations(AppDatabase.MIGRATION_1_2)
        .enableMultiInstanceInvalidation()
        .build()

    private val prefs = NotesPreferences(application)
    private val repository = NotesRepository(application, db, prefs)

    val folders: StateFlow<List<Folder>> = repository.foldersFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyList()
    )

    private val _optimisticallyPurgedIds = MutableStateFlow<Set<String>>(emptySet())

    val notes: StateFlow<List<Note>> = combine(
        repository.notesFlow,
        _optimisticallyPurgedIds
    ) { list, hiddenIds ->
        if (hiddenIds.isEmpty()) list else list.filter { it.id !in hiddenIds }
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyList()
    )

    val userProfile: StateFlow<UserProfile> = repository.userProfileFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserProfile()
    )

    val isGalleryView: StateFlow<Boolean> = repository.notesGalleryViewFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        false
    )

    val isDarkMode: StateFlow<Boolean> = repository.darkModeFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        false
    )

    private val _viewMode = MutableStateFlow(ViewMode.NOTES_LIST)
    val viewMode: StateFlow<ViewMode> = _viewMode.asStateFlow()

    private val _currentFolderId = MutableStateFlow("all")
    val currentFolderId: StateFlow<String> = _currentFolderId.asStateFlow()

    private val _currentNoteId = MutableStateFlow<String?>(null)
    val currentNoteId: StateFlow<String?> = _currentNoteId.asStateFlow()

    private val _activeFallbackNote = MutableStateFlow<Note?>(null)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSelectionMode = MutableStateFlow(false)
    val isSelectionMode: StateFlow<Boolean> = _isSelectionMode.asStateFlow()

    private val _selectedNoteIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedNoteIds: StateFlow<Set<String>> = _selectedNoteIds.asStateFlow()

    private val _pendingLockedNote = MutableStateFlow<Note?>(null)
    val pendingLockedNote: StateFlow<Note?> = _pendingLockedNote.asStateFlow()

    private val _unlockError = MutableStateFlow(false)
    val unlockError: StateFlow<Boolean> = _unlockError.asStateFlow()

    private val _unlockErrorMessage = MutableStateFlow<String?>(null)
    val unlockErrorMessage: StateFlow<String?> = _unlockErrorMessage.asStateFlow()

    private val _isUnlockingNote = MutableStateFlow(false)
    val isUnlockingNote: StateFlow<Boolean> = _isUnlockingNote.asStateFlow()
    private var activeUnlockRequestSeq: Long = 0L
    private var unlockingNoteId: String? = null

    private val _shareQueue = MutableStateFlow<List<ShareDraft>>(emptyList())
    val shareQueue: StateFlow<List<ShareDraft>> = _shareQueue.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _pendingRestore = MutableStateFlow<ParsedBackup?>(null)
    val pendingRestore: StateFlow<ParsedBackup?> = _pendingRestore.asStateFlow()

    private val _pendingEncryptedRestoreUri = MutableStateFlow<Uri?>(null)
    val pendingEncryptedRestoreUri: StateFlow<Uri?> = _pendingEncryptedRestoreUri.asStateFlow()

    private val _isUnlockingEncryptedBackup = MutableStateFlow(false)
    val isUnlockingEncryptedBackup: StateFlow<Boolean> = _isUnlockingEncryptedBackup.asStateFlow()

    private val _encryptedBackupError = MutableStateFlow<String?>(null)
    val encryptedBackupError: StateFlow<String?> = _encryptedBackupError.asStateFlow()

    // Global undo/redo for the active note body
    private val bodyHistory = mutableListOf<BodyHistoryEntry>()
    private var bodyCursor = -1
    private var lastPushTimeMs = 0L
    private var historyNoteId: String? = null

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    // Increment whenever undo/redo forces editor text replacement
    private val _editorRevision = MutableStateFlow(0)
    val editorRevision: StateFlow<Int> = _editorRevision.asStateFlow()

    private var autoLockJob: Job? = null
    private var lastShareKey: String? = null
    private val uiGlobalSessionEpoch = AtomicLong(0L)
    private val uiNoteSessionEpochs = ConcurrentHashMap<String, AtomicLong>()
    private val unlockRequestSeq = ConcurrentHashMap<String, AtomicLong>()
    private val activeV1SessionGenerations = ConcurrentHashMap<String, Long>()
    private val editMutationSequences = ConcurrentHashMap<String, AtomicLong>()

    private data class PendingNoteSave(
        val isProtectedV1: Boolean,
        val expectedGen: Long?,
        val latestNote: Note,
        val composedTransform: (Note) -> Note,
        val mutationSeq: Long,
        val afterSuccessCallbacks: List<() -> Unit>
    )

    private val pendingSaveLock = Any()
    private val pendingSaves = HashMap<String, PendingNoteSave>()
    private val pendingSaveTimers = HashMap<String, Job>()
    private val activeSaveJobs = HashMap<String, Job>()

    @VisibleForTesting
    internal var onAfterUnlockSuccessBeforeUiApplyForTest: (suspend (noteId: String) -> Unit)? = null

    private fun noteSessionEpoch(noteId: String): AtomicLong =
        uiNoteSessionEpochs.computeIfAbsent(noteId) { AtomicLong(0L) }

    private fun noteUnlockSeq(noteId: String): AtomicLong =
        unlockRequestSeq.computeIfAbsent(noteId) { AtomicLong(0L) }

    private fun noteEditSeq(noteId: String): AtomicLong =
        editMutationSequences.computeIfAbsent(noteId) { AtomicLong(0L) }

    val currentNote: StateFlow<Note?> = combine(notes, _currentNoteId, _activeFallbackNote) { list, id, fallback ->
        if (id == null) {
            null
        } else {
            val fromFlow = list.firstOrNull { it.id == id }
            val expectedGen = activeV1SessionGenerations[id]
            if (fromFlow != null &&
                fromFlow.isV1ProtectedClosed &&
                (expectedGen == null || !repository.isSessionGenerationActive(id, expectedGen))
            ) {
                fromFlow
            } else {
                fallback?.takeIf { it.id == id } ?: fromFlow
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val currentFolder: StateFlow<Folder> = combine(folders, _currentFolderId) { list, fid ->
        if (fid == "trash") {
            Folder(id = "trash", name = "Apagadas")
        } else {
            list.firstOrNull { it.id == fid } ?: list.firstOrNull() ?: Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true)
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true)
    )

    val hasUnlockedNotes: StateFlow<Boolean> = combine(notes, MutableStateFlow(Unit)) { list, _ ->
        list.any { it.isLocked && it.isUnlockedTemp }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            repository.initializeIfNeeded()
        }
        viewModelScope.launch {
            notes.collect { currentNotes ->
                val noteId = _currentNoteId.value ?: return@collect
                val expectedGeneration = activeV1SessionGenerations[noteId] ?: return@collect
                val persistedNote = currentNotes.firstOrNull { it.id == noteId } ?: return@collect
                if (
                    persistedNote.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 &&
                    persistedNote.isLocked &&
                    persistedNote.isV1ProtectedClosed &&
                    !repository.isSessionGenerationActive(noteId, expectedGeneration)
                ) {
                    showToast(PROTECTED_SESSION_LOST_MESSAGE)
                    closeProtectedEditorOnSessionLoss(
                        noteId = noteId,
                        expectedGen = expectedGeneration
                    )
                }
            }
        }
        resetAutoLockTimer()
    }

    fun registerUserActivity() {
        resetAutoLockTimer()
    }

    private fun resetAutoLockTimer() {
        autoLockJob?.cancel()
        autoLockJob = viewModelScope.launch {
            delay(60_000L)
            if (hasUnlockedNotes.value) {
                lockAllNotes()
            }
        }
    }

    fun onAppBackground() {
        lockAllNotes()
    }

    fun showToast(message: String) {
        _toastMessage.value = message
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    // Incoming share target (ACTION_SEND)
    fun enqueueIncomingShare(title: String?, text: String?) {
        val bodyText = (text ?: "").trim()
        val titleText = (title ?: "").trim()
        if (bodyText.isEmpty() && titleText.isEmpty()) return
        val key = "$titleText|$bodyText"
        if (key == lastShareKey) return
        lastShareKey = key
        val resolvedTitle = when {
            titleText.isNotEmpty() -> titleText
            bodyText.isNotEmpty() -> bodyText.take(40)
            else -> "Compartilhado"
        }
        _shareQueue.value = _shareQueue.value + ShareDraft(resolvedTitle, bodyText)
    }

    fun saveShareToFolder(folderId: String) {
        val draft = _shareQueue.value.firstOrNull() ?: return
        val remaining = _shareQueue.value.drop(1)
        _shareQueue.value = remaining
        if (remaining.isEmpty()) lastShareKey = null
        viewModelScope.launch {
            val created = repository.createNote(folderId, draft.title, draft.body)
            seedHistoryFor(created)
            _activeFallbackNote.value = created
            _currentFolderId.value = folderId
            _currentNoteId.value = created.id
            _viewMode.value = ViewMode.NOTE_EDITOR
        }
    }

    fun discardPendingShare() {
        val remaining = _shareQueue.value.drop(1)
        _shareQueue.value = remaining
        if (remaining.isEmpty()) lastShareKey = null
    }

    // Navigation
    fun goToFolder(folderId: String) {
        registerUserActivity()
        val leavingNoteId = _currentNoteId.value
        if (currentNote.value?.isLocked == true) {
            clearBodyHistory()
        }
        _activeFallbackNote.value = null
        _currentNoteId.value = null
        _currentFolderId.value = folderId
        _searchQuery.value = ""
        exitSelectionMode()
        _viewMode.value = ViewMode.NOTES_LIST
        if (leavingNoteId != null) {
            viewModelScope.launch { flushPendingNoteSave(leavingNoteId) }
        }
    }

    fun openNote(note: Note) {
        registerUserActivity()
        val prevId = _currentNoteId.value
        if (prevId != null && prevId != note.id) {
            viewModelScope.launch { flushPendingNoteSave(prevId) }
        }
        if (note.isLockedClosed) {
            noteUnlockSeq(note.id).incrementAndGet()
            _unlockError.value = false
            _unlockErrorMessage.value = null
            _pendingLockedNote.value = note
        } else {
            seedHistoryFor(note)
            _activeFallbackNote.value = note
            _currentNoteId.value = note.id
            _viewMode.value = ViewMode.NOTE_EDITOR
        }
    }

    fun dismissUnlockPrompt() {
        _pendingLockedNote.value?.id?.let { noteUnlockSeq(it).incrementAndGet() }
        _pendingLockedNote.value = null
        _isUnlockingNote.value = false
        unlockingNoteId = null
        _unlockError.value = false
        _unlockErrorMessage.value = null
    }

    fun submitUnlockPendingNote(password: String) {
        val target = _pendingLockedNote.value ?: return
        val noteId = target.id
        if (_isUnlockingNote.value && unlockingNoteId == noteId) return
        val startGlobalEpoch = uiGlobalSessionEpoch.get()
        val startNoteEpoch = noteSessionEpoch(noteId).get()
        val reqSeq = noteUnlockSeq(noteId).incrementAndGet()
        activeUnlockRequestSeq = reqSeq
        unlockingNoteId = noteId
        _isUnlockingNote.value = true
        _unlockError.value = false
        _unlockErrorMessage.value = null
        viewModelScope.launch {
            try {
                when (val outcome = repository.unlockAndMigrateNote(noteId, password)) {
                    is NoteUnlockOutcome.Success -> {
                        onAfterUnlockSuccessBeforeUiApplyForTest?.invoke(noteId)
                        val stillValid = _pendingLockedNote.value?.id == noteId &&
                            noteUnlockSeq(noteId).get() == reqSeq &&
                            uiGlobalSessionEpoch.get() == startGlobalEpoch &&
                            noteSessionEpoch(noteId).get() == startNoteEpoch &&
                            repository.isSessionActiveForNote(noteId)
                        if (!stillValid) {
                            repository.lockNoteIfSessionMatches(noteId, outcome.sessionGeneration)
                            return@launch
                        }
                        val unlocked = outcome.unlockedNote
                        if (unlocked.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && outcome.sessionGeneration > 0L) {
                            activeV1SessionGenerations[noteId] = outcome.sessionGeneration
                        } else {
                            activeV1SessionGenerations.remove(noteId)
                        }
                        seedHistoryFor(unlocked)
                        _activeFallbackNote.value = unlocked
                        _currentNoteId.value = noteId
                        _viewMode.value = ViewMode.NOTE_EDITOR
                        _pendingLockedNote.value = null
                        _unlockError.value = false
                        _unlockErrorMessage.value = null
                        resetAutoLockTimer()
                    }
                    is NoteUnlockOutcome.Failure -> {
                        val stillCurrentPrompt = _pendingLockedNote.value?.id == noteId &&
                            noteUnlockSeq(noteId).get() == reqSeq
                        if (stillCurrentPrompt) {
                            _unlockErrorMessage.value = outcome.error.userMessage
                            _unlockError.value = true
                        }
                    }
                }
            } finally {
                if (unlockingNoteId == noteId && activeUnlockRequestSeq == reqSeq) {
                    _isUnlockingNote.value = false
                    unlockingNoteId = null
                }
            }
        }
    }

    fun backFromEditor() {
        registerUserActivity()
        val note = currentNote.value
        if (note?.isLocked == true) {
            clearBodyHistory()
        }
        _activeFallbackNote.value = null
        _currentNoteId.value = null
        _viewMode.value = ViewMode.NOTES_LIST
        if (note != null) {
            viewModelScope.launch {
                flushPendingNoteSave(note.id)
                if (note.isEmpty() && !note.isLocked) {
                    repository.purgeNote(note.id)
                }
            }
        }
    }

    fun recoverFromMissingNote() {
        if (_viewMode.value == ViewMode.NOTE_EDITOR && currentNote.value == null) {
            _activeFallbackNote.value = null
            _currentNoteId.value = null
            _viewMode.value = ViewMode.NOTES_LIST
        }
    }

    // Selection & Search
    fun setSearchQuery(q: String) {
        registerUserActivity()
        _searchQuery.value = q
    }

    fun setSelectionMode(enabled: Boolean) {
        registerUserActivity()
        _isSelectionMode.value = enabled
        if (!enabled) _selectedNoteIds.value = emptySet()
    }

    fun exitSelectionMode() {
        _isSelectionMode.value = false
        _selectedNoteIds.value = emptySet()
    }

    fun toggleSelectNote(id: String) {
        registerUserActivity()
        val cur = _selectedNoteIds.value
        _selectedNoteIds.value = if (cur.contains(id)) cur - id else cur + id
    }

    fun toggleSelectAll(visibleIds: List<String>) {
        registerUserActivity()
        val cur = _selectedNoteIds.value
        val visibleSet = visibleIds.toSet()
        _selectedNoteIds.value = if (visibleSet.isNotEmpty() && visibleSet.all { cur.contains(it) }) {
            emptySet()
        } else {
            visibleSet
        }
    }

    // Folder CRUD
    fun createFolder(name: String, icon: String? = null) {
        registerUserActivity()
        viewModelScope.launch {
            repository.createFolder(name = name, icon = icon)
        }
    }

    fun renameFolder(id: String, newName: String) {
        registerUserActivity()
        viewModelScope.launch {
            repository.updateFolderName(id, newName)
        }
    }

    fun updateFolder(id: String, newName: String, icon: String?) {
        registerUserActivity()
        viewModelScope.launch {
            repository.updateFolder(id, newName, icon)
        }
    }

    fun moveFolder(fromCustomIndex: Int, toCustomIndex: Int) {
        registerUserActivity()
        val currentCustom = folders.value.filter { !it.isSystemRoot && it.id != "notas" }
        if (fromCustomIndex !in currentCustom.indices || toCustomIndex !in currentCustom.indices) return
        val mutable = currentCustom.toMutableList()
        val item = mutable.removeAt(fromCustomIndex)
        mutable.add(toCustomIndex, item)
        viewModelScope.launch {
            repository.reorderFolders(mutable.map { it.id })
        }
    }

    fun sortCustomFolders(ascending: Boolean) {
        registerUserActivity()
        val currentCustom = folders.value.filter { !it.isSystemRoot && it.id != "all" && it.id != "notas" && it.id != "trash" }
        if (currentCustom.size < 2) return
        val sortedIds = currentCustom.sortedAlphabeticallyPtBr(ascending).map { it.id }
        viewModelScope.launch {
            repository.reorderFolders(sortedIds)
        }
    }

    fun deleteFolder(id: String) {
        registerUserActivity()
        viewModelScope.launch {
            repository.deleteFolder(id)
            if (_currentFolderId.value == id) {
                _currentFolderId.value = "all"
            }
            exitSelectionMode()
        }
    }

    private fun findActiveNote(noteId: String): Note? =
        _activeFallbackNote.value?.takeIf { it.id == noteId } ?: notes.value.firstOrNull { it.id == noteId }

    private fun updateFallbackIfMatching(updated: Note) {
        if (_activeFallbackNote.value?.id == updated.id) {
            _activeFallbackNote.value = updated
        }
    }

    // Note CRUD
    fun createNewNote(folderId: String? = null) {
        registerUserActivity()
        val prevId = _currentNoteId.value
        val requested = folderId ?: _currentFolderId.value
        val targetFolder = if (requested == "all" || requested == "trash") "notas" else requested
        viewModelScope.launch {
            if (prevId != null) {
                flushPendingNoteSave(prevId)
            }
            val created = repository.createNote(targetFolder)
            seedHistoryFor(created)
            _activeFallbackNote.value = created
            _currentNoteId.value = created.id
            _viewMode.value = ViewMode.NOTE_EDITOR
        }
    }

    private fun isEditorEditBlocked(note: Note): Boolean =
        note.isEditorReadOnly ||
            (note.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 &&
                note.isLocked &&
                (!repository.isSessionActiveForNote(note.id) || (activeV1SessionGenerations[note.id] ?: 0L) <= 0L))

    private fun persistNoteMutation(
        noteId: String,
        initialNote: Note,
        mutation: (Note) -> Note,
        debounceMs: Long = 0L,
        afterSuccess: (() -> Unit)? = null
    ) {
        val updated = mutation(initialNote)
        updateFallbackIfMatching(updated)
        val mutationSeq = noteEditSeq(noteId).incrementAndGet()
        val isProtectedV1 = initialNote.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && initialNote.isLocked
        val expectedGen = if (isProtectedV1) activeV1SessionGenerations[noteId] else null

        synchronized(pendingSaveLock) {
            val prev = pendingSaves[noteId]
            pendingSaves[noteId] = if (
                prev != null &&
                prev.isProtectedV1 == isProtectedV1 &&
                prev.expectedGen == expectedGen
            ) {
                val prevTransform = prev.composedTransform
                PendingNoteSave(
                    isProtectedV1 = isProtectedV1,
                    expectedGen = expectedGen,
                    latestNote = updated,
                    composedTransform = { target -> mutation(prevTransform(target)) },
                    mutationSeq = mutationSeq,
                    afterSuccessCallbacks = if (afterSuccess != null) {
                        prev.afterSuccessCallbacks + afterSuccess
                    } else {
                        prev.afterSuccessCallbacks
                    }
                )
            } else {
                PendingNoteSave(
                    isProtectedV1 = isProtectedV1,
                    expectedGen = expectedGen,
                    latestNote = updated,
                    composedTransform = mutation,
                    mutationSeq = mutationSeq,
                    afterSuccessCallbacks = listOfNotNull(afterSuccess)
                )
            }

            pendingSaveTimers.remove(noteId)?.cancel()
            if (debounceMs > 0L) {
                pendingSaveTimers[noteId] = viewModelScope.launch(Dispatchers.Default) {
                    delay(debounceMs)
                    synchronized(pendingSaveLock) {
                        pendingSaveTimers.remove(noteId)
                    }
                    triggerNoteSaveWorker(noteId)
                }
            } else {
                triggerNoteSaveWorkerLocked(noteId)
            }
        }
    }

    private fun triggerNoteSaveWorker(noteId: String) {
        synchronized(pendingSaveLock) {
            triggerNoteSaveWorkerLocked(noteId)
        }
    }

    private fun triggerNoteSaveWorkerLocked(noteId: String) {
        val active = activeSaveJobs[noteId]
        if (active?.isActive == true) return
        activeSaveJobs[noteId] = viewModelScope.launch {
            try {
                while (true) {
                    val item = synchronized(pendingSaveLock) {
                        if (pendingSaveTimers[noteId]?.isActive == true) {
                            null
                        } else {
                            pendingSaves.remove(noteId)
                        }
                    } ?: break
                    executePendingNoteSave(noteId, item)
                }
            } finally {
                val shouldRestart = synchronized(pendingSaveLock) {
                    if (activeSaveJobs[noteId]?.isActive != true) {
                        activeSaveJobs.remove(noteId)
                    }
                    pendingSaves.containsKey(noteId) && pendingSaveTimers[noteId]?.isActive != true
                }
                if (shouldRestart) {
                    triggerNoteSaveWorker(noteId)
                }
            }
        }
    }

    private suspend fun executePendingNoteSave(noteId: String, item: PendingNoteSave) {
        if (item.isProtectedV1) {
            val expectedGen = item.expectedGen
            val outcome = if (expectedGen == null || expectedGen <= 0L) {
                ProtectedNoteSaveOutcome.Failure(NoteProtectionError.SessionClosed)
            } else {
                repository.editProtectedNoteV1(
                    noteId = noteId,
                    expectedSessionGeneration = expectedGen,
                    bumpTimestamp = true,
                    transform = item.composedTransform
                )
            }
            when (outcome) {
                is ProtectedNoteSaveOutcome.Success -> {
                    if (noteEditSeq(noteId).get() == item.mutationSeq &&
                        activeV1SessionGenerations[noteId] == outcome.sessionGeneration
                    ) {
                        updateFallbackIfMatching(outcome.savedNote)
                    }
                    item.afterSuccessCallbacks.forEach { it.invoke() }
                }
                is ProtectedNoteSaveOutcome.Failure -> {
                    if (expectedGen != null && activeV1SessionGenerations[noteId] == expectedGen) {
                        handleProtectedSaveFailure(noteId, item.mutationSeq, expectedGen, outcome.error)
                    }
                }
            }
        } else {
            try {
                repository.updateNote(item.latestNote)
                item.afterSuccessCallbacks.forEach { it.invoke() }
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Throwable) {
                showToast("Não foi possível salvar a alteração.")
            }
        }
    }

    private suspend fun flushPendingNoteSave(noteId: String) {
        val jobToAwait = synchronized(pendingSaveLock) {
            pendingSaveTimers.remove(noteId)?.cancel()
            if (pendingSaves.containsKey(noteId)) {
                triggerNoteSaveWorkerLocked(noteId)
            }
            activeSaveJobs[noteId]
        }
        jobToAwait?.join()
    }

    private suspend fun flushAllPendingNoteSaves() {
        val jobs = synchronized(pendingSaveLock) {
            val keys = (pendingSaveTimers.keys + pendingSaves.keys + activeSaveJobs.keys).toSet()
            for (noteId in keys) {
                pendingSaveTimers.remove(noteId)?.cancel()
                if (pendingSaves.containsKey(noteId)) {
                    triggerNoteSaveWorkerLocked(noteId)
                }
            }
            activeSaveJobs.values.toList()
        }
        for (job in jobs) {
            job.join()
        }
    }

    private fun flushPendingSavesBeforeLockSync(targetNoteId: String?) {
        val jobsToJoin: List<Job>
        val itemsToPersist: List<Pair<String, PendingNoteSave>>
        synchronized(pendingSaveLock) {
            if (targetNoteId != null) {
                pendingSaveTimers.remove(targetNoteId)?.cancel()
                val pending = pendingSaves.remove(targetNoteId)
                itemsToPersist = if (pending != null) listOf(targetNoteId to pending) else emptyList()
                jobsToJoin = listOfNotNull(activeSaveJobs[targetNoteId]).filter { it.isActive }
            } else {
                pendingSaveTimers.values.forEach { it.cancel() }
                pendingSaveTimers.clear()
                itemsToPersist = pendingSaves.entries.map { it.key to it.value }
                pendingSaves.clear()
                jobsToJoin = activeSaveJobs.values.filter { it.isActive }
            }
        }
        if (itemsToPersist.isEmpty() && jobsToJoin.isEmpty()) return
        runBlocking {
            withTimeoutOrNull(1_500L) {
                for (job in jobsToJoin) {
                    runCatching { job.join() }
                }
                if (itemsToPersist.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        for ((id, item) in itemsToPersist) {
                            if (item.isProtectedV1) {
                                val expectedGen = item.expectedGen
                                if (expectedGen != null && expectedGen > 0L) {
                                    runCatching {
                                        repository.editProtectedNoteV1(
                                            noteId = id,
                                            expectedSessionGeneration = expectedGen,
                                            bumpTimestamp = true,
                                            transform = item.composedTransform
                                        )
                                    }
                                }
                            } else {
                                runCatching { repository.updateNote(item.latestNote) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun cancelPendingNoteSave(noteId: String) {
        synchronized(pendingSaveLock) {
            pendingSaveTimers.remove(noteId)?.cancel()
            pendingSaves.remove(noteId)
        }
    }

    private fun cancelAllPendingV1OrTimerSaves(clearAll: Boolean) {
        synchronized(pendingSaveLock) {
            pendingSaveTimers.values.forEach { it.cancel() }
            pendingSaveTimers.clear()
            if (clearAll) {
                pendingSaves.clear()
            } else {
                val iter = pendingSaves.entries.iterator()
                while (iter.hasNext()) {
                    if (iter.next().value.isProtectedV1) iter.remove()
                }
            }
        }
    }

    private fun closeProtectedEditorOnSessionLoss(
        noteId: String,
        expectedGen: Long?
    ) {
        val generationWasActive = if (expectedGen != null && expectedGen > 0L) {
            val removed = activeV1SessionGenerations.remove(noteId, expectedGen)
            val currentGen = activeV1SessionGenerations[noteId]
            removed || currentGen == null
        } else {
            activeV1SessionGenerations.remove(noteId)
            true
        }
        if (expectedGen != null && expectedGen > 0L) {
            repository.lockNoteIfSessionMatches(noteId, expectedGen)
        }
        if (!generationWasActive) {
            return
        }
        noteSessionEpoch(noteId).incrementAndGet()
        noteUnlockSeq(noteId).incrementAndGet()
        if (historyNoteId == noteId) {
            clearBodyHistory()
        }
        if (_activeFallbackNote.value?.id == noteId) {
            _activeFallbackNote.value = null
        }
        if (_currentNoteId.value == noteId) {
            _currentNoteId.value = null
            if (_viewMode.value == ViewMode.NOTE_EDITOR) {
                _viewMode.value = ViewMode.NOTES_LIST
            }
        }
    }

    private suspend fun handleProtectedSaveFailure(
        noteId: String,
        mutationSeq: Long,
        expectedGen: Long?,
        error: NoteProtectionError
    ) {
        if (error == NoteProtectionError.ConcurrentModification || error == NoteProtectionError.SessionClosed) {
            showToast(PROTECTED_SESSION_LOST_MESSAGE)
            closeProtectedEditorOnSessionLoss(noteId, expectedGen)
            return
        }
        showToast(error.userMessage)
        if (error == NoteProtectionError.NoteNotFound) {
            closeProtectedEditorOnSessionLoss(noteId, expectedGen)
            return
        }
        if (noteEditSeq(noteId).get() == mutationSeq) {
            val latest = repository.getNoteById(noteId)
            if (latest != null && !latest.isEditorReadOnly && repository.isSessionActiveForNote(noteId)) {
                updateFallbackIfMatching(latest)
                if (historyNoteId == noteId) {
                    seedHistoryFor(latest)
                }
                _editorRevision.value += 1
            } else {
                closeProtectedEditorOnSessionLoss(noteId, expectedGen)
            }
        }
    }

    fun updateNoteTitle(noteId: String, title: String) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        if (note.title == title) return
        persistNoteMutation(noteId, note, mutation = { it.copy(title = title) }, debounceMs = TYPING_SAVE_DEBOUNCE_MS)
    }

    fun updateNoteBodyAndSpans(
        noteId: String,
        body: String,
        spans: List<BodySpan>?,
        historyKind: String = "typing",
        checklistPosition: Int? = null,
        tablePosition: Int? = null,
        tables: List<TableData>? = null,
        scanPosition: Int? = null
    ) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        fun computeBodyUpdate(target: Note): Note {
            val cleanTables = when {
                tables != null -> tables.map { tbl ->
                    tbl.copy(position = tbl.position?.coerceIn(0, body.length))
                }.takeIf { it.isNotEmpty() }
                tablePosition != null -> {
                    val existing = target.resolvedTables()
                    if (existing.isEmpty()) null
                    else existing.mapIndexed { idx, tbl ->
                        if (idx == 0) tbl.copy(position = tablePosition.coerceIn(0, body.length))
                        else tbl.copy(position = tbl.position?.coerceIn(0, body.length))
                    }
                }
                else -> target.resolvedTables().takeIf { it.isNotEmpty() }
            }
            var nextFormat = target.format
            if (checklistPosition != null && !target.checklist.isNullOrEmpty()) {
                nextFormat = (nextFormat ?: NoteFormat()).copy(checklistPosition = checklistPosition.coerceIn(0, body.length))
            }
            val firstTablePos = cleanTables?.firstOrNull()?.position ?: tablePosition?.coerceIn(0, body.length)
            if (firstTablePos != null && cleanTables != null) {
                nextFormat = (nextFormat ?: NoteFormat()).copy(
                    tablePosition = firstTablePos,
                    tableBeforeChecklist = cleanTables.firstOrNull()?.beforeChecklist ?: nextFormat?.tableBeforeChecklist
                )
            }
            if (scanPosition != null && !target.scanDataUrl.isNullOrBlank()) {
                nextFormat = (nextFormat ?: NoteFormat()).copy(
                    scanPosition = scanPosition.coerceIn(0, body.length)
                )
            }
            return target.copy(
                body = body,
                bodySpans = spans,
                table = cleanTables?.firstOrNull(),
                tables = cleanTables,
                format = nextFormat
            )
        }
        val preview = computeBodyUpdate(note)
        recordHistory(
            noteId = noteId,
            body = preview.body,
            spans = preview.bodySpans,
            tables = preview.tables,
            checklistPosition = preview.format?.checklistPosition,
            tablePosition = preview.format?.tablePosition,
            tableBeforeChecklist = preview.format?.tableBeforeChecklist,
            kind = historyKind
        )
        val debounce = if (historyKind == "typing") TYPING_SAVE_DEBOUNCE_MS else 0L
        persistNoteMutation(noteId, note, mutation = ::computeBodyUpdate, debounceMs = debounce)
    }

    fun updateNoteFormat(noteId: String, format: NoteFormat) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        persistNoteMutation(noteId, note, mutation = { it.copy(format = format) })
    }

    fun updateNotePageBackground(noteId: String, pageBackground: String?) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        persistNoteMutation(noteId, note, mutation = { it.copy(pageBackground = pageBackground) })
    }

    fun updateNotePageColor(noteId: String, pageColor: String?) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        persistNoteMutation(noteId, note, mutation = { it.copy(pageColor = pageColor) })
    }

    fun updateNoteChecklist(
        noteId: String,
        checklist: List<ChecklistItem>?,
        checklistPosition: Int? = null,
        isTyping: Boolean = false
    ) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        fun computeChecklistUpdate(target: Note): Note {
            val cleanChecklist = checklist?.takeIf { it.isNotEmpty() }
            val nextFormat = when {
                cleanChecklist == null -> target.format?.copy(checklistPosition = null)
                checklistPosition != null -> (target.format ?: NoteFormat()).copy(
                    checklistPosition = checklistPosition.coerceIn(0, target.body.length)
                )
                else -> target.format
            }
            return target.copy(checklist = cleanChecklist, format = nextFormat)
        }
        persistNoteMutation(
            noteId = noteId,
            initialNote = note,
            mutation = ::computeChecklistUpdate,
            debounceMs = if (isTyping) TYPING_SAVE_DEBOUNCE_MS else 0L
        )
    }

    fun updateNoteTables(
        noteId: String,
        tables: List<TableData>,
        historyKind: String = "discrete"
    ) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        fun computeTablesUpdate(target: Note): Note {
            val cleanTables = tables.mapIndexed { idx, tbl ->
                val stableId = tbl.id.ifBlank { "table_$idx" }
                tbl.copy(
                    id = stableId,
                    position = tbl.position?.coerceIn(0, target.body.length)
                )
            }.takeIf { it.isNotEmpty() }
            val first = cleanTables?.firstOrNull()
            val nextFormat = if (first == null) {
                target.format?.copy(tablePosition = null, tableBeforeChecklist = null)
            } else {
                (target.format ?: NoteFormat()).copy(
                    tablePosition = first.position ?: target.format?.tablePosition,
                    tableBeforeChecklist = first.beforeChecklist ?: target.format?.tableBeforeChecklist
                )
            }
            return target.copy(
                table = first,
                tables = cleanTables,
                format = nextFormat
            )
        }
        val preview = computeTablesUpdate(note)
        recordHistory(
            noteId = noteId,
            body = preview.body,
            spans = preview.bodySpans,
            tables = preview.tables,
            checklistPosition = preview.format?.checklistPosition,
            tablePosition = preview.format?.tablePosition,
            tableBeforeChecklist = preview.format?.tableBeforeChecklist,
            kind = historyKind
        )
        val debounce = if (historyKind == "table_typing") TYPING_SAVE_DEBOUNCE_MS else 0L
        persistNoteMutation(noteId, note, mutation = ::computeTablesUpdate, debounceMs = debounce)
    }

    fun updateNoteTable(
        noteId: String,
        table: TableData?,
        historyKind: String = "discrete",
        tablePosition: Int? = null,
        tableBeforeChecklist: Boolean? = null
    ) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        if (table == null) {
            updateNoteTables(noteId, emptyList(), historyKind)
        } else {
            val resolvedPos = (tablePosition ?: table.position ?: note.format?.tablePosition)?.coerceIn(0, note.body.length)
            val resolvedBefore = tableBeforeChecklist ?: table.beforeChecklist ?: note.format?.tableBeforeChecklist
            val single = table.copy(position = resolvedPos, beforeChecklist = resolvedBefore)
            updateNoteTables(noteId, listOf(single), historyKind)
        }
    }

    fun attachScanToNote(noteId: String, scanPath: String?, scanPosition: Int? = null) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        val previousScanPath = note.scanDataUrl
        persistNoteMutation(
            noteId = noteId,
            initialNote = note,
            mutation = { target ->
                val attaching = !scanPath.isNullOrBlank()
                val nextFormat = if (attaching) {
                    val resolvedPos = (scanPosition ?: if (target.body.isBlank()) 0 else target.body.length)
                        .coerceIn(0, target.body.length)
                    (target.format ?: NoteFormat()).copy(scanPosition = resolvedPos)
                } else {
                    target.format?.copy(scanPosition = null)
                }
                target.copy(
                    hasScan = attaching,
                    scanDataUrl = scanPath,
                    format = nextFormat
                )
            },
            afterSuccess = {
                if (!previousScanPath.isNullOrBlank() && previousScanPath != scanPath) {
                    viewModelScope.launch(Dispatchers.IO) {
                        ImageUtils.deleteInternalScanFile(getApplication(), previousScanPath)
                    }
                }
            }
        )
    }

    fun moveSingleNote(noteId: String, targetFolderId: String) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (note.isLocked) clearBodyHistory()
        _activeFallbackNote.value = null
        _currentNoteId.value = null
        _viewMode.value = ViewMode.NOTES_LIST
        viewModelScope.launch {
            flushPendingNoteSave(noteId)
            repository.moveNoteFolder(noteId, targetFolderId)
        }
    }

    fun softDeleteNote(noteId: String) {
        registerUserActivity()
        if (_currentNoteId.value == noteId) {
            if (currentNote.value?.isLocked == true) clearBodyHistory()
            _activeFallbackNote.value = null
            _currentNoteId.value = null
            _viewMode.value = ViewMode.NOTES_LIST
        }
        viewModelScope.launch {
            try {
                flushPendingNoteSave(noteId)
                val moved = repository.softDeleteNote(noteId)
                if (moved) {
                    showToast("Nota movida para Apagadas.")
                } else {
                    showToast("Não foi possível mover a nota para Apagadas.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                showToast("Erro ao mover a nota para Apagadas.")
            }
        }
    }

    fun deleteSelectedNotes(visibleIds: List<String>) {
        registerUserActivity()
        val targets = _selectedNoteIds.value.intersect(visibleIds.toSet()).toList()
        exitSelectionMode()
        viewModelScope.launch {
            val (deleted, skippedLocked) = repository.softDeleteNotes(targets)
            if (skippedLocked > 0) {
                showToast("$deleted movida(s) para Apagadas. $skippedLocked bloqueada(s) ignorada(s).")
            } else if (deleted > 0) {
                showToast("$deleted movida(s) para Apagadas.")
            }
        }
    }

    fun moveSelectedNotes(targetFolderId: String, visibleIds: List<String>) {
        registerUserActivity()
        val targets = _selectedNoteIds.value.intersect(visibleIds.toSet()).toList()
        exitSelectionMode()
        viewModelScope.launch {
            val (_, skippedLocked) = repository.moveNotes(targets, targetFolderId)
            if (skippedLocked > 0) {
                showToast("$skippedLocked bloqueada(s) não movida(s).")
            }
        }
    }

    fun togglePin(noteId: String) {
        registerUserActivity()
        findActiveNote(noteId)?.let { updateFallbackIfMatching(it.copy(isPinned = !it.isPinned)) }
        viewModelScope.launch {
            flushPendingNoteSave(noteId)
            repository.togglePin(noteId)
        }
    }

    fun restoreNote(noteId: String) {
        registerUserActivity()
        viewModelScope.launch {
            try {
                val restored = repository.restoreNote(noteId)
                if (restored) {
                    showToast("Nota restaurada.")
                } else {
                    showToast("Nota não encontrada para restauração.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                showToast("Erro ao restaurar a nota.")
            }
        }
    }

    fun purgeNote(noteId: String) {
        registerUserActivity()
        _optimisticallyPurgedIds.value = _optimisticallyPurgedIds.value + noteId
        _selectedNoteIds.value = _selectedNoteIds.value - noteId
        viewModelScope.launch {
            try {
                val deleted = repository.purgeNote(noteId)
                if (deleted) {
                    showToast("Nota excluída definitivamente.")
                } else {
                    showToast("Nota não encontrada para exclusão.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                showToast("Erro ao excluir a nota definitivamente.")
            } finally {
                _optimisticallyPurgedIds.value = _optimisticallyPurgedIds.value - noteId
            }
        }
    }

    fun purgeTrash() {
        registerUserActivity()
        val trashedIds = notes.value.filter { it.deletedAt != null }.map { it.id }.toSet()
        if (trashedIds.isNotEmpty()) {
            _optimisticallyPurgedIds.value = _optimisticallyPurgedIds.value + trashedIds
        }
        exitSelectionMode()
        viewModelScope.launch {
            try {
                val deletedCount = repository.purgeTrash()
                if (deletedCount > 0) {
                    showToast("Lixeira esvaziada ($deletedCount nota(s)).")
                } else {
                    showToast("A lixeira já está vazia.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                showToast("Erro ao esvaziar a lixeira.")
            } finally {
                if (trashedIds.isNotEmpty()) {
                    _optimisticallyPurgedIds.value = _optimisticallyPurgedIds.value - trashedIds
                }
            }
        }
    }

    fun lockNoteWithPassword(noteId: String, password: String, hint: String) {
        registerUserActivity()
        viewModelScope.launch {
            flushPendingNoteSave(noteId)
            val cleanHint = hint.trim().ifEmpty { null }
            val passwordChars = password.toCharArray()
            activeV1SessionGenerations.remove(noteId)
            noteSessionEpoch(noteId).incrementAndGet()
            noteUnlockSeq(noteId).incrementAndGet()
            if (_currentNoteId.value == noteId) {
                _activeFallbackNote.value = null
                _currentNoteId.value = null
                _viewMode.value = ViewMode.NOTES_LIST
            }
            if (historyNoteId == noteId || currentNote.value?.id == noteId) {
                clearBodyHistory()
            }
            val outcome = try {
                repository.protectNoteWithPasswordV1(noteId, passwordChars, cleanHint)
            } finally {
                CryptoManager.wipeChars(passwordChars)
            }
            when (outcome) {
                is NoteLockUpdateOutcome.Success -> {
                    showToast("Nota protegida e criptografada.")
                }
                is NoteLockUpdateOutcome.Failure -> {
                    showToast(outcome.error.userMessage)
                }
            }
        }
    }

    suspend fun verifyAndRemoveNoteLockWithOutcome(
        note: Note,
        password: String
    ): NoteLockRemovalOutcome {
        registerUserActivity()
        flushPendingNoteSave(note.id)
        val outcome = repository.verifyAndRemoveNoteLockWithOutcome(note.id, password)
        if (outcome is NoteLockRemovalOutcome.Success) {
            activeV1SessionGenerations.remove(note.id)
            noteSessionEpoch(note.id).incrementAndGet()
            updateFallbackIfMatching(outcome.unlockedNote)
        }
        return outcome
    }

    suspend fun verifyAndRemoveNoteLock(note: Note, password: String): Boolean =
        verifyAndRemoveNoteLockWithOutcome(note, password) is NoteLockRemovalOutcome.Success

    suspend fun changeProtectedNoteV1Password(
        noteId: String,
        currentPassword: String,
        newPassword: String,
        expectedSessionGeneration: Long? = null
    ): ProtectedNotePasswordChangeOutcome {
        registerUserActivity()
        flushPendingNoteSave(noteId)
        val activeNote = findActiveNote(noteId)
        val expectedGen = expectedSessionGeneration ?: activeV1SessionGenerations[noteId]
        if (activeNote != null) {
            if (!activeNote.isLocked || activeNote.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.OperationNotAllowed)
            }
            if (!activeNote.isUnlockedTemp ||
                !repository.isSessionActiveForNote(noteId) ||
                (expectedGen ?: 0L) <= 0L
            ) {
                return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
            }
        } else if ((expectedGen ?: 0L) <= 0L) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.SessionClosed)
        }

        if (newPassword.length < com.example.utils.NoteProtectionCoordinator.MIN_PROTECTED_PASSWORD_LENGTH ||
            newPassword == currentPassword
        ) {
            return ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.InvalidNewPassword)
        }

        val outcome = repository.changeProtectedNoteV1Password(
            noteId = noteId,
            currentPassword = currentPassword,
            newPassword = newPassword,
            expectedSessionGeneration = expectedGen
        )

        when (outcome) {
            is ProtectedNotePasswordChangeOutcome.Success -> {
                if (outcome.sessionPreserved && repository.isSessionActiveForNote(noteId)) {
                    resetAutoLockTimer()
                    showToast("Senha alterada com sucesso.")
                } else {
                    showToast("Senha alterada com sucesso. A sessão foi encerrada; desbloqueie novamente para continuar.")
                    closeProtectedEditorOnSessionLoss(noteId, expectedGen)
                }
            }
            is ProtectedNotePasswordChangeOutcome.Failure -> {
                when (outcome.error) {
                    NoteProtectionError.SessionClosed,
                    NoteProtectionError.ConcurrentModification -> {
                        showToast(PROTECTED_SESSION_LOST_MESSAGE)
                        closeProtectedEditorOnSessionLoss(noteId, expectedGen)
                    }
                    NoteProtectionError.NoteNotFound -> {
                        showToast(outcome.error.userMessage)
                        closeProtectedEditorOnSessionLoss(noteId, expectedGen)
                    }
                    else -> Unit
                }
            }
        }
        return outcome
    }

    fun lockNote(noteId: String) {
        flushPendingSavesBeforeLockSync(targetNoteId = noteId)
        activeV1SessionGenerations.remove(noteId)
        noteSessionEpoch(noteId).incrementAndGet()
        noteUnlockSeq(noteId).incrementAndGet()
        repository.lockNote(noteId)
        if (historyNoteId == noteId) {
            clearBodyHistory()
        }
        if (_pendingLockedNote.value?.id == noteId) {
            _pendingLockedNote.value = null
            _isUnlockingNote.value = false
            unlockingNoteId = null
            _unlockError.value = false
            _unlockErrorMessage.value = null
        }
        val active = currentNote.value
        if (active != null && active.id == noteId && active.isLocked) {
            _activeFallbackNote.value = null
            _currentNoteId.value = null
            if (_viewMode.value == ViewMode.NOTE_EDITOR) {
                _viewMode.value = ViewMode.NOTES_LIST
            }
        }
    }

    fun lockAllNotes() {
        flushPendingSavesBeforeLockSync(targetNoteId = null)
        activeV1SessionGenerations.clear()
        uiGlobalSessionEpoch.incrementAndGet()
        repository.lockAllNotes()
        _pendingLockedNote.value = null
        _isUnlockingNote.value = false
        unlockingNoteId = null
        _unlockError.value = false
        _unlockErrorMessage.value = null
        val active = currentNote.value
        if (active?.isLocked == true || historyNoteId != null) {
            clearBodyHistory()
        }
        if (active != null && active.isLocked) {
            _activeFallbackNote.value = null
            _currentNoteId.value = null
            if (_viewMode.value == ViewMode.NOTE_EDITOR) {
                _viewMode.value = ViewMode.NOTES_LIST
            }
        }
    }

    override fun onCleared() {
        autoLockJob?.cancel()
        cancelAllPendingV1OrTimerSaves(clearAll = true)
        activeV1SessionGenerations.clear()
        uiGlobalSessionEpoch.incrementAndGet()
        clearBodyHistory()
        _activeFallbackNote.value = null
        _pendingLockedNote.value = null
        _currentNoteId.value = null
        _pendingRestore.value?.let { pending ->
            _pendingRestore.value = null
            releaseParsedBackupResources(pending)
        }
        repository.closeSessionVault()
        super.onCleared()
    }

    @VisibleForTesting
    internal fun clearForTest() {
        onCleared()
        runCatching { db.close() }
    }

    @VisibleForTesting
    internal fun getSessionVaultForTest(): NoteSessionVault = repository.getSessionVaultForTest()

    @VisibleForTesting
    internal fun getRepositoryForTest(): NotesRepository = repository

    @VisibleForTesting
    internal fun hasBodyHistoryForTest(noteId: String? = null): Boolean =
        if (noteId == null) bodyHistory.isNotEmpty() || historyNoteId != null
        else historyNoteId == noteId && bodyHistory.isNotEmpty()

    fun saveUserProfile(profile: UserProfile) {
        registerUserActivity()
        viewModelScope.launch {
            repository.saveUserProfile(profile)
        }
    }

    fun setGalleryView(enabled: Boolean) {
        registerUserActivity()
        viewModelScope.launch {
            repository.setNotesGalleryView(enabled)
        }
    }

    fun setDarkMode(enabled: Boolean) {
        registerUserActivity()
        viewModelScope.launch {
            repository.setDarkMode(enabled)
        }
    }

    private fun clearBodyHistory() {
        bodyHistory.clear()
        bodyCursor = -1
        lastPushTimeMs = 0L
        historyNoteId = null
        _canUndo.value = false
        _canRedo.value = false
    }

    // Undo / Redo for Note Editor body & tables
    private fun seedHistoryFor(note: Note) {
        if (isEditorEditBlocked(note)) {
            clearBodyHistory()
            return
        }
        historyNoteId = note.id
        bodyHistory.clear()
        val initialTables = note.resolvedTables().takeIf { it.isNotEmpty() }
        bodyHistory.add(
            BodyHistoryEntry(
                body = note.body,
                bodySpans = note.bodySpans,
                table = initialTables?.firstOrNull(),
                tables = initialTables,
                checklistPosition = note.format?.checklistPosition,
                tablePosition = initialTables?.firstOrNull()?.position ?: note.format?.tablePosition,
                tableBeforeChecklist = initialTables?.firstOrNull()?.beforeChecklist ?: note.format?.tableBeforeChecklist,
                kind = "base"
            )
        )
        bodyCursor = 0
        lastPushTimeMs = 0L
        refreshHistoryBounds()
    }

    fun ensureHistorySeeded(note: Note) {
        if (isEditorEditBlocked(note)) {
            if (historyNoteId == note.id) clearBodyHistory()
            return
        }
        if (historyNoteId != note.id) {
            seedHistoryFor(note)
        }
    }

    private fun recordHistory(
        noteId: String,
        body: String,
        spans: List<BodySpan>?,
        tables: List<TableData>?,
        checklistPosition: Int?,
        tablePosition: Int?,
        tableBeforeChecklist: Boolean?,
        kind: String
    ) {
        if (historyNoteId != noteId) return
        val firstTable = tables?.firstOrNull()
        val top = bodyHistory.getOrNull(bodyCursor)
        if (top != null &&
            top.body == body &&
            top.bodySpans == spans &&
            top.table == firstTable &&
            top.tables == tables &&
            top.checklistPosition == checklistPosition &&
            top.tablePosition == tablePosition &&
            top.tableBeforeChecklist == tableBeforeChecklist
        ) return
        val now = System.currentTimeMillis()
        val canCoalesceBody = kind == "typing" && top != null && top.kind == "typing" &&
            top.tables == tables &&
            top.tablePosition == tablePosition && top.tableBeforeChecklist == tableBeforeChecklist
        val canCoalesceTable = kind == "table_typing" && top != null && top.kind == "table_typing" &&
            top.body == body && top.bodySpans == spans &&
            top.tables?.map { Triple(it.id, it.position, it.beforeChecklist) } ==
            tables?.map { Triple(it.id, it.position, it.beforeChecklist) } &&
            top.tablePosition == tablePosition && top.tableBeforeChecklist == tableBeforeChecklist
        if ((canCoalesceBody || canCoalesceTable) && now - lastPushTimeMs < 1200L) {
            bodyHistory[bodyCursor] = BodyHistoryEntry(
                body = body,
                bodySpans = spans,
                table = firstTable,
                tables = tables,
                checklistPosition = checklistPosition,
                tablePosition = tablePosition,
                tableBeforeChecklist = tableBeforeChecklist,
                kind = kind
            )
            lastPushTimeMs = now
            return
        }
        while (bodyHistory.size > bodyCursor + 1) {
            bodyHistory.removeAt(bodyHistory.lastIndex)
        }
        bodyHistory.add(
            BodyHistoryEntry(
                body = body,
                bodySpans = spans,
                table = firstTable,
                tables = tables,
                checklistPosition = checklistPosition,
                tablePosition = tablePosition,
                tableBeforeChecklist = tableBeforeChecklist,
                kind = kind
            )
        )
        bodyCursor = bodyHistory.lastIndex
        lastPushTimeMs = now
        refreshHistoryBounds()
    }

    private fun applyHistorySnapshot(noteId: String, snap: BodyHistoryEntry) {
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        fun applySnap(target: Note): Note {
            val restoredTables = snap.tables ?: snap.table?.let { listOf(it) }
            val nextFormat = if (
                restoredTables != null ||
                target.format?.tablePosition != null ||
                snap.tablePosition != null ||
                (!target.checklist.isNullOrEmpty() && snap.checklistPosition != null)
            ) {
                (target.format ?: NoteFormat()).copy(
                    checklistPosition = if (!target.checklist.isNullOrEmpty()) {
                        snap.checklistPosition?.coerceIn(0, snap.body.length) ?: target.format?.checklistPosition
                    } else {
                        target.format?.checklistPosition
                    },
                    tablePosition = snap.tablePosition,
                    tableBeforeChecklist = snap.tableBeforeChecklist
                )
            } else {
                target.format
            }
            return target.copy(
                body = snap.body,
                bodySpans = snap.bodySpans,
                table = restoredTables?.firstOrNull(),
                tables = restoredTables,
                format = nextFormat
            )
        }
        val isProtectedV1 = note.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && note.isLocked
        persistNoteMutation(
            noteId = noteId,
            initialNote = note,
            mutation = ::applySnap,
            afterSuccess = if (isProtectedV1) {
                { _editorRevision.value += 1 }
            } else {
                null
            }
        )
        if (!isProtectedV1) {
            _editorRevision.value += 1
        }
    }

    fun undoBody(noteId: String) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        if (historyNoteId != noteId || bodyCursor <= 0) return
        bodyCursor -= 1
        val snap = bodyHistory[bodyCursor]
        lastPushTimeMs = 0L
        refreshHistoryBounds()
        applyHistorySnapshot(noteId, snap)
    }

    fun redoBody(noteId: String) {
        registerUserActivity()
        val note = findActiveNote(noteId) ?: return
        if (isEditorEditBlocked(note)) return
        if (historyNoteId != noteId || bodyCursor >= bodyHistory.lastIndex) return
        bodyCursor += 1
        val snap = bodyHistory[bodyCursor]
        lastPushTimeMs = 0L
        refreshHistoryBounds()
        applyHistorySnapshot(noteId, snap)
    }

    private fun refreshHistoryBounds() {
        _canUndo.value = bodyCursor > 0
        _canRedo.value = bodyCursor in 0 until bodyHistory.lastIndex
    }

    // Backup Save / Share / Import
    fun saveBackupToDevice(name: String, folder: String) {
        registerUserActivity()
        viewModelScope.launch {
            flushAllPendingNoteSaves()
            val result: BackupActionResult = withContext(Dispatchers.IO) {
                val freshFolders = repository.getAllFoldersOnce()
                val freshNotes = repository.getAllNotesSnapshotOnce()
                val freshProfile = repository.getUserProfileOnce()
                BackupManager.saveBackupToDevice(
                    getApplication(),
                    freshFolders,
                    freshNotes,
                    freshProfile,
                    name,
                    folder
                )
            }
            showToast(result.message)
        }
    }

    fun saveEncryptedBackupToDevice(name: String, folder: String, password: CharArray) {
        registerUserActivity()
        viewModelScope.launch {
            val result: BackupActionResult = try {
                flushAllPendingNoteSaves()
                withContext(Dispatchers.IO) {
                    val freshFolders = repository.getAllFoldersOnce()
                    val entities = repository.getAllNoteEntitiesOnce()
                    val freshProfile = repository.getUserProfileOnce()
                    BackupManager.saveEncryptedBackupToDevice(
                        context = getApplication(),
                        folders = freshFolders,
                        noteEntities = entities,
                        profile = freshProfile,
                        name = name,
                        folderName = folder,
                        password = password
                    )
                }
            } finally {
                CryptoManager.wipeChars(password)
            }
            showToast(result.message)
        }
    }

    fun createShareBackupIntent(name: String, onReady: (Intent?) -> Unit) {
        registerUserActivity()
        viewModelScope.launch {
            flushAllPendingNoteSaves()
            when (val result = withContext(Dispatchers.IO) {
                val freshFolders = repository.getAllFoldersOnce()
                val freshNotes = repository.getAllNotesSnapshotOnce()
                val freshProfile = repository.getUserProfileOnce()
                BackupManager.prepareShareBackup(
                    getApplication(),
                    freshFolders,
                    freshNotes,
                    freshProfile,
                    name
                )
            }) {
                is BackupShareResult.Ready -> onReady(result.intent)
                is BackupShareResult.Blocked -> showToast(result.message)
                is BackupShareResult.Error -> showToast(result.message)
            }
        }
    }

    fun createShareEncryptedBackupIntent(name: String, password: CharArray, onReady: (Intent?) -> Unit) {
        registerUserActivity()
        viewModelScope.launch {
            val result = try {
                flushAllPendingNoteSaves()
                withContext(Dispatchers.IO) {
                    val freshFolders = repository.getAllFoldersOnce()
                    val entities = repository.getAllNoteEntitiesOnce()
                    val freshProfile = repository.getUserProfileOnce()
                    BackupManager.prepareShareEncryptedBackup(
                        context = getApplication(),
                        folders = freshFolders,
                        noteEntities = entities,
                        profile = freshProfile,
                        name = name,
                        password = password
                    )
                }
            } finally {
                CryptoManager.wipeChars(password)
            }
            when (result) {
                is BackupShareResult.Ready -> onReady(result.intent)
                is BackupShareResult.Blocked -> showToast(result.message)
                is BackupShareResult.Error -> showToast(result.message)
            }
        }
    }

    fun parseBackupUri(uri: Uri) {
        registerUserActivity()
        viewModelScope.launch {
            when (val res = withContext(Dispatchers.IO) { BackupManager.parseBackupFromUri(getApplication(), uri) }) {
                is BackupParseResult.Success -> {
                    val previous = _pendingRestore.value
                    _pendingRestore.value = res.data
                    if (previous != null) {
                        withContext(Dispatchers.IO) { releaseParsedBackupResources(previous) }
                    }
                }
                is BackupParseResult.PasswordRequired -> {
                    _encryptedBackupError.value = null
                    _pendingEncryptedRestoreUri.value = res.uri
                }
                is BackupParseResult.Error -> showToast(res.message)
            }
        }
    }

    fun unlockEncryptedBackup(uri: Uri, password: CharArray) {
        if (_isUnlockingEncryptedBackup.value) {
            CryptoManager.wipeChars(password)
            return
        }
        registerUserActivity()
        _isUnlockingEncryptedBackup.value = true
        _encryptedBackupError.value = null
        viewModelScope.launch {
            val res = try {
                withContext(Dispatchers.IO) {
                    BackupManager.parseEncryptedBackupFromUri(getApplication(), uri, password)
                }
            } finally {
                CryptoManager.wipeChars(password)
                _isUnlockingEncryptedBackup.value = false
            }
            when (res) {
                is BackupParseResult.Success -> {
                    _encryptedBackupError.value = null
                    _pendingEncryptedRestoreUri.value = null
                    val previous = _pendingRestore.value
                    _pendingRestore.value = res.data
                    if (previous != null) {
                        withContext(Dispatchers.IO) { releaseParsedBackupResources(previous) }
                    }
                }
                is BackupParseResult.PasswordRequired -> {
                    _encryptedBackupError.value = "Informe a senha do backup."
                }
                is BackupParseResult.Error -> {
                    _encryptedBackupError.value = res.message
                }
            }
        }
    }

    fun cancelEncryptedRestore() {
        _isUnlockingEncryptedBackup.value = false
        _encryptedBackupError.value = null
        _pendingEncryptedRestoreUri.value = null
    }

    fun confirmRestoreBackup() {
        val data = _pendingRestore.value ?: return
        _pendingRestore.value = null
        viewModelScope.launch {
            try {
                val (addedFolders, addedNotes, skipped) = withContext(Dispatchers.IO) {
                    repository.importBackup(
                        data.folders,
                        data.notes,
                        data.profile,
                        data.encryptedEnvelopesByNoteId,
                        data.restoreOperationId
                    )
                }
                val suffix = if (skipped > 0) " ($skipped ignorado(s))" else ""
                showToast("Backup restaurado: $addedNotes nota(s), $addedFolders pasta(s)$suffix.")
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    releaseParsedBackupResources(data)
                }
                throw e
            } catch (_: Exception) {
                withContext(Dispatchers.IO) {
                    releaseParsedBackupResources(data)
                }
                showToast("Não foi possível concluir a restauração do backup.")
            }
        }
    }

    fun cancelRestoreBackup() {
        val pending = _pendingRestore.value
        _pendingRestore.value = null
        if (pending != null) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    releaseParsedBackupResources(pending)
                }
            }
        }
    }

    private fun releaseParsedBackupResources(pending: ParsedBackup) {
        val app = getApplication<Application>()
        BackupManager.releaseRestoreStaging(app, pending.restoreOperationId)
        pending.notes.forEach { note ->
            ImageUtils.deleteInternalScanFile(app, note.scanDataUrl)
        }
        ImageUtils.deleteInternalMediaFile(app, pending.profile?.photo)
    }

    private var cachedNotesForCounts: List<Note>? = null
    private var cachedActiveCount: Int = 0
    private var cachedTrashCount: Int = 0
    private var cachedFolderCounts: Map<String, Int> = emptyMap()

    // Helpers for list grouping & counting
    fun getFolderNoteCount(folderId: String): Int {
        val all = notes.value
        if (all !== cachedNotesForCounts) {
            var active = 0
            var trash = 0
            val byFolder = HashMap<String, Int>()
            for (note in all) {
                if (note.deletedAt != null) {
                    trash++
                } else {
                    active++
                    byFolder[note.folderId] = (byFolder[note.folderId] ?: 0) + 1
                }
            }
            cachedActiveCount = active
            cachedTrashCount = trash
            cachedFolderCounts = byFolder
            cachedNotesForCounts = all
        }
        return when (folderId) {
            "all" -> cachedActiveCount
            "trash" -> cachedTrashCount
            else -> cachedFolderCounts[folderId] ?: 0
        }
    }

    fun getMatchingFolders(query: String): List<Folder> {
        return SmartSearch.searchFolders(folders.value, query)
    }

    fun getFilteredNotes(folderId: String, query: String): List<Note> {
        return SmartSearch.searchNotes(notes.value, folders.value, folderId, query)
    }

    companion object {
        private const val TYPING_SAVE_DEBOUNCE_MS = 180L
        private const val PROTECTED_SESSION_LOST_MESSAGE =
            "A sessão protegida foi encerrada ou a nota foi atualizada em outra operação. Desbloqueie novamente antes de editar."

        fun daysUntilPurge(deletedAt: String?): Int {
            if (deletedAt.isNullOrBlank()) return 30
            val deleted = runCatching { Instant.parse(deletedAt) }.getOrNull() ?: return 30
            val elapsedDays = ChronoUnit.DAYS.between(deleted, Instant.now())
            return (30 - elapsedDays).coerceIn(0, 30).toInt()
        }

        fun dateGroupKey(updatedAt: String): String {
            val instant = runCatching { Instant.parse(updatedAt) }.getOrNull() ?: return "Anteriores"
            val noteDate = LocalDateTime.ofInstant(instant, ZoneId.systemDefault()).toLocalDate()
            val today = LocalDate.now()
            val diffDays = ChronoUnit.DAYS.between(noteDate, today)
            return when {
                diffDays <= 0 -> "Hoje"
                diffDays == 1L -> "Ontem"
                diffDays <= 7L -> "Últimos 7 Dias"
                else -> "Anteriores"
            }
        }

        fun formatTime(updatedAt: String, fallback: String): String {
            val instant = runCatching { Instant.parse(updatedAt) }.getOrNull() ?: return fallback
            val ldt = LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
            return "%02d:%02d".format(ldt.hour, ldt.minute)
        }
    }
}
