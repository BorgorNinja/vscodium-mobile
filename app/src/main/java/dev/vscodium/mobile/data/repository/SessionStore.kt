package dev.vscodium.mobile.data.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Persists the open tabs, the active tab, cursor positions and any *unsaved
 * text* ("drafts") in the app's private storage, so that if Android kills the
 * process in the background nothing the user typed is lost.
 *
 * Layout: `files/session/session.json` (tab list) plus one draft file per
 * dirty tab in `files/session/drafts/`. Writes go to a temp file and are
 * renamed into place so a crash mid-write can't leave a half-written file.
 */
class SessionStore(context: Context) {

    /** What the editor hands over for one tab; [draftText] is non-null only when the draft needs rewriting. */
    class TabSnapshot(
        val uri: String,
        val name: String,
        val isDirty: Boolean,
        val draftText: String?,
        val selStart: Int,
        val selEnd: Int,
    )

    class SavedTab(
        val uri: String,
        val name: String,
        val draft: String?,
        val selStart: Int,
        val selEnd: Int,
    )

    class SavedSession(val tabs: List<SavedTab>, val activeIndex: Int)

    private val root = File(context.applicationContext.filesDir, "session")
    private val draftsDir = File(root, "drafts")
    private val indexFile = File(root, "session.json")
    private val lock = Mutex()

    suspend fun save(tabs: List<TabSnapshot>, activeIndex: Int) {
        lock.withLock {
            withContext(Dispatchers.IO) {
                draftsDir.mkdirs()
                val keep = HashSet<String>()
                val array = JSONArray()
                for (tab in tabs) {
                    if (tab.isDirty) {
                        val key = draftName(tab.uri)
                        keep += key
                        val text = tab.draftText
                        if (text != null) writeAtomic(File(draftsDir, key), text.toByteArray(Charsets.UTF_8))
                    }
                    array.put(
                        JSONObject()
                            .put("uri", tab.uri)
                            .put("name", tab.name)
                            .put("dirty", tab.isDirty)
                            .put("selStart", tab.selStart)
                            .put("selEnd", tab.selEnd)
                    )
                }
                val json = JSONObject().put("active", activeIndex).put("tabs", array)
                writeAtomic(indexFile, json.toString().toByteArray(Charsets.UTF_8))
                // Drop drafts of tabs that were saved or closed (and any leftover temp files).
                draftsDir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
            }
        }
    }

    suspend fun load(): SavedSession? = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (!indexFile.isFile) return@withContext null
                val json = JSONObject(indexFile.readText(Charsets.UTF_8))
                val array = json.getJSONArray("tabs")
                val tabs = ArrayList<SavedTab>()
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    val uri = o.getString("uri")
                    val draft = if (o.optBoolean("dirty", false)) {
                        File(draftsDir, draftName(uri)).takeIf { it.isFile }?.readText(Charsets.UTF_8)
                    } else {
                        null
                    }
                    tabs += SavedTab(uri, o.getString("name"), draft, o.optInt("selStart", 0), o.optInt("selEnd", 0))
                }
                SavedSession(tabs, json.optInt("active", 0))
            } catch (e: Exception) {
                null // corrupt or unreadable session: start fresh rather than crash
            }
        }
    }

    private fun draftName(uri: String): String =
        MessageDigest.getInstance("SHA-1").digest(uri.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }
}
