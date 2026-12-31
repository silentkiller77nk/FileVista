package com.filevista.app.ui.viewer.code

import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.engine.code.CodeLanguage
import com.filevista.app.engine.code.CodeStudioSchemes
import com.filevista.app.engine.code.SoraCodeLanguage
import com.filevista.app.engine.code.StructuredNode
import com.filevista.app.engine.code.StructuredNodeType
import com.filevista.app.engine.code.StructuredParseResult
import com.filevista.app.engine.code.StructuredTreeParser
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class CodeViewMode {
    CODE,
    TREE
}

private enum class LogSeverityFilter {
    ALL,
    ERROR,
    WARN,
    INFO
}

private data class LogLineAnalysis(
    val errorCount: Int,
    val warnCount: Int,
    val infoCount: Int,
    val lines: List<Pair<LogSeverityFilter?, String>>
)

private val LOG_ERROR_REGEX = Regex("""\b(ERROR|FATAL|SEVERE)\b""", RegexOption.IGNORE_CASE)
private val LOG_WARN_REGEX = Regex("""\b(WARN|WARNING)\b""", RegexOption.IGNORE_CASE)
private val LOG_INFO_REGEX = Regex("""\bINFO\b""", RegexOption.IGNORE_CASE)

private fun analyzeLogLines(source: String): LogLineAnalysis {
    val rawLines = source.split('\n')
    var errors = 0
    var warns = 0
    var infos = 0
    val tagged = ArrayList<Pair<LogSeverityFilter?, String>>(rawLines.size)
    for (line in rawLines) {
        val severity = when {
            LOG_ERROR_REGEX.containsMatchIn(line) -> {
                errors++
                LogSeverityFilter.ERROR
            }
            LOG_WARN_REGEX.containsMatchIn(line) -> {
                warns++
                LogSeverityFilter.WARN
            }
            LOG_INFO_REGEX.containsMatchIn(line) -> {
                infos++
                LogSeverityFilter.INFO
            }
            else -> null
        }
        tagged.add(severity to line)
    }
    return LogLineAnalysis(
        errorCount = errors,
        warnCount = warns,
        infoCount = infos,
        lines = tagged
    )
}

private const val MAX_EDITOR_LINE_CHARS = 10_000
private const val SYNC_LINE_GUARD_MAX_BYTES = 256 * 1024

private sealed interface LineGuardState {
    data object Checking : LineGuardState
    data object SafeForEditor : LineGuardState
    data class Truncated(val lines: List<String>) : LineGuardState
}

