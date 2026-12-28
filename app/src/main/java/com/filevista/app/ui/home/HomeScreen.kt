package com.filevista.app.ui.home

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Note
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.model.FileBrowserQuery
import com.filevista.app.data.model.FileCategory
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileSortOrder
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.billing.SafeAdBannerSlot
import com.filevista.app.ui.components.CategoryCard
import com.filevista.app.ui.components.FileCard
import com.filevista.app.ui.components.HeroSection
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.StudioCodeColor
import com.filevista.app.ui.theme.StudioDocumentColor
import com.filevista.app.ui.theme.StudioImageColor
import com.filevista.app.ui.theme.StudioMarkupColor
import com.filevista.app.ui.theme.StudioPresentationColor
import com.filevista.app.ui.theme.StudioSpreadsheetColor

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onFileSelected: (FileItem) -> Unit,
    onCategorySelected: (FileCategory) -> Unit,
    recentFiles: List<FileItem>,
    onOpenFile: () -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleFavorite: (FileItem) -> Unit = {},
    onRemoveRecent: (FileItem) -> Unit = {},
    onClearRecent: () -> Unit = {},
    isLibraryLoaded: Boolean = true,
    showAdBanner: Boolean = false,
    onAdImpression: () -> Unit = {},
    onUpgradeClick: () -> Unit = {}
) {
    val categories = remember {
        listOf(
            FileCategory.ALL,
            FileCategory.DOCUMENTS,
            FileCategory.CODE,
            FileCategory.IMAGES,
            FileCategory.NOTES,
            FileCategory.SHEETS
        )
    }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    val displayedRecentFiles = remember(recentFiles, searchActive, searchQuery) {
        if (searchActive && searchQuery.isNotBlank()) {
            FileBrowserQuery.apply(
                files = recentFiles,
                category = FileCategory.ALL,
                search = searchQuery,
                sortOrder = FileSortOrder.MODIFIED
            )
        } else {
            recentFiles.take(10)
        }
    }

    val extendedColors = FileVistaTheme.colors
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.HOME_SCREEN),
        containerColor = extendedColors.canvasBackdrop,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold
                            )
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = extendedColors.chromeSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    actions = {
                        IconButton(
                            onClick = {
                                if (searchActive) {
                                    searchActive = false
                                    searchQuery = ""
                                } else {
                                    searchActive = true
                                }
                            },
                            modifier = Modifier.testTag(TestTags.HOME_SEARCH_BUTTON)
                        ) {
                            Icon(
                                imageVector = if (searchActive) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = stringResource(
                                    if (searchActive) R.string.cd_clear_search else R.string.cd_search_files
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
            }
        }
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "home_search", contentType = "search") {
                AnimatedVisibility(visible = searchActive) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag(TestTags.HOME_SEARCH_FIELD),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag(TestTags.HOME_SEARCH_CLEAR)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search)
                                    )
                                }
                            }
                        },
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            }

            if (!searchActive || searchQuery.isBlank()) {
                item(key = "home_hero", contentType = "hero") {
                    HeroSection(
                        onOpenFile = onOpenFile,
                        onBrowse = onBrowse,
                        libraryCount = recentFiles.size,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                item(key = "home_categories_header", contentType = "section_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.section_categories),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier.semantics { heading() }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.categories_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                item(key = "home_categories_row", contentType = "categories_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = categories,
                            key = { it.name },
                            contentType = { "category_card" }
                        ) { category ->
                            val icon = when (category) {
                                FileCategory.ALL -> Icons.Default.Folder
                                FileCategory.DOCUMENTS -> Icons.Default.Description
                                FileCategory.CODE -> Icons.Default.Code
                                FileCategory.IMAGES -> Icons.Default.Image
                                FileCategory.NOTES -> Icons.AutoMirrored.Filled.Note
                                FileCategory.SHEETS -> Icons.Default.TableView
                            }
                            CategoryCard(
                                category = category,
                                icon = icon,
                                onClick = { onCategorySelected(category) },
                                selected = false
                            )
                        }
                    }
                }
            }

            item(key = "home_recents_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            if (searchActive && searchQuery.isNotBlank()) {
                                R.string.section_search_results
                            } else {
                                R.string.section_recent_files
                            }
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.semantics { heading() }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (recentFiles.isNotEmpty() && !(searchActive && searchQuery.isNotBlank())) {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag(TestTags.HOME_CLEAR_RECENT_BUTTON)
                        ) {
                            Text(
                                text = stringResource(R.string.btn_clear),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onBrowse,
                            modifier = Modifier.testTag(TestTags.HOME_SEE_ALL_BUTTON)
                        ) {
                            Text(
                                text = stringResource(R.string.see_all),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Phase 6B-2 (S1-C): while the initial library load is still running, the
            // "No recent files found" empty card is suppressed so it cannot flash and
            // then get stuck on cold start / process restart. Search results always
            // render their own (accurate) empty state.
            if (displayedRecentFiles.isEmpty() &&
                (isLibraryLoaded || (searchActive && searchQuery.isNotBlank()))
            ) {
                val isSearchEmpty = searchActive && searchQuery.isNotBlank()
                item(key = "home_empty_state", contentType = "empty_state") {
                    ElevatedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag(TestTags.HOME_EMPTY_RECENTS),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = extendedColors.paperSurface
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (isSearchEmpty) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.no_search_results),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.no_search_results_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(onClick = onBrowse) {
                                    Text(stringResource(R.string.btn_search_in_files))
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = extendedColors.primaryAccent.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = "100% Offline · Zero Permissions · 38 Formats",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = extendedColors.primaryAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = stringResource(R.string.no_recent_files),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.no_recent_files_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                val studioChips = remember {
                                    listOf(
                                        "Document" to StudioDocumentColor,
                                        "Spreadsheet" to StudioSpreadsheetColor,
                                        "Slides" to StudioPresentationColor,
                                        "Image" to StudioImageColor,
                                        "Markup" to StudioMarkupColor,
                                        "Code" to StudioCodeColor
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    studioChips.forEach { (label, accent) ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = accent.copy(alpha = 0.12f)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = accent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = onOpenFile,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Open Any File",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                items(
                    items = displayedRecentFiles,
                    key = { it.uriString },
                    contentType = { "file_card" }
                ) { file ->
                    FileCard(
                        file = file,
                        onClick = { onFileSelected(file) },
                        onToggleFavorite = { onToggleFavorite(file) },
                        onRemove = { onRemoveRecent(file) },
                        removeContentDescription = stringResource(R.string.cd_remove_recent),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            if (showAdBanner) {
                item(key = "home_ad_slot", contentType = "ad_slot") {
                    SafeAdBannerSlot(
                        visible = true,
                        onImpressionRecorded = onAdImpression,
                        onUpgradeClick = onUpgradeClick,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_recents_title)) },
            text = { Text(stringResource(R.string.dialog_clear_recents_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearRecent()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.btn_clear))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
