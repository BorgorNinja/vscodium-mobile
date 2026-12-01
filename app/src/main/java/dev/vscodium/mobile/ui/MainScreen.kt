package dev.vscodium.mobile.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.vscodium.mobile.data.model.EditorSettings
import dev.vscodium.mobile.data.repository.FileRepository
import dev.vscodium.mobile.data.repository.SessionStore
import dev.vscodium.mobile.data.repository.SettingsRepository
import dev.vscodium.mobile.ui.editor.CodeEditorField
import dev.vscodium.mobile.ui.editor.EditorViewModel
import dev.vscodium.mobile.ui.explorer.FileExplorerPanel
import dev.vscodium.mobile.ui.explorer.FileTreeViewModel
import dev.vscodium.mobile.ui.navigation.EditorTabBar
import dev.vscodium.mobile.ui.settings.SettingsScreen
import dev.vscodium.mobile.ui.statusbar.StatusBar
import dev.vscodium.mobile.ui.terminal.TerminalPanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class SidePanel { EXPLORER, SETTINGS }

private fun safUriToTermuxPath(uri: Uri?): String? {
    val segment = uri?.lastPathSegment ?: return null
    return when {
        segment.startsWith("primary:") ->
            "/storage/emulated/0/${segment.removePrefix("primary:")}"
        segment.startsWith("home:") ->
            "/data/data/com.termux/files/home/${segment.removePrefix("home:")}"
        else -> null
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val fileRepository   = remember(context) { FileRepository(context.applicationContext) }
    val sessionStore     = remember(context) { SessionStore(context) }
    val settingsRepo     = remember(context) { SettingsRepository(context) }

    val treeVm: FileTreeViewModel =
        viewModel(factory = factoryFor { FileTreeViewModel(fileRepository) })
    val editorVm: EditorViewModel =
        viewModel(factory = factoryFor { EditorViewModel(fileRepository, sessionStore) })

    val settings by settingsRepo.settingsFlow.collectAsState(initial = EditorSettings())
    val scope = rememberCoroutineScope()

    // Side panel state: track which panel is active separately from open/closed
    // so the content stays rendered during the exit slide animation.
    var activePanel by remember { mutableStateOf(SidePanel.EXPLORER) }
    var isPanelOpen by remember { mutableStateOf(false) }
    var showTerminal by remember { mutableStateOf(false) }

    val currentFolderPath = remember(treeVm.rootUri) { safUriToTermuxPath(treeVm.rootUri) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(editorVm) {
        editorVm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // Files can change underneath us (e.g. edited from the terminal): re-check when the app comes
    // back, and while the terminal is open. Also save the session whenever we go to the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { editorVm.checkExternalChanges() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { editorVm.flushSession() }
    LaunchedEffect(showTerminal) {
        while (showTerminal) {
            delay(2_000)
            editorVm.checkExternalChanges()
        }
    }

    editorVm.pendingClose?.let { tab ->
        AlertDialog(
            onDismissRequest = editorVm::dismissPendingClose,
            title = { Text("Save changes?") },
            text = { Text("\"${tab.name}\" has unsaved changes.") },
            confirmButton = {
                TextButton(onClick = { editorVm.resolvePendingClose(save = true) }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { editorVm.resolvePendingClose(save = false) }) { Text("Discard") }
                    TextButton(onClick = editorVm::dismissPendingClose) { Text("Cancel") }
                }
            },
        )
    }

    editorVm.conflictTab?.let { tab ->
        AlertDialog(
            onDismissRequest = editorVm::dismissConflict,
            title = { Text("File changed on disk") },
            text = {
                Text(
                    "\"${tab.name}\" was modified outside the editor (for example from the terminal). " +
                        "Overwrite replaces it with your version; Reload discards your edits and loads the file."
                )
            },
            confirmButton = {
                TextButton(onClick = editorVm::resolveConflictOverwrite) { Text("Overwrite") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = editorVm::resolveConflictReload) { Text("Reload") }
                    TextButton(onClick = editorVm::dismissConflict) { Text("Cancel") }
                }
            },
        )
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            treeVm.openFolder(uri)
            scope.launch { settingsRepo.setLastFolderUri(uri.toString()) }
        }
    }

    LaunchedEffect(settings.lastFolderUri) {
        val saved = settings.lastFolderUri
        if (saved != null && treeVm.rootUri == null) treeVm.openFolder(Uri.parse(saved))
    }

    fun togglePanel(panel: SidePanel) {
        if (isPanelOpen && activePanel == panel) {
            isPanelOpen = false
        } else {
            activePanel  = panel
            isPanelOpen  = true
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // ── Title bar (handles status-bar inset) ──────────────────────────
        VSCTitleBar(
            folderName    = if (treeVm.rootUri != null) treeVm.rootName else null,
            activeTab     = editorVm.activeTab,
            onSave        = { editorVm.saveActiveTab() },
            onSaveAll     = { editorVm.saveAll() },
            onOpenFolder  = { folderPicker.launch(null) },
        )

        // ── Body ──────────────────────────────────────────────────────────
        Row(modifier = Modifier.weight(1f)) {
            // Activity bar (always visible)
            ActivityBar(
                explorerActive = isPanelOpen && activePanel == SidePanel.EXPLORER,
                settingsActive = isPanelOpen && activePanel == SidePanel.SETTINGS,
                terminalActive = showTerminal,
                onExplorerClick = { togglePanel(SidePanel.EXPLORER) },
                onSettingsClick = { togglePanel(SidePanel.SETTINGS) },
                onTerminalClick = { showTerminal = !showTerminal },
            )

            Box(modifier = Modifier.weight(1f)) {
                // ── Editor column (always behind the panel) ────────────────
                Column(modifier = Modifier.fillMaxSize()) {
                    if (editorVm.tabs.isNotEmpty()) {
                        EditorTabBar(
                            tabs        = editorVm.tabs,
                            activeIndex = editorVm.activeIndex,
                            onSelect    = editorVm::selectTab,
                            onClose     = editorVm::closeTab,
                        )
                        HorizontalDivider(thickness = 0.5.dp)
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        val tab = editorVm.activeTab
                        if (tab != null) {
                            CodeEditorField(
                                value           = tab.field.value,
                                onValueChange   = { editorVm.onContentChanged(tab, it) },
                                language        = tab.language,
                                fontSize        = settings.fontSize,
                                showLineNumbers = settings.showLineNumbers,
                                wordWrap        = settings.wordWrap,
                                modifier        = Modifier.fillMaxSize(),
                            )
                        } else {
                            EmptyEditorState(onOpenFolderClick = { folderPicker.launch(null) })
                        }
                    }

                    if (showTerminal) {
                        HorizontalDivider(thickness = 0.5.dp)
                        TerminalPanel(
                            modifier      = Modifier.fillMaxWidth(),
                            currentFolder = currentFolderPath,
                        )
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier  = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                )

                // ── Side panel (slides over editor from left) ──────────────
                SidePanelOverlay(visible = isPanelOpen) {
                    Surface(
                        modifier        = Modifier.width(280.dp).fillMaxHeight(),
                        color           = MaterialTheme.colorScheme.surface,
                        shadowElevation = 8.dp,
                    ) {
                        when (activePanel) {
                            SidePanel.EXPLORER -> FileExplorerPanel(
                                rootName        = treeVm.rootName,
                                hasRoot         = treeVm.rootUri != null,
                                nodes           = treeVm.visibleNodes,
                                onNodeClick     = { node ->
                                    if (node.isDirectory) treeVm.toggle(node)
                                    else {
                                        editorVm.openFile(node.uri, node.name)
                                        isPanelOpen = false
                                    }
                                },
                                onOpenFolderClick = { folderPicker.launch(null) },
                                onCreateFile    = { parent, name ->
                                    treeVm.createFile(parent, name) { uri ->
                                        editorVm.openFile(uri, name)
                                        isPanelOpen = false
                                    }
                                },
                                onCreateFolder  = { parent, name -> treeVm.createFolder(parent, name) },
                                modifier        = Modifier.fillMaxSize(),
                            )
                            SidePanel.SETTINGS -> SettingsScreen(
                                settings              = settings,
                                onPaletteSelected     = { key   -> scope.launch { settingsRepo.setPalette(key) } },
                                onFontSizeChange      = { size  -> scope.launch { settingsRepo.setFontSize(size) } },
                                onWordWrapChange      = { v     -> scope.launch { settingsRepo.setWordWrap(v) } },
                                onShowLineNumbersChange = { v   -> scope.launch { settingsRepo.setShowLineNumbers(v) } },
                            )
                        }
                    }
                }
            }
        }

        // ── Status bar ────────────────────────────────────────────────────
        StatusBar(activeTab = editorVm.activeTab)
    }
}

/**
 * Slides [content] in from the left. This lives in its own function because calling
 * AnimatedVisibility directly inside the nested Row/Box above resolves to
 * RowScope.AnimatedVisibility, which Compose forbids from a nested scope (compile error).
 */
@Composable
private fun SidePanelOverlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter   = slideInHorizontally(initialOffsetX = { -it }),
        exit    = slideOutHorizontally(targetOffsetX  = { -it }),
    ) {
        content()
    }
}

@Composable
private fun EmptyEditorState(onOpenFolderClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement   = Arrangement.Center,
        horizontalAlignment   = Alignment.CenterHorizontally,
    ) {
        Text(
            text  = "VSCodium Mobile",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f),
            modifier = Modifier.padding(bottom = 32.dp),
        )
        Text(
            text     = "Open a folder to start editing",
            style    = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = 16.dp),
        )
        Button(onClick = onOpenFolderClick) { Text("Open Folder") }
    }
}

private inline fun <reified VM : androidx.lifecycle.ViewModel> factoryFor(
    crossinline create: () -> VM,
): androidx.lifecycle.ViewModelProvider.Factory =
    object : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = create() as T
    }
