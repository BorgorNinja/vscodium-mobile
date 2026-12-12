package dev.vscodium.mobile.data.git

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.api.Status
import org.eclipse.jgit.api.errors.TransportException
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.storage.file.FileRepositoryBuilder
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.api.CheckoutCommand
import java.io.ByteArrayOutputStream
import java.io.File

enum class ChangeKind { ADDED, MODIFIED, DELETED, UNTRACKED, CONFLICTING }

data class FileChange(
    val path: String,
    val kind: ChangeKind,
    val staged: Boolean,
)

data class CommitInfo(val id: String, val shortId: String, val message: String, val author: String, val time: Long)

data class GitStatus(
    val branch: String?,
    val changes: List<FileChange>,
    val ahead: Int,
    val behind: Int,
) {
    val staged: List<FileChange> get() = changes.filter { it.staged }
    val unstaged: List<FileChange> get() = changes.filter { !it.staged }
    val isClean: Boolean get() = changes.isEmpty()
}

class GitException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Full local git workflow via JGit, with GitHub PAT authentication for remote operations.
 * All methods are blocking; call from Dispatchers.IO.
 */
class GitService {

    private fun open(repoDir: File): Git {
        val repo = FileRepositoryBuilder().setGitDir(File(repoDir, ".git")).readEnvironment().findGitDir(repoDir).build()
        if (!repo.objectDatabase.exists()) throw GitException("Not a git repository: ${repoDir.path}")
        return Git(repo)
    }

    private fun credentials(token: String?): CredentialsProvider? =
        token?.takeIf { it.isNotBlank() }?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

    private inline fun <T> git(repoDir: File, block: (Git) -> T): T =
        try { open(repoDir).use(block) } catch (e: GitException) { throw e }
        catch (e: Exception) { throw GitException(e.message ?: e.javaClass.simpleName, e) }

    // ── Repository lifecycle ────────────────────────────────────────────────

    fun clone(url: String, targetDir: File, token: String?, branch: String? = null): File {
        try {
            if (targetDir.exists() && (targetDir.list()?.isNotEmpty() == true))
                throw GitException("Target already exists and is not empty: ${targetDir.path}")
            val cmd = Git.cloneRepository()
                .setURI(url)
                .setDirectory(targetDir)
                .setCredentialsProvider(credentials(token))
            if (!branch.isNullOrBlank()) cmd.setBranch("refs/heads/$branch")
            cmd.call().use { }
            return targetDir
        } catch (e: TransportException) {
            throw GitException("Clone failed: ${e.message}", e)
        } catch (e: GitException) { throw e }
        catch (e: Exception) { throw GitException("Clone failed: ${e.message}", e) }
    }

    fun init(dir: File): File {
        Git.init().setDirectory(dir).call().use { }
        return dir
    }

    fun isRepository(dir: File): Boolean = File(dir, ".git").isDirectory

    // ── Status ─────────────────────────────────────────────────────────────

    fun status(repoDir: File): GitStatus = git(repoDir) { g ->
        val st: Status = g.status().call()
        val changes = mutableListOf<FileChange>()
        st.added.forEach { changes += FileChange(it, ChangeKind.ADDED, staged = true) }
        st.changed.forEach { changes += FileChange(it, ChangeKind.MODIFIED, staged = true) }
        st.removed.forEach { changes += FileChange(it, ChangeKind.DELETED, staged = true) }
        st.missing.forEach { changes += FileChange(it, ChangeKind.DELETED, staged = false) }
        st.modified.forEach { changes += FileChange(it, ChangeKind.MODIFIED, staged = false) }
        st.untracked.forEach { changes += FileChange(it, ChangeKind.UNTRACKED, staged = false) }
        st.conflicting.forEach { changes += FileChange(it, ChangeKind.CONFLICTING, staged = false) }

        val branch = g.repository.branch
        val (ahead, behind) = aheadBehind(g.repository)
        GitStatus(branch = branch, changes = changes.sortedBy { it.path }, ahead = ahead, behind = behind)
    }

    private fun aheadBehind(repo: Repository): Pair<Int, Int> {
        return try {
            val branch = repo.branch ?: return 0 to 0
            repo.findRef("refs/remotes/origin/$branch") ?: return 0 to 0
            val counts = org.eclipse.jgit.lib.BranchTrackingStatus.of(repo, branch)
            if (counts == null) 0 to 0 else counts.aheadCount to counts.behindCount
        } catch (_: Exception) { 0 to 0 }
    }

    // ── Staging ────────────────────────────────────────────────────────────

    fun stage(repoDir: File, paths: List<String>) = git(repoDir) { g ->
        if (paths.isEmpty()) return@git
        val add = g.add()
        paths.forEach { add.addFilepattern(it) }
        add.call()
    }

    fun stageAll(repoDir: File) = git(repoDir) { g ->
        g.add().addFilepattern(".").call()          // new and modified files
        g.add().addFilepattern(".").setUpdate(true).call() // deletions
    }