private fun inspectAndTruncateLongLines(source: String): LineGuardState {
    var lineStart = 0
    var hasLongLine = false
    val len = source.length
    while (lineStart <= len) {
        val lineEnd = source.indexOf('\n', lineStart).let { if (it < 0) len else it }
        val contentEnd = if (lineEnd > lineStart && source[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
        if (contentEnd - lineStart > MAX_EDITOR_LINE_CHARS) {
            hasLongLine = true
            break
        }
        if (lineEnd >= len) break
        lineStart = lineEnd + 1
    }
    if (!hasLongLine) return LineGuardState.SafeForEditor

    val lines = ArrayList<String>()
    lineStart = 0
    while (lineStart <= len) {
        val lineEnd = source.indexOf('\n', lineStart).let { if (it < 0) len else it }
        val contentEnd = if (lineEnd > lineStart && source[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
        if (contentEnd - lineStart > MAX_EDITOR_LINE_CHARS) {
            lines.add("${source.substring(lineStart, lineStart + MAX_EDITOR_LINE_CHARS)}…")
        } else {
            lines.add(source.substring(lineStart, contentEnd))
        }
        if (lineEnd >= len) break
        lineStart = lineEnd + 1
    }
    return LineGuardState.Truncated(lines)
}

private data class EditorBoundState(
    val source: String,
    val language: CodeLanguage,
    val isDarkScheme: Boolean,
    val wordWrap: Boolean
)

/**
 * Studio 6 (Code & Config Studio) read-only viewer powered by Sora Editor 0.23.4,
 * pure-Kotlin O(n) incremental lexing, and collapsible JSON/YAML tree navigation.
 */
@Composable
fun CodeStudioUi(
    content: PreviewContent.Text,
    formattedSize: String,
    modifier: Modifier = Modifier
) {
    val codeLanguage = remember(content.language) { CodeLanguage.fromLabel(content.language) }
    val supportsTree = codeLanguage == CodeLanguage.JSON || codeLanguage == CodeLanguage.YAML
    val isLog = codeLanguage == CodeLanguage.LOG
    val isAppDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var viewMode by rememberSaveable(codeLanguage) { mutableStateOf(CodeViewMode.CODE) }
    var logFilter by rememberSaveable(content.value.hashCode()) { mutableStateOf(LogSeverityFilter.ALL) }
    var useDarkCodeTheme by rememberSaveable(isAppDark) { mutableStateOf(isAppDark) }
    var wordWrap by rememberSaveable { mutableStateOf(false) }
    var cursorLine by rememberSaveable { mutableIntStateOf(1) }
    var cursorCol by rememberSaveable { mutableIntStateOf(1) }
    var bannerDismissed by rememberSaveable(content.warning, content.truncated) {
        mutableStateOf(false)
    }
    var copiedPathNotice by remember { mutableStateOf<String?>(null) }

    var logAnalysis by remember(content.value, isLog) { mutableStateOf<LogLineAnalysis?>(null) }
    LaunchedEffect(content.value, isLog) {
        if (!isLog) {
            logAnalysis = null
            return@LaunchedEffect
        }
        logAnalysis = withContext(Dispatchers.Default) {
            analyzeLogLines(content.value)
        }
    }

    var displayedSource by remember(content.value, isLog) { mutableStateOf(content.value) }
    LaunchedEffect(content.value, logAnalysis, logFilter, isLog) {
        val analysis = logAnalysis
        if (!isLog || analysis == null || logFilter == LogSeverityFilter.ALL) {
            displayedSource = content.value
            return@LaunchedEffect
        }
        displayedSource = withContext(Dispatchers.Default) {
            val filtered = analysis.lines
                .asSequence()
                .filter { it.first == logFilter }
                .map { it.second }
                .joinToString("\n")
            filtered.ifEmpty { "No ${logFilter.name} log lines matched." }
        }
    }

    val syncLineGuard = remember(displayedSource) {
        if (displayedSource.length <= SYNC_LINE_GUARD_MAX_BYTES) {
            inspectAndTruncateLongLines(displayedSource)
        } else {
            null
        }
    }
    val lineGuardState by produceState<LineGuardState>(
        initialValue = syncLineGuard ?: LineGuardState.Checking,
        key1 = displayedSource
    ) {
        value = syncLineGuard ?: withContext(Dispatchers.Default) {
            inspectAndTruncateLongLines(displayedSource)
        }
    }

    val infoMessage = remember(content.warning, content.truncated) {
        when {
            !content.warning.isNullOrBlank() -> content.warning
            content.truncated -> "Large file: showing the first 2 MB."
            else -> null
        }
    }

    LaunchedEffect(copiedPathNotice) {
        if (copiedPathNotice != null) {
            kotlinx.coroutines.delay(1_800L)
            copiedPathNotice = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_TEXT)
    ) {
        if (!bannerDismissed && infoMessage != null) {
            StudioNoticeStrip(
                message = infoMessage,
                onDismiss = { bannerDismissed = true }
            )
        }

        if (supportsTree) {
            CodeTreeModeStrip(
                selectedMode = viewMode,
                onSelectMode = { viewMode = it },
                copiedPathNotice = copiedPathNotice
            )
        }

        val currentLogAnalysis = logAnalysis
        if (isLog && currentLogAnalysis != null) {
            LogSeverityFilterStrip(
                analysis = currentLogAnalysis,
                selected = logFilter,
                onSelect = { logFilter = it }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                supportsTree && viewMode == CodeViewMode.TREE -> {
                    StructuredTreeViewer(
                        source = content.value,
                        language = codeLanguage,
                        darkSurface = useDarkCodeTheme,
                        onPathCopied = { path -> copiedPathNotice = "Copied $path" }
                    )
                }
                else -> {
                    when (val guard = lineGuardState) {
                        LineGuardState.Checking -> {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                                color = FileVistaTheme.colors.primaryAccent
                            )
                        }
                        is LineGuardState.Truncated -> {
                            TruncatedPlainLinesView(
                                lines = guard.lines,
                                darkSurface = useDarkCodeTheme,
                                wordWrap = wordWrap
                            )
                        }
                        LineGuardState.SafeForEditor -> {
                            SoraReadOnlyCodeView(
                                source = displayedSource,
                                language = codeLanguage,
                                darkScheme = useDarkCodeTheme,
                                wordWrap = wordWrap,
                                onCursorChanged = { line, col ->
                                    cursorLine = line
                                    cursorCol = col
                                }
                            )
                        }
                    }
                }
            }
        }

        CodeUtilityBar(
            wordWrap = wordWrap,
            onToggleWordWrap = { wordWrap = !wordWrap },
            darkCodeTheme = useDarkCodeTheme,
            onToggleTheme = { useDarkCodeTheme = !useDarkCodeTheme },
            cursorLine = cursorLine,
            cursorCol = cursorCol,
            formattedSize = formattedSize,
            showCursor = !(supportsTree && viewMode == CodeViewMode.TREE) &&
                lineGuardState is LineGuardState.SafeForEditor
        )
    }
}

@Composable
private fun StudioNoticeStrip(
    message: String,
    onDismiss: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extendedColors.primaryAccent.copy(alpha = 0.10f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = extendedColors.primaryAccent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Dismiss notice",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
}

@Composable
private fun CodeTreeModeStrip(
    selectedMode: CodeViewMode,
    onSelectMode: (CodeViewMode) -> Unit,
    copiedPathNotice: String?
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(extendedColors.chromeSurface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SegmentedTabChip(
                    label = "Code",
                    selected = selectedMode == CodeViewMode.CODE,
                    onClick = { onSelectMode(CodeViewMode.CODE) }
                )
                SegmentedTabChip(
                    label = "Tree",
                    selected = selectedMode == CodeViewMode.TREE,
                    onClick = { onSelectMode(CodeViewMode.TREE) }
                )
            }
            if (copiedPathNotice != null) {
                Text(
                    text = copiedPathNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = extendedColors.primaryAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
    }
}

@Composable
private fun LogSeverityFilterStrip(
    analysis: LogLineAnalysis,
    selected: LogSeverityFilter,
    onSelect: (LogSeverityFilter) -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(extendedColors.chromeSurface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LogFilterChip(
                label = "All",
                accentColor = extendedColors.primaryAccent,
                selected = selected == LogSeverityFilter.ALL,
                onClick = { onSelect(LogSeverityFilter.ALL) }
            )
            LogFilterChip(
                label = "ERROR (${analysis.errorCount})",
                accentColor = Color(0xFFEF4444),
                selected = selected == LogSeverityFilter.ERROR,
                onClick = { onSelect(LogSeverityFilter.ERROR) }
            )
            LogFilterChip(
                label = "WARN (${analysis.warnCount})",
                accentColor = Color(0xFFF59E0B),
                selected = selected == LogSeverityFilter.WARN,
                onClick = { onSelect(LogSeverityFilter.WARN) }
            )
            LogFilterChip(
                label = "INFO (${analysis.infoCount})",
                accentColor = Color(0xFF3B82F6),
                selected = selected == LogSeverityFilter.INFO,
                onClick = { onSelect(LogSeverityFilter.INFO) }
            )
        }
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
    }
}

@Composable
private fun LogFilterChip(
    label: String,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (selected) accentColor.copy(alpha = 0.16f) else Color.Transparent
    val borderColor = if (selected) accentColor else FileVistaTheme.colors.borderHairline
    val textColor = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
private fun SegmentedTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (selected) FileVistaTheme.colors.paperSurface else Color.Transparent
    val textColor = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = textColor
        )
    }
}

@Composable
private fun TruncatedPlainLinesView(
    lines: List<String>,
    darkSurface: Boolean,
    wordWrap: Boolean
) {
    val extendedColors = FileVistaTheme.colors
    val canvasColor = if (darkSurface) Color(0xFF0D1117) else Color(0xFFFFFFFF)
    val textColor = if (darkSurface) Color(0xFFE2E8F0) else Color(0xFF1F2328)
    val mutedColor = if (darkSurface) Color(0xFF94A3B8) else Color(0xFF64748B)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        Text(
            text = "Minified line (>10,000 chars) detected — showing safe truncated plain view.",
            style = MaterialTheme.typography.labelSmall,
            color = mutedColor,
            modifier = Modifier
                .fillMaxWidth()
                .background(extendedColors.primaryAccent.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
        SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val horizontalScrollState = rememberScrollState()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(lines.size) { index ->
                    Text(
                        text = lines[index],
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = textColor,
                        softWrap = wordWrap,
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { if (wordWrap) it else it.horizontalScroll(horizontalScrollState) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SoraReadOnlyCodeView(
    source: String,
    language: CodeLanguage,
    darkScheme: Boolean,
    wordWrap: Boolean,
    onCursorChanged: (Int, Int) -> Unit
) {
    var editorRef by remember { mutableStateOf<CodeEditor?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            editorRef?.release()
            editorRef = null
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            val minSpPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                10f,
                context.resources.displayMetrics
            )
            val maxSpPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                22f,
                context.resources.displayMetrics
            )
            CodeEditor(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                isEditable = false
                setTypefaceText(Typeface.MONOSPACE)
                setTypefaceLineNumber(Typeface.MONOSPACE)
                setTextSize(13f)
                setScalable(true)
                setScaleTextSizes(minSpPx, maxSpPx)
                setLineNumberEnabled(true)
                setPinLineNumber(true)
                setLineNumberAlign(Paint.Align.RIGHT)
                setLineNumberMarginLeft(
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        10f,
                        context.resources.displayMetrics
                    )
                )
                setDividerMargin(
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        8f,
                        context.resources.displayMetrics
                    ),
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        12f,
                        context.resources.displayMetrics
                    )
                )
                setDividerWidth(
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        1f,
                        context.resources.displayMetrics
                    )
                )
                setHighlightCurrentLine(true)
                setBlockLineEnabled(true)
                setHighlightBracketPair(true)
                setTabWidth(4)
                setWordwrap(wordWrap)
                setColorScheme(
                    if (darkScheme) {
                        CodeStudioSchemes.obsidianOneDark()
                    } else {
                        CodeStudioSchemes.fileVistaDaylight()
                    }
                )
                setEditorLanguage(SoraCodeLanguage(language))
                setText(source)
                subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
                    onCursorChanged(event.left.line + 1, event.left.column + 1)
                }
                tag = EditorBoundState(source, language, darkScheme, wordWrap)
                editorRef = this
            }
        },
        update = { editor ->
            val prev = editor.tag as? EditorBoundState
            if (prev?.isDarkScheme != darkScheme) {
                editor.setColorScheme(
                    if (darkScheme) {
                        CodeStudioSchemes.obsidianOneDark()
                    } else {
                        CodeStudioSchemes.fileVistaDaylight()
                    }
                )
            }
            if (prev?.wordWrap != wordWrap) {
                editor.setWordwrap(wordWrap)
            }
            if (prev?.language != language) {
                editor.setEditorLanguage(SoraCodeLanguage(language))
            }
            if (prev?.source != source) {
                editor.setText(source)
            }
            editor.tag = EditorBoundState(source, language, darkScheme, wordWrap)
        },
        onRelease = { editor ->
            editor.release()
            if (editorRef === editor) {
                editorRef = null
            }
        }
    )
}

