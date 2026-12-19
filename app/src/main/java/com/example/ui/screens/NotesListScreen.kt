package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.ui.components.AppWatermark
import com.example.ui.components.AppleConfirmDialog
import com.example.ui.components.AppleFolderIcon
import com.example.ui.components.FolderIconBadge
import com.example.ui.components.FolderIconCatalog
import com.example.ui.components.NotePaperCatalog
import com.example.ui.theme.AnoteColors
import com.example.ui.viewmodel.NotesViewModel
import com.example.utils.RichTextSpans
import kotlin.math.roundToInt

private val GROUP_ORDER = listOf("Hoje", "Ontem", "Últimos 7 Dias", "Anteriores")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesListScreen(
    currentFolder: Folder,
    notes: List<Note>,
    folders: List<Folder>,
    matchingFolders: List<Folder> = emptyList(),
    searchQuery: String,
    isSelectionMode: Boolean,
    selectedNoteIds: Set<String>,
    hasUnlockedNotes: Boolean,
    isTrash: Boolean,
    isGalleryView: Boolean = false,
    onToggleViewMode: (() -> Unit)? = null,
    onSearchChange: (String) -> Unit,
    onSelectFolder: (String) -> Unit = {},
    onSetSelectionMode: (Boolean) -> Unit,
    onToggleSelectNote: (String) -> Unit,
    onSelectAll: (List<String>) -> Unit,
    onOpenSidebar: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onNewNote: () -> Unit,
    onTogglePin: (String) -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    onMoveSelected: (String, List<String>) -> Unit,
    onLockAll: () -> Unit,
    onRestoreNote: (String) -> Unit,
    onPurgeNote: (String) -> Unit,
    onPurgeTrash: () -> Unit
) {
    var isSearchOpen by remember { mutableStateOf(false) }
    var localGalleryView by remember { mutableStateOf(isGalleryView) }
    val activeGalleryView = if (onToggleViewMode != null) isGalleryView else localGalleryView
    var showMoveSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showPurgeTrashConfirm by remember { mutableStateOf(false) }
    var pendingPurgeNoteId by remember { mutableStateOf<String?>(null) }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val showSearchBar = isSearchOpen || searchQuery.isNotEmpty()

    LaunchedEffect(currentFolder.id) {
        if (searchQuery.isEmpty()) {
            isSearchOpen = false
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    LaunchedEffect(showSearchBar, searchQuery, activeGalleryView) {
        if (showSearchBar) {
            if (activeGalleryView) {
                gridState.scrollToItem(0)
            } else {
                listState.scrollToItem(0)
            }
        }
    }

    BackHandler(enabled = showSearchBar && !isSelectionMode) {
        isSearchOpen = false
        onSearchChange("")
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val uniqueNotes = remember(notes) { notes.distinctBy { it.id } }
    val pinnedNotes = remember(uniqueNotes, isTrash) {
        if (isTrash) emptyList() else uniqueNotes.filter { it.isPinned }
    }
    val unpinnedNotes = remember(uniqueNotes, isTrash) {
        if (isTrash) uniqueNotes else uniqueNotes.filter { !it.isPinned }
    }
    val groupedNotes = remember(unpinnedNotes, isTrash) {
        if (isTrash) {
            if (unpinnedNotes.isEmpty()) emptyList()
            else listOf("Apagadas" to unpinnedNotes)
        } else {
            val map = unpinnedNotes.groupBy { NotesViewModel.dateGroupKey(it.updatedAt) }
            GROUP_ORDER.mapNotNull { key -> map[key]?.let { key to it } }
        }
    }
    val visibleIds = remember(uniqueNotes) { uniqueNotes.map { it.id } }
    val allVisibleSelected = remember(selectedNoteIds, visibleIds) {
        visibleIds.isNotEmpty() && visibleIds.all { selectedNoteIds.contains(it) }
    }

    fun folderNameOf(folderId: String): String =
        folders.firstOrNull { it.id == folderId }?.name ?: "Notas"

    val emptyMessage = when {
        searchQuery.trim().isNotEmpty() -> "Nenhum resultado para \"${searchQuery.trim()}\""
        isTrash -> "Nenhuma nota apagada"
        else -> "Nenhuma nota aqui. Toque em + para criar."
    }

    Scaffold(
        containerColor = AnoteColors.BgGrouped,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(48.dp)
                    .padding(horizontal = 12.dp)
            ) {
                if (!isSelectionMode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenSidebar)
                            .padding(horizontal = 6.dp, vertical = 8.dp)
                            .testTag("open_sidebar_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = stringResource(com.example.R.string.open_sidebar),
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Pastas",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = AnoteColors.AmberDark
                        )
                    }
                } else {
                    TextButton(
                        onClick = { onSelectAll(visibleIds) },
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Text(
                            text = if (allVisibleSelected) "Desmarcar Tudo" else "Selecionar Tudo",
                            fontSize = 15.sp,
                            color = AnoteColors.AmberDark
                        )
                    }

                    Text(
                        text = if (selectedNoteIds.isNotEmpty()) "${selectedNoteIds.size} Selecionadas" else "Selecionar",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AnoteColors.TextPrimary,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    if (!isSelectionMode) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (showSearchBar) AnoteColors.Amber.copy(alpha = 0.22f)
                                        else Color.Transparent
                                    )
                                    .clickable {
                                        if (showSearchBar) {
                                            isSearchOpen = false
                                            onSearchChange("")
                                            focusManager.clearFocus()
                                            keyboardController?.hide()
                                        } else {
                                            isSearchOpen = true
                                        }
                                    }
                                    .testTag("notes_search_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = "Buscar notas",
                                    tint = AnoteColors.AmberDark,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (onToggleViewMode != null) {
                                            onToggleViewMode()
                                        } else {
                                            localGalleryView = !localGalleryView
                                        }
                                    }
                                    .testTag("notes_view_mode_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (activeGalleryView) Icons.Filled.ViewList else Icons.Filled.GridView,
                                    contentDescription = if (activeGalleryView) "Ver como lista" else "Ver como grade compacta",
                                    tint = AnoteColors.AmberDark,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 48.dp)
                                    .clip(CircleShape)
                                    .clickable { onSetSelectionMode(true) }
                                    .testTag("notes_select_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircleOutline,
                                    contentDescription = "Selecionar notas",
                                    tint = AnoteColors.AmberDark,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    } else {
                        TextButton(onClick = { onSetSelectionMode(false) }) {
                            Text(
                                text = "OK",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.AmberDark
                            )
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
                    if (!isSelectionMode) {
                        Spacer(modifier = Modifier.width(48.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${uniqueNotes.size} ${if (uniqueNotes.size == 1) "Nota" else "Notas"}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = AnoteColors.TextSecondary,
                                modifier = Modifier.testTag("notes_count_label")
                            )
                            if (hasUnlockedNotes && !isTrash) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable(onClick = onLockAll)
                                        .padding(top = 2.dp)
                                        .testTag("lock_all_button")
                                ) {
                                    Text(
                                        text = "Bloquear Agora",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = AnoteColors.AmberDark
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = null,
                                        tint = AnoteColors.AmberDark,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            } else if (isTrash && uniqueNotes.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable { showPurgeTrashConfirm = true }
                                        .padding(top = 2.dp)
                                        .testTag("empty_trash_button")
                                ) {
                                    Text(
                                        text = "Esvaziar Apagadas",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = AnoteColors.RedDelete
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        tint = AnoteColors.RedDelete,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        if (!isTrash) {
                            IconButton(
                                onClick = onNewNote,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("notes_list_new_note_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.EditNote,
                                    contentDescription = "Criar nova nota",
                                    tint = AnoteColors.AmberDark,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(48.dp))
                        }
                    } else {
                        val hasSelected = selectedNoteIds.isNotEmpty()
                        TextButton(
                            enabled = hasSelected,
                            onClick = { showMoveSheet = true }
                        ) {
                            Text(
                                "Mover",
                                fontSize = 17.sp,
                                color = if (hasSelected) AnoteColors.AmberDark else AnoteColors.AmberDark.copy(alpha = 0.35f)
                            )
                        }
                        TextButton(onClick = { onSelectAll(visibleIds) }) {
                            Text(
                                text = if (allVisibleSelected) "Desmarcar Tudo" else "Selecionar Tudo",
                                fontSize = 15.sp,
                                color = if (allVisibleSelected) AnoteColors.AmberDark else AnoteColors.TextSecondary
                            )
                        }
                        TextButton(
                            enabled = hasSelected,
                            onClick = { showDeleteConfirm = true }
                        ) {
                            Text(
                                "Apagar",
                                fontSize = 17.sp,
                                color = if (hasSelected) AnoteColors.AmberDark else AnoteColors.AmberDark.copy(alpha = 0.35f)
                            )
                        }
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
            AnimatedVisibility(visible = showSearchBar && !isSelectionMode) {
                LaunchedEffect(showSearchBar, isSelectionMode) {
                    if (showSearchBar && !isSelectionMode) {
                        withFrameNanos { }
                        runCatching { searchFocusRequester.requestFocus() }
                        keyboardController?.show()
                    }
                }
                val searchRowInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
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
                            contentDescription = "Buscar pastas ou notas",
                            tint = AnoteColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Buscar pastas e notas",
                                    fontSize = 15.sp,
                                    color = AnoteColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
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
                                    .testTag("notes_search_input")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onSearchChange("")
                                        runCatching { searchFocusRequester.requestFocus() }
                                        keyboardController?.show()
                                    }
                                    .testTag("notes_search_clear_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(AnoteColors.TextSecondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Limpar busca",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                    TextButton(
                        onClick = {
                            isSearchOpen = false
                            onSearchChange("")
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                        modifier = Modifier.testTag("notes_search_cancel_button")
                    ) {
                        Text("Cancelar", color = AnoteColors.AmberDark, fontSize = 15.sp)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AppWatermark(
                    modifier = Modifier.align(Alignment.Center),
                    size = 240.dp,
                    markOpacity = 0.24f,
                    taglineOpacity = 0.46f
                )

                val imeExtraBottomPadding = if (showSearchBar) {
                    (WindowInsets.ime.asPaddingValues().calculateBottomPadding() -
                        innerPadding.calculateBottomPadding()).coerceAtLeast(0.dp)
                } else {
                    0.dp
                }

                if (!activeGalleryView) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 4.dp + imeExtraBottomPadding
                        )
                    ) {
                        item {
                            NotesFolderTitleHeader(folderName = currentFolder.name)
                        }

                    if (searchQuery.isNotBlank() && matchingFolders.isNotEmpty() && !isTrash) {
                        item {
                            Text(
                                text = "Pastas",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary,
                                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = AnoteColors.BgCard.copy(alpha = 0.88f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, AnoteColors.Divider, RoundedCornerShape(10.dp))
                            ) {
                                Column {
                                    matchingFolders.forEachIndexed { idx, folder ->
                                        val isSys = folder.id == "all" || folder.id == "notas"
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onSelectFolder(folder.id) }
                                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                                .testTag("search_folder_row_${folder.id}"),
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
                                                fontWeight = FontWeight.Medium,
                                                color = FolderIconCatalog.resolveNameColor(
                                                    iconSpec = folder.icon,
                                                    isDark = AnoteColors.isDark,
                                                    fallback = AnoteColors.TextPrimary
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = AnoteColors.TextTertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        if (idx < matchingFolders.lastIndex) {
                                            HorizontalDivider(
                                                color = AnoteColors.Divider,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    if (pinnedNotes.isNotEmpty()) {
                        item(key = "list_header_pinned") {
                            Text(
                                text = "Fixadas",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary,
                                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                            )
                        }
                        itemsIndexed(
                            items = pinnedNotes,
                            key = { _, note -> "list_pinned_${note.id}" }
                        ) { idx, note ->
                            val isFirst = idx == 0
                            val isLast = idx == pinnedNotes.lastIndex
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .noteCardRowChrome(
                                            isFirst = isFirst,
                                            isLast = isLast,
                                            borderColor = AnoteColors.Divider,
                                            backgroundColor = AnoteColors.BgCard.copy(alpha = 0.88f)
                                        )
                                ) {
                                    SwipeableNoteRow(
                                        note = note,
                                        folderName = folderNameOf(note.folderId),
                                        isSelectionMode = isSelectionMode,
                                        isSelected = selectedNoteIds.contains(note.id),
                                        onClick = {
                                            if (isSelectionMode) onToggleSelectNote(note.id)
                                            else onOpenNote(note)
                                        },
                                        onTogglePin = { onTogglePin(note.id) }
                                    )
                                    if (!isLast) {
                                        HorizontalDivider(
                                            color = AnoteColors.Divider,
                                            modifier = Modifier.padding(start = if (isSelectionMode) 48.dp else 16.dp)
                                        )
                                    }
                                }
                                if (isLast) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }
                        }
                    }

                    if (groupedNotes.isNotEmpty()) {
                        groupedNotes.forEach { (groupTitle, itemsList) ->
                            item(key = "list_header_$groupTitle") {
                                Text(
                                    text = groupTitle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AnoteColors.TextSecondary,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                                )
                            }
                            itemsIndexed(
                                items = itemsList,
                                key = { _, note -> "list_${groupTitle}_${note.id}" }
                            ) { idx, note ->
                                val isFirst = idx == 0
                                val isLast = idx == itemsList.lastIndex
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .noteCardRowChrome(
                                                isFirst = isFirst,
                                                isLast = isLast,
                                                borderColor = AnoteColors.Divider,
                                                backgroundColor = AnoteColors.BgCard.copy(alpha = 0.88f)
                                            )
                                    ) {
                                        if (isTrash) {
                                            TrashNoteRow(
                                                note = note,
                                                onRestore = { onRestoreNote(note.id) },
                                                onPurge = { pendingPurgeNoteId = note.id }
                                            )
                                        } else {
                                            SwipeableNoteRow(
                                                note = note,
                                                folderName = folderNameOf(note.folderId),
                                                isSelectionMode = isSelectionMode,
                                                isSelected = selectedNoteIds.contains(note.id),
                                                onClick = {
                                                    if (isSelectionMode) onToggleSelectNote(note.id)
                                                    else onOpenNote(note)
                                                },
                                                onTogglePin = { onTogglePin(note.id) }
                                            )
                                        }
                                        if (!isLast) {
                                            HorizontalDivider(
                                                color = AnoteColors.Divider,
                                                modifier = Modifier.padding(start = if (isSelectionMode) 48.dp else 16.dp)
                                            )
                                        }
                                    }
                                    if (isLast) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                }
                            }
                        }
                    } else if (pinnedNotes.isEmpty() && matchingFolders.isEmpty()) {
                        item {
                            Text(
                                text = emptyMessage,
                                fontSize = 15.sp,
                                color = AnoteColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp)
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 4.dp,
                        bottom = 4.dp + imeExtraBottomPadding
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("notes_compact_grid")
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        NotesFolderTitleHeader(folderName = currentFolder.name)
                    }

                    if (searchQuery.isNotBlank() && matchingFolders.isNotEmpty() && !isTrash) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                Text(
                                    text = "Pastas",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AnoteColors.TextSecondary,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AnoteColors.BgCard.copy(alpha = 0.88f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, AnoteColors.Divider, RoundedCornerShape(10.dp))
                                ) {
                                    Column {
                                        matchingFolders.forEachIndexed { idx, folder ->
                                            val isSys = folder.id == "all" || folder.id == "notas"
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onSelectFolder(folder.id) }
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                                                    fontWeight = FontWeight.Medium,
                                                    color = FolderIconCatalog.resolveNameColor(
                                                        iconSpec = folder.icon,
                                                        isDark = AnoteColors.isDark,
                                                        fallback = AnoteColors.TextPrimary
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                    contentDescription = null,
                                                    tint = AnoteColors.TextTertiary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            if (idx < matchingFolders.lastIndex) {
                                                HorizontalDivider(
                                                    color = AnoteColors.Divider,
                                                    modifier = Modifier.padding(horizontal = 16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                        }
                    }

                    if (pinnedNotes.isNotEmpty()) {
                        item(key = "grid_header_pinned", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = "Fixadas",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                            )
                        }
                        items(pinnedNotes, key = { "grid_pinned_${it.id}" }) { note ->
                            GalleryNoteCard(
                                note = note,
                                isTrash = false,
                                isSelectionMode = isSelectionMode,
                                isSelected = selectedNoteIds.contains(note.id),
                                onOpen = {
                                    if (isSelectionMode) onToggleSelectNote(note.id)
                                    else onOpenNote(note)
                                },
                                onRestore = { onRestoreNote(note.id) },
                                onPurge = { onPurgeNote(note.id) }
                            )
                        }
                    }

                    if (groupedNotes.isNotEmpty()) {
                        groupedNotes.forEach { (groupTitle, itemsList) ->
                            item(key = "grid_header_$groupTitle", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = groupTitle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AnoteColors.TextSecondary,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                            }
                            items(itemsList, key = { "grid_${it.id}" }) { note ->
                                GalleryNoteCard(
                                    note = note,
                                    isTrash = isTrash,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = selectedNoteIds.contains(note.id),
                                    onOpen = {
                                        if (isSelectionMode) onToggleSelectNote(note.id)
                                        else onOpenNote(note)
                                    },
                                    onRestore = { onRestoreNote(note.id) },
                                    onPurge = { pendingPurgeNoteId = note.id }
                                )
                            }
                        }
                    } else if (pinnedNotes.isEmpty() && matchingFolders.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = emptyMessage,
                                fontSize = 15.sp,
                                color = AnoteColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp)
                            )
                        }
                    }
                }
            }
            }
        }
    }

    // Move Sheet
    if (showMoveSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoveSheet = false },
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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Mover para Pasta", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AnoteColors.TextPrimary)
                    TextButton(onClick = { showMoveSheet = false }) {
                        Text("Cancelar", fontSize = 17.sp, color = AnoteColors.AmberDark)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AnoteColors.BgCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val movable = remember(folders) { folders.filter { !it.isSystemRoot && it.id != "trash" } }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                    ) {
                        itemsIndexed(movable, key = { _, f -> f.id }) { idx, f ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMoveSelected(f.id, visibleIds)
                                        showMoveSheet = false
                                    }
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
                            if (idx < movable.lastIndex) {
                                HorizontalDivider(color = AnoteColors.Divider)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AppleConfirmDialog(
            title = "Apagar selecionadas?",
            message = "As notas ficarão na lixeira por 30 dias e após esse prazo serão apagadas automaticamente deste aparelho. Notas bloqueadas serão ignoradas.",
            confirmText = "Mover para Apagadas",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteSelected(visibleIds)
            },
            onCancel = { showDeleteConfirm = false }
        )
    }

    if (showPurgeTrashConfirm) {
        AppleConfirmDialog(
            title = "Esvaziar Apagadas?",
            message = "Todas as notas apagadas serão excluídas definitivamente.",
            confirmText = "Apagar tudo",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                showPurgeTrashConfirm = false
                onPurgeTrash()
            },
            onCancel = { showPurgeTrashConfirm = false }
        )
    }

    val purgeTargetId = pendingPurgeNoteId
    if (purgeTargetId != null) {
        AppleConfirmDialog(
            title = "Excluir definitivamente?",
            message = "Esta nota será apagada para sempre e não poderá ser recuperada.",
            confirmText = "Excluir",
            cancelText = "Cancelar",
            destructive = true,
            onConfirm = {
                pendingPurgeNoteId = null
                onPurgeNote(purgeTargetId)
            },
            onCancel = { pendingPurgeNoteId = null }
        )
    }
}

@Composable
private fun NotesFolderTitleHeader(
    folderName: String
) {
    Text(
        text = folderName,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        color = AnoteColors.TextPrimary,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun TrashNoteRow(
    note: Note,
    onRestore: () -> Unit,
    onPurge: () -> Unit
) {
    val remaining = NotesViewModel.daysUntilPurge(note.deletedAt)
    val isDark = AnoteColors.isDark
    val wallpaper = remember(note.pageColor) { NotePaperCatalog.findWallpaper(note.pageColor) }
    val accentHex = remember(note.pageColor) { NotePaperCatalog.accentHexFor(note.pageColor) }
    val accentColor = remember(accentHex) { RichTextSpans.parseHexColor(accentHex) }
    val paperBg = remember(note.pageColor, isDark, wallpaper) {
        if (wallpaper != null) null else note.pageColor?.let { RichTextSpans.mixForTheme(it, isDark) }
    }
    val showLines = note.pageBackground == "lines"
    val lineColor = remember(accentColor) { accentColor?.copy(alpha = 0.24f) ?: AnoteColors.Divider }

    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxWidth()) {
        if (wallpaper != null) {
            val wallpaperReq = remember(wallpaper.drawableRes) {
                ImageRequest.Builder(context)
                    .data(wallpaper.drawableRes)
                    .size(600, 240)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = wallpaperReq,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        if (isDark) Color(0xFF141416).copy(alpha = 0.72f)
                        else Color.White.copy(alpha = 0.45f)
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (size.width <= 0f || size.height <= 0f) return@drawBehind
                    if (paperBg != null) {
                        drawRect(color = paperBg.copy(alpha = 0.92f))
                    }
                    if (showLines) {
                        val step = 13.dp.toPx()
                        val stroke = 0.8.dp.toPx()
                        if (step > 0f) {
                            var y = step
                            while (y < size.height - 2f) {
                                drawLine(
                                    color = lineColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = stroke
                                )
                                y += step
                            }
                        }
                    }
                    if (accentColor != null) {
                        drawRect(
                            color = accentColor,
                            topLeft = Offset.Zero,
                            size = Size(4.dp.toPx().coerceAtMost(size.width), size.height)
                        )
                    }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = note.displayListTitle(),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = AnoteColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (remaining > 0) "Apaga em $remaining dia(s)" else "Apaga hoje",
                fontSize = 13.sp,
                color = AnoteColors.TextSecondary
            )
        }
        IconButton(onClick = onRestore) {
            Icon(
                imageVector = Icons.Filled.Restore,
                contentDescription = "Restaurar ${note.displayListTitle()}",
                tint = AnoteColors.AmberDark
            )
        }
        IconButton(onClick = onPurge) {
            Icon(
                imageVector = Icons.Filled.DeleteOutline,
                contentDescription = "Apagar definitivamente",
                tint = AnoteColors.RedDelete
            )
        }
    }
    }
}

@Composable
private fun SwipeableNoteRow(
    note: Note,
    folderName: String,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit
) {
    var rawOffset by remember(note.id) { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(targetValue = rawOffset, label = "swipeOffset")

    val isDark = AnoteColors.isDark
    val wallpaper = remember(note.pageColor) { NotePaperCatalog.findWallpaper(note.pageColor) }
    val accentHex = remember(note.pageColor) { NotePaperCatalog.accentHexFor(note.pageColor) }
    val accentColor = remember(accentHex) { RichTextSpans.parseHexColor(accentHex) }
    val paperBg = remember(note.pageColor, isDark, wallpaper) {
        if (wallpaper != null) null else note.pageColor?.let { RichTextSpans.mixForTheme(it, isDark) }
    }
    val showLines = note.pageBackground == "lines"
    val lineColor = remember(accentColor) { accentColor?.copy(alpha = 0.24f) ?: AnoteColors.Divider }
    val isSwiping = animatedOffset > 0.5f
    val rowBgColor = when {
        wallpaper != null -> Color.Transparent
        paperBg != null -> paperBg.copy(alpha = if (isSwiping) 1f else 0.94f)
        isSelected -> AnoteColors.BgSelection.copy(alpha = if (isSwiping) 1f else 0.94f)
        isSwiping -> AnoteColors.BgCard
        else -> Color.Transparent
    }

    val snippet = remember(note.body, note.checklist) {
        val trimmed = note.body.trim()
        when {
            trimmed.isNotEmpty() -> trimmed.replace('\n', ' ').take(40)
            !note.checklist.isNullOrEmpty() -> "${note.checklist.size} itens na lista"
            else -> "Nenhum texto adicional"
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        // Revealed orange pin action behind only while actively swiping
        if (!isSelectionMode && isSwiping) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(AnoteColors.OrangePin)
                    .padding(start = 24.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Icon(
                    imageVector = Icons.Filled.PushPin,
                    contentDescription = "Fixar nota",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        val context = LocalContext.current
        Box(
            modifier = Modifier
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .fillMaxWidth()
        ) {
            if (wallpaper != null) {
                val wallpaperReq = remember(wallpaper.drawableRes) {
                    ImageRequest.Builder(context)
                        .data(wallpaper.drawableRes)
                        .size(600, 240)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = wallpaperReq,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            if (isDark) Color(0xFF141416).copy(alpha = 0.72f)
                            else Color.White.copy(alpha = if (wallpaper.needsLightScrim) 0.58f else 0.42f)
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                    if (size.width <= 0f || size.height <= 0f) return@drawBehind
                    if (rowBgColor != Color.Transparent) {
                        drawRect(color = rowBgColor)
                    }
                    if (showLines) {
                        val step = 13.dp.toPx()
                        val stroke = 0.8.dp.toPx()
                        if (step > 0f) {
                            var y = step
                            while (y < size.height - 2f) {
                                drawLine(
                                    color = lineColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = stroke
                                )
                                y += step
                            }
                        }
                    }
                    if (accentColor != null) {
                        drawRect(
                            color = accentColor,
                            topLeft = Offset.Zero,
                            size = Size(4.dp.toPx().coerceAtMost(size.width), size.height)
                        )
                    }
                }
                .pointerInput(isSelectionMode, note.id) {
                    if (!isSelectionMode) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (rawOffset >= 120f) {
                                    onTogglePin()
                                }
                                rawOffset = 0f
                            },
                            onDragCancel = { rawOffset = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                val next = (rawOffset + dragAmount).coerceIn(0f, 180f)
                                if (next > 0f || rawOffset > 0f) {
                                    change.consume()
                                    rawOffset = next
                                }
                            }
                        )
                    }
                }
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 9.dp)
                .testTag("note_row_${note.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) AnoteColors.AmberDark else AnoteColors.BgCard)
                        .border(
                            width = 1.5.dp,
                            color = if (isSelected) AnoteColors.AmberDark else AnoteColors.TextTertiary,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selecionada",
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
            }

            if (note.isLocked) {
                Icon(
                    imageVector = if (note.isLockedClosed) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    contentDescription = if (note.isLockedClosed) "Bloqueada" else "Desbloqueada",
                    tint = if (note.isLockedClosed) AnoteColors.AmberDark else AnoteColors.Amber,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = note.displayListTitle(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AnoteColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (note.isPinned) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = "Fixada",
                            tint = AnoteColors.OrangePin,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(1.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = NotesViewModel.formatTime(note.updatedAt, note.timeFormatted),
                        fontSize = 12.sp,
                        color = AnoteColors.TextPrimary.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (note.isLockedClosed) "Nota Bloqueada" else snippet,
                        fontSize = 12.sp,
                        color = AnoteColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "📁 $folderName",
                        fontSize = 11.sp,
                        color = AnoteColors.TextSecondary.copy(alpha = 0.8f),
                        maxLines = 1
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun GalleryNoteCard(
    note: Note,
    isTrash: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onOpen: () -> Unit,
    onRestore: () -> Unit,
    onPurge: () -> Unit
) {
    val isDark = AnoteColors.isDark
    val wallpaper = remember(note.pageColor) { NotePaperCatalog.findWallpaper(note.pageColor) }
    val accentHex = remember(note.pageColor) { NotePaperCatalog.accentHexFor(note.pageColor) }
    val accentColor = remember(accentHex) { RichTextSpans.parseHexColor(accentHex) }
    val paperBg = remember(note.pageColor, isDark, wallpaper) {
        if (wallpaper != null) null else note.pageColor?.let { RichTextSpans.mixForTheme(it, isDark) }
    }
    val showLines = note.pageBackground == "lines"
    val lineColor = remember(accentColor) { accentColor?.copy(alpha = 0.24f) ?: AnoteColors.Divider }
    val cardBgColor = when {
        wallpaper != null -> AnoteColors.BgCard
        paperBg != null -> paperBg.copy(alpha = 0.94f)
        isSelected -> AnoteColors.BgSelection.copy(alpha = 0.94f)
        else -> AnoteColors.BgCard.copy(alpha = 0.88f)
    }
    val borderColor = when {
        isSelected -> AnoteColors.AmberDark
        accentColor != null -> accentColor.copy(alpha = 0.60f)
        else -> AnoteColors.Divider
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cardBgColor,
        modifier = Modifier
            .fillMaxWidth()
            .height(100.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(enabled = !isTrash, onClick = onOpen)
            .testTag("note_grid_card_${note.id}")
    ) {
        val context = LocalContext.current
        Box(modifier = Modifier.fillMaxSize()) {
            if (wallpaper != null) {
                val wallpaperReq = remember(wallpaper.drawableRes) {
                    ImageRequest.Builder(context)
                        .data(wallpaper.drawableRes)
                        .size(320, 320)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = wallpaperReq,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            if (isDark) Color(0xFF141416).copy(alpha = 0.65f)
                            else Color.White.copy(alpha = if (wallpaper.needsLightScrim) 0.50f else 0.28f)
                        )
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                    if (size.width <= 0f || size.height <= 0f) return@drawBehind
                    if (showLines) {
                        val step = 14.dp.toPx()
                        val stroke = 0.8.dp.toPx()
                        if (step > 0f) {
                            var y = step
                            while (y < size.height - 2f) {
                                drawLine(
                                    color = lineColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = stroke
                                )
                                y += step
                            }
                        }
                    }
                    if (accentColor != null) {
                        drawRect(
                            color = accentColor,
                            topLeft = Offset.Zero,
                            size = Size(size.width, 3.dp.toPx().coerceAtMost(size.height))
                        )
                    }
                }
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isSelectionMode) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) AnoteColors.AmberDark else AnoteColors.BgCard)
                                .border(
                                    width = 1.5.dp,
                                    color = if (isSelected) AnoteColors.AmberDark else AnoteColors.TextTertiary,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selecionada",
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    if (note.isLocked) {
                        Icon(
                            imageVector = if (note.isLockedClosed) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (note.isLockedClosed) AnoteColors.AmberDark else AnoteColors.Amber,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                    }
                    Text(
                        text = note.displayListTitle(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AnoteColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (note.isPinned) {
                        Spacer(modifier = Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = "Fixada",
                            tint = AnoteColors.OrangePin,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
                if (!isTrash) {
                    Spacer(modifier = Modifier.height(3.dp))
                    val preview = when {
                        note.isLockedClosed -> "Nota Bloqueada"
                        note.body.isNotBlank() -> note.body.trim()
                        !note.checklist.isNullOrEmpty() -> "${note.checklist.size} itens na lista"
                        else -> "Nenhum texto adicional"
                    }
                    Text(
                        text = preview,
                        fontSize = 11.sp,
                        color = AnoteColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 14.sp
                    )
                }
            }
            if (isTrash) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Restaurar",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = AnoteColors.AmberDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onRestore)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "Apagar",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = AnoteColors.RedDelete,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onPurge)
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
            } else {
                Text(
                    text = NotesViewModel.formatTime(note.updatedAt, note.timeFormatted),
                    fontSize = 10.sp,
                    color = AnoteColors.TextSecondary
                )
            }
        }
        }
    }
}

private fun Modifier.noteCardRowChrome(
    isFirst: Boolean,
    isLast: Boolean,
    borderColor: Color,
    backgroundColor: Color
): Modifier {
    val radius = 10.dp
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
