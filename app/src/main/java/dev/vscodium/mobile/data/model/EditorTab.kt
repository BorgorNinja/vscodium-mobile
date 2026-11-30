package dev.vscodium.mobile.data.model

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.TextFieldValue

/** An open file tab in the editor. */
class EditorTab(
    val uri: Uri,
    val name: String,
    initialContent: String,
    /** How the file was encoded on disk; used to write it back unchanged. */
    var encoding: FileEncoding = FileEncoding(),
    /** Last-modified time seen when the file was loaded/saved (0 = unknown). */
    var diskModified: Long = 0L,
) {
    val language: String = languageForFileName(name)

    var field = mutableStateOf(TextFieldValue(initialContent))
    var isDirty = mutableStateOf(false)
    var savedContent: String = initialContent

    /** Set when the file changed on disk while this tab has unsaved edits. */
    var externalChange = mutableStateOf(false)

    /** True when the tab's unsaved text hasn't been written to the session draft yet. */
    var draftStale: Boolean = false
}

/** Best-effort language detection from file extension, used by the syntax highlighter. */
fun languageForFileName(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "kt", "kts"            -> "kotlin"
        "java"                 -> "java"
        "js", "mjs", "cjs", "jsx" -> "javascript"
        "ts", "tsx"            -> "typescript"
        "py"                   -> "python"
        "c", "h"               -> "c"
        "cpp", "cc", "cxx", "hpp", "hh", "hxx" -> "cpp"
        "json", "jsonc", "json5" -> "json"
        "xml", "svg", "xaml", "plist" -> "xml"
        "html", "htm", "xhtml" -> "html"
        "css"                  -> "css"
        "md", "markdown"       -> "markdown"
        "sh", "bash", "zsh"    -> "shell"
        "gradle"               -> "kotlin"
        "yml", "yaml"          -> "yaml"
        else                   -> "plaintext"
    }
}
