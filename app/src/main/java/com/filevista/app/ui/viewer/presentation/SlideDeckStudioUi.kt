package com.filevista.app.ui.viewer.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filevista.app.R
import com.filevista.app.data.preview.PptxParser
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.viewer.FloatingPillBar
import kotlinx.coroutines.launch

private val PRESENTATION_ORANGE = Color(0xFFF97316)

/**
 * Studio 3 (Slide Deck Studio) viewer for `PPTX`, `ODP`, and `PPT` presentations.
 * Preserves [TestTags.PREVIEW_PPTX] on the root container.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideDeckStudioUi(
    content: PreviewContent.Pptx,
    modifier: Modifier = Modifier
) {
    val extendedColors = FileVistaTheme.colors
    val slides = content.slides
    val scope = rememberCoroutineScope()

    if (slides.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(extendedColors.canvasBackdrop)
                .testTag(TestTags.PREVIEW_PPTX),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.preview_pptx_empty_slide),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    var savedSlideIndex by rememberSaveable(slides.size) { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(
        initialPage = savedSlideIndex.coerceIn(0, slides.lastIndex),
        pageCount = { slides.size }
    )
    val filmstripState = rememberLazyListState()
    var showNotesSheet by rememberSaveable { mutableStateOf(false) }
    var previewScopeDismissed by rememberSaveable { mutableStateOf(false) }

    val currentIndex = pagerState.currentPage.coerceIn(0, slides.lastIndex)
    val currentSlide = slides[currentIndex]
    val hasNotes = !currentSlide.notes.isNullOrBlank()

    LaunchedEffect(currentIndex) {
        savedSlideIndex = currentIndex
        filmstripState.animateScrollToItem(currentIndex)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(extendedColors.canvasBackdrop)
            .testTag(TestTags.PREVIEW_PPTX)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!previewScopeDismissed) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = extendedColors.chromeSurface,
                        border = BorderStroke(1.dp, extendedColors.borderHairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Offline text & table preview",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { previewScopeDismissed = true },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss preview note",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Main 16:9 Stage with HorizontalPager
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    pageSpacing = 12.dp,
                    modifier = Modifier.fillMaxSize()
                ) { pageIndex ->
                    SlideStageCard(
                        slide = slides[pageIndex],
                        totalSlides = slides.size
                    )
                }
            }

            if (content.truncated) {
                Text(
                    text = stringResource(R.string.preview_pptx_truncated, PptxParser.DEFAULT_MAX_SLIDES),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .align(Alignment.CenterHorizontally)
                )
            }

            // Thumbnail Filmstrip Rail
            HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = extendedColors.chromeSurface
            ) {
                LazyRow(
                    state = filmstripState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 72.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(slides, key = { _, slide -> slide.slideNumber }) { index, slide ->
                        val isActive = index == currentIndex
                        val snippet = remember(slide.groups) {
                            slide.groups.firstOrNull { it.isTitle }?.text
                                ?: slide.groups.firstOrNull()?.text
                                ?: "Slide ${slide.slideNumber}"
                        }
                        Surface(
                            modifier = Modifier
                                .width(108.dp)
                                .aspectRatio(16f / 9f)
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = extendedColors.paperSurface,
                            border = BorderStroke(
                                width = if (isActive) 2.dp else 1.dp,
                                color = if (isActive) PRESENTATION_ORANGE else extendedColors.borderHairline
                            ),
                            shadowElevation = if (isActive) 3.dp else 0.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${slide.slideNumber}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        ),
                                        color = if (isActive) {
                                            PRESENTATION_ORANGE
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    if (!slide.notes.isNullOrBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(PRESENTATION_ORANGE)
                                        )
                                    }
                                }
                                Text(
                                    text = snippet,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Bottom Control Pill
        FloatingPillBar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        pagerState.animateScrollToPage((currentIndex - 1).coerceAtLeast(0))
                    }
                },
                enabled = currentIndex > 0,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "Previous slide",
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "Slide ${currentSlide.slideNumber} / ${slides.size}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            IconButton(
                onClick = {
                    scope.launch {
                        pagerState.animateScrollToPage((currentIndex + 1).coerceAtMost(slides.lastIndex))
                    }
                },
                enabled = currentIndex < slides.lastIndex,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Next slide",
                    modifier = Modifier.size(20.dp)
                )
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(18.dp)
                    .background(extendedColors.borderHairline)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (hasNotes) PRESENTATION_ORANGE.copy(alpha = 0.14f) else Color.Transparent
                    )
                    .clickable { showNotesSheet = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = "Speaker notes",
                        tint = if (hasNotes) PRESENTATION_ORANGE else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Notes",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (hasNotes) PRESENTATION_ORANGE else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasNotes) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(PRESENTATION_ORANGE)
                        )
                    }
                }
            }
        }
    }

    if (showNotesSheet) {
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Speaker Notes · Slide ${currentSlide.slideNumber}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
                if (hasNotes) {
                    Text(
                        text = currentSlide.notes.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Text(
                        text = "No speaker notes on this slide.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SlideStageCard(
    slide: PreviewContent.PptxSlide,
    totalSlides: Int
) {
    val extendedColors = FileVistaTheme.colors
    var zoom by remember(slide.slideNumber) { mutableFloatStateOf(1f) }
    var panOffset by remember(slide.slideNumber) { mutableStateOf(Offset.Zero) }
    val currentZoom by rememberUpdatedState(zoom)

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (currentZoom * zoomChange).coerceIn(1f, 3f)
        zoom = next
        panOffset = if (next <= 1f) {
            Offset.Zero
        } else {
            Offset(
                x = (panOffset.x + panChange.x).coerceIn(-360f, 360f),
                y = (panOffset.y + panChange.y).coerceIn(-220f, 220f)
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clipToBounds()
                .pointerInput(slide.slideNumber) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (currentZoom > 1.2f) {
                                zoom = 1f
                                panOffset = Offset.Zero
                            } else {
                                zoom = 1.8f
                            }
                        }
                    )
                }
                .transformable(state = transformState)
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = panOffset.x
                    translationY = panOffset.y
                },
            shape = RoundedCornerShape(16.dp),
            color = extendedColors.paperSurface,
            border = BorderStroke(1.dp, extendedColors.borderHairline),
            shadowElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Warm accent top strip
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(PRESENTATION_ORANGE)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "SLIDE ${slide.slideNumber} OF $totalSlides",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        ),
                        color = PRESENTATION_ORANGE
                    )

                    if (slide.groups.isEmpty()) {
                        Text(
                            text = stringResource(R.string.preview_pptx_empty_slide),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        slide.groups.forEach { group ->
                            when {
                                group.isTitle -> {
                                    Text(
                                        text = group.text,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 24.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.semantics { heading() }
                                    )
                                }
                                group.text.contains(" | ") -> {
                                    val cols = group.text.split(" | ")
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = extendedColors.canvasBackdrop.copy(alpha = 0.65f),
                                        border = BorderStroke(1.dp, extendedColors.borderHairline),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            cols.forEach { cell ->
                                                Text(
                                                    text = cell.trim(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    group.text.split('\n').filter { it.isNotBlank() }.forEach { line ->
                                        val cleaned = line.trimStart().removePrefix("• ").removePrefix("- ")
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 7.dp, end = 8.dp)
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(PRESENTATION_ORANGE)
                                            )
                                            Text(
                                                text = cleaned,
                                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
