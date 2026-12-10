package com.filevista.app.ui.navigation

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.editor.TextEditorRepository
import com.filevista.app.data.model.FileCategory
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.data.preview.FilePreviewRepository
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
    initialViewUri: Uri? = null
) {
    val context = LocalContext.current
    val repository = remember(context) { SafFileRepository(context.applicationContext) }
    val navController = rememberNavController()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val recentFiles = remember { mutableStateListOf<FileItem>() }
    val favoriteFiles = remember { mutableStateListOf<FileItem>() }
    var handledInitialView by rememberSaveable { mutableStateOf(false) }
    var externalPreviewFile by remember { mutableStateOf<FileItem?>(null) }

    suspend fun reloadLists() {
        val (recents, favorites) = withContext(Dispatchers.IO) {
            repository.loadRecentFiles() to repository.loadFavorites()
        }
        recentFiles.clear()
        recentFiles.addAll(recents)
        favoriteFiles.clear()
        favoriteFiles.addAll(favorites)
    }

    LaunchedEffect(repository) {
        reloadLists()
    }

    LaunchedEffect(initialViewUri) {
        if (initialViewUri != null && !handledInitialView) {
            handledInitialView = true
            val resolved = withContext(Dispatchers.IO) {
                repository.resolveTemporaryDocument(initialViewUri)
            }
            if (resolved != null) {
                externalPreviewFile = resolved
            }
            navController.navigate(Screen.route(Screen.Preview(initialViewUri.toString()))) {
                launchSingleTop = true
            }
        }
    }

    val handleDocuments: (List<Uri>, Boolean) -> Unit = { uris, previewFirst ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) { repository.importDocuments(uris) }
                reloadLists()
                if (previewFirst) {
                    result.files.firstOrNull()?.let { file ->
                        navController.navigate(Screen.route(Screen.Preview(file.uriString)))
                    }
                }
                when {
                    result.inaccessibleCount > 0 -> snackbarHostState.showSnackbar(
                        "Could not access ${result.inaccessibleCount} selected file(s). Try selecting them again."
                    )
                    result.files.any { it.fileType == FileType.UNKNOWN } -> snackbarHostState.showSnackbar(
                        "Added ${result.files.size} file(s). Some file types are not supported."
                    )
                    result.files.isNotEmpty() -> snackbarHostState.showSnackbar(
                        "Added ${result.files.size} file(s)."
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
                snackbarHostState.showSnackbar("No compatible file picker is available on this device.")
            }
        }
    }

    val openFilePreview: (FileItem) -> Unit = { file ->
        coroutineScope.launch {
            val accessibleFile = withContext(Dispatchers.IO) { repository.refreshFile(file) }
            if (accessibleFile == null) {
                val action = snackbarHostState.showSnackbar(
                    message = "This file is no longer accessible. Choose it again from your device.",
                    actionLabel = "Remove",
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
                navController.navigate(Screen.route(Screen.Preview(accessibleFile.uriString)))
            }
        }
    }

    val toggleFavorite: (FileItem) -> Unit = { file ->
        coroutineScope.launch {
            val nowFavorite = withContext(Dispatchers.IO) { repository.toggleFavorite(file) }
            reloadLists()
            if (nowFavorite) {
                snackbarHostState.showSnackbar("Added \"${file.name}\" to Favorites.")
            } else {
                val result = snackbarHostState.showSnackbar(
                    message = "Removed \"${file.name}\" from Favorites.",
                    actionLabel = "Undo",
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
            snackbarHostState.showSnackbar("Removed \"${file.name}\" from recent files.")
        }
    }

    val clearRecentFiles: () -> Unit = {
        coroutineScope.launch {
            withContext(Dispatchers.IO) { repository.clearRecentFiles() }
            reloadLists()
            snackbarHostState.showSnackbar("Cleared recent files history.")
        }
    }

    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
        ?: Screen.route(Screen.Home)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!currentRoute.startsWith("preview/") && !currentRoute.startsWith("editor/")) {
                BottomNav(
                    selectedIndex = currentScreenIndex(currentRoute),
                    onTabSelected = { index ->
                        val route = when (index) {
                            0 -> Screen.route(Screen.Home)
                            1 -> Screen.route(Screen.Files())
                            2 -> Screen.route(Screen.Favorites)
                            3 -> Screen.route(Screen.Profile)
                            else -> return@BottomNav
                        }
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Screen.route(Screen.Home),
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(180)) },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            composable(Screen.route(Screen.Home)) {
                HomeScreen(
                    onFileSelected = openFilePreview,
                    onCategorySelected = { category ->
                        navController.navigate(Screen.route(Screen.Files(category.name)))
                    },
                    recentFiles = recentFiles,
                    onOpenFile = {
                        launchPicker { singleDocumentPicker.launch(SUPPORTED_MIME_TYPES) }
                    },
                    onBrowse = {
                        navController.navigate(Screen.route(Screen.Files()))
                    },
                    onToggleFavorite = toggleFavorite,
                    onRemoveRecent = removeRecentFile,
                    onClearRecent = clearRecentFiles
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
                        launchPicker { multipleDocumentPicker.launch(SUPPORTED_MIME_TYPES) }
                    },
                    onFileClick = openFilePreview,
                    onToggleFavorite = toggleFavorite,
                    onRemoveRecent = removeRecentFile,
                    onClearRecent = clearRecentFiles
                )
            }
            composable(
                route = "preview/{documentUri}",
                arguments = listOf(navArgument("documentUri") { type = NavType.StringType })
            ) { backStackEntry ->
                val uriString = backStackEntry.arguments?.getString("documentUri").orEmpty()
                val file = recentFiles.firstOrNull { it.uriString == uriString }
                    ?: favoriteFiles.firstOrNull { it.uriString == uriString }
                    ?: externalPreviewFile?.takeIf { it.uriString == uriString }
                    ?: run {
                        val parsedUri = Uri.parse(uriString)
                        val fallbackName = parsedUri.lastPathSegment?.substringAfterLast('/')
                            ?.takeIf { it.isNotBlank() } ?: "Document"
                        val fallbackMime = try {
                            context.contentResolver.getType(parsedUri)
                        } catch (_: Exception) {
                            null
                        }
                        FileItem(
                            id = uriString,
                            name = fallbackName,
                            uriString = uriString,
                            fileType = FileType.resolve(fallbackName, fallbackMime),
                            sizeBytes = -1,
                            lastModified = 0,
                            mimeType = fallbackMime
                        )
                    }
                val isFav = favoriteFiles.any { it.uriString == uriString }
                val factory = remember(uriString, file) {
                    FilePreviewViewModelFactory(
                        file = file,
                        repository = FilePreviewRepository(context.contentResolver),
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
                    onEdit = { navController.navigate(Screen.route(Screen.Editor(uriString))) },
                    isFavorite = isFav,
                    onToggleFavorite = { toggleFavorite(file) }
                )
            }
            composable(
                route = "editor/{documentUri}",
                arguments = listOf(navArgument("documentUri") { type = NavType.StringType })
            ) { backStackEntry ->
                val uriString = backStackEntry.arguments?.getString("documentUri").orEmpty()
                val file = recentFiles.firstOrNull { it.uriString == uriString }
                    ?: favoriteFiles.firstOrNull { it.uriString == uriString }
                    ?: FileItem(
                        id = uriString,
                        name = Uri.parse(uriString).lastPathSegment ?: "Document.txt",
                        uriString = uriString,
                        fileType = FileType.fromFileName(Uri.parse(uriString).lastPathSegment.orEmpty()),
                        sizeBytes = -1,
                        lastModified = 0
                    )
                val factory = remember(uriString, file) {
                    TextEditorViewModelFactory(
                        file,
                        TextEditorRepository(context.contentResolver)
                    )
                }
                val editorViewModel: TextEditorViewModel = viewModel(
                    key = "editor:$uriString",
                    factory = factory
                )
                val createDocument = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument(
                        if (file.fileType == FileType.MD) "text/markdown" else "text/plain"
                    ),
                    onResult = { uri -> uri?.let { editorViewModel.saveAs(it.toString()) } }
                )
                TextEditorScreen(
                    viewModel = editorViewModel,
                    onBack = { navController.popBackStack() },
                    onSaveAs = {
                        launchPicker {
                            createDocument.launch(editorViewModel.state.value.file.name)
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
                                    popUpTo("editor/{documentUri}") { inclusive = true }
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
            composable(Screen.route(Screen.Favorites)) {
                FavoritesScreen(
                    favorites = favoriteFiles,
                    onFileClick = openFilePreview,
                    onToggleFavorite = toggleFavorite,
                    onBrowseFiles = {
                        navController.navigate(Screen.route(Screen.Files()))
                    }
                )
            }
            composable(Screen.route(Screen.Profile)) {
                ProfileScreen(
                    recentCount = recentFiles.size,
                    favoritesCount = favoriteFiles.size,
                    onClearRecentFiles = clearRecentFiles
                )
            }
        }
    }
}

private fun currentScreenIndex(route: String): Int = when {
    route == Screen.route(Screen.Home) -> 0
    route == Screen.route(Screen.Favorites) -> 2
    route == Screen.route(Screen.Profile) -> 3
    else -> 1
}

private val SUPPORTED_MIME_TYPES = FileType.entries
    .filter { it != FileType.UNKNOWN }
    .map { it.mimeType }
    .distinct()
    .toTypedArray()
