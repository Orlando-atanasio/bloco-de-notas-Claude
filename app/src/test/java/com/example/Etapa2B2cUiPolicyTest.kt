package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.TableData
import com.example.ui.components.PasscodePromptDialog
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.theme.AnoteVoceTheme
import com.example.utils.NoteLockRemovalOutcome
import com.example.utils.NoteProtectionError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class Etapa2B2cUiPolicyTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleV1UnlockedNote(): Note = Note(
        id = "ui-v1-note",
        folderId = "notas",
        title = "Contrato V1",
        body = "Conteúdo protegido V1",
        updatedAt = "2026-12-06T12:00:00Z",
        timeFormatted = "12:00",
        isPinned = false,
        isLocked = true,
        isUnlockedTemp = true,
        checklist = listOf(ChecklistItem("c1", "Conferir cláusula", false)),
        table = TableData(headers = listOf("Item", "Valor"), rows = listOf(listOf("A", "10"))),
        cryptoVersion = 1
    )

    private fun sampleUnsupportedCryptoNote(): Note = sampleV1UnlockedNote().copy(
        id = "ui-unsupported-note",
        cryptoVersion = 99
    )

    @Test
    fun `d1_unsupportedOrClosedProtectedEditor_showsStickyBanner_disablesWriteControls_andAllowsSafeActions`() {
        var titleUpdated = false
        var bodyUpdated = false
        var formatUpdated = false
        var pageBgUpdated = false
        var pageColorUpdated = false
        var checklistUpdated = false
        var tableUpdated = false
        var scanUpdated = false
        var pinToggled = false
        var movedTarget: String? = null

        val note = sampleUnsupportedCryptoNote()
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                NoteEditorScreen(
                    note = note,
                    folderName = "Notas",
                    movableFolders = listOf(Folder(id = "f1", name = "Arquivadas")),
                    canUndo = true,
                    canRedo = true,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { titleUpdated = true },
                    onUpdateBodyAndSpans = { _, _, _, _, _ -> bodyUpdated = true },
                    onUpdateFormat = { formatUpdated = true },
                    onUpdatePageBackground = { pageBgUpdated = true },
                    onUpdatePageColor = { pageColorUpdated = true },
                    onUpdateChecklist = { _, _ -> checklistUpdated = true },
                    onUpdateTable = { _, _, _, _ -> tableUpdated = true },
                    onAttachScan = { scanUpdated = true },
                    onTogglePin = { pinToggled = true },
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { false },
                    onDeleteNote = {},
                    onMoveNote = { movedTarget = it },
                    onNewNote = {},
                    onUndo = { bodyUpdated = true },
                    onRedo = { bodyUpdated = true },
                    onShowToast = {}
                )
            }
        }

        composeRule.waitForIdle()

        // Banner fixo de somente leitura visível
        composeRule.onNodeWithTag("editor_v1_readonly_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Modo somente leitura — nota bloqueada ou versão de proteção não suportada.")
            .assertIsDisplayed()

        // Campos de título, corpo, checklist e células da tabela preservam conteúdo e são readOnly
        val notEditable = SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, false)
        composeRule.onNodeWithTag("editor_title_input")
            .assert(notEditable)
            .assertTextEquals("Contrato V1")
        composeRule.onNodeWithTag("editor_body_input")
            .assert(notEditable)
            .assertTextEquals("Conteúdo protegido V1")
        composeRule.onNodeWithTag("checklist_item_input_0")
            .assert(notEditable)
            .assertTextEquals("Conferir cláusula")
        composeRule.onNodeWithTag("checklist_checkbox_0").assertIsNotEnabled()

        composeRule.onNodeWithTag("table_header_input_0")
            .assert(notEditable)
            .assertTextEquals("Item")
        composeRule.onNodeWithTag("table_header_input_1")
            .assert(notEditable)
            .assertTextEquals("Valor")
        composeRule.onNodeWithTag("table_cell_input_0_0")
            .assert(notEditable)
            .assertTextEquals("A")
        composeRule.onNodeWithTag("table_cell_input_0_1")
            .assert(notEditable)
            .assertTextEquals("10")

        // Controles mutáveis de tabela não são renderizados em modo somente leitura
        composeRule.onNodeWithTag("table_add_row").assertDoesNotExist()
        composeRule.onNodeWithTag("table_add_col").assertDoesNotExist()
        composeRule.onNodeWithTag("table_remove").assertDoesNotExist()

        // Undo/Redo desabilitados mesmo quando canUndo/canRedo = true
        composeRule.onNodeWithTag("editor_undo_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("editor_redo_button").assertIsNotEnabled()

        // Todos os controles de escrita da barra expandida estão desabilitados (sem clicar neles)
        composeRule.onNodeWithTag("toolbar_bold_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_italic_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_underline_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_strikethrough_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_text_color_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_highlighter_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_table_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_checklist_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("toolbar_color_button").assertIsNotEnabled()

        // Bandejas de cor/papel não estão abertas
        composeRule.onNodeWithTag("text_color_tray").assertDoesNotExist()
        composeRule.onNodeWithTag("highlighter_color_tray").assertDoesNotExist()
        composeRule.onNodeWithTag("page_paper_sheet_title").assertDoesNotExist()

        // Controles seguros (tamanho de fonte local, recolher barra, voltar, compartilhar, menu, OK) seguem habilitados
        composeRule.onNodeWithTag("toolbar_font_size_button").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("toolbar_collapse_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        // Na barra recolhida, ações de escrita continuam desabilitadas e "Criar nova nota" segue habilitado
        composeRule.onNodeWithContentDescription("Inserir checklist").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Abrir câmera").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Papéis da nota").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Criar nova nota").assertIsEnabled()

        composeRule.onNodeWithTag("toolbar_expand_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        // No menu de opções, Escanear e Linhas estão desabilitados; Fixar e Mover Nota seguem funcionais
        composeRule.onNodeWithTag("editor_more_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_menu_scan").assertIsNotEnabled()
        composeRule.onNodeWithText("Linhas").assertIsNotEnabled()
        composeRule.onNodeWithText("Fixar").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertTrue(pinToggled)

        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mover Nota").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Arquivadas").performClick()
        composeRule.waitForIdle()
        assertEquals("f1", movedTarget)

        assertFalse(titleUpdated)
        assertFalse(bodyUpdated)
        assertFalse(formatUpdated)
        assertFalse(pageBgUpdated)
        assertFalse(pageColorUpdated)
        assertFalse(checklistUpdated)
        assertFalse(tableUpdated)
        assertFalse(scanUpdated)
    }

    @Test
    fun `etapa2b3_v1UnlockedEditor_enablesEditingControls_andHidesReadOnlyBanner`() {
        var titleUpdatedTo: String? = null
        var bodyUpdatedTo: String? = null
        var checklistUpdated = false
        var tableAdded = false

        val unlockedV1 = sampleV1UnlockedNote()
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                NoteEditorScreen(
                    note = unlockedV1,
                    folderName = "Notas",
                    movableFolders = listOf(Folder(id = "f1", name = "Arquivadas")),
                    canUndo = true,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { titleUpdatedTo = it },
                    onUpdateBodyAndSpans = { body, _, _, _, _ -> bodyUpdatedTo = body },
                    onUpdateFormat = {},
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> checklistUpdated = true },
                    onUpdateTable = { _, _, _, _ -> tableAdded = true },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { false },
                    onDeleteNote = {},
                    onMoveNote = {},
                    onNewNote = {},
                    onUndo = {},
                    onRedo = {},
                    onShowToast = {}
                )
            }
        }

        composeRule.waitForIdle()

        composeRule.onNodeWithTag("editor_v1_readonly_banner").assertDoesNotExist()
        val editable = SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, true)
        composeRule.onNodeWithTag("editor_title_input").assert(editable)
        composeRule.onNodeWithTag("editor_body_input").assert(editable)
        composeRule.onNodeWithTag("checklist_item_input_0").assert(editable)
        composeRule.onNodeWithTag("checklist_checkbox_0").assertIsEnabled().performClick()
        assertTrue(checklistUpdated)

        composeRule.onNodeWithTag("editor_undo_button").assertIsEnabled()
        composeRule.onNodeWithTag("toolbar_bold_button").assertIsEnabled()
        composeRule.onNodeWithTag("toolbar_table_button").assertIsEnabled().performClick()
        assertTrue(tableAdded)

        composeRule.onNodeWithTag("editor_title_input").performTextInput(" Editado")
        assertTrue((titleUpdatedTo ?: "").contains("Editado"))
        composeRule.onNodeWithTag("editor_body_input").performTextInput(" Atualizado")
        assertTrue((bodyUpdatedTo ?: "").contains("Atualizado"))
    }

    @Test
    fun `d5_removeLockPrompt_displaysTypedErrorMessageOnFailure`() {
        val note = sampleV1UnlockedNote()
        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                NoteEditorScreen(
                    note = note,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = {},
                    onUpdateBodyAndSpans = { _, _, _, _, _ -> },
                    onUpdateFormat = {},
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { false },
                    onVerifyAndRemoveLockWithOutcome = {
                        NoteLockRemovalOutcome.Failure(NoteProtectionError.AuthenticationFailed)
                    },
                    onDeleteNote = {},
                    onMoveNote = {},
                    onNewNote = {},
                    onUndo = {},
                    onRedo = {},
                    onShowToast = {}
                )
            }
        }

        composeRule.onNodeWithTag("editor_more_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bloqueada").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("passcode_unlock_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("passcode_input").performTextInput("senha-errada")
        composeRule.onNodeWithTag("passcode_unlock_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(NoteProtectionError.AuthenticationFailed.userMessage)
            .assertIsDisplayed()
    }

    @Test
    fun `d6_closedV1PasscodePrompt_andListTitle_hideProtectedMetadata`() {
        val closedV1 = Note(
            id = "ui-v1-closed",
            folderId = "notas",
            title = "",
            body = "",
            updatedAt = "2026-12-06T12:00:00Z",
            timeFormatted = "12:00",
            isLocked = true,
            isUnlockedTemp = false,
            passwordHint = null,
            cryptoVersion = 1
        )
        assertTrue(closedV1.isV1ProtectedClosed)
        assertEquals("Nota protegida", closedV1.displayListTitle())

        composeRule.setContent {
            AnoteVoceTheme(darkTheme = false) {
                PasscodePromptDialog(
                    noteTitle = "Título vazado acidentalmente",
                    hint = "Dica vazada acidentalmente",
                    hasError = false,
                    isProtectedMetadataHidden = closedV1.isV1ProtectedClosed,
                    onDismiss = {},
                    onUnlock = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nota protegida").assertIsDisplayed()
        composeRule.onNodeWithTag("passcode_subtitle").assertIsDisplayed()
        composeRule.onNodeWithText("Esta nota está protegida com senha. O título e a dica ficam ocultos até o desbloqueio.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Título vazado acidentalmente").assertDoesNotExist()
        composeRule.onNodeWithText("Dica:", substring = true).assertDoesNotExist()
    }
}
