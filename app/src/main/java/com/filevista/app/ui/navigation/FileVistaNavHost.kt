package com.filevista.app.ui.navigation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.filevista.app.R
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.billing.AdPlacement
import com.filevista.app.data.billing.EntitlementStore
import com.filevista.app.data.business.BusinessStore
import com.filevista.app.data.editor.EditorDraftStore
import com.filevista.app.data.editor.EditorRecoveryStore
import com.filevista.app.data.editor.PendingEditorBackup
import com.filevista.app.data.editor.TextEditorRepository
import com.filevista.app.data.model.FileCategory
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.data.preview.FilePreviewRepository
import com.filevista.app.ui.billing.EntitlementViewModel
import com.filevista.app.ui.billing.EntitlementViewModelFactory
import com.filevista.app.ui.billing.PlansScreen
import com.filevista.app.ui.business.BusinessDashboardScreen
import com.filevista.app.ui.business.BusinessViewModel
import com.filevista.app.ui.business.BusinessViewModelFactory
import com.filevista.app.ui.components.BottomNav
import com.filevista.app.ui.editor.TextEditorScreen
import com.filevista.app.ui.editor.TextEditorViewModel
import com.filevista.app.ui.editor.TextEditorViewModelFactory
import com.filevista.app.ui.favorites.FavoritesScreen
import com.filevista.app.ui.files.FileBrowserScreen
import com.filevista.app.ui.home.HomeScreen
import com.filevista.app.ui.preview.FilePreviewScreen
import com.filevista.app.ui.preview.FilePreviewViewModel
import com.filevista.app.ui.preview.FilePreviewViewModelFactory
import com.filevista.app.ui.profile.ProfileScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FileVistaNavHost(
    initialViewUri: Uri? = null,
    incomingViewRequestId: Long = 0L,
    incomingErrorMessage: String? = null
) {
    val context = LocalContext.current
    val repository = remember(context) { SafFileRepository(context.applicationContext) }
    val recoveryStore = remember(context) {
        EditorRecoveryStore.forAppFilesDir(context.applicationContext.filesDir)
    }
    val draftStore = remember(context) {
        EditorDraftStore.forAppFilesDir(context.applicationContext.filesDir)
    }
    val businessStore = remember(context) {
        BusinessStore.forAppFilesDir(context.applicationContext.filesDir)
    }
    val entitlementStore = remember(context) {
        EntitlementStore.forAppFilesDir(context.applicationContext.filesDir)
    }
    val entitlementFactory = remember(entitlementStore, context) {
        EntitlementViewModelFactory(entitlementStore, context.applicationContext)
    }
    val entitlementViewModel: EntitlementViewModel = viewModel(
        key = "entitlements",
        factory = entitlementFactory
    )
    val entitlementUiState by entitlementViewModel.state.collectAsState()
    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val recentFiles = remember { mutableStateListOf<FileItem>() }
    val favoriteFiles = remember { mutableStateListOf<FileItem>() }
    // Phase 6B-2 (S1-C): only true once the initial library load has finished, so the
    // Home empty card cannot flash "No recent files found" on cold start.
    var isLibraryLoaded by remember { mutableStateOf(false) }
    var handledViewKey by rememberSaveable { mutableStateOf<String?>(null) }
    var externalPreviewFile by remember { mutableStateOf<FileItem?>(null) }
    var pendingRecoveryBackups by remember {
        mutableStateOf<List<PendingEditorBackup>>(emptyList())
    }
    var showRecoveryDialog by rememberSaveable { mutableStateOf(false) }
    var recoveryDialogDismissed by rememberSaveable { mutableStateOf(false) }

    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val showBottomBar = currentRoute != null &&
        !currentRoute.startsWith("preview/") &&
        !currentRoute.startsWith("editor/") &&
        currentRoute != Screen.route(Screen.Plans)

    LaunchedEffect(currentRoute) {
        snackbarHostState.currentSnackbarData?.dismiss()
    }

    LaunchedEffect(entitlementUiState.billingMessage) {
        val msg = entitlementUiState.billingMessage ?: return@LaunchedEffect
        if (currentRoute != Screen.route(Screen.Plans)) {
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            entitlementViewModel.consumeBillingMessage()
        }
    }

    suspend fun reloadLists() {
        val (recents, favorites) = withContext(Dispatchers.IO) {
            repository.loadRecentFiles() to repository.loadFavorites()
        }
        recentFiles.clear()
        recentFiles.addAll(recents)
        favoriteFiles.clear()
        favoriteFiles.addAll(favorites)
        isLibraryLoaded = true
    }

    fun navigateToPreview(uriString: String) {
        val currentlyPreviewing = navController.currentBackStackEntry?.destination?.route
            ?.startsWith("preview/") == true
        navController.navigate(Screen.route(Screen.Preview(uriString))) {
            if (currentlyPreviewing) {
                popUpTo(ROUTE_PREVIEW_PATTERN) { inclusive = true }
            }
            launchSingleTop = true
        }
    }

    fun navigateToTab(route: String, restore: Boolean) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = restore
        }
    }

    fun resolveFallbackFile(uriString: String): FileItem {
        val parsedUri = Uri.parse(uriString)
        val fallbackName = parsedUri.lastPathSegment?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() } ?: context.getString(R.string.default_document_name)
        val fallbackMime = try {
            context.contentResolver.getType(parsedUri)
        } catch (_: Exception) {
            null
        }
        return FileItem(
            id = uriString,
            name = fallbackName,
            uriString = uriString,
            fileType = FileType.resolve(fallbackName, fallbackMime),
            sizeBytes = -1L,
            lastModified = 0L,
            mimeType = fallbackMime
        )
    }

    LaunchedEffect(Unit) {
        val pending = withContext(Dispatchers.IO) {
            draftStore.sweepExpiredDrafts()
            recoveryStore.listPendingBackups()
        }
        if (pending.isNotEmpty() && !recoveryDialogDismissed) {
            pendingRecoveryBackups = pending
            showRecoveryDialog = true
        }
    }

    LaunchedEffect(repository) {
        // Phase 6B-2 (S1-C): the empty state must never get stuck hidden if the
        // initial load fails, so the flag is also raised in `finally`.
        try {
            reloadLists()
        } finally {
            isLibraryLoaded = true
        }
    }

    val incomingViewKey = "$incomingViewRequestId:${initialViewUri ?: incomingErrorMessage.orEmpty()}"
    LaunchedEffect(incomingViewKey) {
        if (incomingViewRequestId <= 0L && initialViewUri == null && incomingErrorMessage == null) {
            return@LaunchedEffect
        }
        if (incomingViewKey != handledViewKey) {
            handledViewKey = incomingViewKey
            if (initialViewUri != null) {
                val resolved = withContext(Dispatchers.IO) {
                    repository.resolveTemporaryDocument(initialViewUri)
                }
                if (resolved != null) {
                    externalPreviewFile = resolved
                } else {
                    snackbarHostState.showSnackbar(
                        message = "File access expired or was revoked by the source app — please share or reopen the file.",
                        duration = SnackbarDuration.Long
                    )
                }
                navigateToPreview(initialViewUri.toString())
            } else if (!incomingErrorMessage.isNullOrBlank()) {
                snackbarHostState.showSnackbar(
                    message = incomingErrorMessage,
                    duration = SnackbarDuration.Long
                )
            }
        }
    }

    val handleDocuments: (List<Uri>, Boolean) -> Unit = { uris, previewFirst ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) { repository.importDocuments(uris) }
                reloadLists()
                val openedPreview = if (previewFirst) {
                    val firstImported = result.files.firstOrNull()
                    if (firstImported != null) {
                        navigateToPreview(firstImported.uriString)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
                val supportedCount = result.files.count { it.fileType != FileType.UNKNOWN }
                val hasUnsupported = result.files.any { it.fileType == FileType.UNKNOWN }
                when {
                    result.inaccessibleCount > 0 -> snackbarHostState.showSnackbar(
                        message = context.getString(
                            R.string.snackbar_inaccessible_import,
                            result.inaccessibleCount
                        ),
                        duration = SnackbarDuration.Short
                    )
                    hasUnsupported && supportedCount > 0 -> snackbarHostState.showSnackbar(
                        message = context.getString(
                            R.string.snackbar_added_with_unsupported,
                            supportedCount
                        ),
                        duration = SnackbarDuration.Short
                    )
                    hasUnsupported && !openedPreview -> snackbarHostState.showSnackbar(
                        message = context.getString(R.string.details_unsupported),
                        duration = SnackbarDuration.Short
                    )
                    supportedCount > 0 && !openedPreview -> snackbarHostState.showSnackbar(
                        message = context.getString(R.string.snackbar_added_files, supportedCount),
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    val singleDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { handleDocuments(listOf(it), true) } }
    )
    val multipleDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris -> handleDocuments(uris, false) }
    )
    val launchPicker: (() -> Unit) -> Unit = { launch ->
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.snackbar_no_picker))
            }
        }
    }

    val openFilePreview: (FileItem) -> Unit = { file ->
        coroutineScope.launch {
            val accessibleFile = withContext(Dispatchers.IO) { repository.refreshFile(file) }
            if (accessibleFile == null) {
                val action = snackbarHostState.showSnackbar(
                    message = context.getString(R.string.snackbar_file_inaccessible),
                    actionLabel = context.getString(R.string.action_remove),
                    duration = SnackbarDuration.Short
                )
                if (action == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) {
                        repository.removeRecentFile(file.uriString)
                        repository.removeFavorite(file.uriString)
                    }
                    reloadLists()
                }
            } else {
                withContext(Dispatchers.IO) { repository.recordOpenedFile(accessibleFile) }
                reloadLists()
                navigateToPreview(accessibleFile.uriString)
            }
        }
    }

    val toggleFavorite: (FileItem) -> Unit = { file ->
        coroutineScope.launch {
            val isCurrentlyFavorite = favoriteFiles.any { it.uriString == file.uriString }
            if (!isCurrentlyFavorite && recentFiles.none { it.uriString == file.uriString }) {
                val hasPersisted = withContext(Dispatchers.IO) {
                    repository.hasPersistedAccess(file.uriString)
                }
                if (!hasPersisted) {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_favorite_temporary_denied)
                    )
                    return@launch
                }
            }
            val nowFavorite = withContext(Dispatchers.IO) { repository.toggleFavorite(file) }
            reloadLists()
            if (nowFavorite) {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.snackbar_added_favorite, file.name)
                )
            } else {
                val result = snackbarHostState.showSnackbar(
                    message = context.getString(R.string.snackbar_removed_favorite, file.name),
                    actionLabel = context.getString(R.string.action_undo),
                    duration = SnackbarDuration.Short
                )
                if (result == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) { repository.addFavorite(file) }
                    reloadLists()
                }
            }
        }
    }

    val removeRecentFile: (FileItem) -> Unit = { file ->
        coroutineScope.launch {
            withContext(Dispatchers.IO) { repository.removeRecentFile(file.uriString) }
            reloadLists()
            snackbarHostState.showSnackbar(
                context.getString(R.string.snackbar_removed_recent, file.name)
            )
        }
    }

    val clearRecentFiles: () -> Unit = {
        coroutineScope.launch {
            withContext(Dispatchers.IO) { repository.clearRecentFiles() }
            reloadLists()
            snackbarHostState.showSnackbar(context.getString(R.string.snackbar_cleared_recents))
        }
    }

    val clearFavorites: () -> Unit = {
        coroutineScope.launch {
            withContext(Dispatchers.IO) { repository.clearFavorites() }
            reloadLists()
            snackbarHostState.showSnackbar(context.getString(R.string.snackbar_cleared_favorites))
        }
    }

    val wipeAllData: () -> Unit = {
        coroutineScope.launch {
            withContext(Dispatchers.IO) { repository.clearAll() }
            reloadLists()
            snackbarHostState.showSnackbar(context.getString(R.string.snackbar_wiped_library))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = fadeIn(tween(120, delayMillis = 160)),
                exit = fadeOut(tween(80))
            ) {
                currentRoute?.let { activeRoute ->
                    BottomNav(
                        selectedIndex = currentScreenIndex(activeRoute),
                        onTabSelected = { index ->
                            val destination = when (index) {
                                0 -> Screen.route(Screen.Home)
                                1 -> Screen.route(Screen.Files())
                                2 -> Screen.route(Screen.Business)
                                3 -> Screen.route(Screen.Favorites)
                                4 -> Screen.route(Screen.Profile)
                                else -> return@BottomNav
                            }
                            navigateToTab(destination, restore = true)
                        }
                    )
                }
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Screen.route(Screen.Home),
            enterTransition = { fadeIn(animationSpec = tween(140)) },
            exitTransition = { fadeOut(animationSpec = tween(90)) },
            popEnterTransition = { fadeIn(animationSpec = tween(140)) },
            popExitTransition = { fadeOut(animationSpec = tween(90)) },
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .consumeWindowInsets(paddingValues)
                .padding(paddingValues)
        ) {
            composable(Screen.route(Screen.Home)) {
                HomeScreen(
                    onFileSelected = openFilePreview,
                    onCategorySelected = { category ->
                        navigateToTab(Screen.route(Screen.Files(category.name)), restore = false)
                    },
                    recentFiles = recentFiles,
                    onOpenFile = {
                        launchPicker { singleDocumentPicker.launch(arrayOf("*/*")) }
                    },
                    onBrowse = {
                        navigateToTab(Screen.route(Screen.Files()), restore = true)
                    },
                    onToggleFavorite = toggleFavorite,
                    onRemoveRecent = removeRecentFile,
                    onClearRecent = clearRecentFiles,
                    isLibraryLoaded = isLibraryLoaded,
                    showAdBanner = entitlementViewModel.canShowAd(AdPlacement.HOME_DASHBOARD),
                    onAdImpression = entitlementViewModel::recordAdImpression,
                    onUpgradeClick = {
                        navController.navigate(Screen.route(Screen.Plans)) { launchSingleTop = true }
                    }
                )
            }
            composable(
                route = "files?category={category}",
                arguments = listOf(
                    navArgument("category") {
                        type = NavType.StringType
                        defaultValue = FileCategory.ALL.name
                    }
                )
            ) { backStackEntry ->
                val categoryName = backStackEntry.arguments?.getString("category") ?: FileCategory.ALL.name
                val category = FileCategory.entries.firstOrNull { it.name == categoryName }
                    ?: FileCategory.ALL
                FileBrowserScreen(
                    files = recentFiles,
                    initialCategory = category,
                    onSelectFiles = {
                        launchPicker { multipleDocumentPicker.launch(arrayOf("*/*")) }
                    },
                    onFileClick = openFilePreview,
                    onToggleFavorite = toggleFavorite,
                    onRemoveRecent = removeRecentFile,
                    onClearRecent = clearRecentFiles,
                    showAdBanner = entitlementViewModel.canShowAd(AdPlacement.FILES_BROWSER),
                    onAdImpression = entitlementViewModel::recordAdImpression,
                    onUpgradeClick = {
                        navController.navigate(Screen.route(Screen.Plans)) { launchSingleTop = true }
                    }
                )
            }
            composable(
                route = ROUTE_PREVIEW_PATTERN,
                arguments = listOf(navArgument("documentUri") { type = NavType.StringType })
            ) { backStackEntry ->
                val uriString = backStackEntry.arguments?.getString("documentUri").orEmpty()
                val file = recentFiles.firstOrNull { it.uriString == uriString }
                    ?: favoriteFiles.firstOrNull { it.uriString == uriString }
                    ?: externalPreviewFile?.takeIf { it.uriString == uriString }
                    ?: resolveFallbackFile(uriString)
                val isFav = favoriteFiles.any { it.uriString == uriString }
                val factory = remember(uriString) {
                    FilePreviewViewModelFactory(
                        file = file,
                        repository = FilePreviewRepository(
                            contentResolver = context.applicationContext.contentResolver,
                            cacheDir = context.applicationContext.cacheDir
                        ),
                        refreshMetadata = { item -> repository.refreshFile(item) }
                    )
                }
                val previewViewModel: FilePreviewViewModel = viewModel(
                    key = uriString,
                    factory = factory
                )
                val shouldRefresh by backStackEntry.savedStateHandle
                    .getStateFlow("refresh_preview", false)
                    .collectAsState()
                LaunchedEffect(shouldRefresh) {
                    if (shouldRefresh) {
                        backStackEntry.savedStateHandle["refresh_preview"] = false
                        previewViewModel.load()
                    }
                }
                FilePreviewScreen(
                    viewModel = previewViewModel,
                    onBack = { navController.popBackStack() },
                    onEdit = {
                        navController.navigate(Screen.route(Screen.Editor(uriString))) {
                            launchSingleTop = true
                        }
                    },
                    isFavorite = isFav,
                    onToggleFavorite = { toggleFavorite(previewViewModel.file) },
                    onOpenAnotherFile = {
                        launchPicker { singleDocumentPicker.launch(arrayOf("*/*")) }
                    },
                    entitlement = entitlementUiState.entitlement,
                    onOpenPlans = {
                        navController.navigate(Screen.route(Screen.Plans)) { launchSingleTop = true }
                    }
                )
            }
            composable(
                route = ROUTE_EDITOR_PATTERN,
                arguments = listOf(navArgument("documentUri") { type = NavType.StringType })
            ) { backStackEntry ->
                val uriString = backStackEntry.arguments?.getString("documentUri").orEmpty()
                val file = recentFiles.firstOrNull { it.uriString == uriString }
                    ?: favoriteFiles.firstOrNull { it.uriString == uriString }
                    ?: externalPreviewFile?.takeIf { it.uriString == uriString }
                    ?: resolveFallbackFile(uriString)
                val factory = remember(uriString) {
                    // FV-001: attach the app-private recovery store so every save
                    // durably stages the original bytes before overwriting, and
                    // attach the disk-backed draft store to avoid Binder limits.
                    TextEditorViewModelFactory(
                        file = file,
                        storage = TextEditorRepository(
                            context.applicationContext.contentResolver,
                            recoveryStore = recoveryStore
                        ),
                        draftStore = draftStore,
                        refreshSourceMetadata = { item -> repository.refreshFile(item) }
                    )
                }
                val editorViewModel: TextEditorViewModel = viewModel(
                    key = "editor:$uriString",
                    factory = factory
                )
                val createDocument = rememberLauncherForActivityResult(
                    contract = DynamicCreateDocumentContract(),
                    onResult = { uri -> uri?.let { editorViewModel.saveAs(it.toString()) } }
                )
                TextEditorScreen(
                    viewModel = editorViewModel,
                    onBack = { navController.popBackStack() },
                    onSaveAs = {
                        launchPicker {
                            val activeFile = editorViewModel.state.value.file
                            val mimeType = activeFile.fileType.mimeType.ifBlank { "text/plain" }
                            createDocument.launch(activeFile.name to mimeType)
                        }
                    },
                    onSaved = { savedFile, wasSaveAs ->
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                repository.importDocuments(listOf(Uri.parse(savedFile.uriString)))
                            }
                            reloadLists()
                            if (wasSaveAs) {
                                navController.navigate(
                                    Screen.route(Screen.Preview(savedFile.uriString))
                                ) {
                                    popUpTo(ROUTE_EDITOR_PATTERN) { inclusive = true }
                                    launchSingleTop = true
                                }
                            } else {
                                navController.previousBackStackEntry
                                    ?.savedStateHandle
                                    ?.set("refresh_preview", true)
                            }
                        }
                    }
                )
            }
            composable(Screen.route(Screen.Business)) {
                val businessFactory = remember(businessStore, context) {
                    BusinessViewModelFactory(businessStore, context.applicationContext)
                }
                val businessViewModel: BusinessViewModel = viewModel(
                    key = "business_studio",
                    factory = businessFactory
                )
                BusinessDashboardScreen(
                    viewModel = businessViewModel,
                    safRepository = repository,
                    onOpenUriInViewer = { uriString ->
                        navigateToPreview(uriString)
                    },
                    entitlement = entitlementUiState.entitlement,
                    onOpenPlans = {
                        navController.navigate(Screen.route(Screen.Plans)) { launchSingleTop = true }
                    }
                )
            }
            composable(Screen.route(Screen.Plans)) {
                PlansScreen(
                    viewModel = entitlementViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.route(Screen.Favorites)) {
                FavoritesScreen(
                    favorites = favoriteFiles,
                    onFileClick = openFilePreview,
                    onToggleFavorite = toggleFavorite,
                    onBrowseFiles = {
                        navigateToTab(Screen.route(Screen.Files()), restore = true)
                    }
                )
            }
            composable(Screen.route(Screen.Profile)) {
                ProfileScreen(
                    recentCount = recentFiles.size,
                    favoritesCount = favoriteFiles.size,
                    onClearRecentFiles = clearRecentFiles,
                    onClearFavorites = clearFavorites,
                    onWipeAllData = wipeAllData,
                    entitlement = entitlementUiState.entitlement,
                    onOpenPlans = {
                        navController.navigate(Screen.route(Screen.Plans)) { launchSingleTop = true }
                    },
                    onRestorePurchases = entitlementViewModel::restorePurchases,
                    onDebugTierOverride = entitlementViewModel::setDebugTierOverride
                )
            }
        }
    }

    val recoveryDialogBackup = pendingRecoveryBackups.firstOrNull()
    if (showRecoveryDialog && recoveryDialogBackup != null) {
        val additionalBackupCount = pendingRecoveryBackups.size - 1
        AlertDialog(
            onDismissRequest = {
                showRecoveryDialog = false
                recoveryDialogDismissed = true
            },
            title = { Text("Interrupted Save Detected") },
            text = {
                Text(
                    buildString {
                        append("A safety backup for ")
                        append(recoveryDialogBackup.fileName)
                        append(" exists from an interrupted save.")
                        if (additionalBackupCount > 0) {
                            append(" + ")
                            append(additionalBackupCount)
                            append(" more")
                            append(if (additionalBackupCount == 1) " backup is" else " backups are")
                            append(" waiting.")
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRecoveryDialog = false
                        recoveryDialogDismissed = true
                        navController.navigate(
                            Screen.route(Screen.Editor(recoveryDialogBackup.uriString))
                        ) {
                            launchSingleTop = true
                        }
                    }
                ) {
                    Text("Open to Recover")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRecoveryDialog = false
                        recoveryDialogDismissed = true
                    }
                ) {
                    Text("Remind Me Later")
                }
            }
        )
    }
}

private fun currentScreenIndex(route: String): Int = when {
    route == Screen.route(Screen.Home) -> 0
    route == Screen.route(Screen.Business) -> 2
    route == Screen.route(Screen.Favorites) -> 3
    route == Screen.route(Screen.Profile) -> 4
    else -> 1
}

private class DynamicCreateDocumentContract :
    ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent {
        val (suggestedName, mimeType) = input
        return Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mimeType.ifBlank { "text/plain" })
            .putExtra(Intent.EXTRA_TITLE, suggestedName)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return intent.takeIf { resultCode == Activity.RESULT_OK }?.data
    }
}

private const val ROUTE_PREVIEW_PATTERN = "preview/{documentUri}"
private const val ROUTE_EDITOR_PATTERN = "editor/{documentUri}"
