package com.filevista.app.ui.viewer.markup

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.engine.markup.FlatXmlNode
import com.filevista.app.engine.markup.OfflineHtmlSandbox
import com.filevista.app.engine.markup.OfflineStreamWebViewClient
import com.filevista.app.engine.markup.XmlParseResult
import com.filevista.app.engine.markup.XmlTreeParser
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.viewer.code.CodeStudioUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class HtmlViewMode {
    PREVIEW,
    SOURCE
}

private enum class XmlViewMode {
    TREE,
    SOURCE
}

/**
 * Studio 5 — HTML/HTM offline sandbox viewer with `[ Preview ] | [ Source ]` toggle.
 */
@Composable
fun HtmlStudioUi(
    content: PreviewContent.Text,
    formattedSize: String,
    modifier: Modifier = Modifier
) {
    val rawHtml = content.rawHtmlSource ?: content.value
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var mode by rememberSaveable(rawHtml.hashCode()) { mutableStateOf(HtmlViewMode.PREVIEW) }
    var noticeDismissed by rememberSaveable(rawHtml.hashCode()) { mutableStateOf(false) }
    var webViewUnavailable by rememberSaveable(rawHtml.hashCode()) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_TEXT)
    ) {
        MarkupModeBar(
            leftLabel = "Preview",
            rightLabel = "Source",
            leftSelected = mode == HtmlViewMode.PREVIEW,
            onSelectLeft = {
                webViewUnavailable = false
                mode = HtmlViewMode.PREVIEW
            },
            onSelectRight = { mode = HtmlViewMode.SOURCE }
        )

        if (mode == HtmlViewMode.PREVIEW) {
            if (!noticeDismissed) {
                SecuritySandboxStrip(
                    message = "Offline Sandbox · Scripts & network disabled",
                    onDismiss = { noticeDismissed = true }
                )
            }
            if (content.truncated) {
                TruncationStrip("Large HTML file: showing the first 2 MB.")
            }
            val wrappedHtml by produceState<String?>(
                initialValue = null,
                key1 = rawHtml,
                key2 = isDarkTheme
            ) {
                value = withContext(Dispatchers.Default) {
                    OfflineHtmlSandbox.wrapOfflineHtml(rawHtml, isDarkTheme)
                }
            }
            val preparedHtml = wrappedHtml
            if (preparedHtml == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = FileVistaTheme.colors.primaryAccent)
                }
            } else {
                SandboxedHtmlWebView(
                    html = preparedHtml,
                    onWebViewUnavailable = {
                        webViewUnavailable = true
                        mode = HtmlViewMode.SOURCE
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        } else {
            if (webViewUnavailable) {
                TruncationStrip("WebView is temporarily unavailable on this device — showing Source view.")
            }
            CodeStudioUi(
                content = PreviewContent.Text(
                    value = rawHtml,
                    language = "HTML",
                    truncated = content.truncated,
                    warning = content.warning
                ),
                formattedSize = formattedSize,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}

/**
 * Studio 5 — XML tree inspector with XXE-safe SAX parsing, XPath breadcrumb bar,
 * and `[ Tree ] | [ Source ]` toggle.
 */
@Composable
fun XmlStudioUi(
    content: PreviewContent.Text,
    formattedSize: String,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val clipboardManager = LocalClipboardManager.current

    var mode by rememberSaveable(content.value.hashCode()) { mutableStateOf(XmlViewMode.TREE) }
    var selectedXpath by rememberSaveable(content.value.hashCode()) { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }

    val parseResult by produceState<XmlParseResult?>(
        initialValue = null,
        key1 = content.value
    ) {
        value = withContext(Dispatchers.Default) {
            XmlTreeParser.parse(content.value)
        }
    }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(1_600L)
            copiedNotice = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_TEXT)
    ) {
        MarkupModeBar(
            leftLabel = "Tree",
            rightLabel = "Source",
            leftSelected = mode == XmlViewMode.TREE,
            onSelectLeft = { mode = XmlViewMode.TREE },
            onSelectRight = { mode = XmlViewMode.SOURCE }
        )

        if (mode == XmlViewMode.TREE) {
            when (val result = parseResult) {
                null -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = FileVistaTheme.colors.primaryAccent)
                    }
                }
                else -> {
                    var expandedIds by remember(content.value) {
                        mutableStateOf(
                            result.roots.filter { it.children.isNotEmpty() }.map { it.id }.toSet()
                        )
                    }
                    LaunchedEffect(result.roots) {
                        if (selectedXpath.isBlank()) {
                            selectedXpath = result.roots.firstOrNull()?.xpath.orEmpty()
                        }
                    }

                    val largeXmlTruncatedNotice =
                        "Large XML (> 2 MB) · Showing first ${XmlTreeParser.MAX_NODES.toString().replace("5000", "5,000")} nodes from the initial 2 MB"
                    if (content.truncated) {
                        TruncationStrip(largeXmlTruncatedNotice)
                    } else if (result.errorMessage != null) {
                        XmlWarningBanner(
                            message = result.errorMessage,
                            onViewSource = { mode = XmlViewMode.SOURCE }
                        )
                    } else if (result.truncated) {
                        TruncationStrip("XML tree limited to ${XmlTreeParser.MAX_NODES} nodes.")
                    }

                    if (result.roots.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (content.truncated) {
                                        "Large XML (> 2 MB) · Tree preview unavailable for truncated slice; view Source to inspect the initial 2 MB."
                                    } else {
                                        result.errorMessage ?: "Unable to build XML tree."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                TextButton(onClick = { mode = XmlViewMode.SOURCE }) {
                                    Text("View Source")
                                }
                            }
                        }
                    } else {
                        val visibleNodes = remember(result.roots, expandedIds) {
                            XmlTreeParser.flattenVisible(result.roots, expandedIds)
                        }
                        val allExpandable = remember(result.roots) {
                            XmlTreeParser.collectAllExpandableIds(result.roots)
                        }

                        XmlTreeToolbar(
                            nodeCount = result.totalNodes,
                            onExpandAll = { expandedIds = allExpandable },
                            onCollapseAll = { expandedIds = emptySet() }
                        )

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(FileVistaTheme.colors.paperSurface),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(visibleNodes, key = { it.node.id }) { flat ->
                                XmlTreeRow(
                                    flat = flat,
                                    isSelected = flat.node.xpath == selectedXpath,
                                    isDarkTheme = isDarkTheme,
                                    onRowClick = {
                                        selectedXpath = flat.node.xpath
                                        if (flat.hasChildren) {
                                            expandedIds = if (flat.isExpanded) {
                                                expandedIds - flat.node.id
                                            } else {
                                                expandedIds + flat.node.id
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        XPathBreadcrumbBar(
                            xpath = selectedXpath.ifBlank { "/" },
                            copied = copiedNotice,
                            onCopy = {
                                val target = selectedXpath.ifBlank { "/" }
                                clipboardManager.setText(AnnotatedString(target))
                                copiedNotice = true
                            }
                        )
                    }
                }
            }
        } else {
            CodeStudioUi(
                content = PreviewContent.Text(
                    value = content.value,
                    language = "XML",
                    truncated = content.truncated,
                    warning = content.warning
                ),
                formattedSize = formattedSize,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}

@Composable
private fun MarkupModeBar(
    leftLabel: String,
    rightLabel: String,
    leftSelected: Boolean,
    onSelectLeft: () -> Unit,
    onSelectRight: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(extendedColors.chromeSurface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ModeSegmentButton(leftLabel, leftSelected, onSelectLeft)
                ModeSegmentButton(rightLabel, !leftSelected, onSelectRight)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
    }
}

@Composable
private fun ModeSegmentButton(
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
            .padding(horizontal = 16.dp, vertical = 5.dp),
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
private fun SecuritySandboxStrip(
    message: String,
    onDismiss: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF06B6D4).copy(alpha = 0.12f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Shield,
            contentDescription = null,
            tint = Color(0xFF0891B2),
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Dismiss sandbox notice",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
}

@Composable
private fun TruncationStrip(message: String) {
    val extendedColors = FileVistaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extendedColors.primaryAccent.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
}

@Composable
private fun XmlWarningBanner(
    message: String,
    onViewSource: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extendedColors.premiumGold.copy(alpha = 0.14f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            tint = extendedColors.premiumGold,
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
        TextButton(onClick = onViewSource) {
            Text("View Source", style = MaterialTheme.typography.labelSmall)
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
}

@Composable
private fun SandboxedHtmlWebView(
    html: String,
    onWebViewUnavailable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val session = remember(context) {
        OfflineHtmlSandbox.createStreamingHtmlWebView(context)
    }

    if (session == null) {
        LaunchedEffect(Unit) {
            onWebViewUnavailable()
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "WebView is temporarily unavailable on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val (webView, streamClient) = session
    var isRendering by remember(webView) { mutableStateOf(true) }
    var renderVersion by remember(webView) { mutableLongStateOf(0L) }

    LaunchedEffect(webView, streamClient, html) {
        isRendering = true
        val bytes = withContext(Dispatchers.Default) {
            html.toByteArray(Charsets.UTF_8)
        }
        val nextVersion = renderVersion + 1L
        renderVersion = nextVersion
        streamClient.setOnRenderFinished { isRendering = false }
        streamClient.setHtmlBytes(bytes)
        webView.loadUrl(OfflineStreamWebViewClient.renderUrlWithVersion(nextVersion))
    }

    DisposableEffect(webView, streamClient) {
        onDispose {
            streamClient.clear()
            webView.destroy()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { webView }
        )
        if (isRendering) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FileVistaTheme.colors.chromeSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = FileVistaTheme.colors.primaryAccent
                    )
                    Text(
                        text = "Rendering HTML…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun XmlTreeToolbar(
    nodeCount: Int,
    onExpandAll: () -> Unit,
    onCollapseAll: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(extendedColors.canvasBackdrop)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = if (nodeCount == 1) "1 node" else "$nodeCount nodes",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onExpandAll,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Icon(Icons.Default.UnfoldMore, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Expand All", style = MaterialTheme.typography.labelSmall)
        }
        TextButton(
            onClick = onCollapseAll,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Icon(Icons.Default.UnfoldLess, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Collapse All", style = MaterialTheme.typography.labelSmall)
        }
    }
    HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
}

@Composable
private fun XmlTreeRow(
    flat: FlatXmlNode,
    isSelected: Boolean,
    isDarkTheme: Boolean,
    onRowClick: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    val node = flat.node
    val rowBg = if (isSelected) {
        extendedColors.primaryAccent.copy(alpha = 0.12f)
    } else {
        Color.Transparent
    }
    val tagColor = if (isDarkTheme) Color(0xFF22D3EE) else Color(0xFF0E7490)
    val attrKeyColor = if (isDarkTheme) Color(0xFF818CF8) else Color(0xFF4338CA)
    val attrBg = if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFF1F5F9)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onRowClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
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
                        .background(extendedColors.borderHairline)
                )
            }
        }
        if (flat.hasChildren) {
            Icon(
                imageVector = if (flat.isExpanded) {
                    Icons.Default.KeyboardArrowDown
                } else {
                    Icons.AutoMirrored.Filled.KeyboardArrowRight
                },
                contentDescription = if (flat.isExpanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Spacer(modifier = Modifier.width(18.dp))
        }
        Spacer(modifier = Modifier.width(4.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "<${node.tagName}>",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                ),
                color = tagColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(tagColor.copy(alpha = 0.12f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            node.attributes.take(4).forEach { attr ->
                Text(
                    text = "${attr.name}=\"${attr.value}\"",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = attrKeyColor,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(attrBg)
                        .border(0.5.dp, extendedColors.borderHairline, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            if (node.attributes.size > 4) {
                Text(
                    text = "+${node.attributes.size - 4}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            node.textPreview?.let { preview ->
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun XPathBreadcrumbBar(
    xpath: String,
    copied: Boolean,
    onCopy: () -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            color = extendedColors.chromeSurface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = xpath,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState())
                )
                if (copied) {
                    Text(
                        text = "Copied",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extendedColors.primaryAccent,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy XPath",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
