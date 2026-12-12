package dev.vscodium.mobile.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.vscodium.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AvailableUpdate(
    val tag: String,
    val version: String,
    val assetName: String,
    val downloadUrl: String,
    val isPrerelease: Boolean,
)

/** Checks GitHub Releases for a newer release APK, downloads it, and hands it to the system installer. */
object AppUpdater {
    private const val REPO = "BorgorNinja/vscodium-mobile"
    private const val RELEASES_API = "https://api.github.com/repos/$REPO/releases?per_page=10"
    private const val APK_SUFFIX = "-release.apk"

    val installedVersion: String get() = BuildConfig.VERSION_NAME

    /** Newest non-draft release that has a release APK, or null if none. */
    suspend fun findLatest(token: String?): AvailableUpdate? = withContext(Dispatchers.IO) {
        val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "VSCodiumMobile")
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "token $token")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        try {
            if (conn.responseCode != 200) throw IllegalStateException("GitHub returned HTTP ${conn.responseCode}")
            val releases = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            for (i in 0 until releases.length()) {
                val release = releases.getJSONObject(i)
                if (release.optBoolean("draft")) continue
                val assets = release.getJSONArray("assets")
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    val name = asset.getString("name")
                    if (name.endsWith(APK_SUFFIX)) {
                        val tag = release.getString("tag_name")
                        return@withContext AvailableUpdate(
                            tag = tag,
                            version = tag.removePrefix("v"),
                            assetName = name,
                            downloadUrl = asset.getString("browser_download_url"),
                            isPrerelease = release.optBoolean("prerelease"),
                        )
                    }
                }
            }
            null
        } finally {
            conn.disconnect()
        }
    }

    /** True when [remote] is a higher numeric version than [local] (suffixes like "-dev" are ignored). */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Downloads the APK into app cache and reports progress in 0f..1f when the size is known. */
    suspend fun download(context: Context, update: AvailableUpdate, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, update.assetName)
            val conn = (URL(update.downloadUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty("User-Agent", "VSCodiumMobile")
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            try {
                if (conn.responseCode !in 200..299) throw IllegalStateException("Download failed: HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0) onProgress(read.toFloat() / total)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            target
        }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
