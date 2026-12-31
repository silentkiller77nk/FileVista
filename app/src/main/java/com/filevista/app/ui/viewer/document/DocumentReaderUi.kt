package com.filevista.app.ui.viewer.document

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.filevista.app.R
import com.filevista.app.data.preview.DocxParser
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.engine.document.DocumentNavigationHelper
import com.filevista.app.engine.document.DocumentOutlineItem
import com.filevista.app.engine.document.DocumentSearchMatch
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.ReadingPalette
import com.filevista.app.ui.theme.ReadingTheme
import com.filevista.app.ui.theme.toPalette
import com.filevista.app.ui.viewer.FloatingPillBar
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 150L
private const val MAX_DISPLAY_LINE_CHARS = 10_000

private val MATCH_HIGHLIGHT_COLOR = Color(0xFFFDE68A)
private val ACTIVE_MATCH_HIGHLIGHT_COLOR = Color(0xFFF59E0B)

private val SEPIA_PDF_COLOR_MATRIX = ColorMatrix(
    floatArrayOf(
        0.96f, 0.04f, 0.00f, 0f, 0f,
        0.02f, 0.91f, 0.02f, 0f, 0f,
        0.00f, 0.04f, 0.78f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
)

private val DARK_PDF_COLOR_MATRIX = ColorMatrix(
    floatArrayOf(
        -0.86f, 0f, 0f, 0f, 232f,
        0f, -0.86f, 0f, 0f, 234f,
        0f, 0f, -0.82f, 0f, 238f,
        0f, 0f, 0f, 1f, 0f
    )
)

/**
 * Studio 1 reader for rich reflowable documents (DOCX, ODT, RTF, DOC).
 * Preserves [TestTags.PREVIEW_DOCX] on the root container.
 */
@Composable
fun RichDocumentReaderUi(
    content: PreviewContent.Docx,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    showSettingsSheet: Boolean,
    onDismissSettingsSheet: () -> Unit,
    onRequestSettingsSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAppDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var readingThemeName by rememberSaveable {
        mutableStateOf(if (isAppDark) ReadingTheme.DARK.name else ReadingTheme.DAY.name)
    }
    val readingTheme = ReadingTheme.entries.firstOrNull { it.name == readingThemeName } ?: ReadingTheme.DAY
    val palette = readingTheme.toPalette()

    var fontSizeSp by rememberSaveable { mutableFloatStateOf(15f) }
    var useSerif by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeMatchIndex by rememberSaveable { mutableIntStateOf(0) }
    var showOutlineSheet by rememberSaveable { mutableStateOf(false) }
    var previewScopeDismissed by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val outlineItems = remember(content.blocks) {
        DocumentNavigationHelper.extractOutline(content)
    }
    var matches by remember(content.blocks) { mutableStateOf<List<DocumentSearchMatch>>(emptyList()) }
    LaunchedEffect(content.blocks, searchQuery, searchOpen) {
        if (!searchOpen || searchQuery.isBlank()) {
            matches = emptyList()
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        matches = withContext(Dispatchers.Default) {
            DocumentNavigationHelper.searchDocument(content.blocks, searchQuery)
        }
    }
    val matchesByBlock = remember(matches) {
        matches.withIndex().groupBy(keySelector = { it.value.blockIndex }, valueTransform = { it })
    }

    LaunchedEffect(searchQuery) {
        activeMatchIndex = 0
    }
    LaunchedEffect(activeMatchIndex, matches) {
        val target = matches.getOrNull(activeMatchIndex) ?: return@LaunchedEffect
        listState.animateScrollToItem(target.blockIndex)
    }

    val currentSectionIndex by remember(content.blocks.size) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, content.blocks.size.coerceAtLeast(1))
        }
    }
    val fontFamily = if (useSerif) FontFamily.Serif else FontFamily.SansSerif

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backdrop)
            .testTag(TestTags.PREVIEW_DOCX)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(visible = searchOpen) {
                DocumentSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    matchCount = matches.size,
                    activeIndex = activeMatchIndex,
                    onPrev = {
                        if (matches.isNotEmpty()) {
                            activeMatchIndex = (activeMatchIndex - 1 + matches.size) % matches.size
                        }
                    },
                    onNext = {
                        if (matches.isNotEmpty()) {
                            activeMatchIndex = (activeMatchIndex + 1) % matches.size
                        }
                    },
                    onClose = {
                        searchQuery = ""
                        onCloseSearch()
                    }
                )
            }

            if (!previewScopeDismissed) {
                OfflinePreviewScopeChip(
                    label = "Offline text & table preview",
                    palette = palette,
                    onDismiss = { previewScopeDismissed = true }
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.paper,
                    border = BorderStroke(1.dp, palette.border),
                    shadowElevation = 3.dp
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        SelectionContainer(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 18.dp,
                                    end = 18.dp,
                                    top = 20.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(content.blocks) { index, block ->
                                    RichDocumentBlockItem(
                                        block = block,
                                        palette = palette,
                                        fontSizeSp = fontSizeSp,
                                        fontFamily = fontFamily,
                                        blockMatches = matchesByBlock[index].orEmpty(),
                                        activeMatchGlobalIndex = activeMatchIndex
                                    )
                                }
                            }
                        }
                        if (content.truncated) {
                            Text(
                                text = stringResource(
                                    R.string.preview_docx_truncated,
                                    DocxParser.DEFAULT_MAX_BLOCKS
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        FloatingPillBar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
        ) {
            IconButton(
                onClick = { showOutlineSheet = true },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                    contentDescription = "Document outline",
                    tint = if (outlineItems.isNotEmpty()) {
                        FileVistaTheme.colors.primaryAccent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "$currentSectionIndex / ${content.blocks.size}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            ReadingThemePill(
                selected = readingTheme,
                onSelect = { readingThemeName = it.name }
            )
            FontSizePillButton(
                fontSizeSp = fontSizeSp.toInt(),
                onClick = onRequestSettingsSheet
            )
        }
    }

    if (showOutlineSheet) {
        DocumentOutlineBottomSheet(
            items = outlineItems,
            onSelectItem = { item ->
                showOutlineSheet = false
                scope.launch { listState.animateScrollToItem(item.blockIndex) }
            },
            onDismiss = { showOutlineSheet = false }
        )
    }

    if (showSettingsSheet) {
        ReadingSettingsBottomSheet(
            fontSizeSp = fontSizeSp,
            onFontSizeChange = { fontSizeSp = it },
            useSerif = useSerif,
            onSerifChange = { useSerif = it },
            readingTheme = readingTheme,
            onThemeChange = { readingThemeName = it.name },
            onDismiss = onDismissSettingsSheet
        )
    }
}

/**
 * Studio 1 reader for plain text (`TXT`) and Markdown (`MD`).
 * Preserves [TestTags.PREVIEW_TEXT] (for TXT) and [TestTags.PREVIEW_MARKDOWN] (for MD).
 */
@Composable
fun TextDocumentReaderUi(
    content: PreviewContent.Text,
    isMarkdown: Boolean,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    showSettingsSheet: Boolean,
    onDismissSettingsSheet: () -> Unit,
    onRequestSettingsSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAppDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var readingThemeName by rememberSaveable {
        mutableStateOf(if (isAppDark) ReadingTheme.DARK.name else ReadingTheme.DAY.name)
    }
    val readingTheme = ReadingTheme.entries.firstOrNull { it.name == readingThemeName } ?: ReadingTheme.DAY
    val palette = readingTheme.toPalette()

    var fontSizeSp by rememberSaveable { mutableFloatStateOf(15f) }
    var useSerif by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeMatchIndex by rememberSaveable { mutableIntStateOf(0) }
    var showOutlineSheet by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val lines = remember(content.value) { content.value.split('\n').map { it.trimEnd('\r') } }
    val hasLongLines = remember(lines) { lines.any { it.length > MAX_DISPLAY_LINE_CHARS } }
    val outlineItems = remember(content.value, isMarkdown) {
        if (isMarkdown) {
            DocumentNavigationHelper.extractMarkdownOutline(content.value)
        } else {
            emptyList()
        }
    }
    var matches by remember(lines) { mutableStateOf<List<DocumentSearchMatch>>(emptyList()) }
    LaunchedEffect(lines, searchQuery, searchOpen) {
        if (!searchOpen || searchQuery.isBlank()) {
            matches = emptyList()
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        matches = withContext(Dispatchers.Default) {
            DocumentNavigationHelper.searchPlainText(lines, searchQuery)
        }
    }
    val matchesByLine = remember(matches) {
        matches.withIndex().groupBy(keySelector = { it.value.blockIndex }, valueTransform = { it })
    }

    LaunchedEffect(searchQuery) {
        activeMatchIndex = 0
    }
    LaunchedEffect(activeMatchIndex, matches) {
        val target = matches.getOrNull(activeMatchIndex) ?: return@LaunchedEffect
        listState.animateScrollToItem(target.blockIndex)
    }

    val currentLineIndex by remember(lines.size) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, lines.size.coerceAtLeast(1))
        }
    }
    val fontFamily = if (useSerif) FontFamily.Serif else FontFamily.SansSerif
    val rootTestTag = if (isMarkdown) TestTags.PREVIEW_MARKDOWN else TestTags.PREVIEW_TEXT

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backdrop)
            .testTag(rootTestTag)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(visible = searchOpen) {
                DocumentSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    matchCount = matches.size,
                    activeIndex = activeMatchIndex,
                    onPrev = {
                        if (matches.isNotEmpty()) {
                            activeMatchIndex = (activeMatchIndex - 1 + matches.size) % matches.size
                        }
                    },
                    onNext = {
                        if (matches.isNotEmpty()) {
                            activeMatchIndex = (activeMatchIndex + 1) % matches.size
                        }
                    },
                    onClose = {
                        searchQuery = ""
                        onCloseSearch()
                    }
                )
            }

            content.warning?.let { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            if (hasLongLines) {
                Text(
                    text = "Long lines (>10,000 chars) are truncated for fast offline preview.",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.paper,
                    border = BorderStroke(1.dp, palette.border),
                    shadowElevation = 3.dp
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        SelectionContainer(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            val lineStates = remember(lines, isMarkdown) {
                                if (isMarkdown) computeMarkdownLineMeta(lines) else emptyList()
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 18.dp,
                                    end = 18.dp,
                                    top = 20.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(if (isMarkdown) 6.dp else 2.dp)
                            ) {
                                itemsIndexed(lines) { index, line ->
                                    if (line.length > MAX_DISPLAY_LINE_CHARS) {
                                        Text(
                                            text = "${line.substring(0, MAX_DISPLAY_LINE_CHARS)}…",
                                            fontSize = fontSizeSp.sp,
                                            lineHeight = (fontSizeSp * 1.48f).sp,
                                            fontFamily = fontFamily,
                                            color = palette.text,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        val lineMatches = matchesByLine[index].orEmpty()
                                        if (isMarkdown) {
                                            MarkdownPaperLine(
                                                line = line,
                                                inCodeFence = lineStates.getOrNull(index) ?: false,
                                                palette = palette,
                                                fontSizeSp = fontSizeSp,
                                                fontFamily = fontFamily,
                                                lineMatches = lineMatches,
                                                activeMatchGlobalIndex = activeMatchIndex
                                            )
                                        } else {
                                            Text(
                                                text = highlightMatches(
                                                    text = line.ifEmpty { " " },
                                                    matches = lineMatches,
                                                    activeGlobalIndex = activeMatchIndex,
                                                    baseTextColor = palette.text
                                                ),
                                                fontSize = fontSizeSp.sp,
                                                lineHeight = (fontSizeSp * 1.48f).sp,
                                                fontFamily = fontFamily,
                                                color = palette.text,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (content.truncated) {
                            Text(
                                text = stringResource(R.string.preview_text_truncated),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryText,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        FloatingPillBar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
        ) {
            if (isMarkdown) {
                IconButton(
                    onClick = { showOutlineSheet = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                        contentDescription = "Document outline",
                        tint = if (outlineItems.isNotEmpty()) {
                            FileVistaTheme.colors.primaryAccent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Text(
                text = "$currentLineIndex / ${lines.size}",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            ReadingThemePill(
                selected = readingTheme,
                onSelect = { readingThemeName = it.name }
            )
            FontSizePillButton(
                fontSizeSp = fontSizeSp.toInt(),
                onClick = onRequestSettingsSheet
            )
        }
    }

    if (showOutlineSheet) {
        DocumentOutlineBottomSheet(
            items = outlineItems,
            onSelectItem = { item ->
                showOutlineSheet = false
                scope.launch { listState.animateScrollToItem(item.blockIndex) }
            },
            onDismiss = { showOutlineSheet = false }
        )
    }

    if (showSettingsSheet) {
        ReadingSettingsBottomSheet(
            fontSizeSp = fontSizeSp,
            onFontSizeChange = { fontSizeSp = it },
            useSerif = useSerif,
            onSerifChange = { useSerif = it },
            readingTheme = readingTheme,
            onThemeChange = { readingThemeName = it.name },
            onDismiss = onDismissSettingsSheet
        )
    }
}

enum class PdfReadMode {
    CONTINUOUS_SCROLL,
    HORIZONTAL_SWIPE
}

/**
 * Studio 1 reader for high-DPI PDF pages supporting Continuous Vertical Scroll,
 * Horizontal Swipe, right-side fast page scrubber, GPU-accelerated pinch/double-tap zoom
 * with debounced sharp re-render, and tap-to-toggle immersive chrome.
 * Preserves [TestTags.PREVIEW_PDF], [TestTags.PREVIEW_PDF_PREV_PAGE],
 * [TestTags.PREVIEW_PDF_NEXT_PAGE], [TestTags.PREVIEW_PDF_PAGE_LABEL],
 * [TestTags.PREVIEW_ZOOM_OUT], [TestTags.PREVIEW_ZOOM_IN], and [TestTags.PREVIEW_ZOOM_LABEL].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PdfDocumentReaderUi(
    content: PreviewContent.Pdf,
    isPaging: Boolean,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onSelectPage: (Int) -> Unit,
    zoomKey: String,
    chromeVisible: Boolean,
    onToggleChrome: () -> Unit,
    modifier: Modifier = Modifier,
    getCachedPageBitmap: ((Int) -> android.graphics.Bitmap?)? = null,
    onLoadPageBitmap: (suspend (Int) -> android.graphics.Bitmap?)? = null,
    onPrefetchNeighbors: ((Int, Int) -> Unit)? = null,
    onRequestSharpPage: (suspend (Int, Float) -> android.graphics.Bitmap?)? = null
) {
    val pageCount = content.pageCount.coerceAtLeast(1)
    val isAppDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var readingThemeName by rememberSaveable {
        mutableStateOf(if (isAppDark) ReadingTheme.DARK.name else ReadingTheme.DAY.name)
    }
    val readingTheme = ReadingTheme.entries.firstOrNull { it.name == readingThemeName } ?: ReadingTheme.DAY
    val palette = readingTheme.toPalette()

    var readModeName by rememberSaveable(zoomKey) {
        mutableStateOf(PdfReadMode.CONTINUOUS_SCROLL.name)
    }
    val readMode = PdfReadMode.entries.firstOrNull { it.name == readModeName }
        ?: PdfReadMode.CONTINUOUS_SCROLL

    var rotationDegrees by rememberSaveable(zoomKey) { mutableIntStateOf(0) }
    var currentPage by rememberSaveable(zoomKey) {
        mutableIntStateOf(content.pageIndex.coerceIn(0, pageCount - 1))
    }
    var showJumpDialog by rememberSaveable { mutableStateOf(false) }

    val initialAspect = remember(content.bitmap) {
        if (!content.bitmap.isRecycled && content.bitmap.height > 0 && content.bitmap.width > 0) {
            (content.bitmap.width.toFloat() / content.bitmap.height.toFloat()).coerceIn(0.4f, 2.5f)
        } else {
            0.707f
        }
    }
    var pageAspectRatio by remember(zoomKey) { mutableFloatStateOf(initialAspect) }

    // GPU-accelerated zoom/pan state read directly in graphicsLayer {} so pinch frames avoid recomposition.
    val zoomState = remember(zoomKey) { mutableFloatStateOf(zoom.coerceIn(1f, 4f)) }
    val panXState = remember(zoomKey) { mutableFloatStateOf(0f) }
    val panYState = remember(zoomKey) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val isZoomed by remember(zoomKey) { derivedStateOf { zoomState.floatValue > 1.02f } }

    var sharpOverride by remember(zoomKey) {
        mutableStateOf<Pair<Int, android.graphics.Bitmap>?>(null)
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage.coerceIn(0, pageCount - 1))
    val pagerState = rememberPagerState(
        initialPage = currentPage.coerceIn(0, pageCount - 1),
        pageCount = { pageCount }
    )
    val scope = rememberCoroutineScope()

    val pdfColorFilter = when (readingTheme) {
        ReadingTheme.DAY -> null
        ReadingTheme.SEPIA -> ColorFilter.colorMatrix(SEPIA_PDF_COLOR_MATRIX)
        ReadingTheme.DARK -> ColorFilter.colorMatrix(DARK_PDF_COLOR_MATRIX)
    }
    val paperColor = if (readingTheme == ReadingTheme.DARK) Color(0xFF151922) else Color.White

    fun applyZoom(nextZoom: Float) {
        val clamped = nextZoom.coerceIn(1f, 4f)
        zoomState.floatValue = clamped
        if (clamped <= 1.02f) {
            panXState.floatValue = 0f
            panYState.floatValue = 0f
            sharpOverride = null
        } else {
            val maxX = ((containerSize.width * (clamped - 1f)) / 2f).coerceAtLeast(0f)
            val maxY = ((containerSize.height * (clamped - 1f)) / 2f).coerceAtLeast(0f)
            panXState.floatValue = panXState.floatValue.coerceIn(-maxX, maxX)
            panYState.floatValue = panYState.floatValue.coerceIn(-maxY, maxY)
        }
    }

    fun jumpToPage(target: Int) {
        val safeTarget = target.coerceIn(0, pageCount - 1)
        applyZoom(1f)
        onZoomChange(1f)
        sharpOverride = null
        currentPage = safeTarget
        scope.launch {
            if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
                listState.scrollToItem(safeTarget)
            } else {
                pagerState.scrollToPage(safeTarget)
            }
        }
        onPrefetchNeighbors?.invoke(safeTarget, pageCount)
        if (onLoadPageBitmap == null) {
            onSelectPage(safeTarget)
        }
    }

    // Sync external zoom button/reset changes into local GPU state.
    LaunchedEffect(zoom) {
        val clamped = zoom.coerceIn(1f, 4f)
        if (kotlin.math.abs(clamped - zoomState.floatValue) > 0.02f) {
            applyZoom(clamped)
        }
    }

    // Push settled zoom value up to parent so badge/state stay accurate without per-frame recomposition.
    LaunchedEffect(zoomKey) {
        snapshotFlow { zoomState.floatValue }
            .distinctUntilChanged()
            .collectLatest { value ->
                delay(80L)
                onZoomChange(value)
            }
    }

    // Request a sharper bounded RGB_565 render after pinch/double-tap settles without flashing blank.
    LaunchedEffect(currentPage, zoomKey, onRequestSharpPage) {
        if (sharpOverride?.first != currentPage) {
            sharpOverride = null
        }
        if (onRequestSharpPage == null) return@LaunchedEffect
        snapshotFlow { zoomState.floatValue }
            .distinctUntilChanged()
            .collectLatest { settledZoom ->
                if (settledZoom <= 1.08f) {
                    sharpOverride = null
                } else {
                    delay(180L)
                    val sharpened = onRequestSharpPage(currentPage, settledZoom)
                    if (sharpened != null && !sharpened.isRecycled) {
                        sharpOverride = currentPage to sharpened
                    }
                }
            }
    }

    // Track current page in active navigation mode and trigger neighbor prefetching.
    LaunchedEffect(readMode, listState, pagerState, pageCount) {
        if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect { index ->
                    val safe = index.coerceIn(0, pageCount - 1)
                    currentPage = safe
                    onPrefetchNeighbors?.invoke(safe, pageCount)
                }
        } else {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { index ->
                    val safe = index.coerceIn(0, pageCount - 1)
                    currentPage = safe
                    onPrefetchNeighbors?.invoke(safe, pageCount)
                }
        }
    }

    // Keep exact page position when toggling between Continuous Scroll and Horizontal Swipe.
    LaunchedEffect(readMode) {
        applyZoom(1f)
        if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
            listState.scrollToItem(currentPage.coerceIn(0, pageCount - 1))
        } else {
            pagerState.scrollToPage(currentPage.coerceIn(0, pageCount - 1))
        }
    }

    // Sync single-page fallback mode when ViewModel updates content.pageIndex.
    LaunchedEffect(content.pageIndex, onLoadPageBitmap) {
        if (onLoadPageBitmap == null) {
            currentPage = content.pageIndex.coerceIn(0, pageCount - 1)
        }
    }

    val currentOnToggleChrome by rememberUpdatedState(onToggleChrome)
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextZoom = (zoomState.floatValue * zoomChange).coerceIn(1f, 4f)
        zoomState.floatValue = nextZoom
        if (nextZoom <= 1.02f) {
            panXState.floatValue = 0f
            panYState.floatValue = 0f
        } else {
            val maxX = ((containerSize.width * (nextZoom - 1f)) / 2f).coerceAtLeast(0f)
            val maxY = ((containerSize.height * (nextZoom - 1f)) / 2f).coerceAtLeast(0f)
            panXState.floatValue = (panXState.floatValue + panChange.x).coerceIn(-maxX, maxX)
            panYState.floatValue = (panYState.floatValue + panChange.y).coerceIn(-maxY, maxY)
        }
    }

    val backdropColor = if (readingTheme == ReadingTheme.DARK) {
        Color(0xFF0D1117)
    } else {
        palette.backdrop
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backdropColor)
    ) {
        if (isPaging) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            )
        }

        // Interactive GPU-transformed PDF viewport; tap toggles chrome, double-tap zooms 1x <-> 2.25x.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { containerSize = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { currentOnToggleChrome() },
                        onDoubleTap = {
                            val nextZoom = if (zoomState.floatValue > 1.25f) 1f else 2.25f
                            applyZoom(nextZoom)
                            onZoomChange(nextZoom)
                        }
                    )
                }
                .transformable(
                    state = transformState,
                    canPan = { zoomState.floatValue > 1.02f }
                )
                .testTag(TestTags.PREVIEW_PDF)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomState.floatValue
                        scaleY = zoomState.floatValue
                        translationX = panXState.floatValue
                        translationY = panYState.floatValue
                        rotationZ = rotationDegrees.toFloat()
                    }
            ) {
                if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
                    LazyColumn(
                        state = listState,
                        userScrollEnabled = !isZoomed,
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = if (pageCount > 3) 26.dp else 12.dp,
                            top = 12.dp,
                            bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(count = pageCount, key = { it }) { pageIdx ->
                            val seedBitmap = if (pageIdx == content.pageIndex) {
                                content.bitmap
                            } else {
                                getCachedPageBitmap?.invoke(pageIdx)
                            }
                            val sharpBitmap = sharpOverride?.takeIf { it.first == pageIdx }?.second
                            PdfPageSurfaceItem(
                                pageIndex = pageIdx,
                                pageCount = pageCount,
                                seedBitmap = seedBitmap,
                                sharpBitmap = sharpBitmap,
                                aspectRatio = pageAspectRatio,
                                onAspectRatioMeasured = { measured ->
                                    if (pageIdx == content.pageIndex || pageAspectRatio == 0.707f) {
                                        pageAspectRatio = measured
                                    }
                                },
                                loadPageBitmap = onLoadPageBitmap,
                                paperColor = paperColor,
                                borderColor = palette.border,
                                secondaryTextColor = palette.secondaryText,
                                colorFilter = pdfColorFilter,
                                fillMaxHeight = false
                            )
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isZoomed,
                        pageSpacing = 12.dp,
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = if (pageCount > 3) 26.dp else 12.dp,
                            top = 12.dp,
                            bottom = 96.dp
                        ),
                        modifier = Modifier.fillMaxSize()
                    ) { pageIdx ->
                        val seedBitmap = if (pageIdx == content.pageIndex) {
                            content.bitmap
                        } else {
                            getCachedPageBitmap?.invoke(pageIdx)
                        }
                        val sharpBitmap = sharpOverride?.takeIf { it.first == pageIdx }?.second
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            PdfPageSurfaceItem(
                                pageIndex = pageIdx,
                                pageCount = pageCount,
                                seedBitmap = seedBitmap,
                                sharpBitmap = sharpBitmap,
                                aspectRatio = pageAspectRatio,
                                onAspectRatioMeasured = { measured ->
                                    if (pageIdx == content.pageIndex || pageAspectRatio == 0.707f) {
                                        pageAspectRatio = measured
                                    }
                                },
                                loadPageBitmap = onLoadPageBitmap,
                                paperColor = paperColor,
                                borderColor = palette.border,
                                secondaryTextColor = palette.secondaryText,
                                colorFilter = pdfColorFilter,
                                fillMaxHeight = true
                            )
                        }
                    }
                }
            }
        }

        // Right-side fast page scrubber for multi-page PDFs (> 3 pages).
        if (pageCount > 3) {
            PdfFastPageScrubber(
                currentPage = currentPage,
                pageCount = pageCount,
                visible = chromeVisible,
                onJumpCommitted = ::jumpToPage,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 20.dp, bottom = 92.dp, end = 4.dp)
            )
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp, start = 8.dp, end = 8.dp)
        ) {
            FloatingPillBar(
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                // Scroll / Swipe mode toggle.
                IconButton(
                    onClick = {
                        readModeName = if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
                            PdfReadMode.HORIZONTAL_SWIPE.name
                        } else {
                            PdfReadMode.CONTINUOUS_SCROLL.name
                        }
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
                            Icons.Default.ViewStream
                        } else {
                            Icons.Default.AutoStories
                        },
                        contentDescription = if (readMode == PdfReadMode.CONTINUOUS_SCROLL) {
                            "Switch to horizontal swipe mode"
                        } else {
                            "Switch to continuous scroll mode"
                        },
                        tint = FileVistaTheme.colors.primaryAccent,
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    onClick = { jumpToPage(currentPage - 1) },
                    enabled = currentPage > 0 && !isPaging,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag(TestTags.PREVIEW_PDF_PREV_PAGE)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = stringResource(R.string.cd_prev_page),
                        modifier = Modifier.size(19.dp)
                    )
                }
                Text(
                    text = stringResource(
                        R.string.preview_pdf_page,
                        currentPage + 1,
                        pageCount
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showJumpDialog = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag(TestTags.PREVIEW_PDF_PAGE_LABEL)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
                IconButton(
                    onClick = { jumpToPage(currentPage + 1) },
                    enabled = currentPage < pageCount - 1 && !isPaging,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag(TestTags.PREVIEW_PDF_NEXT_PAGE)
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = stringResource(R.string.cd_next_page),
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(modifier = Modifier.width(2.dp))
                ReadingThemePill(
                    selected = readingTheme,
                    onSelect = { readingThemeName = it.name },
                    compact = true
                )
                Spacer(modifier = Modifier.width(2.dp))

                IconButton(
                    onClick = {
                        val next = (zoomState.floatValue - 0.25f).coerceAtLeast(1f)
                        applyZoom(next)
                        onZoomChange(next)
                    },
                    enabled = isZoomed,
                    modifier = Modifier
                        .size(30.dp)
                        .testTag(TestTags.PREVIEW_ZOOM_OUT)
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = stringResource(R.string.cd_zoom_out),
                        modifier = Modifier.size(17.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.preview_zoom_percent, (zoomState.floatValue * 100).toInt()),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isZoomed) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isZoomed) {
                        FileVistaTheme.colors.primaryAccent
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            applyZoom(1f)
                            onZoomChange(1f)
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag(TestTags.PREVIEW_ZOOM_LABEL)
                )
                IconButton(
                    onClick = {
                        val next = (zoomState.floatValue + 0.25f).coerceAtMost(4f)
                        applyZoom(next)
                        onZoomChange(next)
                    },
                    enabled = zoomState.floatValue < 3.98f,
                    modifier = Modifier
                        .size(30.dp)
                        .testTag(TestTags.PREVIEW_ZOOM_IN)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.cd_zoom_in),
                        modifier = Modifier.size(17.dp)
                    )
                }

                IconButton(
                    onClick = {
                        rotationDegrees = (rotationDegrees + 90) % 360
                        panXState.floatValue = 0f
                        panYState.floatValue = 0f
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = "Rotate PDF 90 degrees",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if (showJumpDialog) {
        JumpToPdfPageDialog(
            currentPage = currentPage + 1,
            pageCount = pageCount,
            onJump = { oneBasedPage ->
                showJumpDialog = false
                jumpToPage((oneBasedPage - 1).coerceIn(0, pageCount - 1))
            },
            onDismiss = { showJumpDialog = false }
        )
    }
}

@Composable
private fun PdfPageSurfaceItem(
    pageIndex: Int,
    pageCount: Int,
    seedBitmap: android.graphics.Bitmap?,
    sharpBitmap: android.graphics.Bitmap?,
    aspectRatio: Float,
    onAspectRatioMeasured: (Float) -> Unit,
    loadPageBitmap: (suspend (Int) -> android.graphics.Bitmap?)?,
    paperColor: Color,
    borderColor: Color,
    secondaryTextColor: Color,
    colorFilter: ColorFilter?,
    fillMaxHeight: Boolean
) {
    var renderedBitmap by remember(pageIndex, seedBitmap) { mutableStateOf(seedBitmap) }

    LaunchedEffect(pageIndex, loadPageBitmap) {
        val current = renderedBitmap
        if (current != null && !current.isRecycled) {
            if (current.height > 0 && current.width > 0) {
                onAspectRatioMeasured((current.width.toFloat() / current.height.toFloat()).coerceIn(0.4f, 2.5f))
            }
            return@LaunchedEffect
        }
        if (loadPageBitmap != null) {
            val loaded = loadPageBitmap(pageIndex)
            if (loaded != null && !loaded.isRecycled) {
                renderedBitmap = loaded
                if (loaded.height > 0 && loaded.width > 0) {
                    onAspectRatioMeasured((loaded.width.toFloat() / loaded.height.toFloat()).coerceIn(0.4f, 2.5f))
                }
            }
        }
    }

    val displayBitmap = sharpBitmap?.takeIf { !it.isRecycled }
        ?: renderedBitmap?.takeIf { !it.isRecycled }
    val cardAspect = if (displayBitmap != null && displayBitmap.height > 0 && displayBitmap.width > 0) {
        (displayBitmap.width.toFloat() / displayBitmap.height.toFloat()).coerceIn(0.4f, 2.5f)
    } else {
        aspectRatio
    }

    val shape = RoundedCornerShape(14.dp)
    val boxModifier = if (fillMaxHeight) {
        Modifier
            .fillMaxSize()
            .shadow(elevation = 4.dp, shape = shape)
            .background(paperColor, shape)
            .border(1.dp, borderColor, shape)
            .clip(shape)
    } else {
        Modifier
            .fillMaxWidth()
            .aspectRatio(cardAspect)
            .shadow(elevation = 4.dp, shape = shape)
            .background(paperColor, shape)
            .border(1.dp, borderColor, shape)
            .clip(shape)
    }

    Box(modifier = boxModifier, contentAlignment = Alignment.Center) {
        if (displayBitmap != null && !displayBitmap.isRecycled) {
            val imageBitmap = remember(displayBitmap) { displayBitmap.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = stringResource(R.string.preview_pdf_page, pageIndex + 1, pageCount),
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = "Page ${pageIndex + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = secondaryTextColor
            )
        }
    }
}

@Composable
private fun PdfFastPageScrubber(
    currentPage: Int,
    pageCount: Int,
    visible: Boolean,
    onJumpCommitted: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var trackHeightPx by remember { mutableIntStateOf(1) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var scrubPage by remember { mutableIntStateOf(currentPage) }

    val density = LocalDensity.current
    val thumbSizeDp = 34.dp
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }
    val usablePx = (trackHeightPx - thumbSizePx).coerceAtLeast(1f)
    val fraction = if (isDragging) {
        dragFraction
    } else {
        if (pageCount > 1) currentPage.toFloat() / (pageCount - 1).toFloat() else 0f
    }
    val thumbOffsetY = (fraction * usablePx).roundToInt()

    val showScrubber = visible || isDragging
    AnimatedVisibility(
        visible = showScrubber,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(124.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            // Subtle vertical track line
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(24.dp)
                    .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1) }
                    .pointerInput(pageCount, usablePx) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                val frac = (offset.y / usablePx).coerceIn(0f, 1f)
                                dragFraction = frac
                                scrubPage = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val frac = (change.position.y / usablePx).coerceIn(0f, 1f)
                                dragFraction = frac
                                scrubPage = (frac * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                            },
                            onDragEnd = {
                                isDragging = false
                                onJumpCommitted(scrubPage)
                            },
                            onDragCancel = {
                                isDragging = false
                            }
                        )
                    },
                contentAlignment = Alignment.TopCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                )
                Box(
                    modifier = Modifier
                        .offset { IntOffset(x = 0, y = thumbOffsetY) }
                        .size(width = 18.dp, height = thumbSizeDp)
                        .shadow(3.dp, RoundedCornerShape(9.dp))
                        .clip(RoundedCornerShape(9.dp))
                        .background(FileVistaTheme.colors.primaryAccent)
                )
            }

            if (isDragging) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xE60F172A),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .padding(end = 30.dp)
                        .offset { IntOffset(x = 0, y = thumbOffsetY) }
                ) {
                    Text(
                        text = "Page ${scrubPage + 1} / $pageCount",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RichDocumentBlockItem(
    block: PreviewContent.DocxBlock,
    palette: ReadingPalette,
    fontSizeSp: Float,
    fontFamily: FontFamily,
    blockMatches: List<IndexedValue<DocumentSearchMatch>>,
    activeMatchGlobalIndex: Int
) {
    val headingLevel = block.headingLevel
    val text = block.text
    val trimmed = text.trimStart()

    when {
        headingLevel != null -> {
            val multiplier = when (headingLevel) {
                1 -> 1.48f
                2 -> 1.28f
                3 -> 1.14f
                else -> 1.05f
            }
            val weight = if (headingLevel <= 2) FontWeight.Bold else FontWeight.SemiBold
            Text(
                text = highlightMatches(text, blockMatches, activeMatchGlobalIndex, palette.text),
                fontSize = (fontSizeSp * multiplier).sp,
                lineHeight = (fontSizeSp * multiplier * 1.28f).sp,
                fontWeight = weight,
                fontFamily = fontFamily,
                color = palette.text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (headingLevel == 1) 8.dp else 4.dp, bottom = 2.dp)
                    .semantics { heading() }
            )
        }
        text.contains(" | ") -> {
            val columns = text.split(" | ")
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                shape = RoundedCornerShape(8.dp),
                color = palette.backdrop.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    columns.forEachIndexed { idx, cell ->
                        if (idx > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 8.dp)
                                    .width(1.dp)
                                    .height(20.dp)
                                    .background(palette.border)
                            )
                        }
                        Text(
                            text = cell.trim(),
                            fontSize = (fontSizeSp * 0.9f).sp,
                            fontFamily = fontFamily,
                            color = palette.text,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
        isCalloutBlock(trimmed) -> {
            val cleaned = if (trimmed.startsWith("> ")) trimmed.removePrefix("> ") else trimmed
            val offsetShift = text.length - cleaned.length
            val shiftedMatches = if (offsetShift == 0) {
                blockMatches
            } else {
                blockMatches.mapNotNull { indexed ->
                    val s = indexed.value.startOffset - offsetShift
                    val e = indexed.value.endOffset - offsetShift
                    if (s >= 0 && e <= cleaned.length) {
                        IndexedValue(indexed.index, indexed.value.copy(startOffset = s, endOffset = e))
                    } else null
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FileVistaTheme.colors.primaryAccent.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(FileVistaTheme.colors.primaryAccent)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = highlightMatches(cleaned, shiftedMatches, activeMatchGlobalIndex, palette.text),
                    fontSize = (fontSizeSp * 0.95f).sp,
                    lineHeight = (fontSizeSp * 1.42f).sp,
                    fontFamily = fontFamily,
                    fontStyle = FontStyle.Italic,
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        trimmed.startsWith("• ") || trimmed.startsWith("- ") -> {
            val leadingSpaces = text.takeWhile { it == ' ' }.length
            val indentDp = ((leadingSpaces / 2).coerceAtMost(4) * 12).dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = indentDp)
            ) {
                Text(
                    text = "•",
                    fontSize = fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    color = FileVistaTheme.colors.primaryAccent,
                    modifier = Modifier.padding(end = 8.dp)
                )
                val bodyStart = text.indexOf(trimmed.first()) + 1
                val body = text.substring(bodyStart).trimStart()
                val shift = text.length - body.length
                val shiftedMatches = blockMatches.mapNotNull { indexed ->
                    val s = indexed.value.startOffset - shift
                    val e = indexed.value.endOffset - shift
                    if (s >= 0 && e <= body.length) {
                        IndexedValue(indexed.index, indexed.value.copy(startOffset = s, endOffset = e))
                    } else null
                }
                Text(
                    text = highlightMatches(body, shiftedMatches, activeMatchGlobalIndex, palette.text),
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.48f).sp,
                    fontFamily = fontFamily,
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        else -> {
            Text(
                text = highlightMatches(text, blockMatches, activeMatchGlobalIndex, palette.text),
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.5f).sp,
                fontFamily = fontFamily,
                color = palette.text,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun isCalloutBlock(trimmed: String): Boolean =
    trimmed.startsWith("> ") ||
        trimmed.startsWith("Note:", ignoreCase = true) ||
        trimmed.startsWith("Tip:", ignoreCase = true) ||
        trimmed.startsWith("Warning:", ignoreCase = true) ||
        trimmed.startsWith("Important:", ignoreCase = true)

private fun computeMarkdownLineMeta(lines: List<String>): List<Boolean> {
    val result = ArrayList<Boolean>(lines.size)
    var inFence = false
    for (line in lines) {
        val trimmed = line.trimStart()
        val isFenceDelimiter = trimmed.startsWith("```") || trimmed.startsWith("~~~")
        if (isFenceDelimiter) {
            result.add(true)
            inFence = !inFence
        } else {
            result.add(inFence)
        }
    }
    return result
}

@Composable
private fun MarkdownPaperLine(
    line: String,
    inCodeFence: Boolean,
    palette: ReadingPalette,
    fontSizeSp: Float,
    fontFamily: FontFamily,
    lineMatches: List<IndexedValue<DocumentSearchMatch>>,
    activeMatchGlobalIndex: Int
) {
    val trimmed = line.trimStart()
    when {
        trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
            Text(
                text = trimmed,
                fontSize = (fontSizeSp * 0.78f).sp,
                fontFamily = FontFamily.Monospace,
                color = palette.secondaryText
            )
        }
        inCodeFence -> {
            Text(
                text = highlightMatches(line.ifEmpty { " " }, lineMatches, activeMatchGlobalIndex, palette.text),
                fontSize = (fontSizeSp * 0.88f).sp,
                fontFamily = FontFamily.Monospace,
                color = palette.text,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.backdrop.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        trimmed.startsWith("#") && trimmed.takeWhile { it == '#' }.length in 1..6 &&
            trimmed.getOrNull(trimmed.takeWhile { it == '#' }.length) == ' ' -> {
            val level = trimmed.takeWhile { it == '#' }.length
            val title = trimmed.substring(level).trim()
            val mult = when (level) {
                1 -> 1.48f
                2 -> 1.28f
                3 -> 1.14f
                else -> 1.05f
            }
            Text(
                text = highlightMatches(title, emptyList(), activeMatchGlobalIndex, palette.text),
                fontSize = (fontSizeSp * mult).sp,
                lineHeight = (fontSizeSp * mult * 1.28f).sp,
                fontWeight = if (level <= 2) FontWeight.Bold else FontWeight.SemiBold,
                fontFamily = fontFamily,
                color = palette.text,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp)
                    .semantics { heading() }
            )
        }
        trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
            HorizontalDivider(
                thickness = 1.dp,
                color = palette.border,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }
        trimmed.startsWith("> ") -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(FileVistaTheme.colors.primaryAccent.copy(alpha = 0.08f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .background(FileVistaTheme.colors.primaryAccent)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = trimmed.removePrefix("> "),
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.44f).sp,
                    fontStyle = FontStyle.Italic,
                    fontFamily = fontFamily,
                    color = palette.text
                )
            }
        }
        trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "•",
                    fontSize = fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    color = FileVistaTheme.colors.primaryAccent,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(
                    text = highlightMatches(
                        trimmed.substring(2),
                        emptyList(),
                        activeMatchGlobalIndex,
                        palette.text
                    ),
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.46f).sp,
                    fontFamily = fontFamily,
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        else -> {
            Text(
                text = highlightMatches(line.ifEmpty { " " }, lineMatches, activeMatchGlobalIndex, palette.text),
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.48f).sp,
                fontFamily = fontFamily,
                color = palette.text,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun highlightMatches(
    text: String,
    matches: List<IndexedValue<DocumentSearchMatch>>,
    activeGlobalIndex: Int,
    baseTextColor: Color
): AnnotatedString {
    if (matches.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (indexed in matches) {
            val start = indexed.value.startOffset.coerceIn(0, text.length)
            val end = indexed.value.endOffset.coerceIn(start, text.length)
            if (end > start) {
                val isActive = indexed.index == activeGlobalIndex
                addStyle(
                    style = SpanStyle(
                        background = if (isActive) ACTIVE_MATCH_HIGHLIGHT_COLOR else MATCH_HIGHLIGHT_COLOR,
                        color = Color(0xFF111827),
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    start = start,
                    end = end
                )
                // Keep unused parameter quiet if future theming uses it.
                if (baseTextColor == Color.Unspecified) Unit
            }
        }
    }
}

@Composable
private fun OfflinePreviewScopeChip(
    label: String,
    palette: ReadingPalette,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.paper,
            border = BorderStroke(1.dp, palette.border)
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss preview note",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DocumentSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCount: Int,
    activeIndex: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(extendedColors.chromeSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("Find in document…") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNext() }),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (query.isBlank()) "" else if (matchCount == 0) "0" else "${activeIndex + 1}/$matchCount",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            IconButton(
                onClick = onPrev,
                enabled = matchCount > 0,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match")
            }
            IconButton(
                onClick = onNext,
                enabled = matchCount > 0,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match")
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close search")
            }
        }
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
    }
}

@Composable
private fun ReadingThemePill(
    selected: ReadingTheme,
    onSelect: (ReadingTheme) -> Unit,
    compact: Boolean = false
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ThemeSegmentChip(
            label = if (compact) "D" else "Day",
            swatch = Color(0xFFFFFFFF),
            selected = selected == ReadingTheme.DAY,
            compact = compact,
            onClick = { onSelect(ReadingTheme.DAY) }
        )
        ThemeSegmentChip(
            label = if (compact) "S" else "Sepia",
            swatch = Color(0xFFF3E6CE),
            selected = selected == ReadingTheme.SEPIA,
            compact = compact,
            onClick = { onSelect(ReadingTheme.SEPIA) }
        )
        ThemeSegmentChip(
            label = if (compact) "N" else "Dark",
            swatch = Color(0xFF151922),
            selected = selected == ReadingTheme.DARK,
            compact = compact,
            onClick = { onSelect(ReadingTheme.DARK) }
        )
    }
}

@Composable
private fun ThemeSegmentChip(
    label: String,
    swatch: Color,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) FileVistaTheme.colors.paperSurface else Color.Transparent
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (compact) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) FileVistaTheme.colors.primaryAccent else Color(0xFF94A3B8),
                        shape = CircleShape
                    )
            )
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FontSizePillButton(
    fontSizeSp: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "Aa",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "$fontSizeSp",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentOutlineBottomSheet(
    items: List<DocumentOutlineItem>,
    onSelectItem: (DocumentOutlineItem) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Outline",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            if (items.isEmpty()) {
                Text(
                    text = "No headings found in this document.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(items) { _, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectItem(item) }
                                .padding(
                                    start = (((item.level - 1).coerceIn(0, 4)) * 14).dp + 8.dp,
                                    end = 8.dp,
                                    top = 10.dp,
                                    bottom = 10.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.title,
                                style = if (item.level <= 2) {
                                    MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                                } else {
                                    MaterialTheme.typography.bodySmall
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingSettingsBottomSheet(
    fontSizeSp: Float,
    onFontSizeChange: (Float) -> Unit,
    useSerif: Boolean,
    onSerifChange: (Boolean) -> Unit,
    readingTheme: ReadingTheme,
    onThemeChange: (ReadingTheme) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Reading Settings",
                style = MaterialTheme.typography.titleLarge
            )
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Font size", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "${fontSizeSp.toInt()} sp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Slider(
                    value = fontSizeSp,
                    onValueChange = onFontSizeChange,
                    valueRange = 12f..24f,
                    steps = 11
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (!useSerif) {
                        FileVistaTheme.colors.primaryAccent.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    border = if (!useSerif) {
                        BorderStroke(1.dp, FileVistaTheme.colors.primaryAccent)
                    } else null,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSerifChange(false) }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Sans Serif",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = if (!useSerif) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (useSerif) {
                        FileVistaTheme.colors.primaryAccent.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    border = if (useSerif) {
                        BorderStroke(1.dp, FileVistaTheme.colors.primaryAccent)
                    } else null,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSerifChange(true) }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Serif",
                            fontFamily = FontFamily.Serif,
                            fontWeight = if (useSerif) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Paper theme", style = MaterialTheme.typography.labelLarge)
                ReadingThemePill(
                    selected = readingTheme,
                    onSelect = onThemeChange
                )
            }
        }
    }
}

@Composable
private fun JumpToPdfPageDialog(
    currentPage: Int,
    pageCount: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(currentPage.toString()) }
    val parsed = input.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..pageCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to page") },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { value -> input = value.filter { it.isDigit() } },
                singleLine = true,
                label = { Text("Page (1–$pageCount)") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(
                    onGo = { if (valid) onJump(parsed) }
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (valid) onJump(parsed) },
                enabled = valid
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