    fun unstage(repoDir: File, paths: List<String>) = git(repoDir) { g ->
        if (paths.isEmpty()) return@git
        val reset: ResetCommand = g.reset()
        paths.forEach { reset.addPath(it) }
        reset.call()
    }

    /** Discards working-tree changes for tracked files, restoring them from the index. */
    fun discard(repoDir: File, paths: List<String>) = git(repoDir) { g ->
        if (paths.isEmpty()) return@git
        val co: CheckoutCommand = g.checkout()
        paths.forEach { co.addPath(it) }
        co.call()
    }

    // ── Commit ─────────────────────────────────────────────────────────────

    fun commit(repoDir: File, message: String, authorName: String, authorEmail: String): CommitInfo = git(repoDir) { g ->
        if (message.isBlank()) throw GitException("Commit message is empty.")
        val staged = status(repoDir).staged
        if (staged.isEmpty()) throw GitException("Nothing staged to commit.")
        val ident = PersonIdent(authorName, authorEmail)
        val rev: RevCommit = g.commit().setMessage(message.trim()).setAuthor(ident).setCommitter(ident).call()
        CommitInfo(rev.name, rev.abbreviate(7).name(), rev.shortMessage, authorName, rev.commitTime.toLong() * 1000)
    }

    // ── Remote operations ──────────────────────────────────────────────────

    fun fetch(repoDir: File, token: String?) = git(repoDir) { g ->
        g.fetch().setRemote("origin").setCredentialsProvider(credentials(token)).call()
    }

    fun pull(repoDir: File, token: String?): String = git(repoDir) { g ->
        val result = g.pull().setRemote("origin").setCredentialsProvider(credentials(token)).call()
        if (!result.isSuccessful) throw GitException("Pull failed or has conflicts: ${result.mergeResult?.mergeStatus}")
        result.mergeResult?.mergeStatus?.name ?: "UP_TO_DATE"
    }

    fun push(repoDir: File, token: String?, force: Boolean = false): String = git(repoDir) { g ->
        val branch = g.repository.branch ?: throw GitException("Detached HEAD; checkout a branch first.")
        val results = g.push()
            .setRemote("origin")
            .setRefSpecs(listOf(RefSpec("refs/heads/$branch:refs/heads/$branch").setForceUpdate(force)))
            .setCredentialsProvider(credentials(token))
            .call()
        val rejected = results.flatMap { it.remoteUpdates }.firstOrNull { it.message != null && it.status.name != "OK" && it.status.name != "UP_TO_DATE" }
        if (rejected != null) throw GitException("Push rejected (${rejected.status}): ${rejected.message}")
        "Pushed $branch"
    }

    // ── Branches ───────────────────────────────────────────────────────────

    fun branches(repoDir: File): List<String> = git(repoDir) { g ->
        g.branchList().call().map { it.name.removePrefix("refs/heads/") }
    }

    fun remoteBranches(repoDir: File): List<String> = git(repoDir) { g ->
        g.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call()
            .map { it.name.removePrefix("refs/remotes/origin/") }
            .filter { it != "HEAD" }
    }

    fun createBranch(repoDir: File, name: String, checkout: Boolean = true) = git(repoDir) { g ->
        g.branchCreate().setName(name).call()
        if (checkout) g.checkout().setName(name).call()
    }

    fun checkout(repoDir: File, name: String) = git(repoDir) { g ->
        val local = g.repository.findRef("refs/heads/$name")
        if (local != null) {
            g.checkout().setName(name).call()
        } else {
            // Create a local tracking branch from origin/<name>
            g.checkout().setCreateBranch(true).setName(name).setStartPoint("origin/$name").call()
        }
    }

    fun deleteBranch(repoDir: File, name: String, force: Boolean = false) = git(repoDir) { g ->
        g.branchDelete().setBranchNames(name).setForce(force).call()
    }

    // ── History & diff ─────────────────────────────────────────────────────

    fun log(repoDir: File, max: Int = 50): List<CommitInfo> = git(repoDir) { g ->
        g.log().setMaxCount(max).call().map { c ->
            CommitInfo(c.name, c.abbreviate(7).name(), c.shortMessage, c.authorIdent.name, c.commitTime.toLong() * 1000)
        }
    }

    /** Unified diff of a single file: HEAD vs working tree (or index when [staged] is true). */
    fun diff(repoDir: File, path: String, staged: Boolean): String = git(repoDir) { g ->
        val repo = g.repository
        val out = ByteArrayOutputStream()
        DiffFormatter(out).use { fmt ->
            fmt.setRepository(repo)
                val entries: List<DiffEntry> = if (staged) {
                g.diff().setCached(true).setPathFilter(org.eclipse.jgit.treewalk.filter.PathFilter.create(path)).call()
            } else {
                g.diff().setPathFilter(org.eclipse.jgit.treewalk.filter.PathFilter.create(path)).call()
            }
            fmt.format(entries)
        }
        out.toString(Charsets.UTF_8.name())
    }

    /** Lists local repos under [root] (app-private storage). */
    fun listRepos(root: File): List<File> =
        root.listFiles()?.filter { isRepository(it) }?.sortedBy { it.name.lowercase() } ?: emptyList()
}
