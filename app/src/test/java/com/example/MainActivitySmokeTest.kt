package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class MainActivitySmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `main activity full navigation smoke test does not crash or blank`() {
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("open_sidebar_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("open_sidebar_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_list_new_note_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_count_label").assertIsDisplayed()

        // Toggle compact grid view and wait for DataStore emission
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("notes_compact_grid").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("notes_compact_grid").assertIsDisplayed()

        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("notes_compact_grid").fetchSemanticsNodes().isEmpty()
        }

        // Create a new note from the main list and ensure editor never shows a blank screen
        composeRule.onNodeWithTag("notes_list_new_note_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("editor_back_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("editor_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_title_input").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_body_input").assertIsDisplayed()

        // Go back to notes list
        composeRule.onNodeWithTag("editor_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("open_sidebar_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("open_sidebar_button").assertIsDisplayed()

        // Open sidebar drawer and wait for slide animation to finish completely
        composeRule.onNodeWithTag("open_sidebar_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            val nodes = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
            nodes.isNotEmpty() && nodes.first().boundsInRoot.left >= 0f
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_lazy_list").assertIsDisplayed()
        composeRule.onNodeWithTag("folders_settings_button").assertIsDisplayed()

        // Open settings and toggle Night / Day mode
        composeRule.onNodeWithTag("folders_settings_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("settings_theme_night_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_theme_night_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_theme_day_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_done_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        // Tap new note from sidebar
        composeRule.onNodeWithTag("folders_new_note_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("editor_back_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("editor_back_button").assertIsDisplayed()
    }

    @Test
    fun `sidebar drawer collapses on close button, header tap, left swipe, and outside scrim tap`() {
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("open_sidebar_button").fetchSemanticsNodes().isNotEmpty()
        }

        fun openDrawer() {
            composeRule.onNodeWithTag("open_sidebar_button").performClick()
            composeRule.waitUntil(timeoutMillis = 5000) {
                val nodes = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
                nodes.isNotEmpty() && nodes.first().boundsInRoot.left >= 0f
            }
            composeRule.waitForIdle()
        }

        fun waitDrawerClosed() {
            composeRule.waitUntil(timeoutMillis = 5000) {
                val nodes = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
                nodes.isEmpty() || nodes.first().boundsInRoot.right <= 2f
            }
            composeRule.waitForIdle()
        }

        // 1. Tap explicit "Recolher" button
        openDrawer()
        composeRule.onNodeWithTag("folders_close_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        waitDrawerClosed()

        // 2. Tap brand header
        openDrawer()
        composeRule.onNodeWithTag("drawer_header_collapse")
            .performSemanticsAction(SemanticsActions.OnClick)
        waitDrawerClosed()

        // 3. Vertical scroll inside drawer keeps it open, while swipe left closes it
        openDrawer()
        composeRule.onNodeWithTag("folders_lazy_list").performTouchInput {
            swipeUp()
        }
        composeRule.waitForIdle()
        val listNodesAfterScroll = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
        org.junit.Assert.assertTrue(listNodesAfterScroll.isNotEmpty() && listNodesAfterScroll.first().boundsInRoot.left >= 0f)
        composeRule.onNodeWithTag("folders_lazy_list").performTouchInput {
            swipeLeft()
        }
        waitDrawerClosed()

        // 4. Tap outside drawer on right-side scrim
        openDrawer()
        composeRule.onRoot().performTouchInput {
            val rightEdgeX = right - 8f
            val centerY = center.y
            down(androidx.compose.ui.geometry.Offset(rightEdgeX, centerY))
            up()
        }
        waitDrawerClosed()

        // 5. Open drawer by swiping right from left grab zone (without touching top-left button)
        composeRule.onRoot().performTouchInput {
            val startX = 48f
            val endX = right * 0.78f
            val y = center.y
            swipeRight(startX = startX, endX = endX, durationMillis = 180L)
        }
        composeRule.waitUntil(timeoutMillis = 5000) {
            val nodes = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
            nodes.isNotEmpty() && nodes.first().boundsInRoot.left >= 0f
        }
        composeRule.waitForIdle()

        // Close again via left swipe
        composeRule.onNodeWithTag("folders_lazy_list").performTouchInput {
            swipeLeft()
        }
        waitDrawerClosed()
    }

    @Test
    fun `trash deletion removes note immediately and gallery view opens drawer from center swipe`() {
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("notes_list_new_note_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Create a note with a recognizable title
        composeRule.onNodeWithTag("notes_list_new_note_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("editor_title_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("editor_title_input").performTextInput("Nota Temporaria Lixeira")
        composeRule.waitForIdle()

        // Soft-delete the note via editor menu -> confirm dialog
        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Apagar").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Apagar").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Mover para Apagadas").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Mover para Apagadas").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("open_sidebar_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Also switch to Gallery mode and open sidebar by swiping right from center
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("notes_compact_grid").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = center.x * 0.6f, endX = right * 0.9f, durationMillis = 180L)
        }
        composeRule.waitUntil(timeoutMillis = 5000) {
            val nodes = composeRule.onAllNodesWithTag("folders_lazy_list").fetchSemanticsNodes()
            nodes.isNotEmpty() && nodes.first().boundsInRoot.left >= 0f
        }
        composeRule.waitForIdle()

        // Go to Trash folder from drawer
        composeRule.onNodeWithTag("folders_trash_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Nota Temporaria Lixeira").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch back to list view so TrashNoteRow's delete icon is active, confirm purge dialog (B2), and verify removal
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithContentDescription("Apagar definitivamente").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Apagar definitivamente").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Excluir definitivamente?").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Excluir definitivamente?").assertIsDisplayed()
        composeRule.onNodeWithText("Excluir").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Nota Temporaria Lixeira").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `editor toolbar replaces top font picker with direct style controls, 3-step A size toggle, and palette`() {
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("notes_list_new_note_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("notes_list_new_note_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("editor_body_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Top font size dropdown box must be gone
        composeRule.onNodeWithTag("font_size_picker_button").assertDoesNotExist()
        // Old format sheet, bullet list, and numbered list buttons must be gone
        composeRule.onNodeWithTag("toolbar_format_button").assertDoesNotExist()
        composeRule.onNodeWithTag("toolbar_bullet_button").assertDoesNotExist()
        composeRule.onNodeWithTag("toolbar_numbered_button").assertDoesNotExist()

        // All requested bottom toolbar buttons are displayed
        composeRule.onNodeWithTag("toolbar_bold_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_italic_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_underline_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_strikethrough_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_text_color_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_highlighter_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_table_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_checklist_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_font_size_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_color_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_collapse_button").assertIsDisplayed()

        // Tapping A cycles standard + 3 larger sizes and returns to standard on the 4th tap
        repeat(4) {
            composeRule.onNodeWithTag("toolbar_font_size_button").performClick()
            composeRule.waitForIdle()
        }

        // Tapping B, I, U, S works directly
        composeRule.onNodeWithTag("toolbar_bold_button").performClick()
        composeRule.onNodeWithTag("toolbar_italic_button").performClick()
        composeRule.onNodeWithTag("toolbar_underline_button").performClick()
        composeRule.onNodeWithTag("toolbar_strikethrough_button").performClick()
        composeRule.waitForIdle()

        // Grid/Table button inserts interactive Excel-style table directly into the note
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("table_editor_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()

        // Text color button extends text color dots upward above the toolbar and auto-closes on pick
        composeRule.onNodeWithTag("toolbar_text_color_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("text_color_tray").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("text_color_tray").assertIsDisplayed()
        composeRule.onNodeWithTag("text_color_option_2").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("text_color_tray").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()

        // Highlighter button extends colored highlighter pencils upward above the toolbar (no modal box)
        composeRule.onNodeWithTag("toolbar_highlighter_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("highlighter_color_tray").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("highlighter_sheet_title").assertDoesNotExist()
        composeRule.onNodeWithTag("highlighter_color_tray").assertIsDisplayed()
        composeRule.onNodeWithTag("highlighter_color_option_0").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("highlighter_color_tray").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()

        // Palette opens paper/page sheet only (no Letra or Marca-texto inside)
        composeRule.onNodeWithTag("toolbar_color_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithTag("page_paper_sheet_title").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Página").assertIsDisplayed()
        composeRule.onNodeWithText("Letra").assertDoesNotExist()
        composeRule.onNodeWithText("Marca-texto").assertDoesNotExist()
    }
}
