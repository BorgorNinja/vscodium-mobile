package dev.vscodium.mobile.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.vscodium.mobile.data.github.GitHubTokenStore
import dev.vscodium.mobile.data.update.AppUpdater
import dev.vscodium.mobile.data.update.AvailableUpdate
import kotlinx.coroutines.launch

@Composable
fun AppUpdateSection(tokenStore: GitHubTokenStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }

    fun check() = scope.launch {
        busy = true
        status = "Checking for updates..."
        update = null
        try {
            val latest = AppUpdater.findLatest(tokenStore.getToken())
            update = latest?.takeIf { AppUpdater.isNewer(it.version, AppUpdater.installedVersion) }
            status = when {
                latest == null -> "No release APK found."
                update == null -> "Up to date (${AppUpdater.installedVersion})."
                else -> "Update available: ${latest.tag}"
            }
        } catch (e: Exception) {
            status = "Check failed: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            busy = false
        }
    }

    fun downloadAndInstall(u: AvailableUpdate) = scope.launch {
        busy = true
        progress = 0f
        status = "Downloading ${u.assetName}..."
        try {
            val apk = AppUpdater.download(context, u) { progress = it }
            if (AppUpdater.canInstall(context)) {
                status = "Downloaded. Opening installer..."
                AppUpdater.install(context, apk)
            } else {
                status = "Allow installs from this app, then tap Download & install again."
                AppUpdater.openUnknownSourcesSettings(context)
            }
        } catch (e: Exception) {
            status = "Download failed: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            busy = false
            progress = null
        }
    }

    Column(modifier = Modifier.padding(16.dp)) {
        Text("App updates", style = MaterialTheme.typography.titleMedium)
        Text(
            "Installed version: ${AppUpdater.installedVersion}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Button(
            onClick = { check() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Check for updates") }

        status?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        progress?.let {
            LinearProgressIndicator(
                progress = { it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        update?.let { u ->
            Button(
                onClick = { downloadAndInstall(u) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Download & install ${u.tag}") }
        }
    }
}
