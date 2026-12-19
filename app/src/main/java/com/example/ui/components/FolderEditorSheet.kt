package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AnoteColors
import com.example.utils.RichTextSpans
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Unified premium bottom sheet for creating or editing a folder with name,
 * categorized adaptive icon gallery, keyword search, smart suggestion, and tone selector.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderEditorSheet(
    title: String,
    initialName: String = "",
    initialIcon: String? = null,
    nameInputTestTag: String = "new_folder_input",
    saveButtonTestTag: String = "new_folder_save_button",
    onDismiss: () -> Unit,
    onSave: (name: String, iconSpec: String?) -> Unit
) {
    val parsedInitial = remember(initialIcon) { FolderIconCatalog.parse(initialIcon) }
    var folderName by remember { mutableStateOf(initialName) }
    var selectedIconId by remember { mutableStateOf(parsedInitial?.iconId) }
    var selectedToneId by remember { mutableStateOf(parsedInitial?.toneOverrideId) }
    var selectedNameColorHex by remember { mutableStateOf(parsedInitial?.nameColorHex) }
    var selectedCategory by remember { mutableStateOf(FolderIconCategory.ALL) }
    var iconQuery by remember { mutableStateOf("") }
    var isNameFocused by remember { mutableStateOf(false) }
    var isNameColorTrayExpanded by remember { mutableStateOf(true) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = AnoteColors.isDark
    val gridState = rememberLazyGridState()
    val categoryRowState = rememberLazyListState()

    val currentIconSpec = remember(selectedIconId, selectedToneId, selectedNameColorHex) {
        FolderIconCatalog.encode(selectedIconId, selectedToneId, selectedNameColorHex)
    }
    val adaptivePreviewNameColor = remember(selectedNameColorHex, isDark) {
        FolderIconCatalog.resolveAdaptiveTextColor(
            rawHex = selectedNameColorHex,
            isDark = isDark,
            fallback = if (isDark) Color(0xFFF2F2F7) else Color(0xFF1C1C1E)
        )
    }
    val suggestedOption = remember(folderName) {
        FolderIconCatalog.suggestForName(folderName)
    }
    val filteredIcons = remember(iconQuery, selectedCategory) {
        FolderIconCatalog.search(iconQuery, selectedCategory)
    }
    val isGroupedAllView = selectedCategory == FolderIconCategory.ALL && iconQuery.isBlank()
    val groupedSections = remember(isGroupedAllView) {
        if (isGroupedAllView) {
            FolderIconCategory.entries
                .filter { it != FolderIconCategory.ALL }
                .mapNotNull { cat ->
                    val items = FolderIconCatalog.ICONS.filter { it.category == cat }
                    if (items.isEmpty()) null else cat to items
                }
        } else {
            emptyList()
        }
    }
    // Precompute index of each icon inside the LazyVerticalGrid so "Ir para atual" can jump accurately
    val iconGridIndexById = remember(isGroupedAllView, groupedSections, filteredIcons) {
        val map = HashMap<String, Int>(FolderIconCatalog.ICONS.size)
        if (isGroupedAllView) {
            var idx = 1 // 0 = "Usar pasta padrão" compact banner
            groupedSections.forEach { (_, items) ->
                idx += 1 // section header
                items.forEach { option ->
                    map[option.id] = idx
                    idx += 1
                }
            }
        } else {
            filteredIcons.forEachIndexed { idx, option ->
                map[option.id] = idx
            }
        }
        map
    }
    val selectedIconGridIndex = selectedIconId?.let { iconGridIndexById[it] }
    val canSave = folderName.trim().isNotEmpty()

    // Reset grid scroll to top when switching category or typing a search query
    LaunchedEffect(selectedCategory, iconQuery) {
        gridState.scrollToItem(0)
    }

    // Dismiss keyboard only when the user physically drags the icon grid
    LaunchedEffect(gridState) {
        gridState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                focusManager.clearFocus()
                keyboardController?.hide()
            }
        }
    }

    // Prevent vertical overscroll/fling inside the icon gallery from dragging or dismissing the sheet
    val isolateSheetScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = Offset(0f, available.y)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                Velocity(0f, available.y)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AnoteColors.BgGrouped,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Subtle handle pill on header to indicate dragging the header dismisses the sheet
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoteColors.BgCard)
                    .padding(top = 8.dp, bottom = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(AnoteColors.TextTertiary.copy(alpha = 0.55f))
                )
            }

            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnoteColors.BgCard)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar", color = AnoteColors.AmberDark, fontSize = 17.sp)
                }
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = AnoteColors.TextPrimary
                )
                TextButton(
                    enabled = canSave,
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onSave(folderName.trim(), currentIconSpec)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(saveButtonTestTag)
                ) {
                    Text(
                        "OK",
                        color = if (canSave) AnoteColors.AmberDark else AnoteColors.AmberDark.copy(alpha = 0.4f),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            HorizontalDivider(color = AnoteColors.Divider)

            // Preview + Name Input card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .border(1.dp, AnoteColors.Divider, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val previewScale by animateFloatAsState(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "folderPreviewScale"
                    )
                    FolderIconBadge(
                        iconSpec = currentIconSpec,
                        size = 60.dp,
                        modifier = Modifier
                            .scale(previewScale)
                            .testTag("folder_editor_preview_icon")
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (folderName.isEmpty()) {
                            Text(
                                text = "Nome da Pasta",
                                fontSize = 17.sp,
                                color = AnoteColors.TextTertiary
                            )
                        }
                        BasicTextField(
                            value = folderName,
                            onValueChange = { folderName = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            ),
                            textStyle = TextStyle(
                                fontSize = 17.sp,
                                fontWeight = if (selectedNameColorHex != null) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selectedNameColorHex != null) adaptivePreviewNameColor else AnoteColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(AnoteColors.AmberDark),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    isNameFocused = focusState.isFocused
                                    if (focusState.isFocused) {
                                        isNameColorTrayExpanded = true
                                    }
                                }
                                .testTag(nameInputTestTag)
                        )
                    }
                    if (folderName.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { folderName = "" },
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
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Limpar nome",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Smart suggestion pill when typing/editing a recognizable folder name
            if (suggestedOption != null && suggestedOption.id != selectedIconId) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AnoteColors.AmberLight)
                            .border(1.dp, AnoteColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable {
                                selectedIconId = suggestedOption.id
                                selectedToneId = null
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("folder_icon_suggestion_chip")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        FolderIconBadge(
                            iconSpec = suggestedOption.id,
                            size = 28.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Sugestão: ${suggestedOption.label}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AnoteColors.TextPrimary
                        )
                    }
                }
            }

            // Color tone selector strip (adaptive Light/Dark tones)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Text(
                    text = if (selectedIconId == null) "ESCOLHA UM ÍCONE PARA PERSONALIZAR A COR" else "TOM DO ÍCONE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp,
                    color = AnoteColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val autoSelected = selectedToneId == null
                    val autoBg by animateColorAsState(
                        targetValue = if (autoSelected) AnoteColors.AmberDark else AnoteColors.BgCard,
                        animationSpec = tween(160),
                        label = "autoToneBg"
                    )
                    val autoText by animateColorAsState(
                        targetValue = if (autoSelected) Color.White else AnoteColors.TextPrimary,
                        animationSpec = tween(160),
                        label = "autoToneText"
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(autoBg)
                            .border(
                                width = 1.dp,
                                color = if (autoSelected) AnoteColors.AmberDark else AnoteColors.Divider,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .clickable(enabled = selectedIconId != null) {
                                selectedToneId = null
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("folder_tone_auto"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Auto",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedIconId != null) autoText else AnoteColors.TextTertiary
                        )
                    }

                    FolderIconCatalog.TONES.forEach { tone ->
                        val isSelected = selectedIconId != null && selectedToneId == tone.id
                        val enabled = selectedIconId != null
                        val swatchColor = tone.iconColor(isDark)
                        val swatchBgTop = tone.bgTop(isDark)
                        val swatchBgBottom = tone.bgBottom(isDark)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            swatchBgTop.copy(alpha = if (enabled) 1f else 0.45f),
                                            swatchBgBottom.copy(alpha = if (enabled) 1f else 0.45f)
                                        )
                                    )
                                )
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) swatchColor else tone.borderColor(isDark).copy(alpha = if (enabled) 1f else 0.45f),
                                    shape = CircleShape
                                )
                                .clickable(enabled = enabled) {
                                    selectedToneId = if (selectedToneId == tone.id) null else tone.id
                                }
                                .testTag("folder_tone_${tone.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isSelected) 20.dp else 14.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor.copy(alpha = if (enabled) 1f else 0.4f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = tone.label,
                                        tint = if (isDark) Color(0xFF0E0E12) else Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Icon search bar
            val searchInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AnoteColors.BgSearch)
                    .clickable(
                        interactionSource = searchInteraction,
                        indication = null
                    ) {}
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AnoteColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (iconQuery.isEmpty()) {
                        Text(
                            text = "Buscar ícone (casa, banco, carro, ia…)",
                            fontSize = 14.sp,
                            color = AnoteColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = iconQuery,
                        onValueChange = { iconQuery = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        ),
                        textStyle = TextStyle(fontSize = 14.sp, color = AnoteColors.TextPrimary),
                        cursorBrush = SolidColor(AnoteColors.AmberDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("folder_icon_search_input")
                    )
                }
                if (iconQuery.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { iconQuery = "" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Limpar busca de ícones",
                            tint = AnoteColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Category chips strip
            LazyRow(
                state = categoryRowState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(FolderIconCategory.entries) { index, cat ->
                    val active = selectedCategory == cat
                    val chipBg by animateColorAsState(
                        targetValue = if (active) AnoteColors.BrandGreen else AnoteColors.BgCard,
                        animationSpec = tween(150),
                        label = "catBg"
                    )
                    val chipText by animateColorAsState(
                        targetValue = if (active) Color.White else AnoteColors.TextPrimary,
                        animationSpec = tween(150),
                        label = "catText"
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(chipBg)
                            .border(
                                width = 1.dp,
                                color = if (active) AnoteColors.BrandGreen else AnoteColors.Divider,
                                shape = RoundedCornerShape(17.dp)
                            )
                            .clickable {
                                selectedCategory = cat
                                coroutineScope.launch {
                                    categoryRowState.animateScrollToItem(index)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("folder_icon_category_${cat.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cat.label,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = chipText,
                            maxLines = 1
                        )
                    }
                }
            }

            // Status bar above grid: icon count + quick jump to selected icon
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val countText = if (isGroupedAllView) {
                    "${FolderIconCatalog.ICONS.size} ícones em ${groupedSections.size} categorias"
                } else {
                    val c = filteredIcons.size
                    if (c == 1) "1 ícone encontrado" else "$c ícones"
                }
                Text(
                    text = countText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = AnoteColors.TextSecondary
                )
                if (selectedIconGridIndex != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                coroutineScope.launch {
                                    gridState.animateScrollToItem(selectedIconGridIndex)
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("folder_icon_jump_selected")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            tint = AnoteColors.AmberDark,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Ir para atual",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AnoteColors.AmberDark
                        )
                    }
                }
            }

            // Categorized modern icon gallery grid (isolated from ModalBottomSheet vertical drag)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = AnoteColors.BgCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 120.dp)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp)
                    .border(1.dp, AnoteColors.Divider, RoundedCornerShape(16.dp))
                    .nestedScroll(isolateSheetScroll)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(start = 10.dp, end = 22.dp, top = 10.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("folder_icon_gallery_grid")
                    ) {
                        if (isGroupedAllView) {
                            item(
                                key = "icon_default_folder",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                DefaultFolderOptionRow(
                                    selected = selectedIconId == null,
                                    onClick = {
                                        selectedIconId = null
                                        selectedToneId = null
                                    }
                                )
                            }

                            groupedSections.forEach { (category, sectionItems) ->
                                item(
                                    key = "section_${category.name}",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = category.label.uppercase(),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.6.sp,
                                            color = AnoteColors.TextSecondary
                                        )
                                        Text(
                                            text = "${sectionItems.size}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = AnoteColors.TextTertiary
                                        )
                                    }
                                }
                                items(sectionItems, key = { it.id }) { option ->
                                    val tileSpec = FolderIconCatalog.encode(option.id, selectedToneId)
                                    IconGalleryTile(
                                        label = option.label,
                                        selected = selectedIconId == option.id,
                                        iconSpec = tileSpec,
                                        testTag = "folder_icon_option_${option.id}",
                                        onClick = {
                                            selectedIconId = option.id
                                        }
                                    )
                                }
                            }
                        } else if (filteredIcons.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "icons_empty") {
                                Text(
                                    text = "Nenhum ícone encontrado para \"${iconQuery.trim()}\"",
                                    fontSize = 14.sp,
                                    color = AnoteColors.TextSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp, horizontal = 12.dp)
                                )
                            }
                        } else {
                            items(filteredIcons, key = { it.id }) { option ->
                                val tileSpec = FolderIconCatalog.encode(option.id, selectedToneId)
                                IconGalleryTile(
                                    label = option.label,
                                    selected = selectedIconId == option.id,
                                    iconSpec = tileSpec,
                                    testTag = "folder_icon_option_${option.id}",
                                    onClick = {
                                        selectedIconId = option.id
                                    }
                                )
                            }
                        }
                    }

                    IconGalleryScrollbar(
                        gridState = gridState,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }

            // Compact pencil + text color accessory bar anchored right above the keyboard
            AnimatedVisibility(
                visible = isNameFocused,
                enter = fadeIn(tween(150)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(120)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                FolderNameColorBar(
                    selectedColorHex = selectedNameColorHex,
                    isExpanded = isNameColorTrayExpanded,
                    isDark = isDark,
                    onToggleExpanded = { isNameColorTrayExpanded = !isNameColorTrayExpanded },
                    onSelectColor = { hex ->
                        selectedNameColorHex = if (hex != null && selectedNameColorHex.equals(hex, ignoreCase = true)) {
                            null
                        } else {
                            hex
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun FolderNameColorBar(
    selectedColorHex: String?,
    isExpanded: Boolean,
    isDark: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectColor: (String?) -> Unit
) {
    val activeIndicatorColor = FolderIconCatalog.resolveAdaptiveTextColor(
        rawHex = selectedColorHex,
        isDark = isDark,
        fallback = AnoteColors.TextSecondary
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(AnoteColors.BgAccessory.copy(alpha = 0.98f))
            .testTag("folder_name_color_bar")
    ) {
        HorizontalDivider(color = AnoteColors.Divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Pencil button (matches note editor pencil aesthetic with live active color underline)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isExpanded) AnoteColors.AmberDark.copy(alpha = 0.16f)
                        else Color.Transparent
                    )
                    .clickable(onClick = onToggleExpanded)
                    .testTag("folder_name_color_pencil_button"),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Cor do nome da pasta",
                        tint = if (selectedColorHex != null) activeIndicatorColor else AnoteColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (selectedColorHex != null) activeIndicatorColor
                                else AnoteColors.AmberDark
                            )
                    )
                }
            }

            if (isExpanded) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TEXT_COLOR_OPTIONS.forEachIndexed { idx, option ->
                        val dotColor = RichTextSpans.parseHexColor(option.hex) ?: Color.Black
                        val isSelected = selectedColorHex.equals(option.hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) AnoteColors.AmberDark.copy(alpha = 0.16f)
                                    else Color.Transparent
                                )
                                .clickable { onSelectColor(option.hex) }
                                .testTag("folder_name_color_option_$idx"),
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
                                    .semantics { contentDescription = "Cor da pasta ${option.name}" }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AnoteColors.BgCard)
                            .border(
                                width = 1.dp,
                                color = if (selectedColorHex == null) AnoteColors.AmberDark else AnoteColors.Divider,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectColor(null) }
                            .testTag("folder_name_color_reset_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatColorReset,
                            contentDescription = "Cor padrão do nome",
                            tint = if (selectedColorHex == null) AnoteColors.AmberDark else AnoteColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "Toque no lápis para escolher a cor do nome",
                    fontSize = 12.5.sp,
                    color = AnoteColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun DefaultFolderOptionRow(
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) AnoteColors.BgSelection else AnoteColors.BgGrouped.copy(alpha = 0.55f),
        animationSpec = tween(140),
        label = "defaultRowBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) AnoteColors.AmberDark else AnoteColors.Divider,
        animationSpec = tween(140),
        label = "defaultRowBorder"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("folder_icon_option_default")
    ) {
        FolderIconBadge(
            iconSpec = null,
            size = 36.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Padrão",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = AnoteColors.TextPrimary
            )
            Text(
                text = "Ícone clássico de pasta",
                fontSize = 11.5.sp,
                color = AnoteColors.TextSecondary
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(AnoteColors.AmberDark),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selecionado",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun IconGalleryScrollbar(
    gridState: LazyGridState,
    modifier: Modifier = Modifier
) {
    val canScroll by remember(gridState) {
        derivedStateOf { gridState.canScrollForward || gridState.canScrollBackward }
    }
    if (!canScroll) return

    val scope = rememberCoroutineScope()
    var isDragging by remember { mutableStateOf(false) }
    val isScrolling by remember(gridState) {
        derivedStateOf { gridState.isScrollInProgress }
    }
    val thumbWidthDp by animateFloatAsState(
        targetValue = when {
            isDragging -> 7f
            isScrolling -> 5.5f
            else -> 4f
        },
        animationSpec = tween(140),
        label = "iconScrollbarWidth"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            isDragging -> AnoteColors.AmberDark.copy(alpha = 0.92f)
            isScrolling -> AnoteColors.TextSecondary.copy(alpha = 0.72f)
            else -> AnoteColors.TextSecondary.copy(alpha = 0.42f)
        },
        animationSpec = tween(140),
        label = "iconScrollbarColor"
    )
    val scrollProgress by remember(gridState) {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val visible = layoutInfo.visibleItemsInfo
            if (total <= 0 || visible.isEmpty()) return@derivedStateOf 0f
            val first = visible.first()
            val last = visible.last()
            val visibleCount = (last.index - first.index + 1).coerceAtLeast(1)
            val scrollable = (total - visibleCount).coerceAtLeast(1)
            val avgHeight = visible.map { it.size.height }.average().toFloat().coerceAtLeast(1f)
            val inItem = (gridState.firstVisibleItemScrollOffset / avgHeight).coerceIn(0f, 1f)
            ((first.index + inItem) / scrollable).coerceIn(0f, 1f)
        }
    }

    val density = LocalDensity.current
    val minThumbPx = remember(density) { with(density) { 36.dp.toPx() } }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(22.dp)
            .padding(vertical = 8.dp)
            .testTag("folder_icon_scrollbar")
            .pointerInput(gridState, minThumbPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isDragging = true

                    fun jumpToY(y: Float) {
                        val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                        val fraction = (y / trackHeight).coerceIn(0f, 1f)
                        val total = gridState.layoutInfo.totalItemsCount
                        if (total > 0) {
                            val target = (fraction * (total - 1)).roundToInt().coerceIn(0, total - 1)
                            scope.launch {
                                gridState.scrollToItem(target)
                            }
                        }
                    }

                    jumpToY(down.position.y)
                    drag(down.id) { change ->
                        change.consume()
                        jumpToY(change.position.y)
                    }
                    isDragging = false
                }
            }
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }
        if (trackHeightPx <= 1f) return@BoxWithConstraints
        val safeMinThumbPx = minThumbPx.coerceAtMost(trackHeightPx)
        val total = gridState.layoutInfo.totalItemsCount.coerceAtLeast(1)
        val visible = gridState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        val thumbHeightPx = ((visible.toFloat() / total.toFloat()) * trackHeightPx)
            .coerceIn(safeMinThumbPx, trackHeightPx)
        val maxOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        val thumbOffsetPx = (scrollProgress * maxOffsetPx).roundToInt()

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 5.dp)
                .offset { IntOffset(0, thumbOffsetPx) }
                .width(thumbWidthDp.dp)
                .height(with(density) { thumbHeightPx.toDp() })
                .clip(RoundedCornerShape(4.dp))
                .background(thumbColor)
        )
    }
}

@Composable
private fun IconGalleryTile(
    label: String,
    selected: Boolean,
    iconSpec: String?,
    testTag: String,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) AnoteColors.BgSelection else Color.Transparent,
        animationSpec = tween(140),
        label = "tileBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) AnoteColors.AmberDark else Color.Transparent,
        animationSpec = tween(140),
        label = "tileBorder"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 82.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp)
            .testTag(testTag)
    ) {
        FolderIconBadge(
            iconSpec = iconSpec,
            size = 52.dp
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            lineHeight = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) AnoteColors.TextPrimary else AnoteColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
