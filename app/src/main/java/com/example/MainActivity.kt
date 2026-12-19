package com.example

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.Folder
import com.example.data.model.ShareDraft
import com.example.ui.components.AppleFolderIcon
import com.example.ui.components.FolderIconBadge
import com.example.ui.components.FolderIconCatalog
import com.example.ui.components.PasscodePromptDialog
import com.example.ui.components.ToastBanner
import com.example.ui.screens.FoldersScreen
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.screens.NotesListScreen
import com.example.ui.theme.AnoteColors
import com.example.ui.theme.AnoteVoceTheme
import com.example.ui.viewmodel.NotesViewModel
import com.example.ui.viewmodel.ViewMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: NotesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
            AnoteVoceTheme(darkTheme = isDarkMode) {
                AnoteVoceRoot(viewModel = viewModel, isDarkMode = isDarkMode)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppBackground()
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            viewModel.enqueueIncomingShare(subject, text)
            intent.action = Intent.ACTION_MAIN
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnoteVoceRoot(
    viewModel: NotesViewModel,
    isDarkMode: Boolean = false
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val viewMode by viewModel.viewMode.collectAsStateWithLifecycle()
    val currentFolderId by viewModel.currentFolderId.collectAsStateWithLifecycle()
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val currentNote by viewModel.currentNote.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isSelectionMode by viewModel.isSelectionMode.collectAsStateWithLifecycle()
    val selectedNoteIds by viewModel.selectedNoteIds.collectAsStateWithLifecycle()
    val hasUnlockedNotes by viewModel.hasUnlockedNotes.collectAsStateWithLifecycle()
    val isGalleryView by viewModel.isGalleryView.collectAsStateWithLifecycle()
    val pendingLockedNote by viewModel.pendingLockedNote.collectAsStateWithLifecycle()
    val unlockError by viewModel.unlockError.collectAsStateWithLifecycle()
    val unlockErrorMessage by viewModel.unlockErrorMessage.collectAsStateWithLifecycle()
    val isUnlockingNote by viewModel.isUnlockingNote.collectAsStateWithLifecycle()
    val shareQueue by viewModel.shareQueue.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val pendingRestore by viewModel.pendingRestore.collectAsStateWithLifecycle()
    val pendingEncryptedRestoreUri by viewModel.pendingEncryptedRestoreUri.collectAsStateWithLifecycle()
    val isUnlockingEncryptedBackup by viewModel.isUnlockingEncryptedBackup.collectAsStateWithLifecycle()
    val encryptedBackupError by viewModel.encryptedBackupError.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val editorRevision by viewModel.editorRevision.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val drawerState = remember { AnoteDrawerState(initialOpen = false) }
    var isDraggingFolder by remember { mutableStateOf(false) }

    // Auto-clear toast after 2.6 seconds
    LaunchedEffect(toastMessage) {
        if (!toastMessage.isNullOrBlank()) {
            delay(2600L)
            viewModel.clearToast()
        }
    }

    // Handle system back navigation cleanly
    val pendingShare = shareQueue.firstOrNull()
    BackHandler(
        enabled = pendingShare != null ||
            pendingLockedNote != null ||
            viewMode == ViewMode.NOTE_EDITOR ||
            isSelectionMode ||
            drawerState.isOpen ||
            currentFolderId != "all"
    ) {
        when {
            pendingShare != null -> viewModel.discardPendingShare()
            pendingLockedNote != null -> viewModel.dismissUnlockPrompt()
            viewMode == ViewMode.NOTE_EDITOR -> viewModel.backFromEditor()
            isSelectionMode -> viewModel.exitSelectionMode()
            drawerState.isOpen -> scope.launch { drawerState.close() }
            currentFolderId != "all" -> viewModel.goToFolder("all")
        }
    }

    val isTrash = currentFolderId == "trash"
    val filteredNotes = remember(notes, folders, currentFolderId, searchQuery) {
        viewModel.getFilteredNotes(currentFolderId, searchQuery)
    }
    val matchingFolders = remember(folders, searchQuery, isTrash) {
        if (searchQuery.isNotBlank() && !isTrash) {
            viewModel.getMatchingFolders(searchQuery)
        } else {
            emptyList()
        }
    }
    val movableFolders = remember(folders) {
        folders.filter { it.id != "all" && it.id != "trash" && !it.isSmart }
    }
    val trashCount = remember(notes) { notes.count { it.deletedAt != null } }
    val hasLockedNotes = remember(notes) { notes.any { it.isLocked } }

    Box(modifier = Modifier.fillMaxSize().background(AnoteColors.BgGrouped)) {
        when (viewMode) {
            ViewMode.NOTES_LIST -> {
                AnoteSideDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = !isSelectionMode && !isDraggingFolder,
                    drawerContent = {
                        FoldersScreen(
                            folders = folders,
                            activeFolderId = currentFolderId,
                            isDrawerOpen = drawerState.isOpen,
                            isDarkMode = isDarkMode,
                            trashCount = trashCount,
                            pendingRestore = pendingRestore,
                            getFolderNoteCount = { fid -> viewModel.getFolderNoteCount(fid) },
                            getSearchResults = { q -> viewModel.getFilteredNotes("all", q) },
                            getFolderSearchResults = { q -> viewModel.getMatchingFolders(q) },
                            onSelectFolder = { fid ->
                                viewModel.goToFolder(fid)
                                scope.launch { drawerState.close() }
                            },
                            onCloseDrawer = {
                                scope.launch { drawerState.close() }
                            },
                            onFolderDragChange = { dragging ->
                                isDraggingFolder = dragging
                            },
                            onOpenNote = { note ->
                                scope.launch { drawerState.close() }
                                viewModel.openNote(note)
                            },
                            onNewNote = {
                                scope.launch { drawerState.close() }
                                viewModel.createNewNote(currentFolderId)
                            },
                            onCreateFolder = { name -> viewModel.createFolder(name) },
                            onCreateFolderWithIcon = { name, icon -> viewModel.createFolder(name, icon) },
                            onRenameFolder = { id, name -> viewModel.renameFolder(id, name) },
                            onUpdateFolder = { id, name, icon -> viewModel.updateFolder(id, name, icon) },
                            onMoveFolder = { from, to -> viewModel.moveFolder(from, to) },
                            onSortFolders = { ascending -> viewModel.sortCustomFolders(ascending) },
                            onDeleteFolder = { id -> viewModel.deleteFolder(id) },
                            onSetDarkMode = { enabled -> viewModel.setDarkMode(enabled) },
                            onSaveBackup = { name, folder -> viewModel.saveBackupToDevice(name, folder) },
                            onShareBackup = { name ->
                                viewModel.createShareBackupIntent(name) { intent ->
                                    if (intent != null) {
                                        try {
                                            context.startActivity(intent)
                                        } catch (_: ActivityNotFoundException) {
                                            viewModel.showToast("Nenhum aplicativo disponível para compartilhar.")
                                        }
                                    } else {
                                        viewModel.showToast("Não foi possível compartilhar o backup.")
                                    }
                                }
                            },
                            hasLockedNotes = hasLockedNotes,
                            pendingEncryptedRestoreUri = pendingEncryptedRestoreUri,
                            isUnlockingEncryptedBackup = isUnlockingEncryptedBackup,
                            encryptedBackupError = encryptedBackupError,
                            onSaveEncryptedBackup = { name, folder, pwd ->
                                viewModel.saveEncryptedBackupToDevice(name, folder, pwd)
                            },
                            onShareEncryptedBackup = { name, pwd ->
                                viewModel.createShareEncryptedBackupIntent(name, pwd) { intent ->
                                    if (intent != null) {
                                        try {
                                            context.startActivity(intent)
                                        } catch (_: ActivityNotFoundException) {
                                            viewModel.showToast("Nenhum aplicativo disponível para compartilhar.")
                                        }
                                    } else {
                                        viewModel.showToast("Não foi possível compartilhar o backup.")
                                    }
                                }
                            },
                            onUnlockEncryptedRestore = { uri, pwd ->
                                viewModel.unlockEncryptedBackup(uri, pwd)
                            },
                            onCancelEncryptedRestore = { viewModel.cancelEncryptedRestore() },
                            onPickRestoreFile = { uri -> viewModel.parseBackupUri(uri) },
                            onConfirmRestore = { viewModel.confirmRestoreBackup() },
                            onCancelRestore = { viewModel.cancelRestoreBackup() }
                        )
                    }
                ) {
                    NotesListScreen(
                        currentFolder = currentFolder,
                        notes = filteredNotes,
                        folders = folders,
                        matchingFolders = matchingFolders,
                        searchQuery = searchQuery,
                        isSelectionMode = isSelectionMode,
                        selectedNoteIds = selectedNoteIds,
                        hasUnlockedNotes = hasUnlockedNotes,
                        isTrash = isTrash,
                        isGalleryView = isGalleryView,
                        onToggleViewMode = { viewModel.setGalleryView(!isGalleryView) },
                        onSearchChange = { viewModel.setSearchQuery(it) },
                        onSelectFolder = { fid -> viewModel.goToFolder(fid) },
                        onSetSelectionMode = { viewModel.setSelectionMode(it) },
                        onToggleSelectNote = { viewModel.toggleSelectNote(it) },
                        onSelectAll = { visibleIds -> viewModel.toggleSelectAll(visibleIds) },
                        onOpenSidebar = { scope.launch { drawerState.open() } },
                        onOpenNote = { note -> viewModel.openNote(note) },
                        onNewNote = { viewModel.createNewNote(currentFolderId) },
                        onTogglePin = { id -> viewModel.togglePin(id) },
                        onDeleteSelected = { visibleIds -> viewModel.deleteSelectedNotes(visibleIds) },
                        onMoveSelected = { target, visibleIds -> viewModel.moveSelectedNotes(target, visibleIds) },
                        onLockAll = { viewModel.lockAllNotes() },
                        onRestoreNote = { id -> viewModel.restoreNote(id) },
                        onPurgeNote = { id -> viewModel.purgeNote(id) },
                        onPurgeTrash = { viewModel.purgeTrash() }
                    )
                }
            }

            ViewMode.NOTE_EDITOR -> {
                val activeNote = currentNote
                if (activeNote != null) {
                    LaunchedEffect(activeNote.id) {
                        viewModel.ensureHistorySeeded(activeNote)
                    }
                    NoteEditorScreen(
                        note = activeNote,
                        folderName = currentFolder.name,
                        movableFolders = movableFolders,
                        canUndo = canUndo,
                        canRedo = canRedo,
                        editorRevision = editorRevision,
                        onBack = { viewModel.backFromEditor() },
                        onUpdateTitle = { viewModel.updateNoteTitle(activeNote.id, it) },
                        onUpdateBodyAndSpans = { body, spans, kind, checklistPos, tablePos ->
                            viewModel.updateNoteBodyAndSpans(activeNote.id, body, spans, kind, checklistPos, tablePos)
                        },
                        onUpdateBodyWithTables = { body, spans, kind, checklistPos, tables ->
                            viewModel.updateNoteBodyAndSpans(
                                noteId = activeNote.id,
                                body = body,
                                spans = spans,
                                historyKind = kind,
                                checklistPosition = checklistPos,
                                tables = tables
                            )
                        },
                        onUpdateBodyAndScan = { body, spans, kind, checklistPos, tables, scanPos ->
                            viewModel.updateNoteBodyAndSpans(
                                noteId = activeNote.id,
                                body = body,
                                spans = spans,
                                historyKind = kind,
                                checklistPosition = checklistPos,
                                tables = tables,
                                scanPosition = scanPos
                            )
                        },
                        onUpdateFormat = { fmt -> viewModel.updateNoteFormat(activeNote.id, fmt) },
                        onUpdatePageBackground = { bg -> viewModel.updateNotePageBackground(activeNote.id, bg) },
                        onUpdatePageColor = { hex -> viewModel.updateNotePageColor(activeNote.id, hex) },
                        onUpdateChecklist = { list, checklistPos ->
                            viewModel.updateNoteChecklist(activeNote.id, list, checklistPos)
                        },
                        onUpdateTable = { table, kind, tablePos, beforeChk ->
                            viewModel.updateNoteTable(activeNote.id, table, kind, tablePos, beforeChk)
                        },
                        onUpdateTables = { tables, kind ->
                            viewModel.updateNoteTables(activeNote.id, tables, kind)
                        },
                        onAttachScan = { path -> viewModel.attachScanToNote(activeNote.id, path) },
                        onAttachScanAt = { path, pos -> viewModel.attachScanToNote(activeNote.id, path, pos) },
                        onTogglePin = { viewModel.togglePin(activeNote.id) },
                        onLockNoteWithPassword = { pass, hint ->
                            viewModel.lockNoteWithPassword(activeNote.id, pass, hint)
                        },
                        onVerifyAndRemoveLock = { pass ->
                            viewModel.verifyAndRemoveNoteLock(activeNote, pass)
                        },
                        onVerifyAndRemoveLockWithOutcome = { pass ->
                            viewModel.verifyAndRemoveNoteLockWithOutcome(activeNote, pass)
                        },
                        onChangeProtectedNotePassword = { currentPass, newPass ->
                            viewModel.changeProtectedNoteV1Password(activeNote.id, currentPass, newPass)
                        },
                        onDeleteNote = { viewModel.softDeleteNote(activeNote.id) },
                        onMoveNote = { target -> viewModel.moveSingleNote(activeNote.id, target) },
                        onNewNote = { viewModel.createNewNote(currentFolderId) },
                        onUndo = { viewModel.undoBody(activeNote.id) },
                        onRedo = { viewModel.redoBody(activeNote.id) },
                        onShowToast = { msg -> viewModel.showToast(msg) },
                        onUpdateChecklistTyping = { list, checklistPos ->
                            viewModel.updateNoteChecklist(activeNote.id, list, checklistPos, isTyping = true)
                        }
                    )
                } else {
                    LaunchedEffect(viewMode) {
                        viewModel.recoverFromMissingNote()
                    }
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AnoteColors.AmberDark)
                    }
                }
            }
        }

        // Passcode unlock modal
        pendingLockedNote?.let { locked ->
            PasscodePromptDialog(
                noteTitle = if (locked.isV1ProtectedClosed) locked.title else locked.title.ifBlank { "Nota" },
                hint = if (locked.isV1ProtectedClosed) null else locked.passwordHint,
                hasError = unlockError,
                errorMessage = unlockErrorMessage,
                isProtectedMetadataHidden = locked.isV1ProtectedClosed,
                isUnlocking = isUnlockingNote,
                onDismiss = { viewModel.dismissUnlockPrompt() },
                onUnlock = { pass -> viewModel.submitUnlockPendingNote(pass) }
            )
        }

        // Incoming share folder picker
        if (pendingShare != null) {
            ShareTargetFolderSheet(
                draft = pendingShare,
                folders = movableFolders,
                onPickFolder = { fid -> viewModel.saveShareToFolder(fid) },
                onDiscard = { viewModel.discardPendingShare() }
            )
        }

        ToastBanner(
            message = toastMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareTargetFolderSheet(
    draft: ShareDraft,
    folders: List<Folder>,
    onPickFolder: (String) -> Unit,
    onDiscard: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDiscard,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AnoteColors.BgGrouped,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .navigationBarsPadding()
        ) {
            Text(
                text = "Salvar em…",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = AnoteColors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = draft.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AnoteColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (draft.body.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = draft.body.take(80),
                            fontSize = 13.sp,
                            color = AnoteColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    itemsIndexed(folders, key = { _, f -> f.id }) { idx, f ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickFolder(f.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FolderIconBadge(
                                iconSpec = f.icon,
                                size = 32.dp,
                                filled = f.id == "all" || f.id == "notas"
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                f.name,
                                fontSize = 17.sp,
                                color = FolderIconCatalog.resolveNameColor(
                                    iconSpec = f.icon,
                                    isDark = AnoteColors.isDark,
                                    fallback = AnoteColors.TextPrimary
                                )
                            )
                        }
                        if (idx < folders.lastIndex) {
                            HorizontalDivider(color = AnoteColors.Divider)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onDiscard)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Descartar", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = AnoteColors.RedDelete)
                }
            }
        }
    }
}

