package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TableData
import com.example.ui.theme.AnoteColors

@Composable
fun TableEditorCard(
    table: TableData,
    tableIndex: Int = 0,
    onChange: (TableData, String) -> Unit,
    onRemove: () -> Unit,
    enabled: Boolean = true,
    headerHighlightRanges: Map<Int, List<IntRange>> = emptyMap(),
    cellHighlightRanges: Map<Pair<Int, Int>, List<IntRange>> = emptyMap(),
    activeHeaderCol: Int? = null,
    activeCell: Pair<Int, Int>? = null
) {
    val suffix = if (tableIndex == 0) "" else "_$tableIndex"
    val latestTable by androidx.compose.runtime.rememberUpdatedState(table)
    val latestOnChange by androidx.compose.runtime.rememberUpdatedState(onChange)
    val highlightColor = AnoteColors.AmberDark.copy(alpha = 0.25f)
    val activeHighlightColor = AnoteColors.AmberDark.copy(alpha = 0.55f)

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = AnoteColors.BgCard,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .border(1.dp, AnoteColors.Divider, RoundedCornerShape(8.dp))
            .testTag("table_editor_card$suffix")
    ) {
        Column {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val colCount = table.headers.size.coerceAtLeast(1)
                val minColWidth = 120.dp
                val availableWidth = maxWidth
                val fitsAvailableWidth = minColWidth * colCount <= availableWidth
                val hScrollState = rememberScrollState()
                val tableContainerModifier = if (fitsAvailableWidth) {
                    Modifier.width(maxWidth)
                } else {
                    Modifier
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (fitsAvailableWidth) Modifier
                                else Modifier.horizontalScroll(hScrollState)
                            )
                    ) {
                        Column(modifier = tableContainerModifier) {
                            // Header row
                            Row(
                                modifier = Modifier
                                    .then(if (fitsAvailableWidth) Modifier.fillMaxWidth() else Modifier)
                                    .background(if (AnoteColors.isDark) AnoteColors.BgAccessory else AnoteColors.BgGrouped)
                            ) {
                                table.headers.forEachIndexed { colIndex, header ->
                                    androidx.compose.runtime.key(table.id, colIndex) {
                                        val cellWidthModifier = if (fitsAvailableWidth) {
                                            Modifier.weight(1f)
                                        } else {
                                            Modifier.width(minColWidth)
                                        }
                                        val ranges = headerHighlightRanges[colIndex].orEmpty()
                                        val isActiveCol = activeHeaderCol == colIndex
                                        TableCellEditor(
                                            tableId = table.id,
                                            cellKey = colIndex,
                                            value = header,
                                            placeholder = "Coluna ${colIndex + 1}",
                                            isHeader = true,
                                            enabled = enabled,
                                            highlightRanges = ranges,
                                            isActiveSearchCell = isActiveCol,
                                            highlightColor = highlightColor,
                                            activeHighlightColor = activeHighlightColor,
                                            onTextChange = { nextText ->
                                                val current = latestTable
                                                if (colIndex !in current.headers.indices) return@TableCellEditor
                                                val nextHeaders = current.headers.toMutableList().apply { set(colIndex, nextText) }
                                                latestOnChange(current.copy(headers = nextHeaders), "table_typing")
                                            },
                                            boxModifier = cellWidthModifier
                                                .testTag("table_header_cell${suffix}_$colIndex")
                                                .border(0.8.dp, if (isActiveCol) AnoteColors.AmberDark else AnoteColors.Divider)
                                                .padding(8.dp),
                                            inputTestTag = "table_header_input${suffix}_$colIndex"
                                        )
                                    }
                                }
                            }

                            // Body rows
                            table.rows.forEachIndexed { rowIndex, row ->
                                androidx.compose.runtime.key(table.id, rowIndex) {
                                    Row(
                                        modifier = if (fitsAvailableWidth) Modifier.fillMaxWidth() else Modifier
                                    ) {
                                        for (colIndex in 0 until colCount) {
                                            androidx.compose.runtime.key(colIndex) {
                                                val cell = row.getOrElse(colIndex) { "" }
                                                val cellWidthModifier = if (fitsAvailableWidth) {
                                                    Modifier.weight(1f)
                                                } else {
                                                    Modifier.width(minColWidth)
                                                }
                                                val ranges = cellHighlightRanges[rowIndex to colIndex].orEmpty()
                                                val isActiveCell = activeCell == (rowIndex to colIndex)
                                                TableCellEditor(
                                                    tableId = table.id,
                                                    cellKey = rowIndex * 1024 + colIndex,
                                                    value = cell,
                                                    placeholder = null,
                                                    isHeader = false,
                                                    enabled = enabled,
                                                    highlightRanges = ranges,
                                                    isActiveSearchCell = isActiveCell,
                                                    highlightColor = highlightColor,
                                                    activeHighlightColor = activeHighlightColor,
                                                    onTextChange = { nextText ->
                                                        val current = latestTable
                                                        if (rowIndex !in current.rows.indices) return@TableCellEditor
                                                        val curRow = current.rows[rowIndex]
                                                        val curColCount = current.headers.size.coerceAtLeast(1)
                                                        val normalizedRow = List(curColCount) { idx ->
                                                            if (idx == colIndex) nextText else curRow.getOrElse(idx) { "" }
                                                        }
                                                        val nextRows = current.rows.toMutableList().apply { set(rowIndex, normalizedRow) }
                                                        latestOnChange(current.copy(rows = nextRows), "table_typing")
                                                    },
                                                    boxModifier = cellWidthModifier
                                                        .testTag("table_cell${suffix}_${rowIndex}_${colIndex}")
                                                        .background(AnoteColors.BgCard)
                                                        .border(0.8.dp, if (isActiveCell) AnoteColors.AmberDark else AnoteColors.Divider)
                                                        .padding(8.dp),
                                                    inputTestTag = "table_cell_input${suffix}_${rowIndex}_${colIndex}"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!fitsAvailableWidth) {
                        val isScrolling = hScrollState.isScrollInProgress
                        val thumbColor by animateColorAsState(
                            targetValue = if (isScrolling) {
                                AnoteColors.AmberDark.copy(alpha = 0.85f)
                            } else {
                                AnoteColors.TextSecondary.copy(alpha = 0.55f)
                            },
                            animationSpec = tween(durationMillis = 150),
                            label = "tableHorizontalThumbColor"
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AnoteColors.BgCard)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("table_horizontal_scrollbar$suffix")
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                            ) {
                                val trackW = size.width
                                val trackH = size.height
                                if (trackW <= 0f || trackH <= 0f) return@Canvas
                                val radius = CornerRadius(trackH / 2f, trackH / 2f)
                                drawRoundRect(
                                    color = AnoteColors.Divider.copy(alpha = 0.5f),
                                    topLeft = Offset.Zero,
                                    size = Size(trackW, trackH),
                                    cornerRadius = radius
                                )
                                val maxScroll = hScrollState.maxValue
                                val minThumbPx = 32.dp.toPx()
                                val thumbW = if (maxScroll in 1 until Int.MAX_VALUE) {
                                    val totalW = trackW + maxScroll
                                    ((trackW / totalW) * trackW).coerceIn(minThumbPx, trackW * 0.85f)
                                } else {
                                    val ratio = (availableWidth.value / (minColWidth.value * colCount)).coerceIn(0.2f, 0.85f)
                                    (trackW * ratio).coerceIn(minThumbPx, trackW * 0.85f)
                                }
                                val fraction = if (maxScroll in 1 until Int.MAX_VALUE) {
                                    (hScrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                val thumbX = fraction * (trackW - thumbW)
                                drawRoundRect(
                                    color = thumbColor,
                                    topLeft = Offset(thumbX, 0f),
                                    size = Size(thumbW, trackH),
                                    cornerRadius = radius
                                )
                            }
                        }
                    }
                }
            }

            // Table controls
            if (enabled) {
                HorizontalDivider(color = AnoteColors.Divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AnoteColors.BgToolbar)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    val newRow = List(table.headers.size) { "" }
                                    onChange(table.copy(rows = table.rows + listOf(newRow)), "discrete")
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("table_add_row$suffix")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = AnoteColors.TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Linha", fontSize = 13.sp, color = AnoteColors.TextSecondary)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    val nextHeaders = table.headers + ""
                                    val nextRows = table.rows.map { it + "" }
                                    onChange(table.copy(headers = nextHeaders, rows = nextRows), "discrete")
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("table_add_col$suffix")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = AnoteColors.TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Coluna", fontSize = 13.sp, color = AnoteColors.TextSecondary)
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = onRemove)
                            .padding(horizontal = 4.dp)
                            .testTag("table_remove$suffix")
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = AnoteColors.RedDelete, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Excluir tabela", fontSize = 13.sp, color = AnoteColors.RedDelete)
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCellEditor(
    tableId: String,
    cellKey: Int,
    value: String,
    placeholder: String?,
    isHeader: Boolean,
    enabled: Boolean,
    highlightRanges: List<IntRange>,
    isActiveSearchCell: Boolean,
    highlightColor: androidx.compose.ui.graphics.Color,
    activeHighlightColor: androidx.compose.ui.graphics.Color,
    onTextChange: (String) -> Unit,
    boxModifier: Modifier,
    inputTestTag: String
) {
    var tfv by remember(tableId, cellKey) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    LaunchedEffect(value) {
        if (tfv.text != value) {
            tfv = TextFieldValue(value, TextRange(value.length))
        }
    }
    val visualTransformation = remember(highlightRanges, isActiveSearchCell, highlightColor, activeHighlightColor) {
        if (highlightRanges.isEmpty()) {
            androidx.compose.ui.text.input.VisualTransformation.None
        } else {
            androidx.compose.ui.text.input.VisualTransformation { text ->
                val highlighted = com.example.utils.InNoteSearch.applyHighlights(
                    source = text,
                    ranges = highlightRanges,
                    activeRange = if (isActiveSearchCell) highlightRanges.firstOrNull() else null,
                    highlightColor = highlightColor,
                    activeHighlightColor = activeHighlightColor
                )
                androidx.compose.ui.text.input.TransformedText(
                    highlighted,
                    androidx.compose.ui.text.input.OffsetMapping.Identity
                )
            }
        }
    }
    Box(modifier = boxModifier) {
        if (placeholder != null && tfv.text.isEmpty()) {
            Text(
                text = placeholder,
                fontSize = 15.sp,
                fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                color = AnoteColors.TextTertiary
            )
        }
        BasicTextField(
            value = tfv,
            onValueChange = { next ->
                if (!enabled) return@BasicTextField
                val textChanged = next.text != tfv.text
                tfv = next
                if (textChanged) {
                    onTextChange(next.text)
                }
            },
            readOnly = !enabled,
            textStyle = TextStyle(
                fontSize = 15.sp,
                fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                color = AnoteColors.TextPrimary
            ),
            visualTransformation = visualTransformation,
            cursorBrush = SolidColor(AnoteColors.AmberDark),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(inputTestTag)
        )
    }
}


