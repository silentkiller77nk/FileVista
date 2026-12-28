package com.filevista.app.ui.viewer

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.core.diagnostics.DiagnosticReportBuilder
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.preview.PreviewErrorKind
import com.filevista.app.ui.theme.FileVistaTheme
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioTopBar(
    title: String,
    badgeText: String,
    badgeColor: Color,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backButtonTestTag: String? = TestTags.PREVIEW_BACK_BUTTON,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val extendedColors = FileVistaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = extendedColors.chromeSurface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = if (backButtonTestTag != null) {
                        Modifier.testTag(backButtonTestTag)
                    } else {
                        Modifier
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back)
                    )
                }
            },
            title = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = badgeText,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = actions
        )
        HorizontalDivider(
            thickness = 1.dp,
            color = extendedColors.borderHairline
        )
    }
}

@Composable
fun FloatingPillBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val extendedColors = FileVistaTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = extendedColors.chromeSurface,
        shadowElevation = 6.dp,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, extendedColors.borderHairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}

@Composable
fun ViewerErrorState(
    message: String,
    errorKind: PreviewErrorKind = PreviewErrorKind.GENERIC,
    isRetryable: Boolean = true,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    fileName: String = "",
    fileExtension: String = "",
    fileSizeBytes: Long = -1L,
    mimeType: String? = null,
    onOpenAnotherFile: (() -> Unit)? = null,
    onSaveToDevice: (() -> Unit)? = null,
    onOpenWithOtherApp: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var diagnosticsCopied by remember { mutableStateOf(false) }

    LaunchedEffect(diagnosticsCopied) {
        if (diagnosticsCopied) {
            delay(2_000L)
            diagnosticsCopied = false
        }
    }

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.0.0" }
    }

    val normalizedExt = remember(fileName, fileExtension) {
        fileExtension.ifBlank { fileName.substringAfterLast('.', "") }.uppercase()
    }
    val guidanceHint = remember(errorKind, normalizedExt) {
        when {
            errorKind == PreviewErrorKind.CORRUPTED && normalizedExt in LEGACY_OFFICE_EXTS ->
                "This legacy Office file may be damaged, incomplete, or a non-standard stub. Try re-exporting it from Microsoft Office or LibreOffice."
            errorKind == PreviewErrorKind.CORRUPTED ->
                "This file may be damaged or incomplete. Try re-saving or re-exporting it from its source app."
            errorKind == PreviewErrorKind.PASSWORD_PROTECTED ->
                "Encrypted files cannot be decrypted offline. Remove password protection in the source app to preview it."
            else -> null
        }
    }

    val icon = when (errorKind) {
        PreviewErrorKind.UNSUPPORTED -> Icons.Default.Info
        PreviewErrorKind.PASSWORD_PROTECTED -> Icons.Default.Lock
        PreviewErrorKind.CORRUPTED -> Icons.Default.Warning
        PreviewErrorKind.GENERIC -> Icons.Default.Info
    }
    val tint = when (errorKind) {
        PreviewErrorKind.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
        PreviewErrorKind.PASSWORD_PROTECTED -> FileVistaTheme.colors.premiumGold
        PreviewErrorKind.CORRUPTED,
        PreviewErrorKind.GENERIC -> MaterialTheme.colorScheme.error
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp)
            .testTag(TestTags.PREVIEW_ERROR),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(44.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (errorKind == PreviewErrorKind.UNSUPPORTED) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = FileVistaTheme.colors.paperSurface,
                border = BorderStroke(1.dp, FileVistaTheme.colors.borderHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = fileName.ifBlank { "Shared File" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val sizeLabel = remember(fileSizeBytes) {
                        com.filevista.app.data.model.FileItem.formatFileSize(fileSizeBytes)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = tint.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = normalizedExt.ifBlank { "FILE" },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = tint,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = sizeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        if (errorKind == PreviewErrorKind.UNSUPPORTED) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Save a local copy to your device or open this file with another installed app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        } else if (guidanceHint != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = guidanceHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        if (errorKind == PreviewErrorKind.UNSUPPORTED) {
            if (onSaveToDevice != null) {
                Button(
                    onClick = onSaveToDevice,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save to Device")
                }
            }
            if (onOpenWithOtherApp != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenWithOtherApp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open with Another App")
                }
            }
            if (onOpenAnotherFile != null) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(onClick = onOpenAnotherFile) {
                    Text("Open Another File")
                }
            }
        } else if (isRetryable) {
            Button(
                onClick = onRetry,
                modifier = Modifier.testTag(TestTags.PREVIEW_RETRY_BUTTON)
            ) {
                Text(stringResource(R.string.action_retry))
            }
            if (onOpenAnotherFile != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenAnotherFile) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Another File")
                }
            }
        } else if (onOpenAnotherFile != null) {
            Button(onClick = onOpenAnotherFile) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Open Another File")
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        TextButton(
            onClick = {
                val report = DiagnosticReportBuilder.build(
                    fileName = fileName,
                    extension = normalizedExt,
                    fileSizeBytes = fileSizeBytes,
                    mimeType = mimeType,
                    errorCategory = errorKind.name,
                    appVersion = appVersion,
                    androidApiLevel = Build.VERSION.SDK_INT
                )
                clipboardManager.setText(AnnotatedString(report))
                diagnosticsCopied = true
            }
        ) {
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (diagnosticsCopied) "Diagnostic info copied" else "Copy Diagnostic Info")
        }
    }
}

private val LEGACY_OFFICE_EXTS = setOf("PPT", "XLS", "DOC")
