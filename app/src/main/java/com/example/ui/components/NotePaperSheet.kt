package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.ui.theme.AnoteColors
import com.example.utils.RichTextSpans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TextColorSheet(
    pageColor: String?,
    onPickPage: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf(PaperCategory.ALL) }

    val wallpaperSections = remember(selectedCategory) {
        val categories = when (selectedCategory) {
            PaperCategory.ALL -> listOf(
                PaperCategory.WATERCOLOR,
                PaperCategory.BOTANICAL,
                PaperCategory.GEOMETRIC
            )
            PaperCategory.SOLIDS -> emptyList()
            else -> listOf(selectedCategory)
        }
        categories.mapNotNull { cat ->
            val items = WALLPAPER_OPTIONS.filter { it.category == cat }
            if (items.isEmpty()) null else cat to items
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
                .navigationBarsPadding()
                .padding(top = 14.dp, bottom = 12.dp)
        ) {
            // Header row: title + quick reset to Padrão
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Papéis da nota",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = AnoteColors.TextPrimary,
                        modifier = Modifier.testTag("page_paper_sheet_title")
                    )
                    Text(
                        text = "Cores sólidas e papéis decorados",
                        fontSize = 12.sp,
                        color = AnoteColors.TextSecondary
                    )
                }

                Box(
                    modifier = Modifier
                        .testTag("page_color_default_button")
                        .minimumInteractiveComponentSize()
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .border(
                            width = if (pageColor == null) 2.dp else 1.dp,
                            color = if (pageColor == null) AnoteColors.AmberDark else AnoteColors.Divider,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onPickPage(null) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Padrão",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (pageColor == null) AnoteColors.AmberDark else Color.Black
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Category filter pills
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(PaperCategory.entries) { category ->
                    val active = selectedCategory == category
                    Box(
                        modifier = Modifier
                            .testTag("paper_category_${category.name.lowercase()}")
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(if (active) AnoteColors.AmberDark else AnoteColors.BgCard)
                            .border(
                                width = 1.dp,
                                color = if (active) AnoteColors.AmberDark else AnoteColors.Divider,
                                shape = RoundedCornerShape(17.dp)
                            )
                            .clickable { selectedCategory = category }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = category.label,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) Color.White else AnoteColors.TextPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Solid page colors section
                if (selectedCategory == PaperCategory.ALL || selectedCategory == PaperCategory.SOLIDS) {
                    item(key = "solid_colors_section", span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            modifier = Modifier.padding(bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Página",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AnoteColors.TextSecondary
                                )
                                Text(
                                    text = "${PAGE_COLOR_OPTIONS.size} cores",
                                    fontSize = 11.sp,
                                    color = AnoteColors.TextTertiary
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PAGE_COLOR_OPTIONS.forEachIndexed { idx, c ->
                                    val parsed = RichTextSpans.parseHexColor(c.hex) ?: Color.Yellow
                                    val active = pageColor.equals(c.hex, ignoreCase = true)
                                    val isLightSwatch = parsed.luminance() > 0.72f
                                    Box(
                                        modifier = Modifier
                                            .testTag("page_color_option_$idx")
                                            .minimumInteractiveComponentSize()
                                            .size(40.dp)
                                            .shadow(if (active) 3.dp else 1.5.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(parsed)
                                            .border(
                                                width = if (active) 2.5.dp else 1.2.dp,
                                                color = when {
                                                    active -> AnoteColors.AmberDark
                                                    isLightSwatch -> AnoteColors.Divider
                                                    else -> Color.White
                                                },
                                                shape = CircleShape
                                            )
                                            .clickable { onPickPage(c.hex) }
                                            .semantics { contentDescription = "Cor ${c.name}" },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (active) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = if (isLightSwatch) Color.Black else Color.White,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Illustrated / textured / gradient wallpaper sections in 3-column preview cards
                wallpaperSections.forEach { (category, items) ->
                    item(key = "section_header_${category.name}", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = category.sectionTitle,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AnoteColors.TextSecondary
                            )
                            Text(
                                text = "${items.size} papéis",
                                fontSize = 11.sp,
                                color = AnoteColors.TextTertiary
                            )
                        }
                    }

                    items(items, key = { it.key }) { wallpaper ->
                        val active = pageColor == wallpaper.key
                        WallpaperPreviewCard(
                            wallpaper = wallpaper,
                            active = active,
                            onClick = { onPickPage(wallpaper.key) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                item(key = "bottom_spacer", span = { GridItemSpan(maxLineSpan) }) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun WallpaperPreviewCard(
    wallpaper: WallpaperOption,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageModel = remember(wallpaper.drawableRes) {
        ImageRequest.Builder(context)
            .data(wallpaper.drawableRes)
            .size(300, 400)
            .crossfade(false)
            .build()
    }
    Box(
        modifier = modifier
            .testTag("page_wallpaper_option_${wallpaper.key}")
            .aspectRatio(0.76f)
            .shadow(if (active) 4.dp else 1.5.dp, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (active) 2.5.dp else 1.dp,
                color = if (active) AnoteColors.AmberDark else AnoteColors.Divider,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Papel ${wallpaper.name}" }
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Subtle bottom gradient scrim for legible paper label
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.56f)
                        )
                    )
                )
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            Text(
                text = wallpaper.name,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(AnoteColors.AmberDark)
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Selecionado",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}
