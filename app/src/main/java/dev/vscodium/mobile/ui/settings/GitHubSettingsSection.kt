package dev.vscodium.mobile.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.vscodium.mobile.data.github.GitHubAuthRepository
import dev.vscodium.mobile.data.github.GitHubAuthResult
import dev.vscodium.mobile.data.github.GitHubTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GitHubSettingsSection(
    tokenStore: GitHubTokenStore,
    authRepo: GitHubAuthRepository,
) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(
        if (tokenStore.getToken() != null) "Token saved." else "Not connected."
    ) }
    var busy by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(16.dp)) {
        Text("GitHub", style = MaterialTheme.typography.titleMedium)
        Text(
            "Use a fine-grained or classic Personal Access Token with the repo scope. " +
                "Stored encrypted on this device.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp),
        )

        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Personal Access Token") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(modifier = Modifier.padding(top = 8.dp)) {
            Button(
                enabled = !busy && input.isNotBlank(),
                onClick = {
                    busy = true
                    status = "Validating…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { authRepo.validateAndSave(input) }
                        status = when (result) {
                            is GitHubAuthResult.Valid -> {
                                input = ""
                                "Connected as ${result.login}. Scopes: " +
                                    result.scopes.ifEmpty { listOf("fine-grained or none reported") }.joinToString()
                            }
                            is GitHubAuthResult.Invalid -> result.reason
                        }
                        busy = false
                    }
                },
            ) { Text("Save & verify") }

            Spacer(Modifier.width(8.dp))

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    tokenStore.clearToken()
                    status = "Token removed."
                },
            ) { Text("Disconnect") }
        }

        Text(
            status,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
