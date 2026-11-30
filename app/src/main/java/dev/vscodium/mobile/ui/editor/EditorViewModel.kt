package dev.vscodium.mobile.ui.editor

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.vscodium.mobile.data.model.EditorTab
import dev.vscodium.mobile.data.repository.BinaryFileException
import dev.vscodium.mobile.data.repository.FileRepository
import dev.vscodium.mobile.data.repository.FileTooLargeException
import dev.vscodium.mobile.data.repository.MAX_EDITABLE_BYTES
import dev.vscodium.mobile.data.repository.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val PERSIST_DEBOUNCE_MS = 700L

/**
 * Owns the open tabs and everything that can go wrong with them:
 *  - failures reading/saving surface as [messages] instead of crashing,
 *  - closing a tab with unsaved edits asks first ([pendingClose]),
 *  - saving over a file that changed on disk (e.g. via the terminal) asks first ([conflictTab]),
 *  - tabs and unsaved text survive process death ([SessionStore]).
 */
class EditorViewModel(
    private val fileRepository: FileRepository,
    private val sessionStore: SessionStore,
) : ViewModel() {

    var tabs by mutableStateOf(listOf<EditorTab>())
        private set

    var activeIndex by mutableStateOf(-1)
        private set

    val activeTab: EditorTab?
        get() = tabs.getOrNull(activeIndex)

    /** A dirty tab the user asked to close, waiting for Save / Discard / Cancel. */
    var pendingClose by mutableStateOf<EditorTab?>(null)
        private set

    /** A tab whose save was held back because the file changed on disk underneath it. */
    var conflictTab by mutableStateOf<EditorTab?>(null)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** One-off user-facing messages (errors, "reloaded…") for a snackbar. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val opening = HashSet<Uri>()
    private val saveMutex = Mutex()
    private var persistJob: Job? = null

    init {
        viewModelScope.launch { restoreSession() }
    }

    // ── Opening / selecting / closing ────────────────────────────────────────

    /** Opens [uri] in a new tab, or switches to it if already open. */
    fun openFile(uri: Uri, name: String) {
        val existing = tabs.indexOfFirst { it.uri == uri }
        if (existing >= 0) {
            selectTab(existing)
            return
        }
        // A quick double tap would otherwise start two reads and open two tabs.
        if (!opening.add(uri)) return
        viewModelScope.launch {
            try {
                val loaded = fileRepository.loadFile(uri)
                val again = tabs.indexOfFirst { it.uri == uri }
                if (again >= 0) {
                    activeIndex = again
                } else {
                    tabs = tabs + EditorTab(uri, name, loaded.text, loaded.encoding, loaded.lastModified)
                    activeIndex = tabs.lastIndex
                    schedulePersist()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("open", name, e)
            } finally {
                opening.remove(uri)
            }
        }
    }

    fun selectTab(index: Int) {
        if (index !in tabs.indices) return
        activeIndex = index
        checkExternalChanges()
        schedulePersist()
    }

    /** Closes the tab at [index], asking first if it has unsaved changes. */
    fun closeTab(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        if (tab.isDirty.value) pendingClose = tab else removeTab(tab)
    }

    fun dismissPendingClose() {
        pendingClose = null
    }

    fun resolvePendingClose(save: Boolean) {
        val tab = pendingClose ?: return
        pendingClose = null
        if (!save) {
            removeTab(tab)
            return
        }
        viewModelScope.launch {
            if (saveTab(tab)) removeTab(tab)
        }
    }

    private fun removeTab(tab: EditorTab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        val newTabs = tabs.toMutableList().also { it.removeAt(index) }
        tabs = newTabs
        activeIndex = when {
            newTabs.isEmpty() -> -1
            activeIndex > index -> activeIndex - 1
            activeIndex >= newTabs.size -> newTabs.lastIndex
            else -> activeIndex
        }
        if (pendingClose === tab) pendingClose = null
        if (conflictTab === tab) conflictTab = null
        schedulePersist()
    }

    // ── Editing ──────────────────────────────────────────────────────────────

    fun onContentChanged(tab: EditorTab, newValue: TextFieldValue) {
        val textChanged = newValue.text != tab.field.value.text
        tab.field.value = newValue
        if (textChanged) {
            tab.isDirty.value = newValue.text != tab.savedContent
            tab.draftStale = true
            schedulePersist()
        }
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    fun saveActiveTab() {
        val tab = activeTab ?: return
        viewModelScope.launch { saveTab(tab) }
    }

    fun saveAll() {
        val current = tabs
        viewModelScope.launch {
            for (tab in current) {
                // Stop at the first failure/conflict so the user can deal with it.
                if (tab.isDirty.value && !saveTab(tab)) break
            }
        }
    }

    /** Returns true if the tab is saved (or had nothing to save). */
    private suspend fun saveTab(tab: EditorTab, force: Boolean = false): Boolean = saveMutex.withLock {
        if (!force && !tab.isDirty.value) return@withLock true
        if (!force) {
            val current = fileRepository.lastModified(tab.uri)
            if (tab.diskModified != 0L && current != 0L && current != tab.diskModified) {
                tab.externalChange.value = true
                conflictTab = tab
                return@withLock false
            }
        }
        val snapshot = tab.field.value.text
        try {
            val modified = fileRepository.saveFile(tab.uri, snapshot, tab.encoding)
            tab.savedContent = snapshot
            tab.diskModified = modified
            tab.externalChange.value = false
            // The user may have kept typing while the write was in flight.
            tab.isDirty.value = tab.field.value.text != snapshot
            schedulePersist()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The tab stays dirty, so nothing the user typed is lost.
            report("save", tab.name, e)
            false
        }
    }

    // ── Files changed on disk (e.g. edited from the terminal) ────────────────

    /**
     * Checks whether the active tab's file changed on disk. A clean tab is
     * reloaded silently; a tab with unsaved edits is flagged so the next save
     * asks what to do instead of overwriting the other change.
     */
    fun checkExternalChanges() {
        val tab = activeTab ?: return
        viewModelScope.launch {
            try {
                saveMutex.withLock {
                    val current = fileRepository.lastModified(tab.uri)
                    if (tab.diskModified == 0L || current == 0L || current == tab.diskModified) return@withLock
                    if (tab.isDirty.value) {
                        if (!tab.externalChange.value) {
                            tab.externalChange.value = true
                            _messages.tryEmit("\"${tab.name}\" changed on disk. Saving will ask what to do.")
                        }
                    } else if (reloadFromDisk(tab, onlyIfClean = true)) {
                        _messages.tryEmit("Reloaded \"${tab.name}\" because it changed on disk.")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Best effort: a failed check must never disturb editing.
            }
        }
    }

    fun dismissConflict() {
        conflictTab = null
    }

    /** Save anyway, replacing what is on disk. */
    fun resolveConflictOverwrite() {
        val tab = conflictTab ?: return
        conflictTab = null
        viewModelScope.launch { saveTab(tab, force = true) }
    }

    /** Throw away the editor's version and load what is on disk. */
    fun resolveConflictReload() {
        val tab = conflictTab ?: return
        conflictTab = null
        viewModelScope.launch {
            try {
                saveMutex.withLock { reloadFromDisk(tab, onlyIfClean = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report("reload", tab.name, e)
            }
        }
    }

    private suspend fun reloadFromDisk(tab: EditorTab, onlyIfClean: Boolean): Boolean {
        val loaded = fileRepository.loadFile(tab.uri)
        if (onlyIfClean && tab.isDirty.value) {
            // The user started typing while we were reading.
            tab.externalChange.value = true
            return false
        }
        val old = tab.field.value.selection
        val length = loaded.text.length
        tab.field.value = TextFieldValue(
            loaded.text,
            TextRange(old.start.coerceAtMost(length), old.end.coerceAtMost(length)),
        )
        tab.savedContent = loaded.text
        tab.encoding = loaded.encoding
        tab.diskModified = loaded.lastModified
        tab.isDirty.value = false
        tab.externalChange.value = false
        schedulePersist()
        return true
    }

    // ── Session persistence (survives process death) ─────────────────────────

    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            persistNow()
        }
    }

    /** Writes the session immediately; call when the app goes to the background. */
    fun flushSession() {
        persistJob?.cancel()
        persistJob = viewModelScope.launch { persistNow() }
    }

    private suspend fun persistNow() {
        val staleTabs = ArrayList<EditorTab>()
        val snapshots = tabs.map { tab ->
            val field = tab.field.value
            val dirty = tab.isDirty.value
            val draft = if (dirty && tab.draftStale) {
                staleTabs += tab
                field.text
            } else {
                null
            }
            SessionStore.TabSnapshot(
                uri = tab.uri.toString(),
                name = tab.name,
                isDirty = dirty,
                draftText = draft,
                selStart = field.selection.start,
                selEnd = field.selection.end,
            )
        }
        staleTabs.forEach { it.draftStale = false }
        try {
            sessionStore.save(snapshots, activeIndex)
        } catch (e: Exception) {
            // Cancelled or failed: make sure the drafts are written next time.
            staleTabs.forEach { it.draftStale = true }
            if (e is CancellationException) throw e
        }
    }

    private suspend fun restoreSession() {
        val session = sessionStore.load() ?: return
        val restored = ArrayList<EditorTab>()
        for (saved in session.tabs) {
            val uri = Uri.parse(saved.uri)
            val tab = try {
                val loaded = fileRepository.loadFile(uri)
                EditorTab(uri, saved.name, loaded.text, loaded.encoding, loaded.lastModified)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // File gone or access revoked: drop the tab, unless it holds unsaved text worth keeping.
                if (saved.draft == null) continue
                EditorTab(uri, saved.name, "")
            }
            val draft = saved.draft
            val text = if (draft != null && draft != tab.savedContent) draft else tab.savedContent
            val length = text.length
            tab.field.value = TextFieldValue(
                text,
                TextRange(saved.selStart.coerceIn(0, length), saved.selEnd.coerceIn(0, length)),
            )
            tab.isDirty.value = text != tab.savedContent
            restored += tab
        }
        if (restored.isEmpty()) return

        // The user may have opened files while we were restoring.
        val openedMeanwhile = tabs
        val seen = openedMeanwhile.map { it.uri }.toSet()
        val previouslyActive = activeTab
        val merged = restored.filter { it.uri !in seen } + openedMeanwhile
        tabs = merged
        val keep = previouslyActive?.let { merged.indexOf(it) } ?: -1
        activeIndex = if (keep >= 0) keep else session.activeIndex.coerceIn(0, merged.lastIndex)
    }

    // ── Errors ───────────────────────────────────────────────────────────────

    private fun report(action: String, name: String, e: Exception) {
        val text = when (e) {
            is FileTooLargeException ->
                "\"$name\" is too large to edit (limit ${MAX_EDITABLE_BYTES / (1024 * 1024)} MB)."
            is BinaryFileException ->
                "\"$name\" looks like a binary file, so it can't be opened in the editor."
            is SecurityException ->
                "No permission to $action \"$name\". Re-open the folder to grant access again."
            else -> "Couldn't $action \"$name\": ${e.message ?: e.javaClass.simpleName}"
        }
        _messages.tryEmit(text)
    }
}
