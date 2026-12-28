package com.filevista.app.ui.navigation

import android.net.Uri

/**
 * Destinations for FileVista navigation.
 * Main destinations for FileVista navigation.
 */
sealed class Screen {
    object Home : Screen()
    data class Files(val category: String = "ALL") : Screen()
    data class Preview(val uri: String) : Screen()
    data class Editor(val uri: String) : Screen()
    object Business : Screen()
    object Plans : Screen()
    object Favorites : Screen()
    object Profile : Screen()

    companion object {
        fun route(screen: Screen): String = when (screen) {
            is Home -> "home"
            is Files -> "files?category=${screen.category}"
            is Preview -> "preview/${Uri.encode(screen.uri)}"
            is Editor -> "editor/${Uri.encode(screen.uri)}"
            is Business -> "business"
            is Plans -> "plans"
            is Favorites -> "favorites"
            is Profile -> "profile"
        }
    }
}
