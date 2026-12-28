package com.filevista.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily
import com.filevista.app.ui.theme.badgeColor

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
    val extension = remember(file.name, file.fileType) {
        file.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
            ?.uppercase() ?: file.fileType.displayName
    }
    val formattedSize = remember(file.sizeBytes) { file.formattedSize }
    val rawDate = remember(file.lastOpened, file.lastModified) {
        if (file.lastOpened > 0L) file.formattedLastOpened else file.formattedDate
    }
    val dateText = if (file.lastOpened > 0L) {
        stringResource(R.string.opened_prefix, rawDate)
    } else {
        rawDate
    }
    val extendedColors = FileVistaTheme.colors
    val studioAccent = file.fileType.studioCategory.badgeColor()
    val badgeBg = remember(studioAccent) { studioAccent.copy(alpha = 0.14f) }
    val badgeIconTint = studioAccent
    val icon = remember(file.fileType) { fileIcon(file.fileType) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.fileCard(file.name))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = extendedColors.paperSurface,
        border = BorderStroke(1.dp, extendedColors.borderHairline),
        shadowElevation = 1.dp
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
                    imageVector = icon,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badgeBg
                    ) {
                        Text(
                            text = extension,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                color = studioAccent,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$formattedSize · $dateText",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (file.fileType.canEdit && file.sizeBytes <= MAX_EDITABLE_FILE_BYTES && showEditBadge) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = extendedColors.primaryAccent.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = stringResource(R.string.badge_editable),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = extendedColors.primaryAccent,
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

@Composable
fun FileGridCard(
    file: FileItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showEditBadge: Boolean = true,
    onToggleFavorite: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    removeContentDescription: String? = null
) {
    val extension = remember(file.name, file.fileType) {
        file.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
            ?.uppercase() ?: file.fileType.displayName
    }
    val formattedSize = remember(file.sizeBytes) { file.formattedSize }
    val rawDate = remember(file.lastOpened, file.lastModified) {
        if (file.lastOpened > 0L) file.formattedLastOpened else file.formattedDate
    }
    val extendedColors = FileVistaTheme.colors
    val studioAccent = file.fileType.studioCategory.badgeColor()
    val badgeBg = remember(studioAccent) { studioAccent.copy(alpha = 0.14f) }
    val icon = remember(file.fileType) { fileIcon(file.fileType) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.fileCard(file.name))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = extendedColors.paperSurface,
        border = BorderStroke(1.dp, extendedColors.borderHairline),
        shadowElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            color = badgeBg,
                            shape = RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = studioAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onToggleFavorite != null) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag(TestTags.fileCardFavorite(file.name))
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
                                },
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onRemove != null) {
                        IconButton(
                            onClick = onRemove,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag(TestTags.fileCardRemove(file.name))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = removeContentDescription ?: stringResource(R.string.action_remove),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = file.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                minLines = 2
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = extension,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            color = studioAccent,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                if (file.fileType.canEdit && file.sizeBytes <= MAX_EDITABLE_FILE_BYTES && showEditBadge) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = extendedColors.primaryAccent.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = stringResource(R.string.badge_editable),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = extendedColors.primaryAccent,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "$formattedSize · $rawDate",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
