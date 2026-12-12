package dev.vscodium.mobile.ui.git

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.vscodium.mobile.data.git.CommitInfo
import dev.vscodium.mobile.data.git.GitException
import dev.vscodium.mobile.data.git.GitService
import dev.vscodium.mobile.data.git.GitStatus
import dev.vscodium.mobile.data.github.GitHubTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class GitViewModel(
    private val context: Context,
    private val git: GitService = GitService(),
    private val tokens: GitHubTokenStore,
) : ViewModel() {

    /** Root for cloned repos in app-private storage. */
    val reposRoot: File = File(context.filesDir, "repos").apply { mkdirs() }

    var repos by mutableStateOf<List<File>>(emptyList()); private set
    var selected by mutableStateOf<File?>(null); private set
    var status by mutableStateOf<GitStatus?>(null); private set
    var branches by mutableStateOf<List<String>>(emptyList()); private set
    var log by mutableStateOf<List<CommitInfo>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var diffText by mutableStateOf<String?>(null); private set
    /** Set after a successful clone; the UI observes this to open the folder in the explorer. */
    var lastCloned by mutableStateOf<File?>(null); private set

    init { refreshRepos() }

    fun refreshRepos() {
        repos = git.listRepos(reposRoot)
        if (selected == null || repos.none { it.path == selected?.path }) {
            selected = repos.firstOrNull()
            selected?.let { refresh() }
        }
    }

    fun select(dir: File) { selected = dir; refresh() }

    fun refresh() {
        val dir = selected ?: return
        run("Refreshing") {
            status = git.status(dir)
            branches = git.branches(dir)
            log = git.log(dir, 30)
        }
    }

    fun clone(url: String, folderName: String, branch: String?) {
        val name = folderName.ifBlank { url.substringAfterLast('/').removeSuffix(".git") }
        if (name.isBlank()) { error = "Folder name required."; return }
        val target = File(reposRoot, name)
        run("Cloning $name") {
            git.clone(url.trim(), target, tokens.getToken(), branch?.takeIf { it.isNotBlank() })
            repos = git.listRepos(reposRoot)
            selected = target
            status = git.status(target)
            branches = git.branches(target)
            log = git.log(target, 30)
            lastCloned = target
        }
    }

    fun init(name: String) {
        if (name.isBlank()) { error = "Name required."; return }
        val target = File(reposRoot, name)
        run("Initialising $name") { git.init(target); refreshRepos() }
    }

    fun stage(paths: List<String>) = act("Staged ${paths.size}") { git.stage(it, paths) }
    fun stageAll() = act("Staged all") { git.stageAll(it) }
    fun unstage(paths: List<String>) = act("Unstaged ${paths.size}") { git.unstage(it, paths) }
    fun discard(paths: List<String>) = act("Discarded ${paths.size}") { git.discard(it, paths) }

    fun commit(text: String, name: String, email: String, onDone: () -> Unit) {
        act("Committed") { dir ->
            val info = git.commit(dir, text, name, email)
            message = "Committed ${info.shortId}: ${info.message}"
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun push(force: Boolean = false) = act("Pushed") { git.push(it, tokens.getToken(), force) }
    fun pull() = act("Pulled") { git.pull(it, tokens.getToken()) }
    fun fetch() = act("Fetched") { git.fetch(it, tokens.getToken()) }

    fun checkout(name: String) = act("Checked out $name") { git.checkout(it, name) }
    fun createBranch(name: String) = act("Created $name") { git.createBranch(it, name) }
    fun deleteBranch(name: String, force: Boolean) = act("Deleted $name") { git.deleteBranch(it, name, force) }

    fun showDiff(path: String, staged: Boolean) {
        val dir = selected ?: return
        run("Diff") { diffText = git.diff(dir, path, staged) }
    }

    fun clearDiff() { diffText = null }
    fun clearMessage() { message = null; error = null }

    private fun act(success: String, block: suspend (File) -> Unit) {
        val dir = selected ?: run { error = "No repository selected."; return }
        run(success) { block(dir); status = git.status(dir); branches = git.branches(dir); log = git.log(dir, 30) }
    }

    private fun run(success: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            busy = true; error = null
            try {
                withContext(Dispatchers.IO) { block() }
                message = success
            } catch (e: GitException) {
                error = e.message
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }
}
