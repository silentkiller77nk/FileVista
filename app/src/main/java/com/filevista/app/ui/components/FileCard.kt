package com.filevista.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Note
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.ui.TestTags

/** Edit action and Editable badge share the single-source-of-truth 2 MB bound. */
internal const val MAX_EDITABLE_FILE_BYTES = TextEditorValidation.MAX_EDITABLE_BYTES.toLong()

@Composable
fun FileCard(
    file: FileItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showEditBadge: Boolean = true,
    onToggleFavorite: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeContentDescription: String? = null
) {
    val extension = file.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
        ?.uppercase() ?: file.fileType.displayName
    val dateText = if (file.lastOpened > 0L) {
        stringResource(R.string.opened_prefix, file.formattedLastOpened)
    } else {
        file.formattedDate
    }
    val badgeBg = Color(file.fileType.badgeColor)
    val badgeIconTint = if (badgeBg.luminance() > 0.45f) Color(0xFF111827) else Color.White

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.fileCard(file.name))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(
                        color = badgeBg,
                        shape = RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = fileIcon(file.fileType),
                    contentDescription = null,
                    tint = badgeIconTint,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "$extension · ${file.formattedSize} · $dateText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (file.fileType.canEdit && file.sizeBytes <= MAX_EDITABLE_FILE_BYTES && showEditBadge) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = stringResource(R.string.badge_editable),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (onToggleFavorite != null) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag(TestTags.fileCardFavorite(file.name))
                ) {
                    Icon(
                        imageVector = if (file.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(
                            if (file.isFavorite) R.string.cd_remove_favorite else R.string.cd_add_favorite
                        ),
                        tint = if (file.isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag(TestTags.fileCardRemove(file.name))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = removeContentDescription ?: stringResource(R.string.action_remove),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

fun fileIcon(fileType: FileType): ImageVector {
    return when (fileType) {
        FileType.PDF -> Icons.Default.PictureAsPdf
        FileType.DOCX, FileType.ODT, FileType.RTF, FileType.DOC,
        FileType.PPTX, FileType.ODP, FileType.PPT -> Icons.Default.Description
        FileType.TXT, FileType.MD -> Icons.AutoMirrored.Filled.Note
        FileType.CSV, FileType.XLSX, FileType.ODS, FileType.XLS -> Icons.Default.TableView
        FileType.JSON, FileType.XML, FileType.YAML, FileType.CSS, FileType.LOG, FileType.SQL -> Icons.Default.Code
        FileType.HTML -> Icons.Default.Web
        FileType.KOTLIN, FileType.JAVA, FileType.PYTHON, FileType.JAVASCRIPT,
        FileType.TYPESCRIPT, FileType.CPP, FileType.CSHARP -> Icons.Default.Code
        FileType.PNG, FileType.JPG, FileType.JPEG, FileType.WEBP, FileType.GIF, FileType.BMP,
        FileType.SVG -> Icons.Default.Image
        FileType.UNKNOWN -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
}
