package com.filevista.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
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
class ExternalActionViewUiTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var targetContext: Context

    @Before
    fun setUp() {
        TestFixtureContentProvider.resetFixtures()
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        SafFileRepository(targetContext).clearAll()
    }

    private fun viewIntent(fixtureId: String, mimeType: String): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setClass(targetContext, MainActivity::class.java)
            setDataAndType(TestFixtureContentProvider.uriFor(fixtureId), mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    @Test
    fun actionViewOpensTextPreviewNavigatesToEditorSupportsUndoRedoAndDiscardDialog() {
        ActivityScenario.launch<MainActivity>(viewIntent("valid_txt", "text/plain")).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_TEXT).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.PREVIEW_EDIT_BUTTON).assertIsDisplayed().performClick()

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.EDITOR_TEXT_FIELD).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.EDITOR_SCREEN).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.EDITOR_TEXT_FIELD).performTextReplacement("Edited via UI test")
            composeRule.onNodeWithTag(TestTags.EDITOR_UNDO_BUTTON).assertIsEnabled().performClick()
            composeRule.onNodeWithTag(TestTags.EDITOR_REDO_BUTTON).assertIsEnabled().performClick()

            // Rotate during editing and verify draft text survives
            scenario.recreate()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.EDITOR_TEXT_FIELD).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.EDITOR_TEXT_FIELD).assertTextContains("Edited via UI test")

            // Back triggers discard confirmation dialog
            composeRule.onNodeWithTag(TestTags.EDITOR_BACK_BUTTON).performClick()
            composeRule.onNodeWithTag(TestTags.EDITOR_DISCARD_DIALOG).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.DIALOG_CONFIRM_BUTTON).performClick()

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun actionViewOpensMarkdownEditorPreviewAndToggle() {
        ActivityScenario.launch<MainActivity>(viewIntent("valid_md", "text/markdown")).use {
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_MARKDOWN).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_EDIT_BUTTON).performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.EDITOR_MARKDOWN_TOGGLE).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.EDITOR_MARKDOWN_TOGGLE).performClick()
            composeRule.onNodeWithTag(TestTags.EDITOR_MARKDOWN_PREVIEW).assertIsDisplayed()
        }
    }

    @Test
    fun actionViewOpensPdfSupportsPagingZoomInfoAccessibilityAndOnNewIntentReplacement() {
        ActivityScenario.launch<MainActivity>(viewIntent("valid_pdf", "application/pdf")).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_PDF).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_PDF_PAGE_LABEL).assertTextContains("Page 1 of 2")
            composeRule.onNodeWithTag(TestTags.PREVIEW_PDF_NEXT_PAGE).performClick()

            composeRule.waitUntil(5_000) {
                try {
                    composeRule.onNodeWithTag(TestTags.PREVIEW_PDF_PAGE_LABEL).assertTextContains("Page 2 of 2")
                    true
                } catch (_: AssertionError) {
                    false
                }
            }

            composeRule.onNodeWithTag(TestTags.PREVIEW_ZOOM_IN).performClick()
            composeRule.onNodeWithTag(TestTags.PREVIEW_ZOOM_LABEL).assertTextContains("125%")

            // Accessibility content descriptions present on preview actions
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("File information").assertIsDisplayed()

            composeRule.onNodeWithTag(TestTags.PREVIEW_INFO_BUTTON).performClick()
            composeRule.onNodeWithTag(TestTags.PREVIEW_INFO_DIALOG).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.DIALOG_CONFIRM_BUTTON).performClick()

            // Deliver a second ACTION_VIEW via singleTop onNewIntent
            scenario.onActivity { activity ->
                activity.startActivity(viewIntent("valid_csv", "text/csv"))
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_CSV_TABLE).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_CSV_TABLE).assertIsDisplayed()
        }
    }

    @Test
    fun actionViewRendersDocxXlsxPptxImageAndCorruptErrorState() {
        ActivityScenario.launch<MainActivity>(
            viewIntent("valid_docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        ).use { scenario ->
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_DOCX).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_DOCX).assertIsDisplayed()

            scenario.onActivity {
                it.startActivity(
                    viewIntent("valid_xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                )
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_XLSX_TABLE).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_XLSX_TABLE).assertIsDisplayed()

            scenario.onActivity {
                it.startActivity(
                    viewIntent("valid_pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation")
                )
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_PPTX).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_PPTX).assertIsDisplayed()

            scenario.onActivity {
                it.startActivity(viewIntent("valid_png", "image/png"))
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_IMAGE).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_IMAGE).assertIsDisplayed()

            scenario.onActivity {
                it.startActivity(viewIntent("corrupt_pdf", "application/pdf"))
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithTag(TestTags.PREVIEW_ERROR).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(TestTags.PREVIEW_ERROR).assertIsDisplayed()
            composeRule.onNodeWithTag(TestTags.PREVIEW_RETRY_BUTTON).assertIsDisplayed().performClick()
        }
    }
}
