package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.NotesPreferences
import com.example.data.model.ChecklistItem
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.TableData
import com.example.ui.screens.FoldersScreen
import com.example.ui.screens.NotesListScreen
import com.example.ui.theme.AnoteColors
import com.example.ui.theme.AnoteVoceTheme
import com.example.utils.SmartSearch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartSearchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleFolders = listOf(
        Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true),
        Folder(id = "notas", name = "Notas"),
        Folder(id = "folder-login-app", name = "Login App"),
        Folder(id = "folder-casa-reforma", name = "Casa Reforma"),
        Folder(id = "folder-servicos-prestados", name = "Serviços Prestados"),
        Folder(id = "folder-investimentos", name = "Investimentos")
    )

    private val sampleNotes = listOf(
        Note(
            id = "n1",
            folderId = "folder-casa-reforma",
            title = "Pintor João",
            body = "Comprar tinta acrílica e rolo",
            updatedAt = "2026-12-04T10:00:00Z",
            timeFormatted = "10:00"
        ),
        Note(
            id = "n2",
            folderId = "folder-servicos-prestados",
            title = "Orçamento Elétrica",
            body = "Troca de disjuntor",
            checklist = listOf(ChecklistItem(id = "c1", text = "Comprar cabo flexível", checked = false)),
            updatedAt = "2026-12-04T09:00:00Z",
            timeFormatted = "09:00"
        ),
        Note(
            id = "n3",
            folderId = "folder-investimentos",
            title = "Carteira FIIs",
            body = "",
            table = TableData(
                headers = listOf("Fundo", "Dividendos"),
                rows = listOf(listOf("MXRF11", "R$ 120"))
            ),
            updatedAt = "2026-12-04T08:00:00Z",
            timeFormatted = "08:00"
        ),
        Note(
            id = "n4",
            folderId = "folder-login-app",
            title = "Conta Bancária",
            body = "segredo_super_confidencial",
            isLocked = true,
            isUnlockedTemp = false,
            updatedAt = "2026-12-04T07:00:00Z",
            timeFormatted = "07:00"
        )
    )

    @Test
    fun `searchFolders finds start, forgotten first word, middle letters, accents, and typos`() {
        // Word start
        val byStart = SmartSearch.searchFolders(sampleFolders, "casa")
        assertEquals(listOf("folder-casa-reforma"), byStart.map { it.id })

        // User forgot "casa" and typed only "reforma"
        val bySecondWord = SmartSearch.searchFolders(sampleFolders, "reforma")
        assertEquals(listOf("folder-casa-reforma"), bySecondWord.map { it.id })

        // Middle of word ("efor" inside "Reforma")
        val byMiddle = SmartSearch.searchFolders(sampleFolders, "efor")
        assertEquals(listOf("folder-casa-reforma"), byMiddle.map { it.id })

        // Accent-insensitive ("servicos" -> "Serviços Prestados")
        val byUnaccented = SmartSearch.searchFolders(sampleFolders, "servicos")
        assertEquals(listOf("folder-servicos-prestados"), byUnaccented.map { it.id })

        // Multi-word out of order ("app login")
        val byReversedWords = SmartSearch.searchFolders(sampleFolders, "app login")
        assertEquals(listOf("folder-login-app"), byReversedWords.map { it.id })

        // Single middle letter ("v" matches "Serviços Prestados" and "Investimentos")
        val bySingleLetter = SmartSearch.searchFolders(sampleFolders, "v")
        assertTrue(bySingleLetter.any { it.id == "folder-servicos-prestados" })
        assertTrue(bySingleLetter.any { it.id == "folder-investimentos" })

        // Minor transposition typo ("refroma" -> "Casa Reforma")
        val byTypo = SmartSearch.searchFolders(sampleFolders, "refroma")
        assertEquals(listOf("folder-casa-reforma"), byTypo.map { it.id })
    }

    @Test
    fun `searchNotes matches by folder name, middle letters, checklist, table, while protecting locked body`() {
        // Searching "reforma" matches note "Pintor João" because it is in folder "Casa Reforma"
        val byFolder = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "reforma")
        assertEquals(listOf("n1"), byFolder.map { it.id })

        // Middle-of-word inside checklist item ("exivel" in "flexível")
        val byChecklistMiddle = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "exivel")
        assertEquals(listOf("n2"), byChecklistMiddle.map { it.id })

        // Accent-insensitive title ("orcamento" -> "Orçamento Elétrica")
        val byAccentTitle = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "orcamento")
        assertEquals(listOf("n2"), byAccentTitle.map { it.id })

        // Table cell middle ("mxrf" -> "MXRF11")
        val byTable = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "mxrf")
        assertEquals(listOf("n3"), byTable.map { it.id })

        // Locked closed note body must NOT be searchable, while title still is
        val lockedLeakCheck = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "segredo_super")
        assertFalse(lockedLeakCheck.any { it.id == "n4" })

        val lockedByTitle = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", "bancaria")
        assertTrue(lockedByTitle.any { it.id == "n4" })
    }

    @Test
    fun `top search bar on NotesListScreen finds Casa Reforma when typing reforma and navigates on click`() {
        var query by mutableStateOf("")
        var selectedFolderId: String? = null

        composeRule.setContent {
            AnoteVoceTheme {
                NotesListScreen(
                    currentFolder = sampleFolders.first(),
                    notes = SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", query),
                    folders = sampleFolders,
                    matchingFolders = if (query.isNotBlank()) SmartSearch.searchFolders(sampleFolders, query) else emptyList(),
                    searchQuery = query,
                    isSelectionMode = false,
                    selectedNoteIds = emptySet(),
                    hasUnlockedNotes = false,
                    isTrash = false,
                    onSearchChange = { query = it },
                    onSelectFolder = { selectedFolderId = it },
                    onSetSelectionMode = {},
                    onToggleSelectNote = {},
                    onSelectAll = {},
                    onOpenSidebar = {},
                    onOpenNote = {},
                    onNewNote = {},
                    onTogglePin = {},
                    onDeleteSelected = {},
                    onMoveSelected = { _, _ -> },
                    onLockAll = {},
                    onRestoreNote = {},
                    onPurgeNote = {},
                    onPurgeTrash = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notes_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_view_mode_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_select_button").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_search_input").assertDoesNotExist()

        // Toggle compact grid view and back to list view with 1 tap
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notes_compact_grid").assertIsDisplayed()
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitForIdle()

        // Tap top-bar magnifying glass to open search bar
        composeRule.onNodeWithTag("notes_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notes_search_input").performTextInput("reforma")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("search_folder_row_folder-casa-reforma").assertIsDisplayed()
        composeRule.onNodeWithText("Pintor João").assertIsDisplayed()

        composeRule.onNodeWithTag("search_folder_row_folder-casa-reforma").performClick()
        composeRule.waitForIdle()
        assertEquals("folder-casa-reforma", selectedFolderId)
    }

    @Test
    fun `sidebar top search bar finds folder by middle letters`() {
        composeRule.setContent {
            AnoteVoceTheme {
                FoldersScreen(
                    folders = sampleFolders,
                    activeFolderId = "all",
                    isDrawerOpen = true,
                    isDarkMode = false,
                    trashCount = 0,
                    pendingRestore = null,
                    getFolderNoteCount = { fid -> sampleNotes.count { it.folderId == fid } },
                    getSearchResults = { q -> SmartSearch.searchNotes(sampleNotes, sampleFolders, "all", q) },
                    getFolderSearchResults = { q -> SmartSearch.searchFolders(sampleFolders, q) },
                    onSelectFolder = {},
                    onOpenNote = {},
                    onNewNote = {},
                    onCreateFolder = {},
                    onRenameFolder = { _, _ -> },
                    onMoveFolder = { _, _ -> },
                    onDeleteFolder = {},
                    onSetDarkMode = {},
                    onSaveBackup = { _, _ -> },
                    onShareBackup = {},
                    onPickRestoreFile = {},
                    onConfirmRestore = {},
                    onCancelRestore = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_search_input").performTextInput("efor")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sidebar_search_folder_folder-casa-reforma").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `sidebar scrolls smoothly to bottom folders with 28 starter folders inside drawer`() {
        val fullFolders = listOf(
            Folder(id = "all", name = "Todas no Meu Phone", isSystemRoot = true),
            Folder(id = "notas", name = "Notas"),
            Folder(id = "folder-login-app", name = "Login app"),
            Folder(id = "folder-casa-reforma", name = "Casa e reforma"),
            Folder(id = "folder-servicos-prestados", name = "Serviços prestados"),
            Folder(id = "folder-investimentos", name = "Investimentos"),
            Folder(id = "folder-orcamento", name = "Orçamento"),
            Folder(id = "folder-emails", name = "E-mails"),
            Folder(id = "folder-prompt", name = "Prompt"),
            Folder(id = "folder-empresas-desqualificadas", name = "Empresas desqualificadas"),
            Folder(id = "folder-banco-corretora", name = "Banco e corretora"),
            Folder(id = "folder-automoveis", name = "Automóveis"),
            Folder(id = "folder-dicas-macetes", name = "Dicas e macetes"),
            Folder(id = "folder-usucapiao", name = "Usucapião"),
            Folder(id = "folder-licitacoes", name = "Licitações"),
            Folder(id = "folder-estudos-geral", name = "Estudos em geral"),
            Folder(id = "folder-telefonia-internet", name = "Telefonia/internet"),
            Folder(id = "folder-tabela-precos", name = "Tabela/preços praticados"),
            Folder(id = "folder-medicos-remedios", name = "Médicos/remédios"),
            Folder(id = "folder-filhos", name = "Filhos"),
            Folder(id = "folder-criacao-app", name = "Criação de app"),
            Folder(id = "folder-normas-padroes", name = "Normas e padrões"),
            Folder(id = "folder-comparativo-smartphones", name = "Comparativo de smartphones"),
            Folder(id = "folder-filmes", name = "Filmes"),
            Folder(id = "folder-supermercados", name = "Supermercados"),
            Folder(id = "folder-nomes-peixes", name = "Nomes de peixes"),
            Folder(id = "folder-ferramentas", name = "Ferramentas"),
            Folder(id = "folder-sites", name = "Sites")
        )

        lateinit var drawerState: androidx.compose.material3.DrawerState
        composeRule.setContent {
            AnoteVoceTheme {
                drawerState = rememberDrawerState(initialValue = DrawerValue.Open)
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = drawerState.targetValue == DrawerValue.Closed,
                    drawerContent = {
                        ModalDrawerSheet(
                            windowInsets = WindowInsets(0, 0, 0, 0),
                            modifier = androidx.compose.ui.Modifier.fillMaxWidth(0.90f)
                        ) {
                            FoldersScreen(
                                folders = fullFolders,
                                activeFolderId = "all",
                                isDrawerOpen = true,
                                isDarkMode = false,
                                trashCount = 0,
                                pendingRestore = null,
                                getFolderNoteCount = { 0 },
                                getSearchResults = { emptyList() },
                                getFolderSearchResults = { q -> SmartSearch.searchFolders(fullFolders, q) },
                                onSelectFolder = {},
                                onOpenNote = {},
                                onNewNote = {},
                                onCreateFolder = {},
                                onRenameFolder = { _, _ -> },
                                onMoveFolder = { _, _ -> },
                                onDeleteFolder = {},
                                onSetDarkMode = {},
                                onSaveBackup = { _, _ -> },
                                onShareBackup = {},
                                onPickRestoreFile = {},
                                onConfirmRestore = {},
                                onCancelRestore = {}
                            )
                        }
                    }
                ) {
                    Box(modifier = androidx.compose.ui.Modifier.fillMaxSize())
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_count_label", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("26 pastas").assertIsDisplayed()
        composeRule.onNodeWithTag("folders_scrollbar").assertIsDisplayed()
        composeRule.onNodeWithTag("folder_row_folder-login-app").assertIsDisplayed()

        // Mouse wheel scroll, vertical touch swipe, and scrollbar thumb drag keep drawer open
        composeRule.onNodeWithTag("folders_lazy_list").performMouseInput {
            scroll(20f, androidx.compose.ui.test.ScrollWheel.Vertical)
        }
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Open, drawerState.currentValue)

        composeRule.onNodeWithTag("folders_lazy_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Open, drawerState.currentValue)

        // Dragging scrollbar down scrolls toward bottom folders smoothly
        composeRule.onNodeWithTag("folders_scrollbar").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Open, drawerState.currentValue)

        // Dragging scrollbar back up scrolls smoothly toward top
        composeRule.onNodeWithTag("folders_scrollbar").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertEquals(DrawerValue.Open, drawerState.currentValue)

        composeRule.onNodeWithTag("folders_lazy_list").performScrollToKey("folder_card_folder-sites")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("folder_row_folder-sites").assertIsDisplayed()
        composeRule.onNodeWithText("Ferramentas").assertIsDisplayed()
    }

    @Test
    fun `notes view mode preference persists across reads and controls NotesListScreen`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = NotesPreferences(context)

        prefs.setNotesGalleryView(true)
        assertTrue(prefs.notesGalleryViewFlow.first())

        prefs.setNotesGalleryView(false)
        assertFalse(prefs.notesGalleryViewFlow.first())
    }

    @Test
    fun `colored and lined notes render in both compact list and 3-column grid views`() {
        val styledNotes = listOf(
            sampleNotes[0].copy(pageColor = "#FACC15", pageBackground = "lines"),
            sampleNotes[1].copy(pageColor = "#4ADE80", pageBackground = null),
            sampleNotes[2].copy(pageColor = "#60A5FA", pageBackground = "lines"),
            sampleNotes[3].copy(pageColor = "#F9A8D4", pageBackground = "lines")
        )
        var isGallery by mutableStateOf(false)

        composeRule.setContent {
            AnoteVoceTheme {
                NotesListScreen(
                    currentFolder = sampleFolders.first(),
                    notes = styledNotes,
                    folders = sampleFolders,
                    matchingFolders = emptyList(),
                    searchQuery = "",
                    isSelectionMode = false,
                    selectedNoteIds = emptySet(),
                    hasUnlockedNotes = false,
                    isTrash = false,
                    isGalleryView = isGallery,
                    onToggleViewMode = { isGallery = !isGallery },
                    onSearchChange = {},
                    onSelectFolder = {},
                    onSetSelectionMode = {},
                    onToggleSelectNote = {},
                    onSelectAll = {},
                    onOpenSidebar = {},
                    onOpenNote = {},
                    onNewNote = {},
                    onTogglePin = {},
                    onDeleteSelected = {},
                    onMoveSelected = { _, _ -> },
                    onLockAll = {},
                    onRestoreNote = {},
                    onPurgeNote = {},
                    onPurgeTrash = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("note_row_n1").assertIsDisplayed()
        composeRule.onNodeWithTag("note_row_n2").assertIsDisplayed()
        composeRule.onNodeWithTag("note_row_n3").assertIsDisplayed()

        // Toggle to 3-column card grid via external callback
        composeRule.onNodeWithTag("notes_view_mode_button").performClick()
        composeRule.waitForIdle()
        assertTrue(isGallery)
        composeRule.onNodeWithTag("notes_compact_grid").assertIsDisplayed()
        composeRule.onNodeWithTag("note_grid_card_n1").assertIsDisplayed()
        composeRule.onNodeWithTag("note_grid_card_n2").assertIsDisplayed()
        composeRule.onNodeWithTag("note_grid_card_n3").assertIsDisplayed()

        // Verify first 3 cards sit side-by-side on the same horizontal row
        val b1 = composeRule.onNodeWithTag("note_grid_card_n1").fetchSemanticsNode().boundsInRoot
        val b2 = composeRule.onNodeWithTag("note_grid_card_n2").fetchSemanticsNode().boundsInRoot
        val b3 = composeRule.onNodeWithTag("note_grid_card_n3").fetchSemanticsNode().boundsInRoot
        assertEquals(b1.top, b2.top, 2f)
        assertEquals(b2.top, b3.top, 2f)
        assertTrue(b1.right < b2.left && b2.right < b3.left)
    }

    @Test
    fun `dark mode preference persists across reads`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = NotesPreferences(context)

        prefs.setDarkMode(true)
        assertTrue(prefs.isDarkModeFlow.first())

        prefs.setDarkMode(false)
        assertFalse(prefs.isDarkModeFlow.first())
    }

    @Test
    fun `settings sheet shows Day Night mode and Backup without profile, organize folders, or trash`() {
        var darkMode by mutableStateOf(false)

        composeRule.setContent {
            AnoteVoceTheme(darkTheme = darkMode) {
                FoldersScreen(
                    folders = sampleFolders,
                    activeFolderId = "all",
                    isDrawerOpen = true,
                    isDarkMode = darkMode,
                    trashCount = 3,
                    pendingRestore = null,
                    getFolderNoteCount = { fid -> sampleNotes.count { it.folderId == fid } },
                    getSearchResults = { emptyList() },
                    getFolderSearchResults = { emptyList() },
                    onSelectFolder = {},
                    onOpenNote = {},
                    onNewNote = {},
                    onCreateFolder = {},
                    onRenameFolder = { _, _ -> },
                    onMoveFolder = { _, _ -> },
                    onDeleteFolder = {},
                    onSetDarkMode = { darkMode = it },
                    onSaveBackup = { _, _ -> },
                    onShareBackup = {},
                    onPickRestoreFile = {},
                    onConfirmRestore = {},
                    onCancelRestore = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folders_settings_button").performClick()
        composeRule.waitForIdle()

        // Day/Night mode and Backup are shown; deleted sections and hidden auto-sort switch are absent
        composeRule.onNodeWithTag("settings_theme_day_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_theme_night_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_backup_row").assertIsDisplayed()
        composeRule.onNodeWithText("Backup das pastas").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_autosort_switch").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_profile_row").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_organize_folders_row").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_trash_row").assertDoesNotExist()

        // Switch to Night mode and back to Day mode inside ModalBottomSheet
        composeRule.onNodeWithTag("settings_theme_night_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertTrue(darkMode)
        assertTrue(AnoteColors.isDark)

        composeRule.onNodeWithTag("settings_theme_day_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertFalse(darkMode)
        assertFalse(AnoteColors.isDark)

        // Open Backup sheet and verify Save, Share, and Restore actions
        composeRule.onNodeWithTag("settings_backup_row")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("backup_save_device").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_share").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_restore").assertIsDisplayed()
    }

    @Test
    fun `custom folder three dots menu exposes Renomear pasta and Excluir pasta`() {
        var renamedPair: Pair<String, String>? = null
        var deletedId: String? = null

        composeRule.setContent {
            AnoteVoceTheme {
                FoldersScreen(
                    folders = sampleFolders,
                    activeFolderId = "all",
                    isDrawerOpen = true,
                    isDarkMode = false,
                    trashCount = 0,
                    pendingRestore = null,
                    getFolderNoteCount = { fid -> sampleNotes.count { it.folderId == fid } },
                    getSearchResults = { emptyList() },
                    getFolderSearchResults = { emptyList() },
                    onSelectFolder = {},
                    onOpenNote = {},
                    onNewNote = {},
                    onCreateFolder = {},
                    onRenameFolder = { id, newName -> renamedPair = id to newName },
                    onMoveFolder = { _, _ -> },
                    onDeleteFolder = { id -> deletedId = id },
                    onSetDarkMode = {},
                    onSaveBackup = { _, _ -> },
                    onShareBackup = {},
                    onPickRestoreFile = {},
                    onConfirmRestore = {},
                    onCancelRestore = {}
                )
            }
        }

        composeRule.waitForIdle()
        // System folders must not expose the 3-dots menu
        composeRule.onNodeWithTag("folder_more_button_all").assertDoesNotExist()
        composeRule.onNodeWithTag("folder_more_button_notas").assertDoesNotExist()

        // Custom folder exposes 3-dots menu with Renomear pasta & Excluir pasta
        composeRule.onNodeWithTag("folder_more_button_folder-casa-reforma").assertIsDisplayed()
        composeRule.onNodeWithTag("folder_more_button_folder-casa-reforma").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("folder_menu_rename_folder-casa-reforma").assertIsDisplayed()
        composeRule.onNodeWithText("Renomear pasta").assertIsDisplayed()
        composeRule.onNodeWithTag("folder_menu_delete_folder-casa-reforma").assertIsDisplayed()
        composeRule.onNodeWithText("Excluir pasta").assertIsDisplayed()

        // Trigger Rename dialog from menu and confirm
        composeRule.onNodeWithTag("folder_menu_rename_folder-casa-reforma")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Renomear pasta").assertIsDisplayed()
        composeRule.onNodeWithText("OK")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("folder-casa-reforma" to "Casa Reforma", renamedPair)

        // Open menu again, trigger Delete confirmation, and confirm
        composeRule.onNodeWithTag("folder_more_button_folder-casa-reforma").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder_menu_delete_folder-casa-reforma")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Apagar pasta?").assertIsDisplayed()
        composeRule.onNodeWithText("Apagar")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("folder-casa-reforma", deletedId)
    }

    @Test
    fun `holding and dragging custom folder reorders directly without legacy edit mode`() {
        var foldersState by mutableStateOf(sampleFolders)
        var selectedFolder: String? = null

        composeRule.setContent {
            AnoteVoceTheme {
                FoldersScreen(
                    folders = foldersState,
                    activeFolderId = "all",
                    isDrawerOpen = true,
                    isDarkMode = false,
                    trashCount = 0,
                    pendingRestore = null,
                    getFolderNoteCount = { 0 },
                    getSearchResults = { emptyList() },
                    getFolderSearchResults = { emptyList() },
                    onSelectFolder = { selectedFolder = it },
                    onOpenNote = {},
                    onNewNote = {},
                    onCreateFolder = {},
                    onRenameFolder = { _, _ -> },
                    onMoveFolder = { fromCustomIdx, toCustomIdx ->
                        val sys = foldersState.filter { it.isSystemRoot || it.id == "notas" }
                        val custom = foldersState.filter { !it.isSystemRoot && it.id != "notas" }.toMutableList()
                        val moved = custom.removeAt(fromCustomIdx)
                        custom.add(toCustomIdx, moved)
                        foldersState = sys + custom
                    },
                    onDeleteFolder = {},
                    onSetDarkMode = {},
                    onSaveBackup = { _, _ -> },
                    onShareBackup = {},
                    onPickRestoreFile = {},
                    onConfirmRestore = {},
                    onCancelRestore = {}
                )
            }
        }

        composeRule.waitForIdle()
        val row0Bounds = composeRule.onNodeWithTag("folder_row_folder-login-app").fetchSemanticsNode().boundsInRoot
        val row1Bounds = composeRule.onNodeWithTag("folder_row_folder-casa-reforma").fetchSemanticsNode().boundsInRoot
        val dragDistance = (row1Bounds.center.y - row0Bounds.center.y) + 20f

        // Press and hold first custom folder past long-press timeout, drag down past second custom folder, and release
        composeRule.onNodeWithTag("folder_row_folder-login-app").performTouchInput {
            down(center)
            advanceEventTime(650L)
            moveBy(androidx.compose.ui.geometry.Offset(0f, dragDistance), delayMillis = 120L)
            up()
        }
        composeRule.waitForIdle()

        // Legacy edit mode must NOT appear
        composeRule.onNodeWithTag("folders_done_editing_button").assertDoesNotExist()
        // Folder remains at its new dropped position and was NOT opened on drop
        assertEquals(null, selectedFolder)
        val newCustomOrder = foldersState.filter { !it.isSystemRoot && it.id != "notas" }.map { it.id }
        assertTrue(newCustomOrder.indexOf("folder-login-app") > newCustomOrder.indexOf("folder-casa-reforma"))

        // Subsequent normal tap still opens the folder
        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.onNodeWithTag("folder_row_folder-login-app").performClick()
        composeRule.waitForIdle()
        assertEquals("folder-login-app", selectedFolder)
    }

    @Test
    fun `RichTextSpans toggles inline B I U S only on selection and applies typingStyle to new text`() {
        val plain = "Texto normal aqui"
        // Select only "normal" (6..12) and toggle bold
        val (boldSpans, activeBold) = com.example.utils.RichTextSpans.toggleInlineStyleRange(
            spans = null,
            plain = plain,
            start = 6,
            end = 12,
            kind = "bold"
        )
        assertTrue(activeBold)
        assertEquals(3, boldSpans?.size)
        assertEquals(com.example.data.model.BodySpan("Texto "), boldSpans?.get(0))
        assertEquals(com.example.data.model.BodySpan("normal", bold = true), boldSpans?.get(1))
        assertEquals(com.example.data.model.BodySpan(" aqui"), boldSpans?.get(2))

        // Querying stylesAt on selection or inside/end of "normal" reports bold = true
        val atSelection = com.example.utils.RichTextSpans.stylesAt(boldSpans, plain, 6, 12)
        assertTrue(atSelection.bold)
        assertFalse(atSelection.underline)

        val atPlainWord = com.example.utils.RichTextSpans.stylesAt(boldSpans, plain, 2, 2)
        assertFalse(atPlainWord.bold)

        // Empty body + typingStyle(bold = true) formats newly typed text
        val typedFromEmpty = com.example.utils.RichTextSpans.reconcileEditedText(
            oldText = "",
            oldSpans = null,
            newText = "Oi",
            typingStyle = com.example.data.model.InlineFormatState(bold = true)
        )
        assertEquals(listOf(com.example.data.model.BodySpan("Oi", bold = true)), typedFromEmpty)

        // Turning bold off mid-typing keeps "Oi" bold and leaves newly typed " mundo" unbolded
        val typedAfterOff = com.example.utils.RichTextSpans.reconcileEditedText(
            oldText = "Oi",
            oldSpans = typedFromEmpty,
            newText = "Oi mundo",
            typingStyle = com.example.data.model.InlineFormatState(bold = false)
        )
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Oi", bold = true),
                com.example.data.model.BodySpan(" mundo")
            ),
            typedAfterOff
        )
    }

    @Test
    fun `NoteEditorScreen keeps title unaffected and scopes B I U S to selection or typing`() {
        var noteState by mutableStateOf(
            Note(
                id = "note-fmt-1",
                folderId = "notas",
                title = "Meu Titulo",
                body = "",
                updatedAt = "2026-12-04T10:00:00Z",
                timeFormatted = "10:00"
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = noteState,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { noteState = noteState.copy(title = it) },
                    onUpdateBodyAndSpans = { body, spans, _, checklistPos, _ ->
                        val nextFmt = if (checklistPos != null && !noteState.checklist.isNullOrEmpty()) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(body = body, bodySpans = spans, format = nextFmt)
                    },
                    onUpdateFormat = { noteState = noteState.copy(format = it) },
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { list, checklistPos ->
                        val nextFmt = if (list.isNullOrEmpty()) {
                            noteState.format?.copy(checklistPosition = null)
                        } else if (checklistPos != null) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(checklist = list, format = nextFmt)
                    },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        // 1. Empty body: activate Bold first and type -> "Forte" must be bold, Title format untouched
        composeRule.onNodeWithTag("toolbar_bold_button").performClick()
        composeRule.waitForIdle()
        assertEquals(null, noteState.format)
        composeRule.onNodeWithTag("editor_body_input").performTextInput("Forte")
        composeRule.waitForIdle()
        assertEquals("Forte", noteState.body)
        assertEquals(listOf(com.example.data.model.BodySpan("Forte", bold = true)), noteState.bodySpans)

        // 2. Turn Bold off, type " normal" -> "Forte" remains bold, " normal" is plain
        composeRule.onNodeWithTag("toolbar_bold_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performTextInput(" normal")
        composeRule.waitForIdle()
        assertEquals("Forte normal", noteState.body)
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Forte", bold = true),
                com.example.data.model.BodySpan(" normal")
            ),
            noteState.bodySpans
        )

        // 3. With existing text and NO selection, tapping Underline does NOT underline existing text
        composeRule.onNodeWithTag("toolbar_underline_button").performClick()
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Forte", bold = true),
                com.example.data.model.BodySpan(" normal")
            ),
            noteState.bodySpans
        )

        // Typing after activating Underline applies underline only to the new characters
        composeRule.onNodeWithTag("editor_body_input").performTextInput(" sub")
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Forte", bold = true),
                com.example.data.model.BodySpan(" normal"),
                com.example.data.model.BodySpan(" sub", underline = true)
            ),
            noteState.bodySpans
        )

        // 4. Select "normal" (6..12) and tap Strikethrough -> only "normal" gets strikethrough,
        //    and typing right after (with S still active) continues applying strikethrough
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action ->
            action(6, 12, false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_strikethrough_button").performClick()
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Forte", bold = true),
                com.example.data.model.BodySpan(" "),
                com.example.data.model.BodySpan("normal", strikethrough = true),
                com.example.data.model.BodySpan(" sub", underline = true)
            ),
            noteState.bodySpans
        )

        // Collapse caret right after "normal" (at 12) and type "!" -> inherits strikethrough
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action ->
            action(12, 12, false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performTextInput("!")
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                com.example.data.model.BodySpan("Forte", bold = true),
                com.example.data.model.BodySpan(" "),
                com.example.data.model.BodySpan("normal!", strikethrough = true),
                com.example.data.model.BodySpan(" sub", underline = true)
            ),
            noteState.bodySpans
        )
        // Title's note.format was never touched
        assertEquals(null, noteState.format)
    }

    @Test
    fun `checklist opens below written text by default, and at cursor when body cursor is at top or middle`() {
        var noteState by mutableStateOf(
            Note(
                id = "note-chk-default",
                folderId = "notas",
                title = "Lista",
                body = "Texto existente na nota",
                updatedAt = "2026-12-04T10:00:00Z",
                timeFormatted = "10:00"
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = noteState,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { noteState = noteState.copy(title = it) },
                    onUpdateBodyAndSpans = { body, spans, _, checklistPos, _ ->
                        val nextFmt = if (checklistPos != null && !noteState.checklist.isNullOrEmpty()) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(body = body, bodySpans = spans, format = nextFmt)
                    },
                    onUpdateFormat = { noteState = noteState.copy(format = it) },
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { list, checklistPos ->
                        val nextFmt = if (list.isNullOrEmpty()) {
                            noteState.format?.copy(checklistPosition = null)
                        } else if (checklistPos != null) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(checklist = list, format = nextFmt)
                    },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        // 1. Opening a note without focusing body and tapping checklist -> opens BELOW existing text
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        assertEquals(noteState.body.length, noteState.format?.checklistPosition)
        composeRule.onNodeWithText("Novo item... (Enter para adicionar)").assertDoesNotExist()
        val bodyBounds1 = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val chkBounds1 = composeRule.onNodeWithTag("checklist_section").fetchSemanticsNode().boundsInRoot
        assertTrue("Checklist should appear below written text", chkBounds1.top >= bodyBounds1.bottom - 1f)

        // Reset checklist and place cursor at the TOP (offset 0) of multi-line body
        noteState = noteState.copy(
            id = "note-chk-top",
            body = "Primeira linha\nSegunda linha",
            checklist = null,
            format = null
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performClick()
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action -> action(0, 0, false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, noteState.format?.checklistPosition)
        val chkBounds2 = composeRule.onNodeWithTag("checklist_section").fetchSemanticsNode().boundsInRoot
        val bodyBounds2 = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        assertTrue("Checklist should appear above text when cursor is at top", chkBounds2.bottom <= bodyBounds2.top + 1f)

        // Reset checklist and place cursor in the MIDDLE between "Primeira linha\n" and "Segunda linha" (offset 15)
        noteState = noteState.copy(
            id = "note-chk-mid",
            body = "Primeira linha\nSegunda linha",
            checklist = null,
            format = null
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performClick()
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action -> action(15, 15, false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        assertEquals(15, noteState.format?.checklistPosition)
        val beforeBounds = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val chkBounds3 = composeRule.onNodeWithTag("checklist_section").fetchSemanticsNode().boundsInRoot
        val afterBounds = composeRule.onNodeWithTag("editor_body_after_input").fetchSemanticsNode().boundsInRoot
        assertTrue(chkBounds3.top >= beforeBounds.bottom - 1f)
        assertTrue(chkBounds3.bottom <= afterBounds.top + 1f)

        // 4. Write new text at the end of a blank note (cursor blinking below written text) and tap checklist
        noteState = noteState.copy(
            id = "note-chk-typed",
            body = "",
            checklist = null,
            format = null
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performTextInput("Compras:\n")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        assertEquals("Compras:\n".length, noteState.format?.checklistPosition)
        val beforeBounds4 = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val chkBounds4 = composeRule.onNodeWithTag("checklist_section").fetchSemanticsNode().boundsInRoot
        assertTrue(chkBounds4.top >= beforeBounds4.bottom - 1f)
    }

    @Test
    fun `NoteEditorScreen brush mode lets user pick highlighter or text color first and paint by swiping over text`() {
        var noteState by mutableStateOf(
            Note(
                id = "note-brush-1",
                folderId = "notas",
                title = "Pincel",
                body = "Marcar esta frase importante aqui",
                updatedAt = "2026-12-04T10:00:00Z",
                timeFormatted = "10:00"
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = noteState,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { noteState = noteState.copy(title = it) },
                    onUpdateBodyAndSpans = { body, spans, _, _, _ ->
                        noteState = noteState.copy(body = body, bodySpans = spans)
                    },
                    onUpdateFormat = { noteState = noteState.copy(format = it) },
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        // 1. Pick highlighter color first (no pre-selection) -> activates brush mode
        composeRule.onNodeWithTag("toolbar_highlighter_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("highlighter_color_option_0").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("brush_mode_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_body_brush_overlay").assertIsDisplayed()

        // Drag horizontally near top line of body text to paint live without prior selection
        composeRule.onNodeWithTag("editor_body_brush_overlay").performTouchInput {
            val start = androidx.compose.ui.geometry.Offset(left + 6f, top + 12f)
            val end = androidx.compose.ui.geometry.Offset(left + 140f, top + 12f)
            down(start)
            moveTo(end)
            up()
        }
        composeRule.waitForIdle()

        val highlighted = noteState.bodySpans
        assertTrue(
            "Expected at least one highlighted span after dragging over text, got $highlighted",
            highlighted?.any { it.bg == "#FEF08A" } == true
        )

        // Exit highlighter brush mode using "Pronto"
        composeRule.onNodeWithTag("brush_mode_done_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("brush_mode_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("editor_body_brush_overlay").assertDoesNotExist()

        // 2. Pick text color first (no pre-selection) -> activates text color brush mode
        composeRule.onNodeWithTag("toolbar_text_color_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("text_color_option_2").performClick() // Azul #2563EB
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("brush_mode_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_body_brush_overlay").performTouchInput {
            val start = androidx.compose.ui.geometry.Offset(left + 6f, top + 12f)
            val end = androidx.compose.ui.geometry.Offset(left + 120f, top + 12f)
            down(start)
            moveTo(end)
            up()
        }
        composeRule.waitForIdle()

        val colored = noteState.bodySpans
        assertTrue(
            "Expected blue text span after dragging in text-color brush mode, got $colored",
            colored?.any { it.color == "#2563EB" } == true
        )

        // Tapping active toolbar_text_color_button again also exits brush mode
        composeRule.onNodeWithTag("toolbar_text_color_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("brush_mode_banner").assertDoesNotExist()
    }

    @Test
    fun `NoteEditorScreen table inserts at top when note empty and directly below text when body has text`() {
        var noteState by mutableStateOf(
            Note(
                id = "note-table-empty",
                folderId = "notas",
                title = "",
                body = "",
                updatedAt = "2026-12-05T10:00:00Z",
                timeFormatted = "10:00"
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = noteState,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { noteState = noteState.copy(title = it) },
                    onUpdateBodyAndSpans = { body, spans, _, checklistPos, tablePos ->
                        var nextFmt = noteState.format
                        if (checklistPos != null && !noteState.checklist.isNullOrEmpty()) {
                            nextFmt = (nextFmt ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        }
                        if (tablePos != null && noteState.table != null) {
                            nextFmt = (nextFmt ?: com.example.data.model.NoteFormat()).copy(tablePosition = tablePos)
                        }
                        noteState = noteState.copy(body = body, bodySpans = spans, format = nextFmt)
                    },
                    onUpdateFormat = { noteState = noteState.copy(format = it) },
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { list, _ -> noteState = noteState.copy(checklist = list) },
                    onUpdateTable = { tbl, _, tablePos, beforeChk ->
                        val nextFmt = when {
                            tbl == null -> noteState.format?.copy(tablePosition = null, tableBeforeChecklist = null)
                            tablePos != null || beforeChk != null -> (noteState.format ?: com.example.data.model.NoteFormat()).copy(
                                tablePosition = tablePos ?: noteState.format?.tablePosition,
                                tableBeforeChecklist = beforeChk ?: noteState.format?.tableBeforeChecklist
                            )
                            else -> noteState.format
                        }
                        noteState = noteState.copy(table = tbl, format = nextFmt)
                    },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        // 1. Empty note -> table appears at the top (above editor_body_input)
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()

        val tableBoundsEmpty = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val bodyBoundsEmpty = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected table at top above body on empty note (table=$tableBoundsEmpty, body=$bodyBoundsEmpty)",
            tableBoundsEmpty.bottom <= bodyBoundsEmpty.top + 20f
        )

        // 2. Note with existing text (unfocused) -> table appears immediately below text (not 360dp down)
        noteState = noteState.copy(
            id = "note-table-text",
            body = "Texto existente",
            table = null,
            format = null
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()

        val bodyBoundsText = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val tableBoundsText = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val gap = tableBoundsText.top - bodyBoundsText.bottom
        assertTrue(
            "Expected table directly below written text (gap=$gap, body=$bodyBoundsText, table=$tableBoundsText)",
            gap in -5f..80f
        )

        // 3. Multi-line note with cursor clicked at TOP (offset 0) -> table inserts above text
        noteState = noteState.copy(
            id = "note-table-cursor-top",
            body = "Primeira linha\nSegunda linha",
            table = null,
            format = null
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performClick()
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action -> action(0, 0, false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, noteState.format?.tablePosition)
        val tblTopBounds = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val bodyAfterTopBounds = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected table above text when cursor at offset 0", tblTopBounds.bottom <= bodyAfterTopBounds.top + 20f)

        // 4. Multi-line note with cursor clicked in MIDDLE (offset 15) -> table inserts between lines
        noteState = noteState.copy(
            id = "note-table-cursor-mid",
            body = "Primeira linha\nSegunda linha",
            table = null,
            format = null
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("editor_body_input").performClick()
        composeRule.onNodeWithTag("editor_body_input").performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetSelection
        ) { action -> action(15, 15, false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        assertEquals(15, noteState.format?.tablePosition)
        val beforeMidBounds = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val tblMidBounds = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val afterMidBounds = composeRule.onNodeWithTag("editor_body_after_input").fetchSemanticsNode().boundsInRoot
        assertTrue("Table should appear below first line", tblMidBounds.top >= beforeMidBounds.bottom - 1f)
        assertTrue("Table should appear above second line", tblMidBounds.bottom <= afterMidBounds.top + 1f)
    }

    @Test
    fun `NoteEditorScreen checklist creates single item and does not jump down until user writes text`() {
        var noteState by mutableStateOf(
            Note(
                id = "note-chk-gate",
                folderId = "notas",
                title = "Lista",
                body = "",
                updatedAt = "2026-12-05T10:00:00Z",
                timeFormatted = "10:00"
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = noteState,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = { noteState = noteState.copy(title = it) },
                    onUpdateBodyAndSpans = { body, spans, _, checklistPos, _ ->
                        val nextFmt = if (checklistPos != null && !noteState.checklist.isNullOrEmpty()) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(body = body, bodySpans = spans, format = nextFmt)
                    },
                    onUpdateFormat = { noteState = noteState.copy(format = it) },
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { list, checklistPos ->
                        val nextFmt = if (list.isNullOrEmpty()) {
                            noteState.format?.copy(checklistPosition = null)
                        } else if (checklistPos != null) {
                            (noteState.format ?: com.example.data.model.NoteFormat()).copy(checklistPosition = checklistPos)
                        } else noteState.format
                        noteState = noteState.copy(checklist = list, format = nextFmt)
                    },
                    onUpdateTable = { _, _, _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        // First tap on checklist button creates exactly 1 item
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("checklist_item_input_0").assertExists()
        composeRule.onNodeWithTag("checklist_item_input_1").assertDoesNotExist()
        assertEquals(1, noteState.checklist?.size)

        // Tapping checklist again while item 0 is empty must NOT add another row or jump down
        composeRule.onNodeWithTag("toolbar_checklist_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("checklist_item_input_1").assertDoesNotExist()
        assertEquals(1, noteState.checklist?.size)

        // Pressing newline/IME Next while item 0 is empty must NOT add another row
        composeRule.onNodeWithTag("checklist_item_input_0").performTextInput("\n")
        composeRule.onNodeWithTag("checklist_item_input_0").performImeAction()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("checklist_item_input_1").assertDoesNotExist()
        assertEquals(1, noteState.checklist?.size)

        // After writing text and pressing Enter/Next, a second item appears below
        composeRule.onNodeWithTag("checklist_item_input_0").performTextInput("Arroz")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("checklist_item_input_0").performImeAction()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("checklist_item_input_1").assertExists()
        assertEquals(2, noteState.checklist?.size)
        val item0Bounds = composeRule.onNodeWithTag("checklist_item_input_0").fetchSemanticsNode().boundsInRoot
        val item1Bounds = composeRule.onNodeWithTag("checklist_item_input_1").fetchSemanticsNode().boundsInRoot
        assertTrue("Second checklist item should appear below first", item1Bounds.top >= item0Bounds.bottom - 1f)
    }

    @Test
    fun `NoteEditorScreen top undo and redo buttons revert and restore table row and column additions`() {
        val viewModel = com.example.ui.viewmodel.NotesViewModel(ApplicationProvider.getApplicationContext())
        val initialNote = Note(
            id = "note-table-undo-1",
            folderId = "notas",
            title = "Planilha",
            body = "",
            updatedAt = "2026-12-05T10:00:00Z",
            timeFormatted = "10:00"
        )
        viewModel.openNote(initialNote)

        composeRule.setContent {
            val activeNote = viewModel.currentNote.collectAsState().value ?: initialNote
            val canUndo = viewModel.canUndo.collectAsState().value
            val canRedo = viewModel.canRedo.collectAsState().value
            val editorRevision = viewModel.editorRevision.collectAsState().value

            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = activeNote,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = canUndo,
                    canRedo = canRedo,
                    editorRevision = editorRevision,
                    onBack = {},
                    onUpdateTitle = { viewModel.updateNoteTitle(activeNote.id, it) },
                    onUpdateBodyAndSpans = { body, spans, kind, checklistPos, tablePos ->
                        viewModel.updateNoteBodyAndSpans(activeNote.id, body, spans, kind, checklistPos, tablePos)
                    },
                    onUpdateFormat = { viewModel.updateNoteFormat(activeNote.id, it) },
                    onUpdatePageBackground = { viewModel.updateNotePageBackground(activeNote.id, it) },
                    onUpdatePageColor = { viewModel.updateNotePageColor(activeNote.id, it) },
                    onUpdateChecklist = { list, checklistPos ->
                        viewModel.updateNoteChecklist(activeNote.id, list, checklistPos)
                    },
                    onUpdateTable = { table, kind, tablePos, beforeChk ->
                        viewModel.updateNoteTable(activeNote.id, table, kind, tablePos, beforeChk)
                    },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
                    onDeleteNote = {},
                    onMoveNote = {},
                    onNewNote = {},
                    onUndo = { viewModel.undoBody(activeNote.id) },
                    onRedo = { viewModel.redoBody(activeNote.id) },
                    onShowToast = {}
                )
            }
        }

        composeRule.waitForIdle()

        // 1. Insert table (2 rows x 2 cols)
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, viewModel.currentNote.value?.table?.rows?.size)
        assertEquals(2, viewModel.currentNote.value?.table?.headers?.size)
        assertTrue(viewModel.canUndo.value)

        // 2. Add a row (+ Linha -> 3 rows)
        composeRule.onNodeWithTag("table_add_row").performClick()
        composeRule.waitForIdle()
        assertEquals(3, viewModel.currentNote.value?.table?.rows?.size)

        // 3. Add a column (+ Coluna -> 3 cols)
        composeRule.onNodeWithTag("table_add_col").performClick()
        composeRule.waitForIdle()
        assertEquals(3, viewModel.currentNote.value?.table?.headers?.size)
        assertEquals(3, viewModel.currentNote.value?.table?.rows?.first()?.size)

        // 4. Undo via top button -> column reverts to 2
        composeRule.onNodeWithTag("editor_undo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, viewModel.currentNote.value?.table?.headers?.size)
        assertEquals(3, viewModel.currentNote.value?.table?.rows?.size)
        assertTrue(viewModel.canRedo.value)

        // 5. Undo again -> row reverts to 2
        composeRule.onNodeWithTag("editor_undo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, viewModel.currentNote.value?.table?.rows?.size)

        // 6. Redo via top button -> row restores to 3
        composeRule.onNodeWithTag("editor_redo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(3, viewModel.currentNote.value?.table?.rows?.size)

        // 7. Delete table and undo -> table is restored at top
        composeRule.onNodeWithTag("table_remove").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_editor_card").assertDoesNotExist()
        composeRule.onNodeWithTag("editor_undo_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()
        assertEquals(3, viewModel.currentNote.value?.table?.rows?.size)
    }

    @Test
    fun `TableEditorCard auto-fits 2 columns across full width and scrolls when adding more columns`() {
        var tableState by mutableStateOf(
            TableData(
                headers = listOf("", ""),
                rows = listOf(listOf("", ""), listOf("", ""))
            )
        )

        composeRule.setContent {
            AnoteVoceTheme {
                Box(modifier = androidx.compose.ui.Modifier.fillMaxWidth()) {
                    com.example.ui.components.TableEditorCard(
                        table = tableState,
                        onChange = { next, _ -> tableState = next },
                        onRemove = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()

        // 2 columns fill the entire card width edge-to-edge with no blank trailing gap
        val cardBounds = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val h0 = composeRule.onNodeWithTag("table_header_cell_0").fetchSemanticsNode().boundsInRoot
        val h1 = composeRule.onNodeWithTag("table_header_cell_1").fetchSemanticsNode().boundsInRoot
        assertEquals(cardBounds.left, h0.left, 2f)
        assertEquals(h0.right, h1.left, 2f)
        assertEquals(cardBounds.right, h1.right, 2f)
        assertEquals(h0.width, h1.width, 2f)
        composeRule.onNodeWithTag("table_horizontal_scrollbar").assertDoesNotExist()

        // Add columns up to 4 -> exceeds phone width, falls back to scrollable min width (>= 120dp)
        // and displays the subtle horizontal scroll indicator bar
        composeRule.onNodeWithTag("table_add_col").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("table_add_col").performClick()
        composeRule.waitForIdle()
        assertEquals(4, tableState.headers.size)
        val density = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density
        val h0After = composeRule.onNodeWithTag("table_header_cell_0").fetchSemanticsNode().boundsInRoot
        assertTrue("Columns should maintain >= 120dp width when overflowing", h0After.width >= 119f * density)
        composeRule.onNodeWithTag("table_horizontal_scrollbar").assertIsDisplayed()
    }

    @Test
    fun `NoteEditorScreen supports inserting multiple tables with text between and below them plus undo redo`() {
        val viewModel = com.example.ui.viewmodel.NotesViewModel(ApplicationProvider.getApplicationContext())
        val initialNote = Note(
            id = "note-multi-table-1",
            folderId = "notas",
            title = "Orçamentos",
            body = "",
            updatedAt = "2026-12-05T11:00:00Z",
            timeFormatted = "11:00"
        )
        viewModel.openNote(initialNote)

        composeRule.setContent {
            val activeNote = viewModel.currentNote.collectAsState().value ?: initialNote
            val canUndo = viewModel.canUndo.collectAsState().value
            val canRedo = viewModel.canRedo.collectAsState().value
            val editorRevision = viewModel.editorRevision.collectAsState().value

            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = activeNote,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = canUndo,
                    canRedo = canRedo,
                    editorRevision = editorRevision,
                    onBack = {},
                    onUpdateTitle = { viewModel.updateNoteTitle(activeNote.id, it) },
                    onUpdateBodyAndSpans = { body, spans, kind, checklistPos, tablePos ->
                        viewModel.updateNoteBodyAndSpans(activeNote.id, body, spans, kind, checklistPos, tablePos)
                    },
                    onUpdateBodyWithTables = { body, spans, kind, checklistPos, tables ->
                        viewModel.updateNoteBodyAndSpans(
                            noteId = activeNote.id,
                            body = body,
                            spans = spans,
                            historyKind = kind,
                            checklistPosition = checklistPos,
                            tables = tables
                        )
                    },
                    onUpdateFormat = { viewModel.updateNoteFormat(activeNote.id, it) },
                    onUpdatePageBackground = { viewModel.updateNotePageBackground(activeNote.id, it) },
                    onUpdatePageColor = { viewModel.updateNotePageColor(activeNote.id, it) },
                    onUpdateChecklist = { list, checklistPos ->
                        viewModel.updateNoteChecklist(activeNote.id, list, checklistPos)
                    },
                    onUpdateTable = { table, kind, tablePos, beforeChk ->
                        viewModel.updateNoteTable(activeNote.id, table, kind, tablePos, beforeChk)
                    },
                    onUpdateTables = { tables, kind ->
                        viewModel.updateNoteTables(activeNote.id, tables, kind)
                    },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
                    onDeleteNote = {},
                    onMoveNote = {},
                    onNewNote = {},
                    onUndo = { viewModel.undoBody(activeNote.id) },
                    onRedo = { viewModel.redoBody(activeNote.id) },
                    onShowToast = {}
                )
            }
        }

        composeRule.waitForIdle()

        // 1. Insert first table at top
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, viewModel.currentNote.value?.resolvedTables()?.size)
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()

        // 2. Write text below first table
        composeRule.onNodeWithTag("editor_body_input").performClick()
        composeRule.onNodeWithTag("editor_body_input").performTextInput("Subtotal:\n")
        composeRule.waitForIdle()

        // 3. Insert second table below the written text
        composeRule.onNodeWithTag("toolbar_table_button").performClick()
        composeRule.waitForIdle()
        val tables = viewModel.currentNote.value?.resolvedTables().orEmpty()
        assertEquals(2, tables.size)
        assertEquals(0, tables[0].position)
        assertEquals("Subtotal:\n".length, tables[1].position)
        composeRule.onNodeWithTag("table_editor_card").assertIsDisplayed()
        composeRule.onNodeWithTag("table_editor_card_1").assertIsDisplayed()

        // 4. Write text below second table
        composeRule.onNodeWithTag("editor_body_after_input").performClick()
        composeRule.onNodeWithTag("editor_body_after_input").performTextInput("Observação final")
        composeRule.waitForIdle()
        assertEquals("Subtotal:\nObservação final", viewModel.currentNote.value?.body)

        // Verify exact vertical order: Table 1 -> "Subtotal:\n" -> Table 2 -> "Observação final"
        val t1Bounds = composeRule.onNodeWithTag("table_editor_card").fetchSemanticsNode().boundsInRoot
        val midBounds = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val t2Bounds = composeRule.onNodeWithTag("table_editor_card_1").fetchSemanticsNode().boundsInRoot
        val endBounds = composeRule.onNodeWithTag("editor_body_after_input").fetchSemanticsNode().boundsInRoot
        assertTrue(t1Bounds.bottom <= midBounds.top + 20f)
        assertTrue(midBounds.bottom <= t2Bounds.top + 20f)
        assertTrue(t2Bounds.bottom <= endBounds.top + 20f)

        // 5. Add a row to second table and verify Undo/Redo preserves both tables
        composeRule.onNodeWithTag("table_add_row_1").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(3, viewModel.currentNote.value?.resolvedTables()?.get(1)?.rows?.size)

        composeRule.onNodeWithTag("editor_undo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, viewModel.currentNote.value?.resolvedTables()?.get(1)?.rows?.size)

        // 6. Remove first table, then undo to bring it back
        composeRule.onNodeWithTag("table_remove").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, viewModel.currentNote.value?.resolvedTables()?.size)

        composeRule.onNodeWithTag("editor_undo_button").performClick()
        composeRule.waitForIdle()
        assertEquals(2, viewModel.currentNote.value?.resolvedTables()?.size)
    }

    @Test
    fun `paper catalog and sheet organize all solid colors and categorized wallpapers cleanly`() {
        assertEquals(12, com.example.ui.components.PAGE_COLOR_OPTIONS.size)
        assertEquals(22, com.example.ui.components.WALLPAPER_OPTIONS.size)
        assertEquals(22, com.example.ui.components.WALLPAPER_OPTIONS.map { it.key }.toSet().size)
        assertTrue(com.example.ui.components.NotePaperCatalog.isValidPageColor("#F0EDE8"))
        assertTrue(com.example.ui.components.NotePaperCatalog.isValidPageColor("paper:botanico_cerejeira"))
        assertFalse(com.example.ui.components.NotePaperCatalog.isValidPageColor("paper:inexistente"))

        var pickedPageColor by mutableStateOf<String?>(null)
        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.components.TextColorSheet(
                    pageColor = pickedPageColor,
                    onPickPage = { pickedPageColor = it },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Header, reset button, solid colors section, and category pills are visible
        composeRule.onNodeWithTag("page_paper_sheet_title").assertIsDisplayed()
        composeRule.onNodeWithTag("page_color_default_button").assertIsDisplayed()
        composeRule.onNodeWithText("Página").assertIsDisplayed()
        composeRule.onNodeWithTag("paper_category_botanical")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()

        // Selecting a botanical wallpaper updates pageColor cleanly
        composeRule.onNodeWithTag("page_wallpaper_option_paper:botanico_cerejeira")
            .performScrollTo()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("paper:botanico_cerejeira", pickedPageColor)

        // Switching to solids and picking one of the new pastel colors works cleanly
        composeRule.onNodeWithTag("paper_category_solids")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("page_color_option_6")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("#F0EDE8", pickedPageColor)

        // Resetting back to Padrão clears pageColor to null
        composeRule.onNodeWithTag("page_color_default_button")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(null, pickedPageColor)
    }

    @Test
    fun `note editor and backup preserve wallpaper selection end to end`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val note = sampleNotes[0].copy(pageColor = "paper:aqua_rosa_nuvens")
        val exported = com.example.utils.BackupManager.buildBackupJson(
            context = context,
            folders = sampleFolders,
            notes = listOf(note),
            profile = com.example.data.model.UserProfile()
        )
        val tmpFile = java.io.File(context.cacheDir, "test_wallpaper_backup.json").apply {
            writeText(exported)
        }
        val parseResult = com.example.utils.BackupManager.parseBackupFromUri(
            context = context,
            uri = android.net.Uri.fromFile(tmpFile)
        )
        assertTrue(parseResult is com.example.utils.BackupParseResult.Success)
        val imported = (parseResult as com.example.utils.BackupParseResult.Success).data
        assertEquals("paper:aqua_rosa_nuvens", imported.notes.first().pageColor)
        tmpFile.delete()

        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = note,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = {},
                    onUpdateBodyAndSpans = { _, _, _, _, _ -> },
                    onUpdateBodyWithTables = { _, _, _, _, _ -> },
                    onUpdateFormat = {},
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> },
                    onUpdateTable = { _, _, _, _ -> },
                    onUpdateTables = { _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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
        composeRule.onNodeWithTag("editor_wallpaper_background").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `ruled lines body slot extends all the way down to editor footer`() {
        val note = sampleNotes[0].copy(body = "", pageBackground = "lines")
        composeRule.setContent {
            AnoteVoceTheme {
                com.example.ui.screens.NoteEditorScreen(
                    note = note,
                    folderName = "Notas",
                    movableFolders = emptyList(),
                    canUndo = false,
                    canRedo = false,
                    editorRevision = 0,
                    onBack = {},
                    onUpdateTitle = {},
                    onUpdateBodyAndSpans = { _, _, _, _, _ -> },
                    onUpdateBodyWithTables = { _, _, _, _, _ -> },
                    onUpdateFormat = {},
                    onUpdatePageBackground = {},
                    onUpdatePageColor = {},
                    onUpdateChecklist = { _, _ -> },
                    onUpdateTable = { _, _, _, _ -> },
                    onUpdateTables = { _, _ -> },
                    onAttachScan = {},
                    onTogglePin = {},
                    onLockNoteWithPassword = { _, _ -> },
                    onVerifyAndRemoveLock = { true },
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

        val bodyBounds = composeRule.onNodeWithTag("editor_body_input").fetchSemanticsNode().boundsInRoot
        val toolbarBounds = composeRule.onNodeWithTag("toolbar_color_button").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected body slot height to stretch well past 360dp on 891dp screen, got height=${bodyBounds.height}",
            bodyBounds.height >= 600f
        )
        assertTrue(
            "Expected body slot bottom (${bodyBounds.bottom}) to reach near toolbar (${toolbarBounds.top})",
            bodyBounds.bottom >= toolbarBounds.top - 12f
        )
    }
}

