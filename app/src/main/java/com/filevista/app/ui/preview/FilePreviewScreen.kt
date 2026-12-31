package com.filevista.app.ui.preview

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.core.format.FormatCategory
import com.filevista.app.data.billing.EntitlementState
import com.filevista.app.data.billing.FeatureGate
import com.filevista.app.data.billing.SubscriptionTier
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.storage.DownloadState
import com.filevista.app.data.storage.FileDownloadManager
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.billing.PremiumUpgradeDialog
import com.filevista.app.ui.components.MAX_EDITABLE_FILE_BYTES
import com.filevista.app.ui.files.FileDetailsDialog
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily
import com.filevista.app.ui.theme.badgeColor
import com.filevista.app.ui.viewer.StudioTopBar
import com.filevista.app.ui.viewer.ViewerErrorState
import com.filevista.app.ui.viewer.code.CodeStudioUi
import com.filevista.app.ui.viewer.document.PdfDocumentReaderUi
import com.filevista.app.ui.viewer.document.RichDocumentReaderUi
import com.filevista.app.ui.viewer.document.TextDocumentReaderUi
import com.filevista.app.ui.viewer.image.ImageReviewerUi
import com.filevista.app.ui.viewer.markup.HtmlStudioUi
import com.filevista.app.ui.viewer.markup.XmlStudioUi
import com.filevista.app.ui.viewer.presentation.SlideDeckStudioUi
import com.filevista.app.ui.viewer.spreadsheet.CsvSpreadsheetStudioUi
import com.filevista.app.ui.viewer.spreadsheet.WorkbookSpreadsheetStudioUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun FilePreviewScreen(
    viewModel: FilePreviewViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    isFavorite: Boolean = viewModel.file.isFavorite,
    onToggleFavorite: (() -> Unit)? = null,
    onOpenAnotherFile: (() -> Unit)? = null,
    entitlement: EntitlementState = EntitlementState(),
    onOpenPlans: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val downloadManager = remember(context) {
        FileDownloadManager(context.applicationContext.contentResolver)
    }
    val downloadState by downloadManager.state.collectAsState()

    DisposableEffect(downloadManager) {
        onDispose { downloadManager.cancel() }
    }

    val file by viewModel.currentFile.collectAsState()
    val state by viewModel.state.collectAsState()
    val isPaging by viewModel.isPaging.collectAsState()

    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = DynamicSaveDocumentContract()
    ) { destinationUri ->
        if (destinationUri != null) {
            coroutineScope.launch {
                try {
                    downloadManager.saveToUri(
                        sourceUri = Uri.parse(file.uriString),
                        destinationUri = destinationUri,
                        fileName = file.name,
                        expectedSizeBytes = file.sizeBytes
                    )
                } catch (_: CancellationException) {
                    // Cancelled state is emitted by FileDownloadManager.
                }
            }
        }
    }

    val launchSaveAsPicker: () -> Unit = {
        val mime = file.mimeType?.takeIf { it.isNotBlank() }
            ?: file.fileType.mimeType.ifBlank { "*/*" }
        try {
            saveDocumentLauncher.launch(file.name to mime)
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No folder picker is available on this device.")
            }
        }
    }

    val saveToDownloadsOrFallback: () -> Unit = {
        if (downloadState is DownloadState.InProgress) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("A file save is already in progress.")
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            coroutineScope.launch {
                try {
                    downloadManager.saveToDownloads(
                        sourceUri = Uri.parse(file.uriString),
                        fileName = file.name,
                        mimeType = file.mimeType ?: file.fileType.mimeType,
                        expectedSizeBytes = file.sizeBytes
                    )
                } catch (_: CancellationException) {
                    // Cancelled state is emitted by FileDownloadManager.
                }
            }
        } else {
            launchSaveAsPicker()
        }
    }

    val openWithAnotherApp: () -> Unit = {
        val uri = runCatching { Uri.parse(file.uriString) }.getOrNull()
        if (uri == null) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Unable to open this file externally.")
            }
        } else {
            val mime = file.mimeType?.takeIf { it.isNotBlank() }
                ?: file.fileType.mimeType.ifBlank { "*/*" }
            val externalIntent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(externalIntent, "Open with")
            try {
                context.startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("No app installed on this device can open this file.")
                }
            } catch (_: SecurityException) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(FileDownloadManager.ACCESS_EXPIRED_MESSAGE)
                }
            } catch (_: RuntimeException) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Unable to launch an external viewer for this file.")
                }
            }
        }
    }

    LaunchedEffect(downloadState) {
        when (val result = downloadState) {
            is DownloadState.Success -> {
                snackbarHostState.showSnackbar(
                    message = "Saved \"${result.savedName}\" to ${result.destinationLabel}.",
                    duration = SnackbarDuration.Short
                )
                downloadManager.resetState()
            }
            DownloadState.Cancelled -> {
                snackbarHostState.showSnackbar(
                    message = "Save cancelled.",
                    duration = SnackbarDuration.Short
                )
                downloadManager.resetState()
            }
            is DownloadState.Error -> {
                snackbarHostState.showSnackbar(
                    message = result.message,
                    duration = SnackbarDuration.Long
                )
                downloadManager.resetState()
            }
            DownloadState.Idle,
            is DownloadState.InProgress -> Unit
        }
    }

    val readyContent = (state as? PreviewUiState.Ready)?.content
    val zoomKey = file.uriString
    var zoom by rememberSaveable(zoomKey) { mutableFloatStateOf(1f) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showEditorUpgradeDialog by rememberSaveable { mutableStateOf(false) }
    var saveMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var immersiveChromeVisible by rememberSaveable(file.uriString) { mutableStateOf(true) }
    var docSearchOpen by rememberSaveable(file.uriString) { mutableStateOf(false) }
    var docSettingsOpen by rememberSaveable(file.uriString) { mutableStateOf(false) }
    var sheetSearchOpen by rememberSaveable(file.uriString) { mutableStateOf(false) }

    val isImageStudio = readyContent is PreviewContent.Image || readyContent is PreviewContent.Svg
    val isPdfStudio = readyContent is PreviewContent.Pdf
    val isSpreadsheetStudio = readyContent is PreviewContent.Xlsx || readyContent is PreviewContent.Csv
    val isReflowableDocStudio = readyContent is PreviewContent.Docx || (
        readyContent is PreviewContent.Text &&
            !readyContent.isHtml &&
            !readyContent.language.equals("XML", ignoreCase = true) &&
            file.fileType.studioCategory != FormatCategory.CODE
        )
    val extension = file.name.substringAfterLast('.', "").uppercase()
        .ifBlank { stringResource(R.string.default_document_name) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_SCREEN),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AnimatedVisibility(
                visible = !(isImageStudio || isPdfStudio) || immersiveChromeVisible,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StudioTopBar(
                        title = file.name,
                        badgeText = extension,
                        badgeColor = file.fileType.studioCategory.badgeColor(),
                        subtitle = "${file.formattedSize} · ${file.formattedDate}",
                        onBack = onBack,
                        backButtonTestTag = TestTags.PREVIEW_BACK_BUTTON,
                        actions = {
                            if (isReflowableDocStudio) {
                                IconButton(
                                    onClick = { docSearchOpen = !docSearchOpen }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Search document"
                                    )
                                }
                                TextButton(onClick = { docSettingsOpen = true }) {
                                    Text(
                                        text = "Aa",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else if (isSpreadsheetStudio) {
                                IconButton(
                                    onClick = { sheetSearchOpen = !sheetSearchOpen }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Search spreadsheet"
                                    )
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { saveMenuExpanded = true },
                                    enabled = downloadState !is DownloadState.InProgress
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Save file"
                                    )
                                }
                                DropdownMenu(
                                    expanded = saveMenuExpanded,
                                    onDismissRequest = { saveMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Save to Downloads") },
                                        leadingIcon = {
                                            Icon(Icons.Default.Download, contentDescription = null)
                                        },
                                        onClick = {
                                            saveMenuExpanded = false
                                            saveToDownloadsOrFallback()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Choose Folder…") },
                                        leadingIcon = {
                                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                                        },
                                        onClick = {
                                            saveMenuExpanded = false
                                            launchSaveAsPicker()
                                        }
                                    )
                                }
                            }
                            // Phase 6B-2 (S1-A): the editor rejects files above 2 MB, so the
                            // Edit action is hidden for larger files (unknown size, e.g. -1 or
                            // 0, keeps Edit available and lets the editor report precisely).
                            if (file.fileType.canEdit && file.sizeBytes <= MAX_EDITABLE_FILE_BYTES) {
                                TextButton(
                                    onClick = {
                                        if (onOpenPlans == null || FeatureGate.canEditFile(file.fileType, entitlement)) {
                                            onEdit()
                                        } else {
                                            showEditorUpgradeDialog = true
                                        }
                                    },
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
                    val activeDownload = downloadState as? DownloadState.InProgress
                    if (activeDownload != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(FileVistaTheme.colors.chromeSurface)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val copiedLabel = FileItem.formatFileSize(activeDownload.bytesCopied)
                                val totalLabel = if (activeDownload.totalBytes > 0L) {
                                    " / ${FileItem.formatFileSize(activeDownload.totalBytes)}"
                                } else {
                                    ""
                                }
                                Text(
                                    text = "Saving ${activeDownload.fileName} · $copiedLabel$totalLabel",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(onClick = downloadManager::cancel) {
                                    Text("Cancel")
                                }
                            }
                            if (activeDownload.totalBytes > 0L) {
                                val progress = (activeDownload.bytesCopied.toFloat() / activeDownload.totalBytes.toFloat())
                                    .coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = FileVistaTheme.colors.borderHairline)
                    }
                }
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
                val involvesTransientState =
                    initialState is PreviewUiState.Loading ||
                        initialState is PreviewUiState.Error ||
                        targetState is PreviewUiState.Loading ||
                        targetState is PreviewUiState.Error
                if (involvesTransientState) {
                    fadeIn(animationSpec = tween(140, delayMillis = 80)) togetherWith
                        fadeOut(animationSpec = tween(80))
                } else {
                    fadeIn(animationSpec = tween(180)) togetherWith
                        fadeOut(animationSpec = tween(120))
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
                        onRetry = viewModel::retry,
                        fileName = file.name,
                        fileExtension = extension,
                        fileSizeBytes = file.sizeBytes,
                        mimeType = file.mimeType,
                        onOpenAnotherFile = onOpenAnotherFile,
                        onSaveToDevice = saveToDownloadsOrFallback,
                        onOpenWithOtherApp = openWithAnotherApp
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
                                    else -> {
                                        val isMarkdown = content.language.equals("Markdown", ignoreCase = true)
                                        TextDocumentReaderUi(
                                            content = content,
                                            isMarkdown = isMarkdown,
                                            searchOpen = docSearchOpen,
                                            onCloseSearch = { docSearchOpen = false },
                                            showSettingsSheet = docSettingsOpen,
                                            onDismissSettingsSheet = { docSettingsOpen = false },
                                            onRequestSettingsSheet = { docSettingsOpen = true }
                                        )
                                    }
                                }
                            }
                            is PreviewContent.Csv -> CsvSpreadsheetStudioUi(
                                content = content,
                                searchOpen = sheetSearchOpen,
                                onCloseSearch = { sheetSearchOpen = false }
                            )
                            is PreviewContent.Docx -> RichDocumentReaderUi(
                                content = content,
                                searchOpen = docSearchOpen,
                                onCloseSearch = { docSearchOpen = false },
                                showSettingsSheet = docSettingsOpen,
                                onDismissSettingsSheet = { docSettingsOpen = false },
                                onRequestSettingsSheet = { docSettingsOpen = true }
                            )
                            is PreviewContent.Xlsx -> WorkbookSpreadsheetStudioUi(
                                content = content,
                                searchOpen = sheetSearchOpen,
                                onCloseSearch = { sheetSearchOpen = false }
                            )
                            is PreviewContent.Pptx -> SlideDeckStudioUi(content = content)
                            is PreviewContent.Image -> {
                                ImageReviewerUi(
                                    fileName = file.name,
                                    formattedSize = file.formattedSize,
                                    bitmapContent = content,
                                    chromeVisible = immersiveChromeVisible,
                                    onToggleChrome = { immersiveChromeVisible = !immersiveChromeVisible },
                                    showInfoSheet = showInfo,
                                    onDismissInfoSheet = { showInfo = false }
                                )
                            }
                            is PreviewContent.Svg -> {
                                ImageReviewerUi(
                                    fileName = file.name,
                                    formattedSize = file.formattedSize,
                                    svgContent = content,
                                    chromeVisible = immersiveChromeVisible,
                                    onToggleChrome = { immersiveChromeVisible = !immersiveChromeVisible },
                                    showInfoSheet = showInfo,
                                    onDismissInfoSheet = { showInfo = false }
                                )
                            }
                            is PreviewContent.Pdf -> {
                                PdfDocumentReaderUi(
                                    content = content,
                                    isPaging = isPaging,
                                    zoom = zoom,
                                    onZoomChange = { zoom = it },
                                    onSelectPage = viewModel::showPdfPage,
                                    zoomKey = zoomKey,
                                    chromeVisible = immersiveChromeVisible,
                                    onToggleChrome = { immersiveChromeVisible = !immersiveChromeVisible },
                                    getCachedPageBitmap = viewModel::getCachedPdfPage,
                                    onLoadPageBitmap = viewModel::loadPdfPageForPager,
                                    onPrefetchNeighbors = viewModel::prefetchPdfNeighbors,
                                    onRequestSharpPage = viewModel::renderSharpPdfPage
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

    if (showEditorUpgradeDialog && onOpenPlans != null) {
        PremiumUpgradeDialog(
            requiredTier = SubscriptionTier.PERSONAL_PREMIUM,
            title = "Personal Premium Required",
            message = "Opening, viewing, and saving files remain 100% free. Upgrade to Personal Premium (from ₹99/month) to unlock ad-free text and code editing.",
            onDismiss = { showEditorUpgradeDialog = false },
            onViewPlans = onOpenPlans
        )
    }
}

private class DynamicSaveDocumentContract :
    ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent {
        val (suggestedName, mimeType) = input
        return Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mimeType.ifBlank { "*/*" })
            .putExtra(Intent.EXTRA_TITLE, suggestedName)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return intent.takeIf { resultCode == Activity.RESULT_OK }?.data
    }
}
