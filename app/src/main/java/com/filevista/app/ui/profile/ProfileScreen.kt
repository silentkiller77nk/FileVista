package com.filevista.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.LocalThemeController
import com.filevista.app.ui.theme.ThemePreference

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
    onThemePreferenceChange: (ThemePreference) -> Unit = LocalThemeController.current::updatePreference
) {
    var showClearRecentConfirm by rememberSaveable { mutableStateOf(false) }
    var showClearFavoritesConfirm by rememberSaveable { mutableStateOf(false) }
    var showWipeAllConfirm by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PROFILE_SCREEN),
        topBar = {
            // Phase 6B-2 (S2-A): explicit theme tokens for the Local Hub header so it
            // can never fall back to a light (white) container in dark mode, matching
            // HomeScreen's TopAppBar styling.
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
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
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
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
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
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.profile_offline_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = stringResource(R.string.profile_offline_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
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
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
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
