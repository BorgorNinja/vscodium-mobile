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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.vscodium.mobile.data.model.EditorSettings
import dev.vscodium.mobile.data.repository.FileRepository
import dev.vscodium.mobile.data.repository.SettingsRepository
import dev.vscodium.mobile.ui.editor.CodeEditorField
import dev.vscodium.mobile.ui.git.GitPanel
import dev.vscodium.mobile.ui.git.GitViewModel
import dev.vscodium.mobile.data.git.GitService
import dev.vscodium.mobile.data.github.GitHubTokenStore
import dev.vscodium.mobile.data.github.GitHubAuthRepository
import dev.vscodium.mobile.ui.settings.GitHubSettingsSection
import dev.vscodium.mobile.ui.editor.EditorViewModel
import dev.vscodium.mobile.ui.explorer.FileExplorerPanel
import dev.vscodium.mobile.ui.explorer.FileTreeViewModel
import dev.vscodium.mobile.ui.navigation.EditorTabBar
import dev.vscodium.mobile.ui.settings.SettingsScreen
import dev.vscodium.mobile.ui.statusbar.StatusBar
import dev.vscodium.mobile.ui.terminal.TerminalPanel
import kotlinx.coroutines.launch
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import dev.vscodium.mobile.ui.settings.AppUpdateSection

internal enum class SidePanel { EXPLORER, GIT, SETTINGS }

private fun safUriToTermuxPath(uri: Uri?): String? {
    if (uri?.scheme == "file") return uri.path
    val segment = uri?.lastPathSegment ?: return null
    return when {
        segment.startsWith("primary:") ->
            "/storage/emulated/0/" + segment.removePrefix("primary:")
        segment.startsWith("home:") ->
            "/data/data/com.termux/files/home/" + segment.removePrefix("home:")
        else -> null
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val fileRepository   = remember(context) { FileRepository(context) }
    val settingsRepo     = remember(context) { SettingsRepository(context) }

    val treeVm: FileTreeViewModel =
        viewModel(factory = factoryFor { FileTreeViewModel(fileRepository) })
    val editorVm: EditorViewModel =
        viewModel(factory = factoryFor { EditorViewModel(fileRepository) })
    val tokenStore = remember(context) { GitHubTokenStore(context) }
    val gitVm: GitViewModel =
        viewModel(factory = factoryFor { GitViewModel(context.applicationContext, GitService(), tokenStore) })

    val settings by settingsRepo.settingsFlow.collectAsState(initial = EditorSettings())
    val scope = rememberCoroutineScope()

    // Side panel state: track which panel is active separately from open/closed
    // so the content stays rendered during the exit slide animation.
    var activePanel by remember { mutableStateOf(SidePanel.EXPLORER) }
    var isPanelOpen by remember { mutableStateOf(false) }
    var showTerminal by remember { mutableStateOf(false) }

    val currentFolderPath = remember(treeVm.rootUri) { safUriToTermuxPath(treeVm.rootUri) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            treeVm.openFolder(uri)
            scope.launch { settingsRepo.setLastFolderUri(uri.toString()) }
        }
    }

    // Open a freshly cloned repo in the explorer and remember it as the last folder.
    LaunchedEffect(gitVm.lastCloned) {
        val dir = gitVm.lastCloned ?: return@LaunchedEffect
        val uri = Uri.fromFile(dir)
        treeVm.openFolder(uri)
        settingsRepo.setLastFolderUri(uri.toString())
        activePanel = SidePanel.EXPLORER
        isPanelOpen = true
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
                gitActive      = isPanelOpen && activePanel == SidePanel.GIT,
                onGitClick     = { togglePanel(SidePanel.GIT) },
                onExplorerClick = { togglePanel(SidePanel.EXPLORER) },
                onSettingsClick = { togglePanel(SidePanel.SETTINGS) },
                onTerminalClick = { showTerminal = !showTerminal },
            )

            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                // Narrow (portrait) screens: the side panel overlays the editor instead of squeezing it.
                val compact = maxWidth < 600.dp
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

                // ── Side panel (slides over editor from left) ──────────────
                SidePanelHost(
                    visible = isPanelOpen,
                    compact = compact,
                    onDismiss = { isPanelOpen = false },
                ) {
                    Surface(
                        modifier        = (if (compact) Modifier.fillMaxWidth(0.88f).widthIn(max = 360.dp) else Modifier.width(280.dp)).fillMaxHeight(),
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
                            SidePanel.GIT -> GitPanel(vm = gitVm, modifier = Modifier.fillMaxSize())
                            SidePanel.SETTINGS -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                AppUpdateSection(tokenStore = tokenStore)
                                GitHubSettingsSection(
                                    tokenStore = tokenStore,
                                    authRepo = remember(tokenStore) { GitHubAuthRepository(tokenStore) },
                                )
                                SettingsScreen(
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
        }

        // ── Status bar ────────────────────────────────────────────────────
        StatusBar(activeTab = editorVm.activeTab)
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

@Composable
private fun SidePanelHost(
    visible: Boolean,
    compact: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (compact) {
            AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable(onClick = onDismiss),
                )
            }
        }
        AnimatedVisibility(
            visible = visible,
            enter   = slideInHorizontally(initialOffsetX = { -it }),
            exit    = slideOutHorizontally(targetOffsetX  = { -it }),
        ) {
            content()
        }
    }
}
