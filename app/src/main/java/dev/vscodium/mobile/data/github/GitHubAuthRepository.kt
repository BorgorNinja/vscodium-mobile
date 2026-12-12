package dev.vscodium.mobile.data.github

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

sealed interface GitHubAuthResult {
    data class Valid(val login: String, val scopes: List<String>) : GitHubAuthResult
    data class Invalid(val reason: String) : GitHubAuthResult
}

/** Validates a PAT against GET /user. Runs on the IO dispatcher; call from a coroutine. */
class GitHubAuthRepository(private val tokenStore: GitHubTokenStore) {

    fun validate(token: String): GitHubAuthResult {
        return try {
            val conn = (URL("https://api.github.com/user").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Bearer ${token.trim()}")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            when (val code = conn.responseCode) {
                200 -> {
                    val login = JSONObject(conn.inputStream.bufferedReader().readText()).getString("login")
                    val scopes = conn.getHeaderField("X-OAuth-Scopes")
                        ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                        ?: emptyList()
                    GitHubAuthResult.Valid(login, scopes)
                }
                401 -> GitHubAuthResult.Invalid("Token rejected (401). Check that it is correct and not expired.")
                403 -> GitHubAuthResult.Invalid("Forbidden (403). Token may be rate-limited or revoked.")
                else -> GitHubAuthResult.Invalid("Unexpected HTTP $code from GitHub.")
            }
        } catch (e: Exception) {
            GitHubAuthResult.Invalid("Network error: ${e.message}")
        }
    }

    /** Validates, then persists only if valid. */
    fun validateAndSave(token: String): GitHubAuthResult {
        val result = validate(token)
        if (result is GitHubAuthResult.Valid) tokenStore.saveToken(token)
        return result
    }
}
