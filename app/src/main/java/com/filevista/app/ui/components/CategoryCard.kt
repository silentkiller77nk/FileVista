package com.filevista.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.model.FileCategory
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.StudioCodeColor
import com.filevista.app.ui.theme.StudioDocumentColor
import com.filevista.app.ui.theme.StudioImageColor
import com.filevista.app.ui.theme.StudioMarkupColor
import com.filevista.app.ui.theme.StudioSpreadsheetColor

@Composable
fun CategoryCard(
    category: FileCategory,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    val label = when (category) {
        FileCategory.ALL -> stringResource(id = R.string.cat_all)
        FileCategory.DOCUMENTS -> stringResource(id = R.string.cat_documents)
        FileCategory.CODE -> stringResource(id = R.string.cat_code)
        FileCategory.IMAGES -> stringResource(id = R.string.cat_images)
        FileCategory.NOTES -> stringResource(id = R.string.cat_notes)
        FileCategory.SHEETS -> stringResource(id = R.string.cat_sheets)
    }

    val extendedColors = FileVistaTheme.colors
    val categoryAccent = when (category) {
        FileCategory.ALL -> extendedColors.primaryAccent
        FileCategory.DOCUMENTS -> StudioDocumentColor
        FileCategory.SHEETS -> StudioSpreadsheetColor
        FileCategory.IMAGES -> StudioImageColor
        FileCategory.NOTES -> StudioMarkupColor
        FileCategory.CODE -> StudioCodeColor
    }
    val cardColor by animateColorAsState(
        targetValue = if (selected) {
            categoryAccent
        } else {
            extendedColors.paperSurface
        },
        label = "categoryCardColor"
    )
    val textColor = if (selected) {
        categoryAccent
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val iconTint = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        categoryAccent
    }

    Column(
        modifier = modifier
            .widthIn(min = 84.dp, max = 116.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag(TestTags.categoryCard(category.name)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .background(
                    color = cardColor,
                    shape = RoundedCornerShape(16.dp)
                )
                .border(
                    width = 1.dp,
                    color = if (selected) {
                        categoryAccent
                    } else {
                        extendedColors.borderHairline
                    },
                    shape = RoundedCornerShape(16.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(iconTint)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
