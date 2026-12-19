package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import com.example.R
import com.example.data.model.Folder
import com.example.data.model.FolderSortOrder
import com.example.data.model.Note
import com.example.data.model.detectAlphabeticalSortOrder
import com.example.data.model.sortedAlphabeticallyPtBr
import com.example.ui.components.AppWatermark
import com.example.ui.components.AppleConfirmDialog
import com.example.ui.components.AppleFolderIcon
import com.example.ui.components.ApplePasswordConfirmDialog
import com.example.ui.components.ApplePromptDialog
import com.example.ui.components.FolderEditorSheet
import com.example.ui.components.FolderIconBadge
import com.example.ui.components.FolderIconCatalog
import com.example.ui.theme.AnoteColors
import com.example.ui.viewmodel.NotesViewModel
import com.example.utils.BackupManager
import com.example.utils.ParsedBackup

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(
    folders: List<Folder>,
    activeFolderId: String,
    isDrawerOpen: Boolean,
    isDarkMode: Boolean = false,
    trashCount: Int,
    pendingRestore: ParsedBackup?,
    getFolderNoteCount: (String) -> Int,
    getSearchResults: (String) -> List<Note>,
    getFolderSearchResults: (String) -> List<Folder> = { emptyList() },
    onSelectFolder: (String) -> Unit,
    onCloseDrawer: () -> Unit = {},
    onFolderDragChange: (Boolean) -> Unit = {},
    onOpenNote: (Note) -> Unit,
    onNewNote: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFolderWithIcon: ((String, String?) -> Unit)? = null,
    onRenameFolder: (String, String) -> Unit,
    onUpdateFolder: ((String, String, String?) -> Unit)? = null,
    onMoveFolder: (Int, Int) -> Unit,
    onSortFolders: ((Boolean) -> Unit)? = null,
    onDeleteFolder: (String) -> Unit,
    onSetDarkMode: (Boolean) -> Unit = {},
    onSaveBackup: (name: String, folder: String) -> Unit,
    onShareBackup: (name: String) -> Unit,
    hasLockedNotes: Boolean = false,
    pendingEncryptedRestoreUri: android.net.Uri? = null,
    isUnlockingEncryptedBackup: Boolean = false,
    encryptedBackupError: String? = null,
    onSaveEncryptedBackup: (name: String, folder: String, password: CharArray) -> Unit = { _, _, _ -> },
    onShareEncryptedBackup: (name: String, password: CharArray) -> Unit = { _, _ -> },
    onUnlockEncryptedRestore: (android.net.Uri, CharArray) -> Unit = { _, _ -> },
    onCancelEncryptedRestore: () -> Unit = {},
    onPickRestoreFile: (android.net.Uri) -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    var isSearchOpen by remember { mutableStateOf(false) }
    var sidebarSearchQuery by remember { mutableStateOf("") }
    var showNewFolderSheet by remember { mutableStateOf(false) }
    var deleteTargetId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Folder?>(null) }
    var menuFolderId by remember { mutableStateOf<String?>(null) }
    var draggedFolderId by remember { mutableStateOf<String?>(null) }
    var dragStartCustomIndex by remember { mutableIntStateOf(-1) }
    var dragTranslationY by remember { mutableFloatStateOf(0f) }
    var dragOrderedCustomFolders by remember { mutableStateOf<List<Folder>?>(null) }
    var pendingOrderedIds by remember { mutableStateOf<List<String>?>(null) }
    var suppressNextRowClick by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var pendingBackupKind by remember { mutableStateOf<String?>(null) } // "save" | "share"
    var showNamePrompt by remember { mutableStateOf(false) }
    var showFolderPrompt by remember { mutableStateOf(false) }
    var showBackupPasswordPrompt by remember { mutableStateOf(false) }
    var suggestedBackupName by remember { mutableStateOf("") }
    var pendingBackupName by remember { mutableStateOf("") }
    var pendingBackupFolder by remember { mutableStateOf(BackupManager.DEFAULT_BACKUP_FOLDER) }
    val searchFocusRequester = remember { FocusRequester() }

    val restoreFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onPickRestoreFile(uri)
        }
    }

    val systemFolders = remember(folders) {
        folders.filter { it.id == "all" || it.id == "notas" }.distinctBy { it.id }
    }
    val customFolders = remember(folders) {
        folders.filter { !it.isSystemRoot && it.id != "all" && it.id != "notas" && it.id != "trash" }
            .distinctBy { it.id }
    }
    val folderCount = customFolders.size

    val displayedCustomFolders = remember(customFolders, dragOrderedCustomFolders, pendingOrderedIds) {
        dragOrderedCustomFolders ?: pendingOrderedIds?.let { ids ->
            val byId = customFolders.associateBy { it.id }
            val ordered = ids.mapNotNull { byId[it] }
            val orderedSet = ordered.map { it.id }.toSet()
            ordered + customFolders.filter { it.id !in orderedSet }
        } ?: customFolders
    }
    val currentSortOrder = remember(displayedCustomFolders) {
        displayedCustomFolders.detectAlphabeticalSortOrder()
    }
    val currentDisplayedCustomFolders by rememberUpdatedState(displayedCustomFolders)
    val currentOnMoveFolder by rememberUpdatedState(onMoveFolder)

    LaunchedEffect(customFolders, pendingOrderedIds) {
        val pending = pendingOrderedIds ?: return@LaunchedEffect
        if (customFolders.map { it.id } == pending) {
            pendingOrderedIds = null
        } else {
            delay(600L)
            pendingOrderedIds = null
        }
    }

    LaunchedEffect(suppressNextRowClick) {
        if (suppressNextRowClick) {
            delay(150L)
            suppressNextRowClick = false
        }
    }

    fun trySwapDraggedFolder() {
        val activeId = draggedFolderId ?: return
        val list = dragOrderedCustomFolders?.toMutableList() ?: return
        val curIdx = list.indexOfFirst { it.id == activeId }
        if (curIdx < 0) return

        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val draggedItem = visibleItems.firstOrNull { it.key == "folder_card_$activeId" } ?: return
        val draggedCenter = draggedItem.offset + dragTranslationY + draggedItem.size / 2f

        if (curIdx < list.lastIndex) {
            val nextId = list[curIdx + 1].id
            val nextItem = visibleItems.firstOrNull { it.key == "folder_card_$nextId" }
            if (nextItem != null && draggedCenter > nextItem.offset + nextItem.size / 2f) {
                val moved = list.removeAt(curIdx)
                list.add(curIdx + 1, moved)
                dragTranslationY -= nextItem.size
                dragOrderedCustomFolders = list
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return
            }
        }
        if (curIdx > 0) {
            val prevId = list[curIdx - 1].id
            val prevItem = visibleItems.firstOrNull { it.key == "folder_card_$prevId" }
            if (prevItem != null && draggedCenter < prevItem.offset + prevItem.size / 2f) {
                val moved = list.removeAt(curIdx)
                list.add(curIdx - 1, moved)
                dragTranslationY += prevItem.size
                dragOrderedCustomFolders = list
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    LaunchedEffect(draggedFolderId) {
        val activeId = draggedFolderId ?: return@LaunchedEffect
        val edgePx = with(density) { 56.dp.toPx() }
        val maxStepPx = with(density) { 10.dp.toPx() }
        while (draggedFolderId == activeId) {
            withFrameNanos { }
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            val draggedItem = visibleItems.firstOrNull { it.key == "folder_card_$activeId" }
            if (draggedItem != null) {
                val viewportStart = listState.layoutInfo.viewportStartOffset.toFloat()
                val viewportEnd = listState.layoutInfo.viewportEndOffset.toFloat()
                val draggedTop = draggedItem.offset + dragTranslationY
                val draggedBottom = draggedTop + draggedItem.size
                val scrollDelta = when {
                    draggedBottom > viewportEnd - edgePx && listState.canScrollForward ->
                        ((draggedBottom - (viewportEnd - edgePx)) / edgePx).coerceIn(0.2f, 1f) * maxStepPx
                    draggedTop < viewportStart + edgePx && listState.canScrollBackward ->
                        -(((viewportStart + edgePx) - draggedTop) / edgePx).coerceIn(0.2f, 1f) * maxStepPx
                    else -> 0f
                }
                if (scrollDelta != 0f) {
                    val consumed = listState.scrollBy(scrollDelta)
                    if (consumed != 0f) {
                        dragTranslationY += consumed
                        trySwapDraggedFolder()
                    }
                }
            }
        }
    }

    LaunchedEffect(draggedFolderId) {
        onFolderDragChange(draggedFolderId != null)
    }

    LaunchedEffect(isDrawerOpen) {
        if (!isDrawerOpen) {
            isSearchOpen = false
            sidebarSearchQuery = ""
            focusManager.clearFocus()
            keyboardController?.hide()
            menuFolderId = null
            draggedFolderId = null
            dragStartCustomIndex = -1
            dragTranslationY = 0f
            dragOrderedCustomFolders = null
            onFolderDragChange(false)
        }
    }

    LaunchedEffect(isSearchOpen, sidebarSearchQuery) {
        if (isSearchOpen) {
            listState.scrollToItem(0)
        }
    }

    BackHandler(enabled = isDrawerOpen && isSearchOpen) {
        isSearchOpen = false
        sidebarSearchQuery = ""
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    Scaffold(
        containerColor = AnoteColors.BgGrouped,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onCloseDrawer)
                        .padding(vertical = 2.dp)
                        .testTag("drawer_header_collapse")
                ) {
                    // Official App Logo (prominent hero badge)
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .shadow(4.dp, CircleShape)
                            .clip(CircleShape)
                            .background(Color(0xFF08203E))
                            .border(1.5.dp, AnoteColors.Amber, CircleShape)
                            .testTag("header_brand_logo"),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.official_header_logo),
                            contentDescription = stringResource(R.string.app_logo_desc),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("header_brand_tagline")
                    ) {
                        val titlePrefix = stringResource(R.string.header_brand_title_prefix)
                        val titleAccent = stringResource(R.string.header_brand_title_accent)
                        val textMeasurer = rememberTextMeasurer()
                        val titleText = remember(titlePrefix, titleAccent) {
                            buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        color = AnoteColors.TextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                ) {
                                    append(titlePrefix)
                                }
                                withStyle(
                                    SpanStyle(
                                        color = AnoteColors.AmberDark,
                                        fontWeight = FontWeight.Bold
                                    )
                                ) {
                                    append(titleAccent)
                                }
                            }
                        }
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val maxWidthPx = with(density) {
                                (maxWidth - 2.dp).coerceAtLeast(0.dp).toPx()
                            }.toInt()
                            val (fittedFontSizeSp, fitsSingleLine) = remember(
                                titleText,
                                maxWidthPx,
                                density.fontScale,
                                density.density,
                                textMeasurer
                            ) {
                                val candidates = listOf(24f, 22f, 21f, 20f, 19f, 18f, 17f, 16f, 15f, 14f, 13f, 12f)
                                val matchingSize = candidates.firstOrNull { sizeSp ->
                                    val measured = textMeasurer.measure(
                                        text = titleText,
                                        style = TextStyle(
                                            fontSize = sizeSp.sp,
                                            lineHeight = (sizeSp + 3f).sp,
                                            letterSpacing = if (sizeSp >= 20f) (-0.4).sp else (-0.2).sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip
                                    )
                                    measured.size.width <= maxWidthPx
                                }
                                if (matchingSize != null) {
                                    matchingSize to true
                                } else {
                                    12f to false
                                }
                            }
                            Text(
                                text = titleText,
                                fontSize = fittedFontSizeSp.sp,
                                lineHeight = (fittedFontSizeSp + 3f).sp,
                                letterSpacing = if (fittedFontSizeSp >= 20f) (-0.4).sp else (-0.2).sp,
                                maxLines = if (fitsSingleLine) 1 else 2,
                                softWrap = !fitsSingleLine,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.header_brand_subtitle),
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Normal,
                            color = AnoteColors.TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(2.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSearchOpen) AnoteColors.Amber.copy(alpha = 0.22f)
                                else Color.Transparent
                            )
                            .clickable {
                                if (isSearchOpen) {
                                    isSearchOpen = false
                                    sidebarSearchQuery = ""
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                } else {
                                    isSearchOpen = true
                                }
                            }
                            .testTag("folders_search_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.open_search),
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 40.dp, height = 48.dp)
                            .clip(CircleShape)
                            .clickable { showSettings = true }
                            .testTag("folders_settings_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.open_settings),
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(27.dp)
                        )
                    }
                    Box(
                        modifier = Modifier.size(width = 40.dp, height = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .clickable { onSelectFolder("trash") }
                                .testTag("folders_trash_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = if (trashCount > 0) {
                                    "${stringResource(R.string.open_trash)} ($trashCount)"
                                } else {
                                    stringResource(R.string.open_trash)
                                },
                                tint = AnoteColors.AmberDark,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        if (trashCount > 0) {
                            val badgeText = if (trashCount > 99) "99+" else trashCount.toString()
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 4.dp, end = 0.dp)
                                    .widthIn(min = 18.dp)
                                    .height(18.dp)
                                    .shadow(2.dp, CircleShape)
                                    .border(1.5.dp, AnoteColors.BgGrouped, CircleShape)
                                    .background(AnoteColors.RedDelete, CircleShape)
                                    .padding(horizontal = if (badgeText.length > 1) 5.dp else 0.dp)
                                    .testTag("folders_trash_count_badge"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = badgeText,
                                    color = Color.White,
                                    style = TextStyle(
                                        fontSize = 10.sp,
                                        lineHeight = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoteColors.BgToolbar.copy(alpha = 0.95f))
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = AnoteColors.Divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable { showNewFolderSheet = true }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .testTag("new_folder_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(AnoteColors.AmberDark),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Nova pasta",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AnoteColors.AmberDark
                                    )
                                ) {
                                    append(folderCount.toString())
                                }
                                withStyle(
                                    SpanStyle(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Normal,
                                        color = AnoteColors.TextSecondary
                                    )
                                ) {
                                    append(if (folderCount == 1) " pasta" else " pastas")
                                }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("folders_count_label")
                        )
                    }

                    IconButton(
                        onClick = onNewNote,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("folders_new_note_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EditNote,
                            contentDescription = "Nova nota",
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isSearchOpen) {
                LaunchedEffect(isSearchOpen) {
                    withFrameNanos { }
                    runCatching { searchFocusRequester.requestFocus() }
                    keyboardController?.show()
                }
                val searchRowInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AnoteColors.BgSearch)
                            .clickable(
                                interactionSource = searchRowInteraction,
                                indication = null
                            ) {
                                runCatching { searchFocusRequester.requestFocus() }
                                keyboardController?.show()
                            }
                            .padding(start = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = AnoteColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (sidebarSearchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.search_all_notes_placeholder),
                                    fontSize = 15.sp,
                                    color = AnoteColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = sidebarSearchQuery,
                                onValueChange = { sidebarSearchQuery = it },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { keyboardController?.hide() }
                                ),
                                textStyle = TextStyle(fontSize = 15.sp, color = AnoteColors.TextPrimary),
                                cursorBrush = SolidColor(AnoteColors.AmberDark),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester)
                                    .testTag("folders_search_input")
                            )
                        }
                        if (sidebarSearchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        sidebarSearchQuery = ""
                                        runCatching { searchFocusRequester.requestFocus() }
                                        keyboardController?.show()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(AnoteColors.TextSecondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Limpar busca",
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            isSearchOpen = false
                            sidebarSearchQuery = ""
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                    ) {
                        Text("Cancelar", color = AnoteColors.AmberDark, fontSize = 15.sp)
                    }
                }
            }

            val allCardFolders = remember(systemFolders, displayedCustomFolders) {
                (systemFolders + displayedCustomFolders).distinctBy { it.id }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (!isSearchOpen || sidebarSearchQuery.isBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                val horizontalInset = 16.dp.toPx()
                                val visibleItems = listState.layoutInfo.visibleItemsInfo
                                var firstRow: LazyListItemInfo? = null
                                var lastRow: LazyListItemInfo? = null
                                for (i in visibleItems.indices) {
                                    val item = visibleItems[i]
                                    if ((item.key as? String)?.startsWith("folder_card_") == true) {
                                        if (firstRow == null) firstRow = item
                                        lastRow = item
                                    }
                                }
                                if (firstRow != null && lastRow != null) {
                                    val topClip = firstRow.offset.toFloat().coerceIn(0f, size.height)
                                    val bottomClip = (lastRow.offset + lastRow.size).toFloat().coerceIn(topClip, size.height)
                                    if (bottomClip > topClip) {
                                        clipRect(
                                            left = horizontalInset,
                                            top = topClip,
                                            right = (size.width - horizontalInset).coerceAtLeast(horizontalInset),
                                            bottom = bottomClip
                                        ) {
                                            this@drawWithContent.drawContent()
                                        }
                                    }
                                }
                            }
                    ) {
                        AppWatermark(
                            modifier = Modifier
                                .align(BiasAlignment(0f, 0.22f))
                                .graphicsLayer(),
                            size = 240.dp,
                            markOpacity = 0.62f,
                            taglineOpacity = 0.88f
                        )
                    }
                }

                val imeExtraBottomPadding = if (isSearchOpen) {
                    (WindowInsets.ime.asPaddingValues().calculateBottomPadding() -
                        innerPadding.calculateBottomPadding()).coerceAtLeast(0.dp)
                } else {
                    0.dp
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = imeExtraBottomPadding),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .testTag("folders_lazy_list")
                ) {

                if (isSearchOpen && sidebarSearchQuery.isNotBlank()) {
                    val folderResults = getFolderSearchResults(sidebarSearchQuery)
                    val searchResults = getSearchResults(sidebarSearchQuery)

                    if (folderResults.isNotEmpty()) {
                        item(key = "sidebar_search_folders_header") {
                            Text(
                                text = "PASTAS (${folderResults.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp)
                            )
                        }
                        itemsIndexed(
                            items = folderResults,
                            key = { _, folder -> "sidebar_search_folder_${folder.id}" }
                        ) { idx, folder ->
                            val isFirst = idx == 0
                            val isLast = idx == folderResults.lastIndex
                            val isSys = folder.id == "all" || folder.id == "notas"
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .folderCardRowChrome(
                                            isFirst = isFirst,
                                            isLast = isLast,
                                            borderColor = AnoteColors.Divider,
                                            backgroundColor = AnoteColors.BgCard
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectFolder(folder.id) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                            .testTag("sidebar_search_folder_${folder.id}"),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FolderIconBadge(
                                            iconSpec = folder.icon,
                                            size = 32.dp,
                                            defaultColor = AnoteColors.BrandGreen,
                                            filled = isSys
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = folder.name,
                                            fontSize = 16.sp,
                                            color = FolderIconCatalog.resolveNameColor(
                                                iconSpec = folder.icon,
                                                isDark = AnoteColors.isDark,
                                                fallback = AnoteColors.TextPrimary
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = getFolderNoteCount(folder.id).toString(),
                                            fontSize = 15.sp,
                                            color = AnoteColors.TextSecondary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = AnoteColors.TextTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (!isLast) {
                                        HorizontalDivider(
                                            color = AnoteColors.Divider,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                }
                                if (isLast) {
                                    Spacer(modifier = Modifier.height(14.dp))
                                }
                            }
                        }
                    }

                    if (searchResults.isNotEmpty()) {
                        item(key = "sidebar_search_notes_header") {
                            Text(
                                text = "NOTAS (${searchResults.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp)
                            )
                        }
                    }

                    if (searchResults.isEmpty() && folderResults.isEmpty()) {
                        item(key = "sidebar_search_empty") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AnoteColors.BgCard,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, AnoteColors.Divider, RoundedCornerShape(12.dp))
                            ) {
                                Text(
                                    text = "Nenhuma pasta ou nota encontrada para \"${sidebarSearchQuery.trim()}\"",
                                    fontSize = 15.sp,
                                    color = AnoteColors.TextSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 28.dp, horizontal = 16.dp)
                                )
                            }
                        }
                    } else if (searchResults.isNotEmpty()) {
                        itemsIndexed(
                            items = searchResults,
                            key = { _, note -> "sidebar_search_note_${note.id}" }
                        ) { idx, note ->
                            val isFirst = idx == 0
                            val isLast = idx == searchResults.lastIndex
                            val folderName = folders.firstOrNull { it.id == note.folderId }?.name ?: "Notas"
                            val timeLabel = NotesViewModel.formatTime(note.updatedAt, note.timeFormatted)
                            val preview = if (note.isLockedClosed) {
                                "Nota Bloqueada"
                            } else {
                                note.body.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                                    ?: note.checklist?.firstOrNull()?.text
                                    ?: "Nenhum texto adicional"
                            }

                            Column(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .folderCardRowChrome(
                                            isFirst = isFirst,
                                            isLast = isLast,
                                            borderColor = AnoteColors.Divider,
                                            backgroundColor = AnoteColors.BgCard
                                        )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenNote(note) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (note.isPinned) {
                                                Icon(
                                                    imageVector = Icons.Filled.PushPin,
                                                    contentDescription = null,
                                                    tint = AnoteColors.OrangePin,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                            }
                                            if (note.isLockedClosed) {
                                                Icon(
                                                    imageVector = Icons.Filled.Lock,
                                                    contentDescription = null,
                                                    tint = AnoteColors.AmberDark,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                            }
                                            Text(
                                                text = note.displayListTitle(),
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AnoteColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "$timeLabel  ·  ",
                                                fontSize = 13.sp,
                                                color = AnoteColors.TextSecondary
                                            )
                                            Text(
                                                text = preview,
                                                fontSize = 13.sp,
                                                color = AnoteColors.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val isSysFolder = note.folderId == "all" || note.folderId == "notas"
                                            val folderIcon = folders.firstOrNull { it.id == note.folderId }?.icon
                                            FolderIconBadge(
                                                iconSpec = folderIcon,
                                                size = 18.dp,
                                                defaultColor = AnoteColors.BrandGreen,
                                                filled = isSysFolder
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = folderName,
                                                fontSize = 12.sp,
                                                color = AnoteColors.TextSecondary
                                            )
                                        }
                                    }
                                    if (!isLast) {
                                        HorizontalDivider(
                                            color = AnoteColors.Divider,
                                            modifier = Modifier.padding(start = 16.dp)
                                        )
                                    }
                                }
                                if (isLast) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }
                        }
                    } else {
                        item(key = "sidebar_search_bottom_spacer") {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                } else {

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, top = 4.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "NESTE PHONE",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AnoteColors.TextSecondary,
                            letterSpacing = 0.8.sp
                        )
                        if (folderCount >= 2 && onSortFolders != null) {
                            val isCustomOrder = currentSortOrder == FolderSortOrder.CUSTOM
                            val isDescending = currentSortOrder == FolderSortOrder.DESC
                            val sortLabel = when (currentSortOrder) {
                                FolderSortOrder.ASC -> "A–Z"
                                FolderSortOrder.DESC -> "Z–A"
                                FolderSortOrder.CUSTOM -> "Restaurar A–Z"
                            }
                            val sortDesc = when (currentSortOrder) {
                                FolderSortOrder.ASC -> "Ordenar pastas de Z a A"
                                FolderSortOrder.DESC -> "Ordenar pastas de A a Z"
                                FolderSortOrder.CUSTOM -> "Restaurar ordem alfabética das pastas"
                            }
                            val pillBg by animateColorAsState(
                                targetValue = when {
                                    isCustomOrder -> AnoteColors.AmberDark.copy(alpha = 0.16f)
                                    isDescending -> AnoteColors.AmberDark.copy(alpha = 0.12f)
                                    else -> AnoteColors.BgCard.copy(alpha = 0.72f)
                                },
                                animationSpec = tween(160),
                                label = "folderSortBg"
                            )
                            val pillBorder by animateColorAsState(
                                targetValue = when {
                                    isCustomOrder -> AnoteColors.AmberDark.copy(alpha = 0.55f)
                                    isDescending -> AnoteColors.AmberDark.copy(alpha = 0.42f)
                                    else -> AnoteColors.Divider
                                },
                                animationSpec = tween(160),
                                label = "folderSortBorder"
                            )
                            val contentTint by animateColorAsState(
                                targetValue = if (isCustomOrder || isDescending) {
                                    AnoteColors.AmberDark
                                } else {
                                    AnoteColors.TextSecondary
                                },
                                animationSpec = tween(160),
                                label = "folderSortTint"
                            )
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(pillBg)
                                    .border(1.dp, pillBorder, RoundedCornerShape(16.dp))
                                    .clickable(enabled = draggedFolderId == null) {
                                        val targetAscending = currentSortOrder != FolderSortOrder.ASC
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        pendingOrderedIds = displayedCustomFolders
                                            .sortedAlphabeticallyPtBr(targetAscending)
                                            .map { it.id }
                                        onSortFolders(targetAscending)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("folders_sort_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = sortDesc,
                                        tint = if (currentSortOrder == FolderSortOrder.ASC) AnoteColors.AmberDark else contentTint,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = sortLabel,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = contentTint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Virtualized folder rows inside one visual rounded card (system folders in gold, custom folders with 3-dots menu & hold-to-drag reorder)
                itemsIndexed(
                    items = allCardFolders,
                    key = { _, folder -> "folder_card_${folder.id}" },
                    contentType = { _, folder ->
                        if (folder.id == "all" || folder.id == "notas") "system_folder" else "custom_folder"
                    }
                ) { index, folder ->
                    val isFirst = index == 0
                    val isLast = index == allCardFolders.lastIndex
                    val isSystem = folder.id == "all" || folder.id == "notas"
                    val count = getFolderNoteCount(folder.id)

                    if (isSystem) {
                        val isActive = activeFolderId == folder.id
                        val rowBg = if (isActive) {
                            AnoteColors.BgSelection.copy(alpha = 0.88f)
                        } else {
                            AnoteColors.BgCard.copy(alpha = 0.78f)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .folderCardRowChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    borderColor = AnoteColors.Divider,
                                    backgroundColor = rowBg
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = draggedFolderId == null) { onSelectFolder(folder.id) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp)
                                    .testTag("folder_row_${folder.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppleFolderIcon(
                                        modifier = Modifier.size(28.dp),
                                        filled = true
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))

                                Text(
                                    text = folder.name,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = AnoteColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                Text(
                                    text = count.toString(),
                                    fontSize = 17.sp,
                                    color = AnoteColors.TextSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = AnoteColors.TextTertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (!isLast) {
                                HorizontalDivider(
                                    color = AnoteColors.Divider,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    } else {
                        val isDragged = draggedFolderId == folder.id
                        val isActive = activeFolderId == folder.id
                        val rowBg = when {
                            isDragged -> AnoteColors.BgSelection
                            isActive -> AnoteColors.BgFolderActiveCustom.copy(alpha = 0.88f)
                            else -> AnoteColors.BgCard.copy(alpha = 0.78f)
                        }
                        val rowBorderColor = if (isDragged) AnoteColors.AmberDark else AnoteColors.Divider
                        val dragScale by animateFloatAsState(
                            targetValue = if (isDragged) 1.02f else 1f,
                            animationSpec = tween(durationMillis = 120),
                            label = "folderDragScale"
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragged) 10f else 0f)
                                .graphicsLayer {
                                    if (isDragged) {
                                        translationY = dragTranslationY
                                        shadowElevation = 10.dp.toPx()
                                    }
                                    scaleX = dragScale
                                    scaleY = dragScale
                                }
                                .folderCardRowChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    borderColor = rowBorderColor,
                                    backgroundColor = rowBg
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("folder_row_${folder.id}")
                                    .pointerInput(folder.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                val snapshot = currentDisplayedCustomFolders
                                                val startIdx = snapshot.indexOfFirst { it.id == folder.id }
                                                if (startIdx >= 0) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    menuFolderId = null
                                                    suppressNextRowClick = true
                                                    draggedFolderId = folder.id
                                                    dragStartCustomIndex = startIdx
                                                    dragTranslationY = 0f
                                                    dragOrderedCustomFolders = snapshot
                                                }
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                if (draggedFolderId == folder.id) {
                                                    dragTranslationY += dragAmount.y
                                                    trySwapDraggedFolder()
                                                }
                                            },
                                            onDragEnd = {
                                                if (draggedFolderId == folder.id) {
                                                    val finalList = dragOrderedCustomFolders
                                                    val startIdx = dragStartCustomIndex
                                                    val finalIdx = finalList?.indexOfFirst { it.id == folder.id } ?: -1
                                                    draggedFolderId = null
                                                    dragStartCustomIndex = -1
                                                    dragTranslationY = 0f
                                                    dragOrderedCustomFolders = null
                                                    if (finalList != null && startIdx >= 0 && finalIdx >= 0 && finalIdx != startIdx) {
                                                        pendingOrderedIds = finalList.map { it.id }
                                                        currentOnMoveFolder(startIdx, finalIdx)
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                if (draggedFolderId == folder.id) {
                                                    val finalList = dragOrderedCustomFolders
                                                    val startIdx = dragStartCustomIndex
                                                    val finalIdx = finalList?.indexOfFirst { it.id == folder.id } ?: -1
                                                    draggedFolderId = null
                                                    dragStartCustomIndex = -1
                                                    dragTranslationY = 0f
                                                    dragOrderedCustomFolders = null
                                                    if (finalList != null && startIdx >= 0 && finalIdx >= 0 && finalIdx != startIdx) {
                                                        pendingOrderedIds = finalList.map { it.id }
                                                        currentOnMoveFolder(startIdx, finalIdx)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    .clickable {
                                        if (!suppressNextRowClick && draggedFolderId == null) {
                                            onSelectFolder(folder.id)
                                        }
                                    }
                                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FolderIconBadge(
                                    iconSpec = folder.icon,
                                    size = 36.dp,
                                    defaultColor = AnoteColors.BrandGreen,
                                    filled = false
                                )
                                Spacer(modifier = Modifier.width(12.dp))

                                Text(
                                    text = folder.name,
                                    fontSize = 17.sp,
                                    color = FolderIconCatalog.resolveNameColor(
                                        iconSpec = folder.icon,
                                        isDark = AnoteColors.isDark,
                                        fallback = AnoteColors.TextPrimary
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                Text(
                                    text = count.toString(),
                                    fontSize = 16.sp,
                                    color = AnoteColors.TextSecondary,
                                    modifier = Modifier.padding(end = 2.dp)
                                )
                                Box {
                                    IconButton(
                                        onClick = { menuFolderId = folder.id },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("folder_more_button_${folder.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.MoreVert,
                                            contentDescription = "Opções da pasta ${folder.name}",
                                            tint = AnoteColors.TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuFolderId == folder.id,
                                        onDismissRequest = { menuFolderId = null },
                                        containerColor = AnoteColors.BgCard,
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Renomear pasta",
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = AnoteColors.TextPrimary
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = null,
                                                    tint = AnoteColors.TextPrimary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            },
                                            onClick = {
                                                menuFolderId = null
                                                renameTarget = folder
                                            },
                                            modifier = Modifier.testTag("folder_menu_rename_${folder.id}")
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Excluir pasta",
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = AnoteColors.RedDelete
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                    tint = AnoteColors.RedDelete,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            },
                                            onClick = {
                                                menuFolderId = null
                                                deleteTargetId = folder.id
                                            },
                                            modifier = Modifier.testTag("folder_menu_delete_${folder.id}")
                                        )
                                    }
                                }
                            }
                            if (!isLast && !isDragged) {
                                HorizontalDivider(
                                    color = AnoteColors.Divider,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }

                // Trash entry (when trashCount > 0)
                if (trashCount > 0) {
                    item(key = "trash_entry") {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AnoteColors.BgCard,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, AnoteColors.Divider, RoundedCornerShape(12.dp))
                                .clickable { onSelectFolder("trash") }
                                .testTag("trash_folder_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = AnoteColors.TextSecondary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Apagadas",
                                    fontSize = 17.sp,
                                    color = AnoteColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = trashCount.toString(),
                                    fontSize = 17.sp,
                                    color = AnoteColors.TextSecondary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = AnoteColors.TextTertiary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }

                // Smooth interactive vertical scrollbar (zero recomposition/relayout during scroll)
                FoldersVerticalScrollbar(
                    listState = listState,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }

    // New Folder Modal Sheet (with adaptive icon gallery)
    if (showNewFolderSheet) {
        FolderEditorSheet(
            title = "Nova Pasta",
            initialName = "",
            initialIcon = null,
            nameInputTestTag = "new_folder_input",
            saveButtonTestTag = "new_folder_save_button",
            onDismiss = { showNewFolderSheet = false },
            onSave = { name, iconSpec ->
                if (onCreateFolderWithIcon != null) {
                    onCreateFolderWithIcon(name, iconSpec)
                } else {
                    onCreateFolder(name)
                }
                showNewFolderSheet = false
            }
        )
    }

    // Delete Folder Confirm
    deleteTargetId?.let { targetId ->
        AppleConfirmDialog(
            title = "Apagar pasta?",
            message = "Tem certeza que deseja apagar esta pasta e todas as suas notas?",
            confirmText = "Apagar",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                onDeleteFolder(targetId)
                deleteTargetId = null
            },
            onCancel = { deleteTargetId = null }
        )
    }

    // Rename & Customize Folder Sheet (keeps "Renomear pasta" title for familiarity & tests)
    renameTarget?.let { target ->
        FolderEditorSheet(
            title = "Renomear pasta",
            initialName = target.name,
            initialIcon = target.icon,
            nameInputTestTag = "edit_folder_input",
            saveButtonTestTag = "edit_folder_save_button",
            onDismiss = { renameTarget = null },
            onSave = { newName, iconSpec ->
                val trimmed = newName.trim()
                if (trimmed.isNotEmpty()) {
                    if (onUpdateFolder != null) {
                        onUpdateFolder(target.id, trimmed, iconSpec)
                    } else {
                        onRenameFolder(target.id, trimmed)
                    }
                }
                renameTarget = null
            }
        )
    }

    // Settings Sheet (Catraca)
    if (showSettings) {
        SettingsSheet(
            isDarkMode = isDarkMode,
            onDismiss = { showSettings = false },
            onSelectDarkMode = onSetDarkMode,
            onOpenBackup = {
                showSettings = false
                showBackupSheet = true
            }
        )
    }

    // Backup Action Sheet
    if (showBackupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBackupSheet = false },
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
                    text = "Salve uma cópia das suas pastas e notas",
                    fontSize = 13.sp,
                    color = AnoteColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnoteColors.BgCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clickable {
                                    pendingBackupKind = "save"
                                    suggestedBackupName = BackupManager.suggestBackupName()
                                    showBackupSheet = false
                                    showNamePrompt = true
                                }
                                .testTag("backup_save_device"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Salvar no aparelho", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = AnoteColors.AmberDark)
                        }
                        HorizontalDivider(color = AnoteColors.Divider)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clickable {
                                    pendingBackupKind = "share"
                                    suggestedBackupName = BackupManager.suggestBackupName()
                                    showBackupSheet = false
                                    showNamePrompt = true
                                }
                                .testTag("backup_share"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Compartilhar backup…", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = AnoteColors.AmberDark)
                        }
                        HorizontalDivider(color = AnoteColors.Divider)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .clickable {
                                    showBackupSheet = false
                                    restoreFileLauncher.launch(arrayOf("application/json", "*/*"))
                                }
                                .testTag("backup_restore"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Restaurar backup…", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = AnoteColors.AmberDark)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnoteColors.BgCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clickable { showBackupSheet = false }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Cancelar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AnoteColors.AmberDark)
                    }
                }
            }
        }
    }

    if (showNamePrompt) {
        ApplePromptDialog(
            title = "Nome do backup",
            placeholder = "Nome do arquivo",
            initialValue = suggestedBackupName,
            confirmText = "Continuar",
            cancelText = "Cancelar",
            onConfirm = { name ->
                showNamePrompt = false
                pendingBackupName = name
                if (pendingBackupKind == "save") {
                    showFolderPrompt = true
                } else if (hasLockedNotes) {
                    showBackupPasswordPrompt = true
                } else {
                    onShareBackup(name)
                }
            },
            onCancel = { showNamePrompt = false }
        )
    }

    if (showFolderPrompt) {
        ApplePromptDialog(
            title = "Pasta em Documentos",
            placeholder = "Nome da pasta",
            initialValue = BackupManager.DEFAULT_BACKUP_FOLDER,
            confirmText = if (hasLockedNotes) "Continuar" else "Salvar",
            cancelText = "Voltar",
            onConfirm = { folder ->
                showFolderPrompt = false
                pendingBackupFolder = folder
                if (hasLockedNotes) {
                    showBackupPasswordPrompt = true
                } else {
                    onSaveBackup(pendingBackupName, folder)
                }
            },
            onCancel = {
                showFolderPrompt = false
                showNamePrompt = true
            }
        )
    }

    if (showBackupPasswordPrompt) {
        ApplePasswordConfirmDialog(
            title = "Senha do backup",
            subtitle = "Como existem notas protegidas, defina uma senha para criptografar o backup inteiro.",
            confirmText = if (pendingBackupKind == "save") "Salvar" else "Compartilhar",
            cancelText = "Cancelar",
            onConfirm = { pwd ->
                showBackupPasswordPrompt = false
                val chars = pwd.toCharArray()
                if (pendingBackupKind == "save") {
                    onSaveEncryptedBackup(pendingBackupName, pendingBackupFolder, chars)
                } else {
                    onShareEncryptedBackup(pendingBackupName, chars)
                }
            },
            onCancel = { showBackupPasswordPrompt = false }
        )
    }

    if (pendingEncryptedRestoreUri != null) {
        ApplePromptDialog(
            title = "Backup criptografado",
            subtitle = "Digite a senha usada ao criar este backup para restaurá-lo.",
            placeholder = "Senha do backup",
            confirmText = "Abrir",
            cancelText = "Cancelar",
            isPassword = true,
            isLoading = isUnlockingEncryptedBackup,
            errorMessage = encryptedBackupError,
            onConfirm = { pwd ->
                onUnlockEncryptedRestore(pendingEncryptedRestoreUri, pwd.toCharArray())
            },
            onCancel = onCancelEncryptedRestore
        )
    }

    if (pendingRestore != null) {
        AppleConfirmDialog(
            title = "Restaurar backup?",
            message = "${pendingRestore.notes.size} nota(s) e ${pendingRestore.folders.size} pasta(s) serão somadas às atuais, sem duplicar nem apagar nada.",
            confirmText = "Restaurar",
            cancelText = "Cancelar",
            onConfirm = onConfirmRestore,
            onCancel = onCancelRestore
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    isDarkMode: Boolean,
    onDismiss: () -> Unit,
    onSelectDarkMode: (Boolean) -> Unit,
    onOpenBackup: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AnoteColors.BgGrouped,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoteColors.BgCard)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Spacer(modifier = Modifier.width(48.dp))
                Text(
                    text = stringResource(R.string.settings_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AnoteColors.TextPrimary
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("settings_done_button")
                ) {
                    Text(
                        text = stringResource(R.string.done),
                        color = AnoteColors.AmberDark,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            HorizontalDivider(color = AnoteColors.Divider)

            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Day / Night Mode Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnoteColors.BgCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(12.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Aparência",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AnoteColors.TextSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(AnoteColors.BgGrouped)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val dayActive = !isDarkMode
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (dayActive) AnoteColors.AmberDark else Color.Transparent)
                                    .testTag("settings_theme_day_button")
                                    .clickable { onSelectDarkMode(false) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LightMode,
                                    contentDescription = "Modo Dia",
                                    tint = if (dayActive) Color.White else AnoteColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Modo Dia",
                                    fontSize = 15.sp,
                                    fontWeight = if (dayActive) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (dayActive) Color.White else AnoteColors.TextPrimary
                                )
                            }

                            val nightActive = isDarkMode
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (nightActive) AnoteColors.AmberDark else Color.Transparent)
                                    .testTag("settings_theme_night_button")
                                    .clickable { onSelectDarkMode(true) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DarkMode,
                                    contentDescription = "Modo Noite",
                                    tint = if (nightActive) Color.White else AnoteColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Modo Noite",
                                    fontSize = 15.sp,
                                    fontWeight = if (nightActive) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (nightActive) Color.White else AnoteColors.TextPrimary
                                )
                            }
                        }
                    }
                }

                // Backup & preferences card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnoteColors.BgCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(12.dp))
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_backup_row")
                                .clickable { onOpenBackup() }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Backup das pastas", fontSize = 17.sp, color = AnoteColors.TextPrimary)
                                Text(
                                    "Salvar no aparelho, compartilhar ou restaurar",
                                    fontSize = 12.sp,
                                    color = AnoteColors.TextSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = AnoteColors.TextTertiary
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ScrollbarMetrics(
    val thumbHeightPx: Float,
    val thumbTopPx: Float,
    val maxScrollPx: Float,
    val usableTrackPx: Float
)

private fun computeScrollbarMetrics(
    listState: LazyListState,
    trackHeightPx: Float,
    itemSizes: MutableMap<Int, Int>,
    minThumbPx: Float
): ScrollbarMetrics? {
    val layoutInfo = listState.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    if (totalItems <= 0 || visibleItems.isEmpty() || trackHeightPx <= 0f) return null

    var visibleSum = 0
    for (i in visibleItems.indices) {
        val item = visibleItems[i]
        itemSizes[item.index] = item.size
        visibleSum += item.size
    }
    val avgSize = (visibleSum.toFloat() / visibleItems.size.toFloat()).coerceAtLeast(1f)
    val spacing = layoutInfo.mainAxisItemSpacing.toFloat()

    var totalContentHeight = layoutInfo.beforeContentPadding.toFloat() + layoutInfo.afterContentPadding.toFloat()
    for (idx in 0 until totalItems) {
        totalContentHeight += (itemSizes[idx]?.toFloat() ?: avgSize)
    }
    if (totalItems > 1 && spacing > 0f) {
        totalContentHeight += spacing * (totalItems - 1)
    }

    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset)
        .toFloat()
        .coerceAtLeast(1f)
    val maxScrollPx = (totalContentHeight - viewportHeight).coerceAtLeast(1f)

    val firstVisible = visibleItems.first()
    var scrolledBeforeFirst = layoutInfo.beforeContentPadding.toFloat()
    for (idx in 0 until firstVisible.index) {
        scrolledBeforeFirst += (itemSizes[idx]?.toFloat() ?: avgSize) + spacing
    }
    val currentScrollPx = (scrolledBeforeFirst - firstVisible.offset + layoutInfo.viewportStartOffset)
        .coerceIn(0f, maxScrollPx)

    val rawThumbFraction = (viewportHeight / totalContentHeight).coerceIn(0.14f, 0.85f)
    val thumbHeightPx = (trackHeightPx * rawThumbFraction)
        .coerceIn(minThumbPx.coerceAtMost(trackHeightPx), trackHeightPx)
    val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val progress = when {
        !listState.canScrollBackward -> 0f
        !listState.canScrollForward -> 1f
        else -> (currentScrollPx / maxScrollPx).coerceIn(0f, 1f)
    }
    val thumbTopPx = usableTrackPx * progress

    return ScrollbarMetrics(
        thumbHeightPx = thumbHeightPx,
        thumbTopPx = thumbTopPx,
        maxScrollPx = maxScrollPx,
        usableTrackPx = usableTrackPx
    )
}

@Composable
private fun FoldersVerticalScrollbar(
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val canScroll by remember(listState) {
        derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
    }
    if (!canScroll) return

    val scope = rememberCoroutineScope()
    val itemSizes = remember(listState) { HashMap<Int, Int>() }
    var isDragging by remember { mutableStateOf(false) }
    val isActivelyScrolling by remember(listState) {
        derivedStateOf { listState.isScrollInProgress }
    }
    val isEngaged = isDragging || isActivelyScrolling

    val thumbWidthDpState = animateFloatAsState(
        targetValue = when {
            isDragging -> 7f
            isActivelyScrolling -> 5.5f
            else -> 4f
        },
        animationSpec = tween(durationMillis = 150),
        label = "scrollbarThumbWidth"
    )
    val thumbColorState = animateColorAsState(
        targetValue = when {
            isDragging -> AnoteColors.AmberDark.copy(alpha = 0.88f)
            isEngaged -> AnoteColors.TextSecondary.copy(alpha = 0.65f)
            else -> AnoteColors.TextSecondary.copy(alpha = 0.36f)
        },
        animationSpec = tween(durationMillis = 150),
        label = "scrollbarThumbColor"
    )

    val density = LocalDensity.current
    val minThumbPx = remember(density) { with(density) { 28.dp.toPx() } }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(24.dp)
            .padding(vertical = 8.dp)
            .testTag("folders_scrollbar")
            .pointerInput(listState, minThumbPx) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isDragging = true
                    var totalMoved = 0f
                    val dragChannel = Channel<Float>(Channel.UNLIMITED)
                    val scrollJob = scope.launch {
                        listState.scroll(MutatePriority.UserInput) {
                            for (first in dragChannel) {
                                var batch = first
                                while (true) {
                                    val next = dragChannel.tryReceive().getOrNull() ?: break
                                    batch += next
                                }
                                if (batch != 0f) {
                                    scrollBy(batch)
                                }
                            }
                        }
                    }

                    try {
                        val completed = drag(down.id) { change ->
                            val dy = change.positionChange().y
                            if (dy != 0f) {
                                change.consume()
                                totalMoved += abs(dy)
                                val metrics = computeScrollbarMetrics(
                                    listState = listState,
                                    trackHeightPx = size.height.toFloat(),
                                    itemSizes = itemSizes,
                                    minThumbPx = minThumbPx
                                )
                                if (metrics != null) {
                                    val scrollDelta = (dy / metrics.usableTrackPx) * metrics.maxScrollPx
                                    dragChannel.trySend(scrollDelta)
                                }
                            }
                        }
                        dragChannel.close()
                        if (completed && totalMoved < touchSlop) {
                            val metrics = computeScrollbarMetrics(
                                listState = listState,
                                trackHeightPx = size.height.toFloat(),
                                itemSizes = itemSizes,
                                minThumbPx = minThumbPx
                            )
                            if (metrics != null) {
                                val tapY = down.position.y
                                val isOutsideThumb = tapY < metrics.thumbTopPx ||
                                    tapY > metrics.thumbTopPx + metrics.thumbHeightPx
                                if (isOutsideThumb) {
                                    val targetTop = (tapY - metrics.thumbHeightPx / 2f)
                                        .coerceIn(0f, metrics.usableTrackPx)
                                    val delta = ((targetTop - metrics.thumbTopPx) / metrics.usableTrackPx) *
                                        metrics.maxScrollPx
                                    scope.launch {
                                        scrollJob.join()
                                        listState.animateScrollBy(delta)
                                    }
                                }
                            }
                        }
                    } finally {
                        dragChannel.close()
                        isDragging = false
                    }
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("folders_scrollbar_thumb")
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val metrics = computeScrollbarMetrics(
                listState = listState,
                trackHeightPx = size.height,
                itemSizes = itemSizes,
                minThumbPx = minThumbPx
            ) ?: return@Canvas
            if (metrics.thumbHeightPx <= 0f) return@Canvas

            val widthPx = thumbWidthDpState.value.dp.toPx()
            val rightInsetPx = 4.dp.toPx()
            val leftPx = (size.width - widthPx - rightInsetPx).coerceAtLeast(0f)
            val cornerPx = widthPx / 2f

            drawRoundRect(
                color = thumbColorState.value,
                topLeft = Offset(leftPx, metrics.thumbTopPx),
                size = Size(widthPx, metrics.thumbHeightPx),
                cornerRadius = CornerRadius(cornerPx, cornerPx)
            )
        }
    }
}

private fun Modifier.folderCardRowChrome(
    isFirst: Boolean,
    isLast: Boolean,
    borderColor: Color,
    backgroundColor: Color
): Modifier {
    val radius = 12.dp
    val baseModifier = if (isFirst || isLast) {
        this.clip(
            RoundedCornerShape(
                topStart = if (isFirst) radius else 0.dp,
                topEnd = if (isFirst) radius else 0.dp,
                bottomStart = if (isLast) radius else 0.dp,
                bottomEnd = if (isLast) radius else 0.dp
            )
        )
    } else {
        this
    }
    return baseModifier
        .background(backgroundColor)
        .drawWithCache {
            val strokePx = 1.dp.toPx()
            val w = size.width
            val h = size.height
            if (w <= strokePx || h <= strokePx) {
                return@drawWithCache onDrawBehind {}
            }
            val half = strokePx / 2f
            val maxR = ((minOf(w, h) - strokePx) / 2f).coerceAtLeast(0f)
            val r = radius.toPx().coerceIn(0f, maxR)
            val stroke = Stroke(width = strokePx)
            when {
                isFirst && isLast -> {
                    val topLeft = Offset(half, half)
                    val rectSize = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f))
                    val corner = CornerRadius(r, r)
                    onDrawBehind {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = topLeft,
                            size = rectSize,
                            cornerRadius = corner,
                            style = stroke
                        )
                    }
                }
                isFirst -> {
                    val path = Path().apply {
                        moveTo(half, h)
                        lineTo(half, half + r)
                        if (r > 0f) {
                            arcTo(Rect(half, half, half + 2 * r, half + 2 * r), 180f, 90f, false)
                        }
                        lineTo(w - r - half, half)
                        if (r > 0f) {
                            arcTo(Rect(w - 2 * r - half, half, w - half, half + 2 * r), 270f, 90f, false)
                        }
                        lineTo(w - half, h)
                    }
                    onDrawBehind {
                        drawPath(path, color = borderColor, style = stroke)
                    }
                }
                isLast -> {
                    val path = Path().apply {
                        moveTo(half, 0f)
                        lineTo(half, h - r - half)
                        if (r > 0f) {
                            arcTo(Rect(half, h - 2 * r - half, half + 2 * r, h - half), 180f, -90f, false)
                        }
                        lineTo(w - r - half, h - half)
                        if (r > 0f) {
                            arcTo(Rect(w - 2 * r - half, h - 2 * r - half, w - half, h - half), 90f, -90f, false)
                        }
                        lineTo(w - half, 0f)
                    }
                    onDrawBehind {
                        drawPath(path, color = borderColor, style = stroke)
                    }
                }
                else -> {
                    val leftStart = Offset(half, 0f)
                    val leftEnd = Offset(half, h)
                    val rightStart = Offset(w - half, 0f)
                    val rightEnd = Offset(w - half, h)
                    onDrawBehind {
                        drawLine(borderColor, leftStart, leftEnd, strokeWidth = strokePx)
                        drawLine(borderColor, rightStart, rightEnd, strokeWidth = strokePx)
                    }
                }
            }
        }
}
