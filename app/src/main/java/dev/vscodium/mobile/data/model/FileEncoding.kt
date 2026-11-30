package dev.vscodium.mobile.data.model

/**
 * How a file is encoded on disk, remembered per tab so it can be written back
 * exactly as it was read (no silent re-encoding, BOM loss or line-ending change).
 */
data class FileEncoding(
    val charsetName: String = "UTF-8",
    val hasBom: Boolean = false,
    /** True when every line break in the file was CRLF; the editor itself always works with "\n". */
    val crlf: Boolean = false,
) {
    val charsetLabel: String
        get() {
            val base = when (charsetName) {
                "UTF-8" -> "UTF-8"
                "ISO-8859-1" -> "Latin-1"
                "UTF-16LE" -> "UTF-16 LE"
                "UTF-16BE" -> "UTF-16 BE"
                else -> charsetName
            }
            return if (hasBom) "$base BOM" else base
        }

    val lineEndingLabel: String get() = if (crlf) "CRLF" else "LF"
}
