package com.filevista.app.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filevista.app.BuildConfig
import com.filevista.app.R
import com.filevista.app.core.format.FormatCategory
import com.filevista.app.data.billing.EntitlementState
import com.filevista.app.data.billing.FeatureGate
import com.filevista.app.data.billing.SubscriptionTier
import com.filevista.app.data.model.FileType
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.LocalThemeController
import com.filevista.app.ui.theme.ThemePreference
import com.filevista.app.ui.theme.badgeColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    recentCount: Int,
    favoritesCount: Int,
    onClearRecentFiles: () -> Unit,
    modifier: Modifier = Modifier,
    onClearFavorites: () -> Unit = {},
    onWipeAllData: () -> Unit = {},
    themePreference: ThemePreference = LocalThemeController.current.preference,
    onThemePreferenceChange: (ThemePreference) -> Unit = LocalThemeController.current::updatePreference,
    entitlement: EntitlementState = EntitlementState(),
    onOpenPlans: (() -> Unit)? = null,
    onRestorePurchases: (() -> Unit)? = null,
    onDebugTierOverride: ((SubscriptionTier) -> Unit)? = null
) {
    var showClearRecentConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearFavoritesConfirm by rememberSaveable { mutableStateOf(false) }
    var showWipeAllConfirm by rememberSaveable { mutableStateOf(false) }
    var showFormatsSheet by rememberSaveable { mutableStateOf(false) }

    val extendedColors = FileVistaTheme.colors
    val supportedFormatCount = remember { FileType.supportedExtensions().size }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PROFILE_SCREEN),
        containerColor = extendedColors.canvasBackdrop,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.profile_title),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.profile_subtitle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = extendedColors.chromeSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
                HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard(
                        title = stringResource(R.string.profile_stat_recents),
                        value = recentCount.toString(),
                        icon = Icons.Default.History,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TestTags.PROFILE_RECENT_COUNT)
                    )
                    StatCard(
                        title = stringResource(R.string.profile_stat_favorites),
                        value = favoritesCount.toString(),
                        icon = Icons.Default.Favorite,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TestTags.PROFILE_FAVORITES_COUNT)
                    )
                }
            }

            item {
                val currentTier = remember(entitlement) { FeatureGate.effectiveTier(entitlement) }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = extendedColors.paperSurface,
                    border = BorderStroke(1.dp, extendedColors.borderHairline),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.WorkspacePremium,
                                    contentDescription = null,
                                    tint = if (currentTier == SubscriptionTier.BUSINESS_PREMIUM) {
                                        extendedColors.premiumGold
                                    } else {
                                        extendedColors.primaryAccent
                                    }
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Subscription & Plans",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = extendedColors.primaryAccent.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = currentTier.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = extendedColors.primaryAccent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Text(
                            text = when (currentTier) {
                                SubscriptionTier.FREE -> "Core viewing & saving free forever. Upgrade for ad-free editing or Business Studio."
                                SubscriptionTier.PERSONAL_PREMIUM -> "Ad-free experience and Text/Code Editor unlocked."
                                SubscriptionTier.BUSINESS_PREMIUM -> "All Personal & Business Studio capabilities unlocked."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onOpenPlans != null) {
                                Button(
                                    onClick = onOpenPlans,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (currentTier == SubscriptionTier.FREE) "Upgrade / Plans" else "Manage Plan")
                                }
                            }
                            if (onRestorePurchases != null) {
                                OutlinedButton(
                                    onClick = onRestorePurchases,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Restore")
                                }
                            }
                        }
                        if (BuildConfig.DEBUG && onDebugTierOverride != null) {
                            HorizontalDivider(color = extendedColors.borderHairline)
                            Text(
                                text = "Developer QA Tier Preview (Debug Only)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = extendedColors.premiumGold
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SubscriptionTier.entries.forEach { tier ->
                                    FilterChip(
                                        selected = currentTier == tier,
                                        onClick = { onDebugTierOverride(tier) },
                                        label = {
                                            Text(
                                                when (tier) {
                                                    SubscriptionTier.FREE -> "Free"
                                                    SubscriptionTier.PERSONAL_PREMIUM -> "Personal"
                                                    SubscriptionTier.BUSINESS_PREMIUM -> "Business"
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = extendedColors.paperSurface,
                    border = BorderStroke(1.dp, extendedColors.borderHairline),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = extendedColors.primaryAccent
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.profile_theme_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = stringResource(R.string.profile_theme_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = themePreference == ThemePreference.SYSTEM,
                                onClick = { onThemePreferenceChange(ThemePreference.SYSTEM) },
                                label = { Text(stringResource(R.string.profile_theme_system)) },
                                modifier = Modifier.testTag(TestTags.PROFILE_THEME_SYSTEM)
                            )
                            FilterChip(
                                selected = themePreference == ThemePreference.LIGHT,
                                onClick = { onThemePreferenceChange(ThemePreference.LIGHT) },
                                label = { Text(stringResource(R.string.profile_theme_light)) },
                                modifier = Modifier.testTag(TestTags.PROFILE_THEME_LIGHT)
                            )
                            FilterChip(
                                selected = themePreference == ThemePreference.DARK,
                                onClick = { onThemePreferenceChange(ThemePreference.DARK) },
                                label = { Text(stringResource(R.string.profile_theme_dark)) },
                                modifier = Modifier.testTag(TestTags.PROFILE_THEME_DARK)
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = extendedColors.paperSurface,
                    border = BorderStroke(1.dp, extendedColors.borderHairline),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.profile_offline_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0xFF10B981).copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "VERIFIED",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color(0xFF10B981),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.profile_offline_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showFormatsSheet = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Supported Formats ($supportedFormatCount)")
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = extendedColors.paperSurface,
                    border = BorderStroke(1.dp, extendedColors.borderHairline),
                    shadowElevation = 1.dp
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.profile_history_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = stringResource(R.string.profile_history_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showClearRecentConfirm = true },
                            enabled = recentCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.PROFILE_CLEAR_RECENTS_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.profile_clear_recents))
                        }
                        OutlinedButton(
                            onClick = { showClearFavoritesConfirm = true },
                            enabled = favoritesCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.PROFILE_CLEAR_FAVORITES_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FavoriteBorder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.profile_clear_favorites))
                        }
                        OutlinedButton(
                            onClick = { showWipeAllConfirm = true },
                            enabled = recentCount > 0 || favoritesCount > 0,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TestTags.PROFILE_WIPE_ALL_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.profile_wipe_all))
                        }
                    }
                }
            }
        }
    }

    if (showClearRecentConfirm) {
        AlertDialog(
            onDismissRequest = { showClearRecentConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_recents_title)) },
            text = { Text(stringResource(R.string.dialog_clear_recents_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearRecentConfirm = false
                        onClearRecentFiles()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.btn_clear))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearRecentConfirm = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showClearFavoritesConfirm) {
        AlertDialog(
            onDismissRequest = { showClearFavoritesConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_favorites_title)) },
            text = { Text(stringResource(R.string.dialog_clear_favorites_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearFavoritesConfirm = false
                        onClearFavorites()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.btn_clear))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearFavoritesConfirm = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showWipeAllConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeAllConfirm = false },
            title = { Text(stringResource(R.string.dialog_wipe_all_title)) },
            text = { Text(stringResource(R.string.dialog_wipe_all_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWipeAllConfirm = false
                        onWipeAllData()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.action_wipe))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showWipeAllConfirm = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
    if (showFormatsSheet) {
        SupportedFormatsBottomSheet(
            totalExtensions = supportedFormatCount,
            onDismiss = { showFormatsSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SupportedFormatsBottomSheet(
    totalExtensions: Int,
    onDismiss: () -> Unit
) {
    val studioOrder = remember {
        listOf(
            FormatCategory.DOCUMENT to "Document Studio",
            FormatCategory.SPREADSHEET to "Spreadsheet Studio",
            FormatCategory.PRESENTATION to "Slide Deck Studio",
            FormatCategory.IMAGE to "Image Studio",
            FormatCategory.MARKUP to "Web & Markup Studio",
            FormatCategory.CODE to "Code & Config Studio"
        )
    }
    val grouped = remember {
        FileType.entries
            .filter { it != FileType.UNKNOWN }
            .groupBy { it.studioCategory }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Supported Offline Formats ($totalExtensions)",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "100% on-device across 6 studios. Generated dynamically from FileType registry.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(studioOrder) { (category, label) ->
                    val formats = grouped[category].orEmpty()
                    if (formats.isNotEmpty()) {
                        val accent = category.badgeColor()
                        val extCount = formats.sumOf { it.allExtensions.size }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                                Text(
                                    text = "$label ($extCount)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                formats.forEach { fileType ->
                                    val aliases = fileType.aliasExtensions
                                    val chipLabel = if (aliases.isEmpty()) {
                                        ".${fileType.extension}"
                                    } else {
                                        ".${fileType.extension} (${aliases.joinToString(", ") { ".$it" }})"
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = accent.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                                    ) {
                                        Text(
                                            text = chipLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val extendedColors = FileVistaTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = extendedColors.paperSurface,
        border = BorderStroke(1.dp, extendedColors.borderHairline),
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
