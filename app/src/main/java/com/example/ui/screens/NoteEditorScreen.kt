package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatColorReset
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.BodySpan
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.InlineFormatState
import com.example.data.model.Note
import com.example.data.model.NoteFormat
import com.example.data.model.TableData
import com.example.ui.components.AppleConfirmDialog
import com.example.ui.components.CameraCaptureModal
import com.example.ui.components.ChangePasswordDialog
import com.example.ui.components.FolderIconCatalog
import com.example.ui.components.HIGHLIGHT_COLOR_OPTIONS
import com.example.ui.components.NotePaperCatalog
import com.example.ui.components.PasscodePromptDialog
import com.example.ui.components.SetPasswordSheet
import com.example.ui.components.TEXT_COLOR_OPTIONS
import com.example.ui.components.TableEditorCard
import com.example.ui.components.TextColorSheet
import com.example.ui.theme.AnoteColors
import com.example.utils.CryptoConfig
import com.example.utils.ImageUtils
import com.example.utils.InNoteSearch
import com.example.utils.InNoteSearchMatch
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteProtectionError
import com.example.utils.ProtectedNotePasswordChangeOutcome
import com.example.utils.RichTextSpans
import com.example.utils.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FONT_SIZES = listOf(17, 20, 24, 28)

private data class ActiveBrush(
    val kind: String, // "bg" | "color"
    val hex: String?
)

private sealed interface EditorBlock {
    val key: String
    val sortPos: Int
    val groupRank: Int
    val orderKey: Int

    data class ChecklistBlock(
        override val sortPos: Int
    ) : EditorBlock {
        override val key: String = "checklist"
        override val groupRank: Int = 1
        override val orderKey: Int = 0
    }

    data class TableBlock(
        val table: TableData,
        val tableIndex: Int,
        override val sortPos: Int,
        val beforeChecklist: Boolean
    ) : EditorBlock {
        override val key: String = "table_${table.id}"
        override val groupRank: Int = if (beforeChecklist) 0 else 2
        override val orderKey: Int = tableIndex
    }

    data class ScanBlock(
        override val sortPos: Int
    ) : EditorBlock {
        override val key: String = "scan"
        override val groupRank: Int = 3
        override val orderKey: Int = 0
    }
}

