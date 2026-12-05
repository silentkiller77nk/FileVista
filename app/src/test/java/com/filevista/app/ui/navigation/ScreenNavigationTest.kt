package com.filevista.app.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenNavigationTest {
    @Test
    fun buildsExpectedRoutesForAllDestinations() {
        assertEquals("home", Screen.route(Screen.Home))
        assertEquals("files?category=ALL", Screen.route(Screen.Files()))
        assertEquals("files?category=DOCUMENTS", Screen.route(Screen.Files("DOCUMENTS")))
        assertEquals("favorites", Screen.route(Screen.Favorites))
        assertEquals("profile", Screen.route(Screen.Profile))
    }
}
