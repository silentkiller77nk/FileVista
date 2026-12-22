package com.filevista.app.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.filevista.app.MainActivity
import com.filevista.app.data.SafFileRepository
import com.filevista.app.test.TestFixtureContentProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileVistaUiSmokeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var targetContext: Context
    private lateinit var repository: SafFileRepository

    @Before
    fun setUp() {
        TestFixtureContentProvider.resetFixtures()
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        repository = SafFileRepository(targetContext)
        repository.clearAll()
        targetContext.getSharedPreferences("filevista_ui_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun navigatesAcrossBottomTabsAndHandlesHomeSearchCategoryCardsAndThemeRotation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.HOME_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.HOME_HERO_CARD).assertIsDisplayed()

            // Toggle inline search on Home
            composeRule.onNodeWithTag(TestTags.HOME_SEARCH_BUTTON).performClick()
            composeRule.onNodeWithTag(TestTags.HOME_SEARCH_FIELD).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.HOME_SEARCH_FIELD).performTextInput("sample")
            composeRule.onNodeWithTag(TestTags.HOME_SEARCH_CLEAR).performClick()

            // Navigate via Category card to Files
            composeRule.onNodeWithTag(TestTags.categoryCard("DOCUMENTS")).performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.FILES_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.FILES_SCREEN).assertIsDisplayed()

            // Bottom nav -> Favorites -> Profile -> Home (also checking nav accessibility labels)
            composeRule.onNodeWithContentDescription("Favorites").assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.NAV_FAVORITES).performClick()
            composeRule.onNodeWithTag(TestTags.FAVORITES_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.FAVORITES_EMPTY_STATE).assertIsDisplayed()

            composeRule.onNodeWithTag(TestTags.NAV_PROFILE).performClick()
            composeRule.onNodeWithTag(TestTags.PROFILE_SCREEN).assertIsDisplayed()

            // Theme switching in Profile
            composeRule.onNodeWithTag(TestTags.PROFILE_THEME_DARK).performClick()
            composeRule.onNodeWithTag(TestTags.PROFILE_THEME_LIGHT).performClick()
            composeRule.onNodeWithTag(TestTags.PROFILE_THEME_SYSTEM).performClick()

            // Recreation / rotation on Profile preserves destination
            scenario.recreate()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PROFILE_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PROFILE_SCREEN).assertIsDisplayed()

            composeRule.onNodeWithTag(TestTags.NAV_HOME).performClick()
            composeRule.onNodeWithTag(TestTags.HOME_SCREEN).assertIsDisplayed()
        }
    }

    @Test
    fun filesScreenSearchFilterSortStateSurvivesRotationAndSupportsImportedFiles() {
        val importResult = repository.importDocuments(
            listOf(
                TestFixtureContentProvider.uriFor("valid_txt"),
                TestFixtureContentProvider.uriFor("valid_pdf")
            )
        )
        repository.toggleFavorite(importResult.files.first())

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.HOME_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.onNodeWithTag(TestTags.NAV_FILES).performClick()
            composeRule.onNodeWithTag(TestTags.FILES_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.fileCard("sample.txt")).assertIsDisplayed()

            composeRule.onNodeWithTag(TestTags.FILES_SEARCH_FIELD).performTextInput("sample")
            composeRule.onNodeWithTag(TestTags.filesCategoryChip("NOTES")).performClick()
            composeRule.onNodeWithTag(TestTags.FILES_SORT_BUTTON).performClick()
            composeRule.onNodeWithTag(TestTags.filesSortOption("NAME")).performClick()

            scenario.recreate()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.FILES_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.FILES_SEARCH_FIELD).assertTextContains("sample")
            composeRule.onNodeWithTag(TestTags.fileCard("sample.txt")).assertIsDisplayed()

            // Verify Profile clear/wipe actions work cleanly
            composeRule.onNodeWithTag(TestTags.NAV_PROFILE).performClick()
            composeRule.onNodeWithTag(TestTags.PROFILE_WIPE_ALL_BUTTON).assertIsEnabled().performClick()
            composeRule.onNodeWithTag(TestTags.DIALOG_CONFIRM_BUTTON).performClick()
            composeRule.waitUntil(5_000) {
                try {
                    composeRule.onNodeWithTag(TestTags.PROFILE_WIPE_ALL_BUTTON).assertIsNotEnabled()
                    true
                } catch (_: AssertionError) {
                    false
                }
            }
        }
    }
}