@Composable
private fun StructuredTreeViewer(
    source: String,
    language: CodeLanguage,
    darkSurface: Boolean,
    onPathCopied: (String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val parseResult by produceState<StructuredParseResult?>(
        initialValue = null,
        key1 = source,
        key2 = language
    ) {
        value = withContext(Dispatchers.Default) {
            if (language == CodeLanguage.JSON) {
                StructuredTreeParser.parseJson(source)
            } else {
                StructuredTreeParser.parseYaml(source)
            }
        }
    }

    val canvasColor = if (darkSurface) Color(0xFF0D1117) else Color(0xFFFFFFFF)
    val guideColor = if (darkSurface) Color(0xFF242B3D) else Color(0xFFE2E8F0)
    val keyColor = if (darkSurface) Color(0xFF56B6C2) else Color(0xFF0550AE)
    val primaryText = if (darkSurface) Color(0xFFE2E8F0) else Color(0xFF1F2328)
    val mutedText = if (darkSurface) Color(0xFF6B7280) else Color(0xFF6E7781)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        when (val result = parseResult) {
            null -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = FileVistaTheme.colors.primaryAccent
                )
            }
            is StructuredParseResult.Error -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Unable to build tree view",
                        style = MaterialTheme.typography.titleMedium,
                        color = primaryText
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = mutedText
                    )
                }
            }
            is StructuredParseResult.Success -> {
                var expandedIds by remember(source, language) {
                    mutableStateOf(result.roots.filter { it.hasChildren }.map { it.id }.toSet())
                }
                val visibleNodes = remember(result.roots, expandedIds) {
                    StructuredTreeParser.flattenVisible(result.roots, expandedIds)
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    if (result.truncated) {
                        Text(
                            text = "Tree view limited to ${StructuredTreeParser.MAX_NODES} nodes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = mutedText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(visibleNodes, key = { it.id }) { node ->
                            val isExpanded = node.id in expandedIds
                            StructuredTreeRow(
                                node = node,
                                isExpanded = isExpanded,
                                guideColor = guideColor,
                                keyColor = keyColor,
                                mutedColor = mutedText,
                                darkSurface = darkSurface,
                                onToggleExpand = {
                                    expandedIds = if (isExpanded) {
                                        expandedIds - node.id
                                    } else {
                                        expandedIds + node.id
                                    }
                                },
                                onCopyPath = {
                                    clipboardManager.setText(AnnotatedString(node.path))
                                    onPathCopied(node.path)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StructuredTreeRow(
    node: StructuredNode,
    isExpanded: Boolean,
    guideColor: Color,
    keyColor: Color,
    mutedColor: Color,
    darkSurface: Boolean,
    onToggleExpand: () -> Unit,
    onCopyPath: () -> Unit
) {
    val valueColor = when (node.type) {
        StructuredNodeType.STRING -> if (darkSurface) Color(0xFF98C379) else Color(0xFF0A3069)
        StructuredNodeType.NUMBER -> if (darkSurface) Color(0xFFD19A66) else Color(0xFF0550AE)
        StructuredNodeType.BOOLEAN -> if (darkSurface) Color(0xFFC678DD) else Color(0xFFCF222E)
        StructuredNodeType.NULL -> mutedColor
        StructuredNodeType.OBJECT,
        StructuredNodeType.ARRAY -> mutedColor
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (node.hasChildren) onToggleExpand() else onCopyPath()
            }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(node.depth) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(24.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(guideColor)
                )
            }
        }
        if (node.hasChildren) {
            Icon(
                imageVector = if (isExpanded) {
                    Icons.Default.KeyboardArrowDown
                } else {
                    Icons.AutoMirrored.Filled.KeyboardArrowRight
                },
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = mutedColor,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Spacer(modifier = Modifier.width(18.dp))
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = node.key,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            ),
            color = keyColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable(onClick = onCopyPath)
        )
        Text(
            text = ": ",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = mutedColor
        )
        Text(
            text = node.valuePreview,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CodeUtilityBar(
    wordWrap: Boolean,
    onToggleWordWrap: () -> Unit,
    darkCodeTheme: Boolean,
    onToggleTheme: () -> Unit,
    cursorLine: Int,
    cursorCol: Int,
    formattedSize: String,
    showCursor: Boolean
) {
    val barBg = if (darkCodeTheme) Color(0xFF161B22) else Color(0xFFF8FAFC)
    val barBorder = if (darkCodeTheme) Color(0xFF242B3D) else Color(0xFFE2E8F0)
    val barContent = if (darkCodeTheme) Color(0xFFCBD5E1) else Color(0xFF334155)
    val barAccent = FileVistaTheme.colors.primaryAccent
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = barBorder)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            color = barBg
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val wrapBg = if (wordWrap) {
                    barAccent.copy(alpha = 0.16f)
                } else {
                    Color.Transparent
                }
                val wrapBorder = if (wordWrap) {
                    barAccent
                } else {
                    barBorder
                }
                val wrapTint = if (wordWrap) {
                    barAccent
                } else {
                    barContent
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(wrapBg)
                        .border(1.dp, wrapBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = onToggleWordWrap)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.WrapText,
                        contentDescription = null,
                        tint = wrapTint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Wrap",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = wrapTint
                    )
                }

                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (darkCodeTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = if (darkCodeTheme) {
                            "Switch to Daylight code theme"
                        } else {
                            "Switch to Obsidian Dark code theme"
                        },
                        tint = barContent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (showCursor) {
                    Text(
                        text = "Ln $cursorLine, Col $cursorCol",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = barContent,
                        maxLines = 1
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = barContent
                    )
                }

                Text(
                    text = "UTF-8 · $formattedSize",
                    style = MaterialTheme.typography.labelSmall,
                    color = barContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
