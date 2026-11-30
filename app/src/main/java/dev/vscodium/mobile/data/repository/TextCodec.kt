package dev.vscodium.mobile.data.repository

import dev.vscodium.mobile.data.model.FileEncoding
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Largest file the editor will open; anything bigger is refused rather than freezing the UI. */
const val MAX_EDITABLE_BYTES = 5L * 1024 * 1024
private const val BINARY_PROBE_BYTES = 8 * 1024

class FileTooLargeException(val limitBytes: Long) : IOException("File is larger than $limitBytes bytes")

class BinaryFileException : IOException("File looks like binary data")

/** Text decoded from a file: [text] always uses "\n" line breaks (see [FileEncoding.crlf]). */
class DecodedText(val text: String, val encoding: FileEncoding)

/**
 * Pure (Android-free) text decoding/encoding that round-trips: decoding a file
 * and encoding the result with the returned [FileEncoding] reproduces the
 * original bytes, so opening and saving never silently changes a file's
 * charset, BOM or line endings.
 */
object TextCodec {

    fun decode(bytes: ByteArray): DecodedText {
        var charset: Charset = Charsets.UTF_8
        var offset = 0
        var bom = false
        when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> {
                offset = 3
                bom = true
            }
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> {
                charset = Charsets.UTF_16LE
                offset = 2
                bom = true
            }
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> {
                charset = Charsets.UTF_16BE
                offset = 2
                bom = true
            }
        }

        // NUL bytes in the first few KB mean binary data (UTF-16 text legitimately has them).
        if (charset == Charsets.UTF_8) {
            val probe = minOf(bytes.size, BINARY_PROBE_BYTES)
            for (i in offset until probe) if (bytes[i] == 0.toByte()) throw BinaryFileException()
        }

        val strict = try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
                .toString()
        } catch (e: CharacterCodingException) {
            null
        }
        // Not valid in its charset (e.g. a legacy file): fall back to Latin-1, which maps every
        // byte to a char and back, so saving can't corrupt it.
        val text = strict ?: run {
            charset = Charsets.ISO_8859_1
            String(bytes, offset, bytes.size - offset, charset)
        }

        // Normalise CRLF to LF for editing, but only if *every* line break is CRLF;
        // mixed files are left untouched so we never silently rewrite them.
        val lfCount = text.count { it == '\n' }
        var crlf = false
        var editable = text
        if (lfCount > 0 && countOf(text, "\r\n") == lfCount) {
            crlf = true
            editable = text.replace("\r\n", "\n")
        }
        return DecodedText(editable, FileEncoding(charset.name(), bom, crlf))
    }

    /** Throws [IOException] (before anything is written) if [text] can't be represented in the file's charset. */
    fun encode(text: String, encoding: FileEncoding): ByteArray {
        val body = if (encoding.crlf) text.replace("\n", "\r\n") else text
        val charset = Charset.forName(encoding.charsetName)
        val encoder = charset.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val buffer = try {
            encoder.encode(CharBuffer.wrap(body))
        } catch (e: CharacterCodingException) {
            throw IOException("this file is ${encoding.charsetLabel} and can't store a character in the text")
        }
        val payload = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val bom = if (!encoding.hasBom) {
            ByteArray(0)
        } else when (charset) {
            Charsets.UTF_8 -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            Charsets.UTF_16LE -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            Charsets.UTF_16BE -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            else -> ByteArray(0)
        }
        return bom + payload
    }

    private fun countOf(text: String, needle: String): Int {
        var count = 0
        var i = text.indexOf(needle)
        while (i >= 0) {
            count++
            i = text.indexOf(needle, i + needle.length)
        }
        return count
    }
}