private data class BodySlotDescriptor(
    val key: String,
    val globalStart: Int,
    val globalEnd: Int,
    val blockBoundaryIndex: Int,
    val testTagName: String,
    val brushTestTagName: String,
    val minHeight: Dp,
    val showPlaceholder: Boolean,
    val topSpacer: Boolean = false,
    val bottomSpacer: Boolean = false
) {
    fun localText(fullBody: String): String {
        val safeStart = globalStart.coerceIn(0, fullBody.length)
        val safeEnd = globalEnd.coerceIn(safeStart, fullBody.length)
        return fullBody.substring(safeStart, safeEnd)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    folderName: String,
    movableFolders: List<Folder>,
    canUndo: Boolean,
    canRedo: Boolean,
    editorRevision: Int,
    onBack: () -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateBodyAndSpans: (String, List<BodySpan>?, String, Int?, Int?) -> Unit,
    onUpdateFormat: (NoteFormat) -> Unit,
    onUpdatePageBackground: (String?) -> Unit,
    onUpdatePageColor: (String?) -> Unit,
    onUpdateChecklist: (List<ChecklistItem>?, Int?) -> Unit,
    onUpdateTable: (TableData?, String, Int?, Boolean?) -> Unit,
    onAttachScan: (String?) -> Unit,
    onTogglePin: () -> Unit,
    onLockNoteWithPassword: (password: String, hint: String) -> Unit,
    onVerifyAndRemoveLock: suspend (String) -> Boolean,
    onDeleteNote: () -> Unit,
    onMoveNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onShowToast: (String) -> Unit,
    onUpdateBodyWithTables: ((String, List<BodySpan>?, String, Int?, List<TableData>?) -> Unit)? = null,
    onUpdateTables: ((List<TableData>, String) -> Unit)? = null,
    onVerifyAndRemoveLockWithOutcome: (suspend (String) -> NoteLockRemovalOutcome)? = null,
    onChangeProtectedNotePassword: (suspend (currentPassword: String, newPassword: String) -> ProtectedNotePasswordChangeOutcome)? = null,
    onUpdateChecklistTyping: ((List<ChecklistItem>?, Int?) -> Unit)? = null,
    onAttachScanAt: ((String?, Int?) -> Unit)? = null,
    onUpdateBodyAndScan: ((String, List<BodySpan>?, String, Int?, List<TableData>?, Int?) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isV1ReadOnly = note.isEditorReadOnly
    val canChangeProtectedPassword =
        note.cryptoVersion == CryptoConfig.CRYPTO_VERSION_V1 && note.isLocked && note.isUnlockedTemp

    var showActionMenu by remember { mutableStateOf(false) }
    var showColorSheet by remember { mutableStateOf(false) }
    var showHighlighterTray by remember { mutableStateOf(false) }
    var showTextColorTray by remember { mutableStateOf(false) }
    var activeBrush by remember(note.id) { mutableStateOf<ActiveBrush?>(null) }
    val slotTextLayouts = remember(note.id) { mutableStateMapOf<String, TextLayoutResult>() }
    var showScanner by remember { mutableStateOf(false) }
    var showScanViewer by remember { mutableStateOf(false) }
    var showScanMenu by remember(note.id) { mutableStateOf(false) }
    var showDeleteScanConfirm by remember(note.id) { mutableStateOf(false) }
    var pendingScanInsertPos by remember(note.id) { mutableStateOf<Int?>(null) }
    var showSetPassword by remember { mutableStateOf(false) }
    var showChangePassword by remember(note.id) { mutableStateOf(false) }
    var showUnlockToRemove by remember { mutableStateOf(false) }
    var isRemovingLock by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf(false) }
    var unlockErrorMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showMoveModal by remember { mutableStateOf(false) }
    var isToolbarExpanded by remember { mutableStateOf(true) }

    LaunchedEffect(isV1ReadOnly, canChangeProtectedPassword) {
        if (isV1ReadOnly) {
            activeBrush = null
            showColorSheet = false
            showHighlighterTray = false
            showTextColorTray = false
            showScanner = false
            showSetPassword = false
        }
        if (!canChangeProtectedPassword) {
            showChangePassword = false
        }
    }

    // Persisted per-note font size (defaults to 17)
    var fontSizeSp by remember(note.id) {
        mutableIntStateOf(note.format?.fontSizeSp?.takeIf { it in FONT_SIZES } ?: 17)
    }
    LaunchedEffect(note.id, note.format?.fontSizeSp) {
        val persisted = note.format?.fontSizeSp?.takeIf { it in FONT_SIZES } ?: 17
        if (fontSizeSp != persisted) {
            fontSizeSp = persisted
        }
    }

    // Inline B/I/U/S typing & selection state for the body only (never affects the title)
    var typingStyle by remember(note.id) {
        mutableStateOf(
            RichTextSpans.stylesAt(note.bodySpans, note.body, note.body.length, note.body.length)
        )
    }
    var lastEditorRevision by remember(note.id) { mutableIntStateOf(editorRevision) }

    // In-note search (title + body + checklist + tables) with visual highlight
    var isSearchOpen by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var searchIndex by remember { mutableIntStateOf(0) }
    val searchMatches = remember(isSearchOpen, searchText, note.title, note.body, note.checklist, note.table, note.tables) {
        if (!isSearchOpen || searchText.isEmpty()) emptyList()
        else InNoteSearch.findMatches(note, searchText)
    }
    val safeSearchIndex = if (searchMatches.isEmpty()) 0 else searchIndex.coerceIn(0, searchMatches.lastIndex)
    val activeSearchMatch = searchMatches.getOrNull(safeSearchIndex)
    val searchHighlightColor = AnoteColors.AmberDark.copy(alpha = 0.25f)
    val activeSearchHighlightColor = AnoteColors.AmberDark.copy(alpha = 0.55f)
    val titleFocusRequester = remember(note.id) { FocusRequester() }
    var pendingTitleSearchSelection by remember(note.id) { mutableStateOf<TextRange?>(null) }

    BackHandler(
        enabled = isSearchOpen || activeBrush != null || showTextColorTray || showHighlighterTray
    ) {
        when {
            isSearchOpen -> {
                isSearchOpen = false
                searchText = ""
            }
            activeBrush != null -> activeBrush = null
            showTextColorTray -> showTextColorTray = false
            showHighlighterTray -> showHighlighterTray = false
        }
    }

    // Editor scroll & slot focus/position tracking (also used by in-note search jump)
    val editorScrollState = rememberScrollState()
    val slotFocusRequesters = remember(note.id) { mutableStateMapOf<String, FocusRequester>() }
    val slotTopYPx = remember(note.id) { mutableStateMapOf<String, Int>() }

    // Checklist focus & item-advance state
    val checklistFocusRequesters = remember(note.id) { mutableMapOf<String, FocusRequester>() }
    var pendingFocusChecklistItemId by remember(note.id) { mutableStateOf<String?>(null) }

    // Focus tracking for cursor-placement rule (checklist & multiple tables)
    var focusedSlotKey by remember(note.id) { mutableStateOf<String?>(null) }
    var lastActiveSlotKey by remember(note.id) { mutableStateOf("before") }

    val hasChecklist = !note.checklist.isNullOrEmpty()
    val hasScan = !note.scanDataUrl.isNullOrBlank()
    val resolvedTables = remember(note.table, note.tables) { note.resolvedTables() }
    val hasTable = resolvedTables.isNotEmpty()
    val checklistSplitPos = remember(hasChecklist, note.format?.checklistPosition, note.body.length) {
        if (hasChecklist) {
            (note.format?.checklistPosition ?: note.body.length).coerceIn(0, note.body.length)
        } else {
            note.body.length
        }
    }
    val scanSplitPos = remember(hasScan, note.format?.scanPosition, note.body.length) {
        if (hasScan) {
            val defaultPos = if (note.body.isBlank()) 0 else note.body.length
            (note.format?.scanPosition ?: defaultPos).coerceIn(0, note.body.length)
        } else {
            note.body.length
        }
    }

    val blocks: List<EditorBlock> = remember(
        hasChecklist,
        checklistSplitPos,
        hasScan,
        scanSplitPos,
        resolvedTables,
        note.body.length
    ) {
        buildList {
            if (hasChecklist) {
                add(EditorBlock.ChecklistBlock(sortPos = checklistSplitPos))
            }
            resolvedTables.forEachIndexed { idx, tbl ->
                val pos = (tbl.position ?: if (note.body.isBlank()) 0 else note.body.length)
                    .coerceIn(0, note.body.length)
                val beforeChk = hasChecklist && (tbl.beforeChecklist == true)
                add(
                    EditorBlock.TableBlock(
                        table = tbl,
                        tableIndex = idx,
                        sortPos = pos,
                        beforeChecklist = beforeChk
                    )
                )
            }
            if (hasScan) {
                add(EditorBlock.ScanBlock(sortPos = scanSplitPos))
            }
        }.sortedWith(compareBy<EditorBlock>({ it.sortPos }, { it.groupRank }, { it.orderKey }))
    }

    val slotDescriptors: List<BodySlotDescriptor> = remember(blocks, hasChecklist, note.body.length) {
        buildList {
        if (blocks.isEmpty()) {
            add(
                BodySlotDescriptor(
                    key = "before",
                    globalStart = 0,
                    globalEnd = note.body.length,
                    blockBoundaryIndex = 0,
                    testTagName = "editor_body_input",
                    brushTestTagName = "editor_body_brush_overlay",
                    minHeight = 360.dp,
                    showPlaceholder = true,
                    topSpacer = false,
                    bottomSpacer = false
                )
            )
        } else {
            var isFirstRenderedSlot = true
            val firstPos = blocks.first().sortPos
            if (firstPos > 0) {
                add(
                    BodySlotDescriptor(
                        key = "before",
                        globalStart = 0,
                        globalEnd = firstPos,
                        blockBoundaryIndex = 0,
                        testTagName = "editor_body_input",
                        brushTestTagName = "editor_body_brush_overlay",
                        minHeight = 28.dp,
                        showPlaceholder = false,
                        topSpacer = false,
                        bottomSpacer = true
                    )
                )
                isFirstRenderedSlot = false
            }
            blocks.forEachIndexed { idx, block ->
                val isLast = idx == blocks.lastIndex
                val segStart = block.sortPos
                val segEnd = if (isLast) note.body.length else blocks[idx + 1].sortPos
                if (isLast || segEnd > segStart) {
                    val tag = when {
                        isFirstRenderedSlot -> "editor_body_input"
                        isLast -> "editor_body_after_input"
                        blocks.size == 2 && idx == 0 -> "editor_body_middle_input"
                        else -> "editor_body_slot_${idx + 1}_input"
                    }
                    val brushTag = when {
                        isFirstRenderedSlot -> "editor_body_brush_overlay"
                        isLast -> "editor_body_after_brush_overlay"
                        blocks.size == 2 && idx == 0 -> "editor_body_middle_brush_overlay"
                        else -> "editor_body_slot_${idx + 1}_brush_overlay"
                    }
                    val showTrailingPlaceholder = isLast &&
                        !hasChecklist &&
                        !hasScan &&
                        blocks.all { it.sortPos == 0 } &&
                        segStart == 0
                    add(
                        BodySlotDescriptor(
                            key = "after_${block.key}",
                            globalStart = segStart,
                            globalEnd = segEnd,
                            blockBoundaryIndex = idx + 1,
                            testTagName = tag,
                            brushTestTagName = brushTag,
                            minHeight = if (isLast) 240.dp else 28.dp,
                            showPlaceholder = showTrailingPlaceholder,
                            topSpacer = block is EditorBlock.TableBlock || block is EditorBlock.ScanBlock || !isLast,
                            bottomSpacer = !isLast
                        )
                    )
                    isFirstRenderedSlot = false
                }
            }
        }
    }
    }

    // Camera permission launcher
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showScanner = true
        } else {
            onShowToast("Permissão da câmera negada.")
        }
    }

    fun openScannerWithPermission() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) showScanner = true
        else cameraPermLauncher.launch(Manifest.permission.CAMERA)
    }

    val defaultTextColor = AnoteColors.TextPrimary
    val isDarkTheme = AnoteColors.isDark

    // Rich body TextFieldValues synchronized with spans + selection per text slot
    val slotFieldValues = remember(note.id) { mutableStateMapOf<String, TextFieldValue>() }

    fun resolvedActiveSlotDescriptor(): BodySlotDescriptor {
        focusedSlotKey?.let { key ->
            slotDescriptors.firstOrNull { it.key == key }?.let { return it }
        }
        slotDescriptors.firstOrNull { it.key == lastActiveSlotKey }?.let { return it }
        return slotDescriptors.last()
    }

    // Sync from external changes (undo/redo, whole-text color, note switch, theme change, checklist/table toggle)
    LaunchedEffect(
        note.id,
        editorRevision,
        note.body,
        note.bodySpans,
        slotDescriptors,
        isDarkTheme
    ) {
        val activeKeys = slotDescriptors.map { it.key }.toSet()
        slotFieldValues.keys.toList().forEach { existingKey ->
            if (!activeKeys.contains(existingKey)) slotFieldValues.remove(existingKey)
        }
        slotDescriptors.forEach { desc ->
            val localText = desc.localText(note.body)
            val localSpans = if (blocks.isEmpty()) {
                note.bodySpans
            } else {
                RichTextSpans.sliceRange(note.bodySpans, note.body, desc.globalStart, desc.globalEnd)
            }
            val nextAnnotated = RichTextSpans.toAnnotatedString(
                body = localText,
                spans = localSpans,
                defaultTextColor = defaultTextColor
            )
            val current = slotFieldValues[desc.key]
            val safeSel = if (current == null) {
                TextRange(localText.length)
            } else {
                TextRange(
                    current.selection.start.coerceIn(0, localText.length),
                    current.selection.end.coerceIn(0, localText.length)
                )
            }
            if (current == null || current.text != localText || current.annotatedString != nextAnnotated) {
                val preservedComp = current?.takeIf { it.text == localText }?.composition?.let { comp ->
                    TextRange(comp.start.coerceIn(0, localText.length), comp.end.coerceIn(0, localText.length))
                }
                slotFieldValues[desc.key] = TextFieldValue(
                    annotatedString = nextAnnotated,
                    selection = safeSel,
                    composition = preservedComp
                )
            }
        }

        if (lastEditorRevision != editorRevision) {
            lastEditorRevision = editorRevision
            val activeDesc = resolvedActiveSlotDescriptor()
            val localText = activeDesc.localText(note.body)
            val localSpans = if (blocks.isEmpty()) {
                note.bodySpans
            } else {
                RichTextSpans.sliceRange(note.bodySpans, note.body, activeDesc.globalStart, activeDesc.globalEnd)
            }
            val sel = slotFieldValues[activeDesc.key]?.selection ?: TextRange(localText.length)
            typingStyle = RichTextSpans.stylesAt(localSpans, localText, sel.min, sel.max)
        }
    }

    fun commitTablesChange(updatedTables: List<TableData>, historyKind: String) {
        if (onUpdateTables != null) {
            onUpdateTables(updatedTables, historyKind)
        } else {
            val first = updatedTables.firstOrNull()
            onUpdateTable(first, historyKind, first?.position, first?.beforeChecklist)
        }
    }

    fun alignCursorToLine(rawPos: Int): Int {
        val fullLen = note.body.length
        val pos = rawPos.coerceIn(0, fullLen)
        if (pos == 0 || pos == fullLen) return pos
        if (note.body[pos - 1] == '\n') return pos
        val nextNewline = note.body.indexOf('\n', pos)
        return if (nextNewline < 0) fullLen else nextNewline + 1
    }

    fun computeChecklistInsertPosition(): Int {
        val fullLen = note.body.length
        val focusedDesc = focusedSlotKey?.let { key -> slotDescriptors.firstOrNull { it.key == key } }
        if (focusedDesc != null) {
            val localText = focusedDesc.localText(note.body)
            val localCursor = (slotFieldValues[focusedDesc.key]?.selection?.start ?: localText.length)
                .coerceIn(0, localText.length)
            return alignCursorToLine(focusedDesc.globalStart + localCursor)
        }
        return fullLen
    }

    fun computeTableInsertPosition(): Pair<Int, Boolean> {
        val fullLen = note.body.length
        if (note.body.isBlank() && !hasChecklist && resolvedTables.isEmpty()) {
            return 0 to false
        }
        val focusedDesc = focusedSlotKey?.let { key -> slotDescriptors.firstOrNull { it.key == key } }
        if (focusedDesc != null) {
            if (note.body.isBlank()) {
                val checklistIdx = blocks.indexOfFirst { it is EditorBlock.ChecklistBlock }
                val beforeChk = hasChecklist && checklistIdx >= 0 && focusedDesc.blockBoundaryIndex <= checklistIdx
                return 0 to beforeChk
            }
            val localText = focusedDesc.localText(note.body)
            val localCursor = (slotFieldValues[focusedDesc.key]?.selection?.start ?: localText.length)
                .coerceIn(0, localText.length)
            val pos = alignCursorToLine(focusedDesc.globalStart + localCursor)
            val checklistIdx = blocks.indexOfFirst { it is EditorBlock.ChecklistBlock }
            val beforeChk = hasChecklist && (
                pos < checklistSplitPos ||
                    (pos == checklistSplitPos && checklistIdx >= 0 && focusedDesc.blockBoundaryIndex <= checklistIdx)
                )
            return pos to beforeChk
        }
        return fullLen to false
    }

    fun computeScanInsertPosition(): Int {
        val fullLen = note.body.length
        if (note.body.isBlank()) return 0
        val focusedDesc = focusedSlotKey?.let { key -> slotDescriptors.firstOrNull { it.key == key } }
        if (focusedDesc != null) {
            val localText = focusedDesc.localText(note.body)
            val localCursor = (slotFieldValues[focusedDesc.key]?.selection?.start ?: localText.length)
                .coerceIn(0, localText.length)
            return alignCursorToLine(focusedDesc.globalStart + localCursor)
        }
        return fullLen
    }

    fun triggerInsertOrFocusChecklist() {
        val existing = note.checklist
        if (existing.isNullOrEmpty()) {
            val focusedDesc = focusedSlotKey?.let { key -> slotDescriptors.firstOrNull { it.key == key } }
            val insertPos = computeChecklistInsertPosition()
            val firstItem = ChecklistItem("item-${System.currentTimeMillis()}", "", false)
            pendingFocusChecklistItemId = firstItem.id
            if (focusedDesc != null && resolvedTables.isNotEmpty()) {
                val precedingTableIds = blocks
                    .take(focusedDesc.blockBoundaryIndex)
                    .filterIsInstance<EditorBlock.TableBlock>()
                    .filter { it.sortPos == insertPos }
                    .map { it.table.id }
                    .toSet()
                if (precedingTableIds.isNotEmpty()) {
                    val adjusted = resolvedTables.map { tbl ->
                        if (precedingTableIds.contains(tbl.id)) tbl.copy(position = insertPos, beforeChecklist = true)
                        else tbl
                    }
                    commitTablesChange(adjusted, "discrete")
                }
            }
            onUpdateChecklist(listOf(firstItem), insertPos)
        } else {
            val blankItem = existing.firstOrNull { it.text.isBlank() }
            if (blankItem != null) {
                // Keep focus on the existing empty item; never jump down before user writes something
                pendingFocusChecklistItemId = blankItem.id
                runCatching { checklistFocusRequesters[blankItem.id]?.requestFocus() }
            } else {
                val newItem = ChecklistItem("item-${System.currentTimeMillis()}-${(100..999).random()}", "", false)
                val unchecked = existing.filter { !it.checked }
                val checked = existing.filter { it.checked }
                pendingFocusChecklistItemId = newItem.id
                onUpdateChecklist(unchecked + newItem + checked, checklistSplitPos)
            }
        }
    }

    fun advanceOrAppendChecklistItem(index: Int, currentText: String) {
        if (currentText.isBlank()) return
        val existing = note.checklist ?: return
        val nextUnchecked = existing.getOrNull(index + 1)?.takeIf { !it.checked }
        if (nextUnchecked != null) {
            pendingFocusChecklistItemId = nextUnchecked.id
            runCatching { checklistFocusRequesters[nextUnchecked.id]?.requestFocus() }
        } else {
            val newItem = ChecklistItem("item-${System.currentTimeMillis()}-${(100..999).random()}", "", false)
            val unchecked = existing.filter { !it.checked }
            val checked = existing.filter { it.checked }
            pendingFocusChecklistItemId = newItem.id
            onUpdateChecklist(unchecked + newItem + checked, checklistSplitPos)
        }
    }

    fun activeFullSelection(): Pair<Int, Int> {
        val desc = resolvedActiveSlotDescriptor()
        val localText = desc.localText(note.body)
        val sel = slotFieldValues[desc.key]?.selection ?: TextRange(localText.length)
        val s = sel.min.coerceIn(0, localText.length)
        val e = sel.max.coerceIn(s, localText.length)
        return (desc.globalStart + s) to (desc.globalStart + e)
    }

    fun syncFieldPreviews(fullSpans: List<BodySpan>?, text: String) {
        slotDescriptors.forEach { desc ->
            val localText = desc.localText(text)
            val slice = if (blocks.isEmpty()) {
                fullSpans
            } else {
                RichTextSpans.sliceRange(fullSpans, text, desc.globalStart, desc.globalEnd)
            }
            val prevSel = slotFieldValues[desc.key]?.selection ?: TextRange(localText.length)
            slotFieldValues[desc.key] = TextFieldValue(
                annotatedString = RichTextSpans.toAnnotatedString(
                    body = localText,
                    spans = slice,
                    defaultTextColor = defaultTextColor
                ),
                selection = prevSel
            )
        }
    }

    fun handleInlineStyleToggle(kind: String) {
        val text = note.body
        val (selStart, selEnd) = activeFullSelection()
        if (selEnd > selStart) {
            val (nextSpans, nowActive) = RichTextSpans.toggleInlineStyleRange(
                spans = note.bodySpans,
                plain = text,
                start = selStart,
                end = selEnd,
                kind = kind
            )
            typingStyle = typingStyle.withKind(kind, nowActive)
            syncFieldPreviews(nextSpans, text)
            if (onUpdateBodyWithTables != null) {
                onUpdateBodyWithTables(text, nextSpans, "discrete", if (hasChecklist) checklistSplitPos else null, resolvedTables)
            } else {
                onUpdateBodyAndSpans(text, nextSpans, "discrete", null, null)
            }
        } else {
            typingStyle = typingStyle.toggled(kind)
        }
    }

    fun applyHighlightColor(hex: String?) {
        val text = note.body
        val (selStart, selEnd) = activeFullSelection()
        typingStyle = typingStyle.copy(bg = hex)
        if (selEnd > selStart && text.isNotEmpty()) {
            val styled = RichTextSpans.styleRange(note.bodySpans, text, selStart, selEnd, "bg", hex)
            syncFieldPreviews(styled, text)
            if (onUpdateBodyWithTables != null) {
                onUpdateBodyWithTables(text, styled, "discrete", if (hasChecklist) checklistSplitPos else null, resolvedTables)
            } else {
                onUpdateBodyAndSpans(text, styled, "discrete", null, null)
            }
            activeBrush = null
        } else if (text.isNotEmpty()) {
            activeBrush = ActiveBrush(kind = "bg", hex = hex)
        } else {
            activeBrush = null
        }
        showHighlighterTray = false
    }

    fun applyTextColor(hex: String?) {
        val text = note.body
        val (selStart, selEnd) = activeFullSelection()
        typingStyle = typingStyle.copy(color = hex)
        if (selEnd > selStart && text.isNotEmpty()) {
            val styled = RichTextSpans.styleRange(note.bodySpans, text, selStart, selEnd, "color", hex)
            syncFieldPreviews(styled, text)
            if (onUpdateBodyWithTables != null) {
                onUpdateBodyWithTables(text, styled, "discrete", if (hasChecklist) checklistSplitPos else null, resolvedTables)
            } else {
                onUpdateBodyAndSpans(text, styled, "discrete", null, null)
            }
            activeBrush = null
        } else if (text.isNotEmpty()) {
            activeBrush = ActiveBrush(kind = "color", hex = hex)
        } else {
            activeBrush = null
        }
        showTextColorTray = false
    }

    fun applyListEnterContinuation(oldText: String, newText: String, newCursor: Int): Pair<String, Int>? {
        // Detect single newline inserted at newCursor - 1
        if (newText.length != oldText.length + 1) return null
        val insertedAt = newCursor - 1
        if (insertedAt !in newText.indices || newText[insertedAt] != '\n') return null

        val lineStart = oldText.lastIndexOf('\n', insertedAt - 1) + 1
        val lineEnd = oldText.indexOf('\n', insertedAt).let { if (it < 0) oldText.length else it }
        val line = oldText.substring(lineStart, lineEnd)
        val regex = Regex("^(•|—|\\d+\\.)\\s")
        val match = regex.find(line) ?: return null
        val marker = match.groupValues[1]
        val contentAfter = line.substring(match.value.length).trim()
        return if (contentAfter.isEmpty()) {
            // Empty list item -> exit list by stripping marker
            val before = oldText.substring(0, lineStart)
            val after = oldText.substring(lineEnd)
            val combined = before + after
            combined to lineStart
        } else {
            val nextPrefix = when (marker) {
                "•" -> "• "
                "—" -> "— "
                else -> {
                    val num = marker.removeSuffix(".").toIntOrNull() ?: 1
                    "${num + 1}. "
                }
            }
            val updated = newText.substring(0, newCursor) + nextPrefix + newText.substring(newCursor)
            updated to (newCursor + nextPrefix.length)
        }
    }

    fun combineThreeSpans(
        t1: String,
        s1: List<BodySpan>?,
        t2: String,
        s2: List<BodySpan>?,
        t3: String,
        s3: List<BodySpan>?
    ): List<BodySpan>? {
        val firstPart = RichTextSpans.combineSpans(t1, s1, t2, s2)
        return RichTextSpans.combineSpans(t1 + t2, firstPart, t3, s3)
    }

    fun commitSlotEdit(
        desc: BodySlotDescriptor,
        newLocalText: String,
        newSelection: TextRange,
        historyKind: String,
        composition: TextRange? = null
    ) {
        val oldFull = note.body
        val safeStart = desc.globalStart.coerceIn(0, oldFull.length)
        val safeEnd = desc.globalEnd.coerceIn(safeStart, oldFull.length)
        val prefix = oldFull.substring(0, safeStart)
        val oldLocal = oldFull.substring(safeStart, safeEnd)
        val suffix = oldFull.substring(safeEnd)

        val oldLocalSpans = if (blocks.isEmpty()) note.bodySpans else RichTextSpans.sliceRange(note.bodySpans, oldFull, safeStart, safeEnd)
        val nextLocalSpans = RichTextSpans.reconcileEditedText(oldLocal, oldLocalSpans, newLocalText, typingStyle)

        val combinedBody = if (blocks.isEmpty()) newLocalText else prefix + newLocalText + suffix
        val combinedSpans = if (blocks.isEmpty()) {
            nextLocalSpans
        } else {
            val prefixSpans = RichTextSpans.sliceRange(note.bodySpans, oldFull, 0, safeStart)
            val suffixSpans = RichTextSpans.sliceRange(note.bodySpans, oldFull, safeEnd, oldFull.length)
            combineThreeSpans(prefix, prefixSpans, newLocalText, nextLocalSpans, suffix, suffixSpans)
        }

        val delta = newLocalText.length - oldLocal.length
        val checklistBlockIdx = blocks.indexOfFirst { it is EditorBlock.ChecklistBlock }
        val nextChecklistPos = if (!hasChecklist) {
            null
        } else if (checklistBlockIdx >= desc.blockBoundaryIndex) {
            (checklistSplitPos + delta).coerceIn(0, combinedBody.length)
        } else {
            checklistSplitPos.coerceIn(0, combinedBody.length)
        }

        val blockIndexByTableId = blocks
            .mapIndexedNotNull { idx, b -> if (b is EditorBlock.TableBlock) b.table.id to idx else null }
            .toMap()
        val updatedTables = resolvedTables.map { tbl ->
            val currentPos = (tbl.position ?: if (oldFull.isBlank()) 0 else oldFull.length).coerceIn(0, oldFull.length)
            val bIdx = blockIndexByTableId[tbl.id] ?: Int.MAX_VALUE
            val shiftedPos = if (bIdx >= desc.blockBoundaryIndex) {
                (currentPos + delta).coerceIn(0, combinedBody.length)
            } else {
                currentPos.coerceIn(0, combinedBody.length)
            }
            tbl.copy(position = shiftedPos)
        }

        val scanBlockIdx = blocks.indexOfFirst { it is EditorBlock.ScanBlock }
        val nextScanPos = if (!hasScan) {
            null
        } else if (scanBlockIdx >= desc.blockBoundaryIndex) {
            (scanSplitPos + delta).coerceIn(0, combinedBody.length)
        } else {
            scanSplitPos.coerceIn(0, combinedBody.length)
        }

        slotFieldValues[desc.key] = TextFieldValue(
            annotatedString = RichTextSpans.toAnnotatedString(
                body = newLocalText,
                spans = nextLocalSpans,
                defaultTextColor = defaultTextColor
            ),
            selection = newSelection,
            composition = composition
        )

        if (onUpdateBodyAndScan != null) {
            onUpdateBodyAndScan(
                combinedBody,
                combinedSpans,
                historyKind,
                nextChecklistPos,
                updatedTables.takeIf { it.isNotEmpty() },
                nextScanPos
            )
        } else if (onUpdateBodyWithTables != null) {
            onUpdateBodyWithTables(
                combinedBody,
                combinedSpans,
                historyKind,
                nextChecklistPos,
                updatedTables.takeIf { it.isNotEmpty() }
            )
        } else {
            onUpdateBodyAndSpans(
                combinedBody,
                combinedSpans,
                historyKind,
                nextChecklistPos,
                updatedTables.firstOrNull()?.position
            )
        }
    }

    val activeWallpaper = remember(note.pageColor) {
        NotePaperCatalog.findWallpaper(note.pageColor)
    }
    val pageLightBg = remember(note.pageColor, isDarkTheme, activeWallpaper) {
        if (activeWallpaper != null) {
            AnoteColors.BgCard
        } else {
            note.pageColor?.let { RichTextSpans.mixForTheme(it, isDarkTheme, 0.82f, 0.78f) } ?: AnoteColors.BgCard
        }
    }

    val formattedDateLine = remember(note.updatedAt, note.timeFormatted) {
        val instant = runCatching { Instant.parse(note.updatedAt) }.getOrNull()
        if (instant == null) {
            "Hoje às ${note.timeFormatted}"
        } else {
            val ldt = LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
            val fmt = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale("pt", "BR"))
            "${ldt.format(fmt)} às ${note.timeFormatted}"
        }
    }

    val lineSpacingPx = with(LocalDensity.current) { 28.sp.toPx() }
    val showLines = note.pageBackground == "lines"

    val scanBitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = note.scanDataUrl) {
        val url = note.scanDataUrl
        value = if (url.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            ImageUtils.decodeSampledBitmap(url, 800)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (activeWallpaper != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(activeWallpaper.drawableRes)
                    .crossfade(false)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .testTag("editor_wallpaper_background")
            )
            val scrimColor = when {
                isDarkTheme -> Color(0xFF141416).copy(alpha = 0.62f)
                activeWallpaper.needsLightScrim -> Color.White.copy(alpha = 0.34f)
                else -> Color.White.copy(alpha = 0.08f)
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(scrimColor)
            )
        }

        Scaffold(
            containerColor = if (activeWallpaper != null) Color.Transparent else pageLightBg,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(
                    modifier = Modifier
                        .background(if (activeWallpaper != null) pageLightBg.copy(alpha = 0.72f) else pageLightBg)
                        .statusBarsPadding()
                ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onBack)
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Voltar para a lista",
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = folderName,
                            fontSize = 17.sp,
                            color = AnoteColors.AmberDark,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val effectiveCanUndo = canUndo && !isV1ReadOnly
                    val effectiveCanRedo = canRedo && !isV1ReadOnly
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onUndo,
                            enabled = effectiveCanUndo,
                            modifier = Modifier.size(38.dp).testTag("editor_undo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "Desfazer",
                                tint = AnoteColors.AmberDark.copy(alpha = if (effectiveCanUndo) 1f else 0.3f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = onRedo,
                            enabled = effectiveCanRedo,
                            modifier = Modifier.size(38.dp).testTag("editor_redo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = "Refazer",
                                tint = AnoteColors.AmberDark.copy(alpha = if (effectiveCanRedo) 1f else 0.3f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                val text = ShareUtils.buildShareText(note)
                                if (text.isEmpty()) {
                                    onShowToast("Nada para compartilhar nesta nota")
                                } else {
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, note.title)
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    try {
                                        context.startActivity(Intent.createChooser(send, "Compartilhar Nota"))
                                    } catch (_: ActivityNotFoundException) {
                                        onShowToast("Nenhum aplicativo disponível para compartilhar.")
                                    }
                                }
                            },
                            modifier = Modifier.size(38.dp).testTag("editor_share_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.IosShare,
                                contentDescription = "Compartilhar nota",
                                tint = AnoteColors.AmberDark,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Box {
                            IconButton(
                                onClick = {
                                    pendingScanInsertPos = computeScanInsertPosition()
                                    showActionMenu = true
                                },
                                modifier = Modifier.size(38.dp).testTag("editor_more_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .border(1.5.dp, AnoteColors.AmberDark, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreHoriz,
                                        contentDescription = "Mais opções",
                                        tint = AnoteColors.AmberDark,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showActionMenu,
                                onDismissRequest = {
                                    showActionMenu = false
                                    if (!showScanner) pendingScanInsertPos = null
                                },
                                containerColor = AnoteColors.BgCard,
                                modifier = Modifier.width(240.dp)
                            ) {
                                // Top 3 actions row: Escanear | Fixar | Bloquear
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(enabled = !isV1ReadOnly) {
                                                showActionMenu = false
                                                openScannerWithPermission()
                                            }
                                            .padding(vertical = 4.dp)
                                            .testTag("editor_menu_scan")
                                    ) {
                                        Icon(
                                            Icons.Filled.DocumentScanner,
                                            contentDescription = null,
                                            tint = if (isV1ReadOnly) AnoteColors.TextTertiary else AnoteColors.TextPrimary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            "Escanear",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isV1ReadOnly) AnoteColors.TextTertiary else AnoteColors.TextPrimary
                                        )
                                    }
                                    VerticalDivider(modifier = Modifier.height(42.dp), color = AnoteColors.Divider)
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                showActionMenu = false
                                                onTogglePin()
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.PushPin,
                                            contentDescription = null,
                                            tint = if (note.isPinned) AnoteColors.OrangePin else AnoteColors.TextPrimary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(if (note.isPinned) "Desafixar" else "Fixar", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                    VerticalDivider(modifier = Modifier.height(42.dp), color = AnoteColors.Divider)
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                showActionMenu = false
                                                if (note.isLocked) {
                                                    unlockError = false
                                                    unlockErrorMessage = null
                                                    showUnlockToRemove = true
                                                } else if (!isV1ReadOnly) {
                                                    showSetPassword = true
                                                }
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Lock,
                                            contentDescription = null,
                                            tint = if (note.isLocked) AnoteColors.AmberDark else AnoteColors.TextPrimary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(if (note.isLocked) "Bloqueada" else "Bloquear", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                HorizontalDivider(color = AnoteColors.Divider)
                                if (canChangeProtectedPassword) {
                                    DropdownMenuItem(
                                        text = { Text("Alterar senha", fontSize = 16.sp) },
                                        trailingIcon = { Icon(Icons.Filled.Key, contentDescription = null, tint = AnoteColors.TextSecondary) },
                                        modifier = Modifier.testTag("editor_menu_change_password"),
                                        onClick = {
                                            showActionMenu = false
                                            showChangePassword = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Buscar na Nota", fontSize = 16.sp) },
                                    trailingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AnoteColors.TextSecondary) },
                                    onClick = {
                                        showActionMenu = false
                                        isSearchOpen = true
                                        searchText = ""
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Mover Nota", fontSize = 16.sp) },
                                    trailingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, tint = AnoteColors.TextSecondary) },
                                    onClick = {
                                        showActionMenu = false
                                        showMoveModal = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Linhas", fontSize = 16.sp) },
                                    enabled = !isV1ReadOnly,
                                    trailingIcon = { Icon(Icons.Filled.GridOn, contentDescription = null, tint = AnoteColors.TextSecondary) },
                                    onClick = {
                                        showActionMenu = false
                                        onUpdatePageBackground(if (showLines) null else "lines")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Apagar", fontSize = 16.sp, color = AnoteColors.RedDelete) },
                                    trailingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = AnoteColors.RedDelete) },
                                    onClick = {
                                        showActionMenu = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }

                        TextButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("editor_ok_button")
                        ) {
                            Text("OK", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AnoteColors.AmberDark)
                        }
                    }
                }
                HorizontalDivider(color = AnoteColors.Divider)

                // In-note Search Bar
                if (isSearchOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AnoteColors.BgGrouped)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = AnoteColors.TextSecondary, modifier = Modifier.size(18.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AnoteColors.BgCard)
                                .border(1.dp, AnoteColors.Divider, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (searchText.isEmpty()) {
                                Text("Buscar nesta nota", fontSize = 15.sp, color = AnoteColors.TextSecondary)
                            }
                            BasicTextField(
                                value = searchText,
                                onValueChange = {
                                    searchText = it
                                    searchIndex = 0
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 15.sp, color = AnoteColors.TextPrimary),
                                cursorBrush = SolidColor(AnoteColors.AmberDark),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchText.isNotEmpty()) {
                            Text(
                                text = if (searchMatches.isNotEmpty()) "${safeSearchIndex + 1}/${searchMatches.size}" else "0",
                                fontSize = 12.sp,
                                color = AnoteColors.TextSecondary,
                                modifier = Modifier.testTag("in_note_search_count")
                            )
                            if (searchMatches.isNotEmpty()) {
                                Text(
                                    text = "Próxima",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = AnoteColors.AmberDark,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            val next = (safeSearchIndex + 1) % searchMatches.size
                                            searchIndex = next
                                            when (val hit = searchMatches[next]) {
                                                is InNoteSearchMatch.Title -> {
                                                    val maxLen = note.title.length
                                                    pendingTitleSearchSelection = TextRange(
                                                        hit.start.coerceIn(0, maxLen),
                                                        hit.end.coerceIn(0, maxLen)
                                                    )
                                                    scope.launch {
                                                        runCatching { titleFocusRequester.requestFocus() }
                                                        editorScrollState.animateScrollTo(0)
                                                    }
                                                }
                                                is InNoteSearchMatch.Body -> {
                                                    val targetDesc = slotDescriptors.firstOrNull {
                                                        hit.globalStart in it.globalStart until it.globalEnd
                                                    } ?: slotDescriptors.lastOrNull {
                                                        hit.globalStart >= it.globalStart
                                                    } ?: slotDescriptors.last()
                                                    val slotLen = targetDesc.globalEnd - targetDesc.globalStart
                                                    val localStart = (hit.globalStart - targetDesc.globalStart).coerceIn(0, slotLen)
                                                    val localEnd = (hit.globalEnd - targetDesc.globalStart).coerceIn(localStart, slotLen)
                                                    slotFieldValues[targetDesc.key]?.let { fv ->
                                                        slotFieldValues[targetDesc.key] = fv.copy(selection = TextRange(localStart, localEnd))
                                                    }
                                                    val slotTop = slotTopYPx[targetDesc.key] ?: 0
                                                    val lineOffset = slotTextLayouts[targetDesc.key]?.let { layout ->
                                                        val safeOffset = localStart.coerceIn(0, layout.layoutInput.text.length)
                                                        layout.getBoundingBox(safeOffset).top.toInt()
                                                    } ?: 0
                                                    scope.launch {
                                                        runCatching { slotFocusRequesters[targetDesc.key]?.requestFocus() }
                                                        editorScrollState.animateScrollTo((slotTop + lineOffset - 80).coerceAtLeast(0))
                                                    }
                                                }
                                                is InNoteSearchMatch.Checklist -> {
                                                    scope.launch {
                                                        runCatching { checklistFocusRequesters[hit.itemId]?.requestFocus() }
                                                    }
                                                }
                                                is InNoteSearchMatch.TableHeader,
                                                is InNoteSearchMatch.TableCell -> {
                                                    // Realce visual direto na célula correspondente via TableEditorCard
                                                }
                                            }
                                        }
                                        .padding(horizontal = 4.dp)
                                        .testTag("in_note_search_next")
                                )
                            }
                        }
                        IconButton(
                            onClick = { isSearchOpen = false },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Fechar busca", tint = AnoteColors.TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    HorizontalDivider(color = AnoteColors.Divider)
                }

                if (isV1ReadOnly) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(AnoteColors.BgGrouped)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("editor_v1_readonly_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Modo somente leitura — nota bloqueada ou versão de proteção não suportada.",
                            fontSize = 12.sp,
                            color = AnoteColors.TextSecondary,
                            lineHeight = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = AnoteColors.Divider)
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
            ) {
                if (isToolbarExpanded) {
                    // Active Brush Mode Banner ("Passe o dedo no texto para pintar")
                    AnimatedVisibility(
                        visible = activeBrush != null && !showTextColorTray && !showHighlighterTray,
                        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
                    ) {
                        val brush = activeBrush
                        if (brush != null) {
                            val swatchColor = when {
                                brush.hex == null -> AnoteColors.TextSecondary
                                brush.kind == "bg" -> RichTextSpans.parseHexColor(
                                    HIGHLIGHT_COLOR_OPTIONS.firstOrNull { it.hex.equals(brush.hex, true) }?.inkHex ?: brush.hex
                                ) ?: AnoteColors.AmberDark
                                else -> RichTextSpans.parseHexColor(brush.hex) ?: AnoteColors.TextPrimary
                            }
                            val labelText = when {
                                brush.hex == null && brush.kind == "bg" -> "Passe o dedo para remover marca-texto"
                                brush.hex == null -> "Passe o dedo para remover cor da letra"
                                brush.kind == "bg" -> "Passe o dedo no texto para marcar"
                                else -> "Passe o dedo no texto para colorir"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AnoteColors.BgCard)
                                    .border(0.5.dp, AnoteColors.Divider)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .testTag("brush_mode_banner"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                )
                                Text(
                                    text = labelText,
                                    fontSize = 12.sp,
                                    color = AnoteColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Cores",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AnoteColors.AmberDark,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (brush.kind == "bg") {
                                                showTextColorTray = false
                                                showHighlighterTray = true
                                            } else {
                                                showHighlighterTray = false
                                                showTextColorTray = true
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("brush_mode_colors_button")
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AnoteColors.AmberDark)
                                        .clickable { activeBrush = null }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("brush_mode_done_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Pronto",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    // Extendable Text Color Tray (opens upward above the toolbar)
                    AnimatedVisibility(
                        visible = showTextColorTray,
                        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AnoteColors.BgAccessory.copy(alpha = 0.97f))
                                .testTag("text_color_tray")
                        ) {
                            HorizontalDivider(color = AnoteColors.TextTertiary.copy(alpha = 0.4f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TEXT_COLOR_OPTIONS.forEachIndexed { idx, option ->
                                    val dotColor = RichTextSpans.parseHexColor(option.hex) ?: Color.Black
                                    val isSelected = typingStyle.color.equals(option.hex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isSelected) AnoteColors.AmberDark.copy(alpha = 0.14f)
                                                else Color.Transparent
                                            )
                                            .clickable { applyTextColor(option.hex) }
                                            .testTag("text_color_option_$idx"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .shadow(1.5.dp, CircleShape)
                                                .clip(CircleShape)
                                                .background(dotColor)
                                                .border(
                                                    width = if (isSelected) 2.5.dp else 1.5.dp,
                                                    color = if (isSelected) AnoteColors.AmberDark else Color.White,
                                                    shape = CircleShape
                                                )
                                                .semantics { contentDescription = "Cor da letra ${option.name}" }
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AnoteColors.BgCard)
                                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(10.dp))
                                        .clickable { applyTextColor(null) }
                                        .testTag("text_color_clear_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FormatColorReset,
                                        contentDescription = "Cor padrão da letra",
                                        tint = AnoteColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Extendable Highlighter Color Pencils Tray (opens upward above the toolbar)
                    AnimatedVisibility(
                        visible = showHighlighterTray,
                        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AnoteColors.BgAccessory.copy(alpha = 0.97f))
                                .testTag("highlighter_color_tray")
                        ) {
                            HorizontalDivider(color = AnoteColors.TextTertiary.copy(alpha = 0.4f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HIGHLIGHT_COLOR_OPTIONS.forEachIndexed { idx, option ->
                                    val bgColor = RichTextSpans.parseHexColor(option.hex) ?: Color.Yellow
                                    val inkColor = RichTextSpans.parseHexColor(option.inkHex) ?: AnoteColors.TextPrimary
                                    val isSelected = typingStyle.bg.equals(option.hex, ignoreCase = true)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(bgColor.copy(alpha = if (isSelected) 0.95f else 0.55f))
                                            .border(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) AnoteColors.TextPrimary else inkColor.copy(alpha = 0.35f),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { applyHighlightColor(option.hex) }
                                            .testTag("highlighter_color_option_$idx"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_highlighter),
                                            contentDescription = "Marca-texto ${option.name}",
                                            tint = inkColor,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(AnoteColors.BgCard)
                                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(10.dp))
                                        .clickable { applyHighlightColor(null) }
                                        .testTag("highlighter_clear_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FormatColorReset,
                                        contentDescription = "Limpar marca-texto",
                                        tint = AnoteColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Keyboard Accessory Expanded Bar
                    HorizontalDivider(color = AnoteColors.TextTertiary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(AnoteColors.BgAccessory.copy(alpha = 0.94f))
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ToolbarStyleToggleButton(
                            label = "B",
                            contentDesc = "Negrito",
                            active = typingStyle.bold,
                            enabled = !isV1ReadOnly,
                            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp),
                            onClick = { handleInlineStyleToggle("bold") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toolbar_bold_button")
                        )
                        ToolbarStyleToggleButton(
                            label = "I",
                            contentDesc = "Itálico",
                            active = typingStyle.italic,
                            enabled = !isV1ReadOnly,
                            style = TextStyle(
                                fontStyle = FontStyle.Italic,
                                fontFamily = FontFamily.Serif,
                                fontSize = 16.sp
                            ),
                            onClick = { handleInlineStyleToggle("italic") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toolbar_italic_button")
                        )
                        ToolbarStyleToggleButton(
                            label = "U",
                            contentDesc = "Sublinhado",
                            active = typingStyle.underline,
                            enabled = !isV1ReadOnly,
                            style = TextStyle(
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium,
                                fontSize = 16.sp
                            ),
                            onClick = { handleInlineStyleToggle("underline") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toolbar_underline_button")
                        )
                        ToolbarStyleToggleButton(
                            label = "S",
                            contentDesc = "Tachado",
                            active = typingStyle.strikethrough,
                            enabled = !isV1ReadOnly,
                            style = TextStyle(
                                textDecoration = TextDecoration.LineThrough,
                                fontWeight = FontWeight.Medium,
                                fontSize = 16.sp
                            ),
                            onClick = { handleInlineStyleToggle("strikethrough") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toolbar_strikethrough_button")
                        )

                        val activeTextBrushHex = activeBrush?.takeIf { it.kind == "color" }?.hex
                        val activeTextColor = RichTextSpans.parseHexColor(activeTextBrushHex ?: typingStyle.color)
                        val isTextBrushActive = activeBrush?.kind == "color"
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isTextBrushActive -> (activeTextColor ?: AnoteColors.AmberDark).copy(alpha = 0.2f)
                                        showTextColorTray -> AnoteColors.AmberDark.copy(alpha = 0.14f)
                                        activeTextColor != null -> activeTextColor.copy(alpha = 0.12f)
                                        else -> Color.Transparent
                                    }
                                )
                                .then(
                                    if (isTextBrushActive) {
                                        Modifier.border(1.5.dp, activeTextColor ?: AnoteColors.AmberDark, RoundedCornerShape(8.dp))
                                    } else Modifier
                                )
                                .clickable(enabled = !isV1ReadOnly) {
                                    if (isTextBrushActive && !showTextColorTray) {
                                        activeBrush = null
                                    } else {
                                        showHighlighterTray = false
                                        showTextColorTray = !showTextColorTray
                                    }
                                }
                                .testTag("toolbar_text_color_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Cor da letra",
                                    tint = (activeTextColor ?: if (showTextColorTray) AnoteColors.AmberDark else AnoteColors.TextPrimary.copy(alpha = 0.85f))
                                        .copy(alpha = if (isV1ReadOnly) 0.35f else 1f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(16.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(
                                            (activeTextColor ?: AnoteColors.TextPrimary.copy(alpha = 0.75f))
                                                .copy(alpha = if (isV1ReadOnly) 0.35f else 1f)
                                        )
                                )
                            }
                        }

                        val activeBgBrushHex = activeBrush?.takeIf { it.kind == "bg" }?.hex
                        val isBgBrushActive = activeBrush?.kind == "bg"
                        val activeHighlightOption = HIGHLIGHT_COLOR_OPTIONS.firstOrNull {
                            it.hex.equals(activeBgBrushHex ?: typingStyle.bg, ignoreCase = true)
                        }
                        val activeHighlightBg = activeHighlightOption?.let { RichTextSpans.parseHexColor(it.hex) }
                        val activeHighlightInk = activeHighlightOption?.let { RichTextSpans.parseHexColor(it.inkHex) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        activeHighlightBg != null -> activeHighlightBg.copy(alpha = if (isBgBrushActive) 0.95f else 0.75f)
                                        isBgBrushActive || showHighlighterTray -> AnoteColors.AmberDark.copy(alpha = 0.14f)
                                        else -> Color.Transparent
                                    }
                                )
                                .then(
                                    if (isBgBrushActive) {
                                        Modifier.border(1.5.dp, activeHighlightInk ?: AnoteColors.AmberDark, RoundedCornerShape(8.dp))
                                    } else Modifier
                                )
                                .clickable(enabled = !isV1ReadOnly) {
                                    if (isBgBrushActive && !showHighlighterTray) {
                                        activeBrush = null
                                    } else {
                                        showTextColorTray = false
                                        showHighlighterTray = !showHighlighterTray
                                    }
                                }
                                .testTag("toolbar_highlighter_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_highlighter),
                                contentDescription = "Marca-texto",
                                tint = when {
                                    activeHighlightInk != null -> activeHighlightInk
                                    showHighlighterTray -> AnoteColors.AmberDark
                                    else -> AnoteColors.TextPrimary.copy(alpha = 0.85f)
                                }.copy(alpha = if (isV1ReadOnly) 0.35f else 1f),
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (hasTable) AnoteColors.AmberDark.copy(alpha = 0.14f)
                                    else Color.Transparent
                                )
                                .clickable(enabled = !isV1ReadOnly) {
                                    activeBrush = null
                                    showTextColorTray = false
                                    showHighlighterTray = false
                                    val (insertPos, beforeChk) = computeTableInsertPosition()
                                    val newTable = TableData(
                                        headers = listOf("", ""),
                                        rows = listOf(listOf("", ""), listOf("", "")),
                                        id = "table-${System.currentTimeMillis()}-${(100..999).random()}",
                                        position = insertPos,
                                        beforeChecklist = beforeChk
                                    )
                                    commitTablesChange(resolvedTables + newTable, "discrete")
                                }
                                .testTag("toolbar_table_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GridOn,
                                contentDescription = "Inserir tabela",
                                tint = (if (hasTable) AnoteColors.AmberDark else AnoteColors.TextPrimary.copy(alpha = 0.85f))
                                    .copy(alpha = if (isV1ReadOnly) 0.35f else 1f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !isV1ReadOnly) { triggerInsertOrFocusChecklist() }
                                .testTag("toolbar_checklist_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckBox,
                                contentDescription = "Checklist",
                                tint = AnoteColors.TextPrimary.copy(alpha = if (isV1ReadOnly) 0.35f else 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        val fontSizeStep = FONT_SIZES.indexOf(fontSizeSp).coerceAtLeast(0)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (fontSizeStep > 0) AnoteColors.AmberDark.copy(alpha = 0.14f)
                                    else Color.Transparent
                                )
                                .clickable(enabled = !isV1ReadOnly) {
                                    val nextIdx = (fontSizeStep + 1) % FONT_SIZES.size
                                    val nextSize = FONT_SIZES[nextIdx]
                                    fontSizeSp = nextSize
                                    onUpdateFormat((note.format ?: NoteFormat()).copy(fontSizeSp = nextSize))
                                }
                                .testTag("toolbar_font_size_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                fontFamily = FontFamily.Serif,
                                fontSize = when (fontSizeStep) {
                                    0 -> 16.sp
                                    1 -> 18.sp
                                    2 -> 21.sp
                                    else -> 24.sp
                                },
                                fontWeight = FontWeight.Bold,
                                color = if (fontSizeStep > 0) AnoteColors.AmberDark else AnoteColors.TextPrimary.copy(alpha = 0.88f)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !isV1ReadOnly) {
                                    activeBrush = null
                                    showTextColorTray = false
                                    showHighlighterTray = false
                                    showColorSheet = true
                                }
                                .testTag("toolbar_color_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = "Papéis da nota",
                                tint = AnoteColors.TextPrimary.copy(alpha = if (isV1ReadOnly) 0.35f else 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(0.85f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    activeBrush = null
                                    showTextColorTray = false
                                    showHighlighterTray = false
                                    isToolbarExpanded = false
                                }
                                .testTag("toolbar_collapse_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Ocultar barra",
                                tint = AnoteColors.TextPrimary.copy(alpha = 0.55f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    // Collapsed Floating '+' + Default Bottom Toolbar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .shadow(4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(AnoteColors.TextSecondary.copy(alpha = 0.85f))
                                .clickable { isToolbarExpanded = true }
                                .testTag("toolbar_expand_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Expandir ferramentas", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }

                    HorizontalDivider(color = AnoteColors.Divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .background(AnoteColors.BgToolbar.copy(alpha = 0.95f))
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { triggerInsertOrFocusChecklist() }, enabled = !isV1ReadOnly) {
                            Icon(
                                Icons.Filled.CheckBox,
                                contentDescription = "Inserir checklist",
                                tint = AnoteColors.AmberDark.copy(alpha = if (isV1ReadOnly) 0.35f else 1f)
                            )
                        }
                        IconButton(
                            onClick = {
                                if (pendingScanInsertPos == null) {
                                    pendingScanInsertPos = computeScanInsertPosition()
                                }
                                openScannerWithPermission()
                            },
                            enabled = !isV1ReadOnly
                        ) {
                            Icon(
                                Icons.Filled.CameraAlt,
                                contentDescription = "Abrir câmera",
                                tint = AnoteColors.AmberDark.copy(alpha = if (isV1ReadOnly) 0.35f else 1f)
                            )
                        }
                        IconButton(onClick = { showColorSheet = true }, enabled = !isV1ReadOnly) {
                            Icon(
                                Icons.Filled.Palette,
                                contentDescription = "Papéis da nota",
                                tint = AnoteColors.AmberDark.copy(alpha = if (isV1ReadOnly) 0.35f else 1f)
                            )
                        }
                        IconButton(onClick = onNewNote) {
                            Icon(Icons.Filled.EditNote, contentDescription = "Criar nova nota", tint = AnoteColors.AmberDark, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(if (activeWallpaper == null) Modifier.background(pageLightBg) else Modifier)
                .padding(innerPadding)
        ) {
            val viewportHeight = maxHeight
            val density = LocalDensity.current
            var lastSlotTopPx by remember(note.id) { mutableIntStateOf(0) }
            val lastSlotKey = slotDescriptors.lastOrNull()?.key
            val extraBelowDp = if (!note.subtitle.isNullOrBlank()) 44.dp else 0.dp
            val bottomContentPadDp = if (showLines && extraBelowDp == 0.dp) 0.dp else 14.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(editorScrollState)
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = 14.dp,
                        bottom = bottomContentPadDp
                    )
            ) {
            // Note Title (never altered by B/I/U/S body formatting buttons)
            var titleFieldValue by remember(note.id, editorRevision) {
                mutableStateOf(TextFieldValue(note.title, TextRange(note.title.length)))
            }
            LaunchedEffect(note.title) {
                if (titleFieldValue.text != note.title) {
                    titleFieldValue = TextFieldValue(
                        text = note.title,
                        selection = TextRange(note.title.length)
                    )
                }
            }
            LaunchedEffect(pendingTitleSearchSelection) {
                val pendingSel = pendingTitleSearchSelection ?: return@LaunchedEffect
                val maxLen = titleFieldValue.text.length
                titleFieldValue = titleFieldValue.copy(
                    selection = TextRange(
                        pendingSel.start.coerceIn(0, maxLen),
                        pendingSel.end.coerceIn(0, maxLen)
                    )
                )
                pendingTitleSearchSelection = null
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                if (titleFieldValue.text.isEmpty()) {
                    Text(
                        text = "Título",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = AnoteColors.TextSecondary
                    )
                }
                val titleHighlightRanges = remember(searchMatches) {
                    searchMatches.filterIsInstance<InNoteSearchMatch.Title>().map { it.start until it.end }
                }
                val activeTitleHighlightRange = (activeSearchMatch as? InNoteSearchMatch.Title)?.let { it.start until it.end }
                val titleVisualTransformation = remember(titleHighlightRanges, activeTitleHighlightRange, searchHighlightColor, activeSearchHighlightColor) {
                    if (titleHighlightRanges.isEmpty()) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        androidx.compose.ui.text.input.VisualTransformation { text ->
                            androidx.compose.ui.text.input.TransformedText(
                                InNoteSearch.applyHighlights(
                                    source = text,
                                    ranges = titleHighlightRanges,
                                    activeRange = activeTitleHighlightRange,
                                    highlightColor = searchHighlightColor,
                                    activeHighlightColor = activeSearchHighlightColor
                                ),
                                androidx.compose.ui.text.input.OffsetMapping.Identity
                            )
                        }
                    }
                }
                BasicTextField(
                    value = titleFieldValue,
                    onValueChange = { incoming ->
                        if (!isV1ReadOnly) {
                            val textChanged = incoming.text != titleFieldValue.text
                            titleFieldValue = incoming
                            if (textChanged) {
                                onUpdateTitle(incoming.text)
                            }
                        }
                    },
                    readOnly = isV1ReadOnly,
                    visualTransformation = titleVisualTransformation,
                    textStyle = TextStyle(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        fontStyle = FontStyle.Normal,
                        textDecoration = null,
                        color = AnoteColors.TextPrimary
                    ),
                    cursorBrush = SolidColor(AnoteColors.AmberDark),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(titleFocusRequester)
                        .testTag("editor_title_input")
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = formattedDateLine,
                fontSize = 13.sp,
                color = AnoteColors.TextSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))

            val bodyLineHeight = if (showLines) 28.sp else (fontSizeSp * 1.45f).sp

            val checklist = note.checklist

            @Composable
            fun renderBodySlot(desc: BodySlotDescriptor) {
                val localText = desc.localText(note.body)
                val localSpans = if (blocks.isEmpty()) {
                    note.bodySpans
                } else {
                    RichTextSpans.sliceRange(note.bodySpans, note.body, desc.globalStart, desc.globalEnd)
                }
                val fieldValue = slotFieldValues[desc.key] ?: TextFieldValue(
                    annotatedString = RichTextSpans.toAnnotatedString(
                        body = localText,
                        spans = localSpans,
                        defaultTextColor = defaultTextColor
                    ),
                    selection = TextRange(localText.length)
                )
                val textLayout = slotTextLayouts[desc.key]

                val isLastBodySlot = desc.key == lastSlotKey
                val effectiveMinHeight = if (isLastBodySlot) {
                    val topOffsetDp = if (lastSlotTopPx > 0) {
                        with(density) { lastSlotTopPx.toDp() }
                    } else if (blocks.isEmpty()) {
                        74.dp
                    } else {
                        240.dp
                    }
                    (viewportHeight - 14.dp - topOffsetDp - bottomContentPadDp - extraBelowDp)
                        .coerceAtLeast(desc.minHeight)
                } else {
                    desc.minHeight
                }

                val slotFocusRequester = remember(desc.key) {
                    slotFocusRequesters.getOrPut(desc.key) { FocusRequester() }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            val yPx = coords.positionInParent().y.toInt().coerceAtLeast(0)
                            if (slotTopYPx[desc.key] != yPx) {
                                slotTopYPx[desc.key] = yPx
                            }
                            if (isLastBodySlot && yPx != lastSlotTopPx) {
                                lastSlotTopPx = yPx
                            }
                        }
                        .heightIn(min = effectiveMinHeight)
                        .then(
                            if (showLines) {
                                Modifier.drawBehind {
                                    if (size.width <= 0f || size.height <= 0f) return@drawBehind
                                    val step = lineSpacingPx
                                    if (step > 0f) {
                                        var y = step
                                        while (y < size.height) {
                                            drawLine(
                                                color = if (activeWallpaper != null) {
                                                    AnoteColors.TextSecondary.copy(alpha = 0.25f)
                                                } else {
                                                    AnoteColors.Divider
                                                },
                                                start = Offset(0f, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = 1.dp.toPx()
                                            )
                                            y += step
                                        }
                                    }
                                }
                            } else Modifier
                        )
                ) {
                    if (desc.showPlaceholder && fieldValue.text.isEmpty()) {
                        Text(
                            text = "Comece a digitar...",
                            fontSize = fontSizeSp.sp,
                            lineHeight = bodyLineHeight,
                            color = AnoteColors.TextSecondary
                        )
                    }
                    val slotHighlightRanges = remember(searchMatches, desc.globalStart, desc.globalEnd) {
                        searchMatches.filterIsInstance<InNoteSearchMatch.Body>().mapNotNull { hit ->
                            val s = (hit.globalStart - desc.globalStart).coerceAtLeast(0)
                            val e = (hit.globalEnd - desc.globalStart).coerceAtMost(desc.globalEnd - desc.globalStart)
                            if (hit.globalEnd > desc.globalStart && hit.globalStart < desc.globalEnd && e > s) {
                                s until e
                            } else null
                        }
                    }
                    val activeSlotHighlightRange = (activeSearchMatch as? InNoteSearchMatch.Body)?.let { hit ->
                        if (hit.globalEnd > desc.globalStart && hit.globalStart < desc.globalEnd) {
                            val s = (hit.globalStart - desc.globalStart).coerceAtLeast(0)
                            val e = (hit.globalEnd - desc.globalStart).coerceAtMost(desc.globalEnd - desc.globalStart)
                            if (e > s) s until e else null
                        } else null
                    }
                    val bodyVisualTransformation = remember(slotHighlightRanges, activeSlotHighlightRange, searchHighlightColor, activeSearchHighlightColor) {
                        if (slotHighlightRanges.isEmpty()) {
                            androidx.compose.ui.text.input.VisualTransformation.None
                        } else {
                            androidx.compose.ui.text.input.VisualTransformation { text ->
                                androidx.compose.ui.text.input.TransformedText(
                                    InNoteSearch.applyHighlights(
                                        source = text,
                                        ranges = slotHighlightRanges,
                                        activeRange = activeSlotHighlightRange,
                                        highlightColor = searchHighlightColor,
                                        activeHighlightColor = activeSearchHighlightColor
                                    ),
                                    androidx.compose.ui.text.input.OffsetMapping.Identity
                                )
                            }
                        }
                    }
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { incoming ->
                            val oldText = fieldValue.text
                            val newText = incoming.text
                            if (newText == oldText) {
                                val selectionChanged = incoming.selection != fieldValue.selection
                                slotFieldValues[desc.key] = incoming.copy(annotatedString = fieldValue.annotatedString)
                                if (selectionChanged) {
                                    typingStyle = RichTextSpans.stylesAt(
                                        spans = localSpans,
                                        plain = newText,
                                        selStart = incoming.selection.min,
                                        selEnd = incoming.selection.max
                                    )
                                }
                                return@BasicTextField
                            }
                            if (isV1ReadOnly) {
                                return@BasicTextField
                            }

                            val listResult = applyListEnterContinuation(oldText, newText, incoming.selection.start)
                            if (listResult != null) {
                                val (finalText, finalCursor) = listResult
                                commitSlotEdit(desc, finalText, TextRange(finalCursor), "discrete")
                            } else {
                                commitSlotEdit(desc, newText, incoming.selection, "typing", incoming.composition)
                            }
                        },
                        readOnly = isV1ReadOnly,
                        visualTransformation = bodyVisualTransformation,
                        textStyle = TextStyle(
                            fontSize = fontSizeSp.sp,
                            lineHeight = bodyLineHeight,
                            fontWeight = FontWeight.Normal,
                            fontStyle = FontStyle.Normal,
                            textDecoration = null,
                            color = AnoteColors.TextPrimary
                        ),
                        cursorBrush = SolidColor(AnoteColors.AmberDark),
                        onTextLayout = { slotTextLayouts[desc.key] = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = effectiveMinHeight)
                            .focusRequester(slotFocusRequester)
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    focusedSlotKey = desc.key
                                    lastActiveSlotKey = desc.key
                                } else if (focusedSlotKey == desc.key) {
                                    focusedSlotKey = null
                                }
                            }
                            .testTag(desc.testTagName)
                    )
                    val brush = activeBrush
                    if (brush != null && localText.isNotEmpty() && !isV1ReadOnly) {
                        BrushPaintOverlay(
                            noteId = note.id,
                            brush = brush,
                            localText = localText,
                            globalOffset = desc.globalStart,
                            fullText = note.body,
                            currentFullSpans = note.bodySpans,
                            textLayout = textLayout,
                            onPreviewLocalSpans = { previewLocal ->
                                slotFieldValues[desc.key] = TextFieldValue(
                                    annotatedString = RichTextSpans.toAnnotatedString(
                                        body = localText,
                                        spans = previewLocal,
                                        defaultTextColor = defaultTextColor
                                    ),
                                    selection = fieldValue.selection
                                )
                            },
                            onCommitFullSpans = { finalFull ->
                                if (onUpdateBodyWithTables != null) {
                                    onUpdateBodyWithTables(
                                        note.body,
                                        finalFull,
                                        "discrete",
                                        if (hasChecklist) checklistSplitPos else null,
                                        resolvedTables
                                    )
                                } else {
                                    onUpdateBodyAndSpans(note.body, finalFull, "discrete", null, null)
                                }
                            },
                            modifier = Modifier
                                .matchParentSize()
                                .testTag(desc.brushTestTagName)
                        )
                    }
                }
            }

            @Composable
            fun renderChecklistSection() {
                if (checklist.isNullOrEmpty()) return
                LaunchedEffect(pendingFocusChecklistItemId, checklist) {
                    val targetId = pendingFocusChecklistItemId
                    if (targetId != null && checklist.any { it.id == targetId }) {
                        val requester = checklistFocusRequesters[targetId]
                        if (requester != null) {
                            pendingFocusChecklistItemId = null
                            runCatching { requester.requestFocus() }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp)
                        .testTag("checklist_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    checklist.forEachIndexed { index, item ->
                        val itemFocus = remember(item.id) {
                            checklistFocusRequesters.getOrPut(item.id) { FocusRequester() }
                        }
                        var itemTfv by remember(item.id) {
                            mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length)))
                        }
                        LaunchedEffect(item.text) {
                            if (itemTfv.text != item.text) {
                                itemTfv = TextFieldValue(item.text, TextRange(item.text.length))
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(22.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (item.checked) AnoteColors.Amber else AnoteColors.BgCard)
                                    .border(
                                        width = if (item.checked) 0.dp else 1.4.dp,
                                        color = if (item.checked) Color.Transparent else AnoteColors.TextTertiary,
                                        shape = RoundedCornerShape(5.dp)
                                    )
                                    .clickable(enabled = !isV1ReadOnly) {
                                        val toggled = checklist.map {
                                            if (it.id == item.id) it.copy(checked = !it.checked) else it
                                        }
                                        val finalChecklist = if (!item.checked) {
                                            toggled.filter { !it.checked } +
                                                toggled.filter { it.checked && it.id != item.id } +
                                                toggled.filter { it.id == item.id }
                                        } else {
                                            toggled.filter { !it.checked } + toggled.filter { it.checked }
                                        }
                                        onUpdateChecklist(finalChecklist, checklistSplitPos)
                                    }
                                    .testTag("checklist_checkbox_$index"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.checked) {
                                    Icon(Icons.Filled.Check, contentDescription = "Marcado", tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                if (itemTfv.text.isEmpty()) {
                                    Text("Item", fontSize = 17.sp, color = AnoteColors.TextTertiary)
                                }
                                val checklistHighlightRanges = remember(searchMatches, item.id) {
                                    searchMatches.filterIsInstance<InNoteSearchMatch.Checklist>()
                                        .filter { it.itemId == item.id }
                                        .map { it.start until it.end }
                                }
                                val activeChecklistRange = (activeSearchMatch as? InNoteSearchMatch.Checklist)
                                    ?.takeIf { it.itemId == item.id }
                                    ?.let { it.start until it.end }
                                val checklistVisualTransformation = remember(checklistHighlightRanges, activeChecklistRange, searchHighlightColor, activeSearchHighlightColor) {
                                    if (checklistHighlightRanges.isEmpty()) {
                                        androidx.compose.ui.text.input.VisualTransformation.None
                                    } else {
                                        androidx.compose.ui.text.input.VisualTransformation { text ->
                                            androidx.compose.ui.text.input.TransformedText(
                                                InNoteSearch.applyHighlights(
                                                    source = text,
                                                    ranges = checklistHighlightRanges,
                                                    activeRange = activeChecklistRange,
                                                    highlightColor = searchHighlightColor,
                                                    activeHighlightColor = activeSearchHighlightColor
                                                ),
                                                androidx.compose.ui.text.input.OffsetMapping.Identity
                                            )
                                        }
                                    }
                                }
                                BasicTextField(
                                    value = itemTfv,
                                    onValueChange = { next ->
                                        if (isV1ReadOnly) return@BasicTextField
                                        val hadNewline = next.text.contains('\n')
                                        val clean = next.text.replace("\n", "")
                                        itemTfv = if (hadNewline) {
                                            TextFieldValue(clean, TextRange(clean.length))
                                        } else {
                                            next
                                        }
                                        if (clean != item.text) {
                                            val updated = checklist.map {
                                                if (it.id == item.id) it.copy(text = clean) else it
                                            }
                                            (onUpdateChecklistTyping ?: onUpdateChecklist)(updated, checklistSplitPos)
                                        }
                                        if (hadNewline && clean.isNotBlank()) {
                                            advanceOrAppendChecklistItem(index, clean)
                                        }
                                    },
                                    readOnly = isV1ReadOnly,
                                    visualTransformation = checklistVisualTransformation,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(onNext = {
                                        if (!isV1ReadOnly && itemTfv.text.isNotBlank()) {
                                            advanceOrAppendChecklistItem(index, itemTfv.text)
                                        }
                                    }),
                                    textStyle = TextStyle(
                                        fontSize = 17.sp,
                                        color = if (item.checked) AnoteColors.TextSecondary else AnoteColors.TextPrimary,
                                        textDecoration = if (item.checked) TextDecoration.LineThrough else null
                                    ),
                                    cursorBrush = SolidColor(AnoteColors.AmberDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(itemFocus)
                                        .testTag("checklist_item_input_$index")
                                )
                            }

                            if (!isV1ReadOnly) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            val remaining = checklist.filter { it.id != item.id }
                                            onUpdateChecklist(remaining.takeIf { it.isNotEmpty() }, null)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "×",
                                        fontSize = 20.sp,
                                        color = AnoteColors.TextTertiary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Render ordered body slots + checklist + any number of tables
            val slotByKey = slotDescriptors.associateBy { it.key }
            slotByKey["before"]?.let { beforeDesc ->
                renderBodySlot(beforeDesc)
                if (beforeDesc.bottomSpacer) {
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
            blocks.forEach { block ->
                when (block) {
                    is EditorBlock.ChecklistBlock -> renderChecklistSection()
                    is EditorBlock.TableBlock -> {
                        key(block.key) {
                            val headerHighlights = remember(searchMatches, block.tableIndex) {
                                searchMatches.filterIsInstance<InNoteSearchMatch.TableHeader>()
                                    .filter { it.tableIndex == block.tableIndex }
                                    .groupBy({ it.colIndex }, { it.start until it.end })
                            }
                            val cellHighlights = remember(searchMatches, block.tableIndex) {
                                searchMatches.filterIsInstance<InNoteSearchMatch.TableCell>()
                                    .filter { it.tableIndex == block.tableIndex }
                                    .groupBy({ it.rowIndex to it.colIndex }, { it.start until it.end })
                            }
                            val activeHeaderCol = (activeSearchMatch as? InNoteSearchMatch.TableHeader)
                                ?.takeIf { it.tableIndex == block.tableIndex }?.colIndex
                            val activeCell = (activeSearchMatch as? InNoteSearchMatch.TableCell)
                                ?.takeIf { it.tableIndex == block.tableIndex }
                                ?.let { it.rowIndex to it.colIndex }
                            TableEditorCard(
                                table = block.table,
                                tableIndex = block.tableIndex,
                                enabled = !isV1ReadOnly,
                                headerHighlightRanges = headerHighlights,
                                cellHighlightRanges = cellHighlights,
                                activeHeaderCol = activeHeaderCol,
                                activeCell = activeCell,
                                onChange = { updatedTbl, kind ->
                                    if (isV1ReadOnly) return@TableEditorCard
                                    val nextTables = resolvedTables.mapIndexed { idx, existing ->
                                        if (idx == block.tableIndex) {
                                            updatedTbl.copy(
                                                id = existing.id,
                                                position = existing.position,
                                                beforeChecklist = existing.beforeChecklist
                                            )
                                        } else {
                                            existing
                                        }
                                    }
                                    commitTablesChange(nextTables, kind)
                                },
                                onRemove = {
                                    if (isV1ReadOnly) return@TableEditorCard
                                    val remaining = resolvedTables.filterIndexed { idx, _ -> idx != block.tableIndex }
                                    commitTablesChange(remaining, "discrete")
                                }
                            )
                        }
                    }
                    is EditorBlock.ScanBlock -> {
                        if (scanBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = AnoteColors.BgGrouped,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(12.dp))
                                        .clip(RoundedCornerShape(12.dp))
                                        .combinedClickable(
                                            onClick = { showScanViewer = true },
                                            onLongClick = {
                                                if (!isV1ReadOnly) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    showScanMenu = true
                                                }
                                            }
                                        )
                                        .testTag("editor_scan_card")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        scanBitmap?.let { bmp ->
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Documento escaneado",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(width = 50.dp, height = 66.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .border(1.dp, AnoteColors.Divider, RoundedCornerShape(6.dp))
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Documento Escaneado (1 pág.)",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AnoteColors.TextPrimary
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = if (isV1ReadOnly) {
                                                    "Toque para visualizar"
                                                } else {
                                                    "Toque para ver • Segure para opções"
                                                },
                                                fontSize = 12.5.sp,
                                                color = AnoteColors.TextSecondary
                                            )
                                        }
                                    }
                                }

                                DropdownMenu(
                                    expanded = showScanMenu,
                                    onDismissRequest = { showScanMenu = false },
                                    containerColor = AnoteColors.BgCard
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text("Visualizar", color = AnoteColors.TextPrimary)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Visibility,
                                                contentDescription = null,
                                                tint = AnoteColors.TextPrimary
                                            )
                                        },
                                        onClick = {
                                            showScanMenu = false
                                            showScanViewer = true
                                        },
                                        modifier = Modifier.testTag("editor_scan_menu_view")
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text("Excluir", color = AnoteColors.RedDelete)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = null,
                                                tint = AnoteColors.RedDelete
                                            )
                                        },
                                        onClick = {
                                            showScanMenu = false
                                            showDeleteScanConfirm = true
                                        },
                                        modifier = Modifier.testTag("editor_scan_menu_delete")
                                    )
                                }
                            }
                        }
                    }
                }
                slotByKey["after_${block.key}"]?.let { afterDesc ->
                    if (afterDesc.topSpacer) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    renderBodySlot(afterDesc)
                    if (afterDesc.bottomSpacer) {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }

            // Subtitle if any
            if (!note.subtitle.isNullOrBlank()) {
                Text(
                    text = note.subtitle,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = AnoteColors.TextPrimary,
                    modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                )
            }
        }
        }
    }
    }

    // Page / Paper Color Sheet
    if (showColorSheet) {
        TextColorSheet(
            pageColor = note.pageColor,
            onPickPage = { hex ->
                onUpdatePageColor(hex)
                showColorSheet = false
            },
            onDismiss = { showColorSheet = false }
        )
    }

    // Document Scanner Modal
    if (showScanner) {
        CameraCaptureModal(
            title = "Escanear Documento",
            useFrontCamera = false,
            maxEdgePx = 1600,
            subdir = "scan",
            onDismiss = {
                showScanner = false
                pendingScanInsertPos = null
            },
            onCaptured = { path ->
                val insertPos = (pendingScanInsertPos ?: computeScanInsertPosition())
                    .coerceIn(0, note.body.length)
                pendingScanInsertPos = null
                if (onAttachScanAt != null) {
                    onAttachScanAt(path, insertPos)
                } else {
                    onAttachScan(path)
                }
                showScanner = false
            }
        )
    }

    // Fullscreen Scan Viewer
    if (showScanViewer && scanBitmap != null) {
        Dialog(
            onDismissRequest = { showScanViewer = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(52.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { showScanViewer = false }) {
                        Text("Fechar", color = AnoteColors.Amber, fontSize = 17.sp)
                    }
                    Text("Documento Escaneado", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.width(64.dp))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    scanBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Documento escaneado",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    // Set Password Sheet
    if (showSetPassword) {
        SetPasswordSheet(
            onDismiss = { showSetPassword = false },
            onSavePassword = { pass, hint ->
                onLockNoteWithPassword(pass, hint)
                showSetPassword = false
            }
        )
    }

    // Change Password Dialog (V1 unlocked notes only)
    if (showChangePassword && canChangeProtectedPassword) {
        ChangePasswordDialog(
            onDismiss = { showChangePassword = false },
            onChangePassword = { currentPass, newPass ->
                onChangeProtectedNotePassword?.invoke(currentPass, newPass)
                    ?: ProtectedNotePasswordChangeOutcome.Failure(NoteProtectionError.OperationNotAllowed)
            }
        )
    }

    // Unlock Prompt to REMOVE lock
    if (showUnlockToRemove) {
        PasscodePromptDialog(
            noteTitle = if (note.isV1ProtectedClosed) note.title else note.title.ifBlank { "Nota" },
            hint = if (note.isV1ProtectedClosed) null else note.passwordHint,
            hasError = unlockError,
            errorMessage = unlockErrorMessage,
            isProtectedMetadataHidden = note.isV1ProtectedClosed,
            isUnlocking = isRemovingLock,
            onDismiss = {
                isRemovingLock = false
                showUnlockToRemove = false
                unlockError = false
                unlockErrorMessage = null
            },
            onUnlock = { password ->
                if (isRemovingLock) return@PasscodePromptDialog
                isRemovingLock = true
                scope.launch {
                    try {
                        if (onVerifyAndRemoveLockWithOutcome != null) {
                            when (val outcome = onVerifyAndRemoveLockWithOutcome.invoke(password)) {
                                is NoteLockRemovalOutcome.Success -> {
                                    showUnlockToRemove = false
                                    unlockError = false
                                    unlockErrorMessage = null
                                }
                                is NoteLockRemovalOutcome.Failure -> {
                                    unlockErrorMessage = outcome.error.userMessage
                                    unlockError = true
                                }
                            }
                        } else {
                            val ok = onVerifyAndRemoveLock(password)
                            if (ok) {
                                showUnlockToRemove = false
                                unlockError = false
                                unlockErrorMessage = null
                            } else {
                                unlockErrorMessage = "Senha incorreta."
                                unlockError = true
                            }
                        }
                    } finally {
                        isRemovingLock = false
                    }
                }
            }
        )
    }

    // Delete Note Confirm
    if (showDeleteConfirm) {
        AppleConfirmDialog(
            title = "Apagar nota?",
            message = "A nota ficará na lixeira por 30 dias e após esse prazo será apagada automaticamente deste aparelho.",
            confirmText = "Mover para Apagadas",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteNote()
            },
            onCancel = { showDeleteConfirm = false }
        )
    }

    // Delete Scan Confirmation Dialog (triggered only from long-press menu)
    if (showDeleteScanConfirm) {
        AppleConfirmDialog(
            title = "Excluir documento escaneado?",
            message = "Tem certeza que deseja excluir este documento escaneado? Esta ação não pode ser desfeita.",
            confirmText = "Excluir",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                showDeleteScanConfirm = false
                if (onAttachScanAt != null) {
                    onAttachScanAt(null, null)
                } else {
                    onAttachScan(null)
                }
            },
            onCancel = { showDeleteScanConfirm = false }
        )
    }

    // Move Note Modal
    if (showMoveModal) {
        Dialog(onDismissRequest = { showMoveModal = false }) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "Mover para...",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                    HorizontalDivider(color = AnoteColors.Divider)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(movableFolders, key = { it.id }) { f ->
                            Text(
                                text = f.name,
                                fontSize = 16.sp,
                                color = FolderIconCatalog.resolveNameColor(
                                    iconSpec = f.icon,
                                    isDark = AnoteColors.isDark,
                                    fallback = AnoteColors.TextPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showMoveModal = false
                                        onMoveNote(f.id)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                            HorizontalDivider(color = AnoteColors.Divider)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable { showMoveModal = false },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Cancelar", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AnoteColors.AmberDark)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrushPaintOverlay(
    noteId: String,
    brush: ActiveBrush,
    localText: String,
    globalOffset: Int,
    fullText: String,
    currentFullSpans: List<BodySpan>?,
    textLayout: TextLayoutResult?,
    onPreviewLocalSpans: (List<BodySpan>?) -> Unit,
    onCommitFullSpans: (List<BodySpan>?) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestBrush by rememberUpdatedState(brush)
    val latestLocalText by rememberUpdatedState(localText)
    val latestGlobalOffset by rememberUpdatedState(globalOffset)
    val latestFullText by rememberUpdatedState(fullText)
    val latestFullSpans by rememberUpdatedState(currentFullSpans)
    val latestLayout by rememberUpdatedState(textLayout)
    val latestPreview by rememberUpdatedState(onPreviewLocalSpans)
    val latestCommit by rememberUpdatedState(onCommitFullSpans)

    Box(
        modifier = modifier.pointerInput(noteId, globalOffset) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val layout = latestLayout ?: return@awaitEachGesture
                val local = latestLocalText
                if (local.isEmpty()) return@awaitEachGesture
                if (down.position.y > layout.size.height + 36f) return@awaitEachGesture

                down.consume()
                val full = latestFullText
                val baseSpans = latestFullSpans
                val offsetBase = latestGlobalOffset
                val active = latestBrush
                val anchor = layout.getOffsetForPosition(down.position).coerceIn(0, local.length)
                var lastRangeStart = anchor
                var lastRangeEnd = anchor
                var moved = false
                val touchSlop = viewConfiguration.touchSlop

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                    if (change == null || !change.pressed) {
                        if (change != null && change.changedToUpIgnoreConsumed()) {
                            change.consume()
                        }
                        break
                    }
                    change.consume()
                    if ((change.position - down.position).getDistance() > touchSlop) {
                        moved = true
                    }
                    val current = layout.getOffsetForPosition(change.position).coerceIn(0, local.length)
                    val rStart = minOf(anchor, current)
                    val rEnd = maxOf(anchor, current)
                    if (rStart != lastRangeStart || rEnd != lastRangeEnd) {
                        lastRangeStart = rStart
                        lastRangeEnd = rEnd
                        if (rEnd > rStart) {
                            val previewFull = RichTextSpans.styleRange(
                                baseSpans,
                                full,
                                offsetBase + rStart,
                                offsetBase + rEnd,
                                active.kind,
                                active.hex
                            )
                            val previewLocal = RichTextSpans.sliceRange(
                                previewFull,
                                full,
                                offsetBase,
                                offsetBase + local.length
                            )
                            latestPreview(previewLocal)
                        } else {
                            val origLocal = RichTextSpans.sliceRange(
                                baseSpans,
                                full,
                                offsetBase,
                                offsetBase + local.length
                            )
                            latestPreview(origLocal)
                        }
                    }
                }

                val finalStart: Int
                val finalEnd: Int
                if (lastRangeEnd > lastRangeStart) {
                    finalStart = lastRangeStart
                    finalEnd = lastRangeEnd
                } else if (!moved) {
                    val probe = if (anchor >= local.length) (local.length - 1).coerceAtLeast(0) else anchor
                    if (probe in local.indices && !local[probe].isWhitespace()) {
                        var ws = probe
                        while (ws > 0 && !local[ws - 1].isWhitespace()) ws--
                        var we = probe + 1
                        while (we < local.length && !local[we].isWhitespace()) we++
                        finalStart = ws
                        finalEnd = we
                    } else {
                        finalStart = anchor
                        finalEnd = anchor
                    }
                } else {
                    finalStart = anchor
                    finalEnd = anchor
                }

                if (finalEnd > finalStart) {
                    val finalFull = RichTextSpans.styleRange(
                        baseSpans,
                        full,
                        offsetBase + finalStart,
                        offsetBase + finalEnd,
                        active.kind,
                        active.hex
                    )
                    val finalLocal = RichTextSpans.sliceRange(
                        finalFull,
                        full,
                        offsetBase,
                        offsetBase + local.length
                    )
                    latestPreview(finalLocal)
                    latestCommit(finalFull)
                }
            }
        }
    )
}

@Composable
private fun ToolbarStyleToggleButton(
    label: String,
    contentDesc: String,
    active: Boolean,
    style: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) AnoteColors.AmberDark else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = style.copy(
                color = (if (active) Color.White else AnoteColors.TextPrimary.copy(alpha = 0.85f))
                    .copy(alpha = if (enabled) 1f else 0.35f)
            )
        )
    }
}
