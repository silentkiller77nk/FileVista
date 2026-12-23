package com.filevista.app.ui.preview

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.core.format.FormatCategory
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.components.MAX_EDITABLE_FILE_BYTES
import com.filevista.app.ui.files.FileDetailsDialog
import com.filevista.app.ui.preview.components.CsvTablePreview
import com.filevista.app.ui.preview.components.DocxPreview
import com.filevista.app.ui.preview.components.PptxPreview
import com.filevista.app.ui.preview.components.TextFilePreview
import com.filevista.app.ui.preview.components.XlsxPreview
import com.filevista.app.ui.preview.components.ZoomableBitmap
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.badgeColor
import com.filevista.app.ui.viewer.StudioTopBar
import com.filevista.app.ui.viewer.ViewerErrorState
import com.filevista.app.ui.viewer.code.CodeStudioUi
import com.filevista.app.ui.viewer.image.ImageReviewerUi
import com.filevista.app.ui.viewer.markup.HtmlStudioUi
import com.filevista.app.ui.viewer.markup.XmlStudioUi

@Composable
fun FilePreviewScreen(
    viewModel: FilePreviewViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    isFavorite: Boolean = viewModel.file.isFavorite,
    onToggleFavorite: (() -> Unit)? = null
) {
    val file by viewModel.currentFile.collectAsState()
    val state by viewModel.state.collectAsState()
    val isPaging by viewModel.isPaging.collectAsState()

    val readyContent = (state as? PreviewUiState.Ready)?.content
    val zoomKey = when (readyContent) {
        is PreviewContent.Pdf -> "${file.uriString}#page=${readyContent.pageIndex}"
        else -> file.uriString
    }
    var zoom by rememberSaveable(zoomKey) { mutableFloatStateOf(1f) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var imageChromeVisible by rememberSaveable(file.uriString) { mutableStateOf(true) }

    val isImageStudio = readyContent is PreviewContent.Image || readyContent is PreviewContent.Svg
    val extension = file.name.substringAfterLast('.', "").uppercase()
        .ifBlank { stringResource(R.string.default_document_name) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_SCREEN),
        topBar = {
            AnimatedVisibility(
                visible = !isImageStudio || imageChromeVisible,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                StudioTopBar(
                    title = file.name,
                    badgeText = extension,
                    badgeColor = file.fileType.studioCategory.badgeColor(),
                    subtitle = "${file.formattedSize} · ${file.formattedDate}",
                    onBack = onBack,
                    backButtonTestTag = TestTags.PREVIEW_BACK_BUTTON,
                    actions = {
                        // Phase 6B-2 (S1-A): the editor rejects files above 2 MB, so the
                        // Edit action is hidden for larger files (unknown size, e.g. -1 or
                        // 0, keeps Edit available and lets the editor report precisely).
                        if (file.fileType.canEdit && file.sizeBytes <= MAX_EDITABLE_FILE_BYTES) {
                            TextButton(
                                onClick = onEdit,
                                modifier = Modifier.testTag(TestTags.PREVIEW_EDIT_BUTTON)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null)
                                Text(" ${stringResource(R.string.action_edit)}")
                            }
                        }
                        if (onToggleFavorite != null) {
                            IconButton(
                                onClick = onToggleFavorite,
                                modifier = Modifier.testTag(TestTags.PREVIEW_FAVORITE_BUTTON)
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = stringResource(
                                        if (isFavorite) R.string.cd_remove_favorite else R.string.cd_add_favorite
                                    ),
                                    tint = if (isFavorite) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        IconButton(
                            onClick = { showInfo = true },
                            modifier = Modifier.testTag(TestTags.PREVIEW_INFO_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = stringResource(R.string.cd_file_info)
                            )
                        }
                    }
                )
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = state,
            contentKey = { target ->
                when (target) {
                    PreviewUiState.Loading -> "loading"
                    is PreviewUiState.Error -> "error"
                    is PreviewUiState.Ready -> target.content::class
                }
            },
            transitionSpec = {
                // Phase 7B: Loading/Error to or from any state is an instant swap; a fade
                // leaves the spinner/text and the next screen overlapping mid-transition.
                val involvesTransientState =
                    initialState is PreviewUiState.Loading ||
                        initialState is PreviewUiState.Error ||
                        targetState is PreviewUiState.Loading ||
                        targetState is PreviewUiState.Error
                if (involvesTransientState) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn() togetherWith fadeOut()
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            label = "previewStateTransition"
        ) { preview ->
            when (preview) {
                PreviewUiState.Loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(TestTags.PREVIEW_LOADING),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.preview_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                is PreviewUiState.Error -> {
                    ViewerErrorState(
                        message = preview.message,
                        errorKind = preview.kind,
                        isRetryable = preview.isRetryable,
                        onRetry = viewModel::retry
                    )
                }
                is PreviewUiState.Ready -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(FileVistaTheme.colors.canvasBackdrop)
                    ) {
                        when (val content = preview.content) {
                            is PreviewContent.Text -> {
                                when {
                                    content.isHtml -> {
                                        HtmlStudioUi(
                                            content = content,
                                            formattedSize = file.formattedSize
                                        )
                                    }
                                    content.language.equals("XML", ignoreCase = true) -> {
                                        XmlStudioUi(
                                            content = content,
                                            formattedSize = file.formattedSize
                                        )
                                    }
                                    file.fileType.studioCategory == FormatCategory.CODE -> {
                                        CodeStudioUi(
                                            content = content,
                                            formattedSize = file.formattedSize
                                        )
                                    }
                                    else -> TextFilePreview(content)
                                }
                            }
                            is PreviewContent.Csv -> CsvTablePreview(content)
                            is PreviewContent.Docx -> DocxPreview(content)
                            is PreviewContent.Xlsx -> XlsxPreview(content)
                            is PreviewContent.Pptx -> PptxPreview(content)
                            is PreviewContent.Image -> {
                                ImageReviewerUi(
                                    fileName = file.name,
                                    formattedSize = file.formattedSize,
                                    bitmapContent = content,
                                    chromeVisible = imageChromeVisible,
                                    onToggleChrome = { imageChromeVisible = !imageChromeVisible },
                                    showInfoSheet = showInfo,
                                    onDismissInfoSheet = { showInfo = false }
                                )
                            }
                            is PreviewContent.Svg -> {
                                ImageReviewerUi(
                                    fileName = file.name,
                                    formattedSize = file.formattedSize,
                                    svgContent = content,
                                    chromeVisible = imageChromeVisible,
                                    onToggleChrome = { imageChromeVisible = !imageChromeVisible },
                                    showInfoSheet = showInfo,
                                    onDismissInfoSheet = { showInfo = false }
                                )
                            }
                            is PreviewContent.Pdf -> {
                                if (isPaging) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    IconButton(
                                        onClick = { viewModel.showPdfPage(content.pageIndex - 1) },
                                        enabled = content.pageIndex > 0 && !isPaging,
                                        modifier = Modifier.testTag(TestTags.PREVIEW_PDF_PREV_PAGE)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ChevronLeft,
                                            contentDescription = stringResource(R.string.cd_prev_page)
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.preview_pdf_page,
                                            content.pageIndex + 1,
                                            content.pageCount
                                        ),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier
                                            .testTag(TestTags.PREVIEW_PDF_PAGE_LABEL)
                                            .semantics { liveRegion = LiveRegionMode.Polite }
                                    )
                                    IconButton(
                                        onClick = { viewModel.showPdfPage(content.pageIndex + 1) },
                                        enabled = content.pageIndex < content.pageCount - 1 && !isPaging,
                                        modifier = Modifier.testTag(TestTags.PREVIEW_PDF_NEXT_PAGE)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = stringResource(R.string.cd_next_page)
                                        )
                                    }
                                }
                                ZoomControls(zoom = zoom, onZoomChange = { zoom = it })
                                ZoomableBitmap(
                                    bitmap = content.bitmap,
                                    zoom = zoom,
                                    onZoomChange = { zoom = it },
                                    resetKey = zoomKey,
                                    contentDescription = stringResource(
                                        R.string.preview_pdf_page,
                                        content.pageIndex + 1,
                                        content.pageCount
                                    ),
                                    paperSurface = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag(TestTags.PREVIEW_PDF)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showInfo && !isImageStudio) {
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
            enabled = zoom > 1f,
            modifier = Modifier.testTag(TestTags.PREVIEW_ZOOM_OUT)
        ) {
            Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.cd_zoom_out))
        }
        Text(
            text = stringResource(R.string.preview_zoom_percent, (zoom * 100).toInt()),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag(TestTags.PREVIEW_ZOOM_LABEL)
        )
        IconButton(
            onClick = { onZoomChange((zoom + 0.25f).coerceAtMost(4f)) },
            enabled = zoom < 4f,
            modifier = Modifier.testTag(TestTags.PREVIEW_ZOOM_IN)
        ) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_zoom_in))
        }
    }
}
