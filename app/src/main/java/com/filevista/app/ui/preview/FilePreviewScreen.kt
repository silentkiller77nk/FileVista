package com.filevista.app.ui.preview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.data.model.FileType
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.files.FileDetailsDialog
import com.filevista.app.ui.preview.components.CsvTablePreview
import com.filevista.app.ui.preview.components.DocxPreview
import com.filevista.app.ui.preview.components.PptxPreview
import com.filevista.app.ui.preview.components.TextFilePreview
import com.filevista.app.ui.preview.components.XlsxPreview
import com.filevista.app.ui.preview.components.ZoomableBitmap
import com.filevista.app.ui.theme.FileVistaPurple

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewScreen(
    viewModel: FilePreviewViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    isFavorite: Boolean = viewModel.file.isFavorite,
    onToggleFavorite: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val file by viewModel.currentFile.collectAsState()
    val state by viewModel.state.collectAsState()
    var zoom by remember(file.uriString) { mutableFloatStateOf(1f) }
    var showInfo by remember { mutableStateOf(false) }
    val extension = file.name.substringAfterLast('.', "").uppercase().ifBlank { "File" }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = file.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "$extension · ${file.formattedSize} · ${file.formattedDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    if (file.fileType == FileType.TXT || file.fileType == FileType.MD) {
                        TextButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Text(" Edit")
                        }
                    }
                    if (onToggleFavorite != null) {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                                tint = if (isFavorite) FileVistaPurple else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Default.Info, contentDescription = "File information")
                    }
                }
            )
        }
    ) { padding ->
        AnimatedContent(
            targetState = state,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            label = "previewStateTransition"
        ) { preview ->
            when (preview) {
                PreviewUiState.Loading -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = FileVistaPurple)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Loading preview…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                is PreviewUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = preview.message,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedButton(onClick = viewModel::retry) {
                            Text("Retry")
                        }
                    }
                }
                is PreviewUiState.Ready -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        when (val content = preview.content) {
                        is PreviewContent.Text -> TextFilePreview(content)
                        is PreviewContent.Csv -> CsvTablePreview(content)
                        is PreviewContent.Docx -> DocxPreview(content)
                        is PreviewContent.Xlsx -> XlsxPreview(content)
                        is PreviewContent.Pptx -> PptxPreview(content)
                        is PreviewContent.Image -> {
                            ZoomControls(zoom = zoom, onZoomChange = { zoom = it })
                            ZoomableBitmap(
                                bitmap = content.bitmap,
                                zoom = zoom,
                                onZoomChange = { zoom = it },
                                modifier = Modifier.weight(1f)
                            )
                            if (content.animated) {
                                Text(
                                    text = "Animated image shown as a static frame.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        is PreviewContent.Pdf -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                IconButton(
                                    onClick = { viewModel.showPdfPage(content.pageIndex - 1) },
                                    enabled = content.pageIndex > 0
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous page")
                                }
                                Text(
                                    "Page ${content.pageIndex + 1} of ${content.pageCount}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                IconButton(
                                    onClick = { viewModel.showPdfPage(content.pageIndex + 1) },
                                    enabled = content.pageIndex < content.pageCount - 1
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Next page")
                                }
                            }
                            ZoomControls(zoom = zoom, onZoomChange = { zoom = it })
                            ZoomableBitmap(
                                bitmap = content.bitmap,
                                zoom = zoom,
                                onZoomChange = { zoom = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

    if (showInfo) {
        FileDetailsDialog(file = file, onDismiss = { showInfo = false })
    }
}

@Composable
private fun ZoomControls(zoom: Float, onZoomChange: (Float) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        IconButton(
            onClick = { onZoomChange((zoom - 0.25f).coerceAtLeast(1f)) },
            enabled = zoom > 1f
        ) {
            Icon(Icons.Default.Remove, contentDescription = "Zoom out")
        }
        Text("${(zoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        IconButton(
            onClick = { onZoomChange((zoom + 0.25f).coerceAtMost(4f)) },
            enabled = zoom < 4f
        ) {
            Icon(Icons.Default.Add, contentDescription = "Zoom in")
        }
    }
}