@Stable
private class AnoteDrawerState(initialOpen: Boolean = false) {
    val progress = Animatable(if (initialOpen) 1f else 0f)
    var dragFraction by mutableStateOf<Float?>(null)
        private set
    var targetOpen by mutableStateOf(initialOpen)
        private set

    val currentFraction: Float
        get() = dragFraction ?: progress.value

    val isOpen: Boolean
        get() = targetOpen || currentFraction > 0.01f

    fun snapDrag(fraction: Float) {
        dragFraction = fraction.coerceIn(0f, 1f)
    }

    suspend fun open() {
        val from = dragFraction
        if (from != null) {
            progress.snapTo(from)
            dragFraction = null
        }
        targetOpen = true
        progress.animateTo(1f, tween(durationMillis = 240))
    }

    suspend fun close() {
        val from = dragFraction
        if (from != null) {
            progress.snapTo(from)
            dragFraction = null
        }
        targetOpen = false
        progress.animateTo(0f, tween(durationMillis = 220))
    }
}

@Composable
private fun AnoteSideDrawer(
    drawerState: AnoteDrawerState,
    gesturesEnabled: Boolean,
    drawerContent: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val fallbackWidthPx = with(density) { 340.dp.toPx() }
    val leftGrabZonePx = with(density) { 88.dp.toPx() }
    val flingVelocityPx = with(density) { 180.dp.toPx() }
    var drawerWidthPx by remember { mutableFloatStateOf(fallbackWidthPx) }
    val currentGesturesEnabled by rememberUpdatedState(gesturesEnabled)
    val currentDrawerWidthPx by rememberUpdatedState(drawerWidthPx)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(drawerState) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!currentGesturesEnabled || drawerState.isOpen) return@awaitEachGesture
                    val inLeftGrabZone = down.position.x <= leftGrabZonePx
                    val touchSlop = viewConfiguration.touchSlop
                    var dragActive = false
                    var dxAccum = 0f
                    var dyAccum = 0f
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)

                    while (true) {
                        val pass = if (dragActive || inLeftGrabZone) {
                            PointerEventPass.Initial
                        } else {
                            PointerEventPass.Main
                        }
                        val event = awaitPointerEvent(pass = pass)
                        if (!currentGesturesEnabled) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) break

                        if (!dragActive) {
                            if (!inLeftGrabZone && change.isConsumed) {
                                break
                            }
                            val delta = change.position - down.position
                            dxAccum = delta.x
                            dyAccum = delta.y
                            val absX = abs(dxAccum)
                            val absY = abs(dyAccum)
                            if (absY > touchSlop && absY >= absX) {
                                break
                            }
                            if (absX > touchSlop && absX > absY * 1.15f) {
                                if (dxAccum > 0f) {
                                    dragActive = true
                                    change.consume()
                                } else {
                                    break
                                }
                            }
                        } else {
                            val dragAmount = change.positionChange().x
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val width = currentDrawerWidthPx.coerceAtLeast(1f)
                            val next = (drawerState.currentFraction + dragAmount / width).coerceIn(0f, 1f)
                            drawerState.snapDrag(next)
                        }
                    }

                    if (dragActive) {
                        val vx = velocityTracker.calculateVelocity().x
                        val progress = drawerState.currentFraction
                        val shouldOpen = when {
                            vx >= flingVelocityPx -> true
                            vx <= -flingVelocityPx -> false
                            else -> progress >= 0.25f
                        }
                        scope.launch {
                            if (shouldOpen) drawerState.open() else drawerState.close()
                        }
                    }
                }
            }
    ) {
        content()

        val fraction = drawerState.currentFraction
        if (drawerState.targetOpen || fraction > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f * fraction))
                    .pointerInput(drawerState) {
                        detectTapGestures {
                            scope.launch { drawerState.close() }
                        }
                    }
                    .pointerInput(drawerState) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!currentGesturesEnabled) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            var dragActive = false
                            var totalDx = 0f
                            var cancelled = false
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            while (true) {
                                val event = awaitPointerEvent()
                                if (!currentGesturesEnabled) {
                                    cancelled = true
                                    break
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break

                                if (!dragActive) {
                                    val delta = change.position - down.position
                                    val absX = abs(delta.x)
                                    val absY = abs(delta.y)
                                    if (absY > touchSlop && absY >= absX) {
                                        cancelled = true
                                        break
                                    }
                                    if (absX > touchSlop && absX > absY) {
                                        dragActive = true
                                        val dragAmount = change.positionChange().x
                                        change.consume()
                                        totalDx += dragAmount
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val width = currentDrawerWidthPx.coerceAtLeast(1f)
                                        val next = (drawerState.currentFraction + dragAmount / width).coerceIn(0f, 1f)
                                        drawerState.snapDrag(next)
                                    }
                                } else {
                                    val dragAmount = change.positionChange().x
                                    change.consume()
                                    totalDx += dragAmount
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val width = currentDrawerWidthPx.coerceAtLeast(1f)
                                    val next = (drawerState.currentFraction + dragAmount / width).coerceIn(0f, 1f)
                                    drawerState.snapDrag(next)
                                }
                            }

                            if (dragActive) {
                                val progress = drawerState.currentFraction
                                val shouldClose = if (cancelled) {
                                    progress < 0.85f
                                } else {
                                    val vx = velocityTracker.calculateVelocity().x
                                    val width = currentDrawerWidthPx.coerceAtLeast(1f)
                                    vx <= -flingVelocityPx || totalDx < -width * 0.14f || progress < 0.85f
                                }
                                scope.launch {
                                    if (shouldClose) drawerState.close() else drawerState.open()
                                }
                            }
                        }
                    }
            )

            Surface(
                color = AnoteColors.BgGrouped,
                shadowElevation = 16.dp,
                shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 380.dp)
                    .onSizeChanged { size ->
                        if (size.width > 0) {
                            drawerWidthPx = size.width.toFloat()
                        }
                    }
                    .graphicsLayer {
                        translationX = -drawerWidthPx * (1f - fraction)
                    }
                    .pointerInput(drawerState) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (!currentGesturesEnabled) return@awaitEachGesture
                            val touchSlop = viewConfiguration.touchSlop
                            var dragActive = false
                            var totalDx = 0f
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                if (!currentGesturesEnabled) break
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break

                                if (!dragActive) {
                                    val delta = change.position - down.position
                                    val absX = abs(delta.x)
                                    val absY = abs(delta.y)
                                    if (absY > touchSlop && absY >= absX) {
                                        break
                                    }
                                    if (absX > touchSlop && absX > absY * 1.2f && delta.x < 0f) {
                                        dragActive = true
                                        change.consume()
                                    }
                                } else {
                                    val dragAmount = change.positionChange().x
                                    change.consume()
                                    totalDx += dragAmount
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val width = currentDrawerWidthPx.coerceAtLeast(1f)
                                    val next = (drawerState.currentFraction + dragAmount / width).coerceIn(0f, 1f)
                                    drawerState.snapDrag(next)
                                }
                            }

                            if (dragActive) {
                                val vx = velocityTracker.calculateVelocity().x
                                val width = currentDrawerWidthPx.coerceAtLeast(1f)
                                val progress = drawerState.currentFraction
                                val shouldClose = vx <= -flingVelocityPx || totalDx < -width * 0.14f || progress < 0.85f
                                scope.launch {
                                    if (shouldClose) drawerState.close() else drawerState.open()
                                }
                            }
                        }
                    }
            ) {
                drawerContent()
            }
        }
    }
}
