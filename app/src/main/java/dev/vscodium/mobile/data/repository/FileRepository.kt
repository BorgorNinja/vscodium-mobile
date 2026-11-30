package dev.vscodium.mobile.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dev.vscodium.mobile.data.model.FileEncoding
import dev.vscodium.mobile.data.model.FileNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** A decoded text file; [text] always uses "\n" line breaks (see [FileEncoding.crlf]). */
data class LoadedFile(val text: String, val encoding: FileEncoding, val lastModified: Long)

/**
 * Reads and writes files via the Storage Access Framework so the app can
 * open any folder the user grants access to (no broad storage permission
 * needed on Android 11+).
 */
class FileRepository(private val context: Context) {

    /** Lists immediate children of [parentUri], directories first, alphabetically. */
    suspend fun listChildren(parentUri: Uri, depth: Int): List<FileNode> = withContext(Dispatchers.IO) {
        val dir = DocumentFile.fromTreeUri(context, parentUri) ?: return@withContext emptyList()
        dir.listFiles()
            .filter { it.name != null }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name?.lowercase() }))
            .map { f ->
                FileNode(
                    uri         = f.uri,
                    name        = f.name ?: "",
                    isDirectory = f.isDirectory,
                    depth       = depth,
                )
            }
    }

    /**
     * Reads and decodes a text file. Throws [FileTooLargeException] for files over
     * [MAX_EDITABLE_BYTES], [BinaryFileException] for binary data, and an
     * [IOException]/[SecurityException] if the file can't be opened.
     */
    suspend fun loadFile(uri: Uri): LoadedFile = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { readLimited(it) }
            ?: throw IOException("Couldn't open the file")
        TextCodec.decode(bytes).let { LoadedFile(it.text, it.encoding, queryLastModified(uri)) }
    }

    /**
     * Writes [text] back using [encoding]. The text is encoded in memory first, so
     * a character the charset can't hold fails *before* the file is truncated.
     * Returns the file's new last-modified time (0 if the provider doesn't report one).
     */
    suspend fun saveFile(uri: Uri, text: String, encoding: FileEncoding): Long = withContext(Dispatchers.IO) {
        val bytes = TextCodec.encode(text, encoding)
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Couldn't open the file for writing")
        out.use {
            it.write(bytes)
            it.flush()
        }
        queryLastModified(uri)
    }

    /** Last-modified time of a document, or 0 if unknown/unsupported. */
    suspend fun lastModified(uri: Uri): Long = withContext(Dispatchers.IO) { queryLastModified(uri) }

    private fun queryLastModified(uri: Uri): Long =
        try {
            DocumentFile.fromSingleUri(context, uri)?.lastModified() ?: 0L
        } catch (e: Exception) {
            0L
        }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_EDITABLE_BYTES) throw FileTooLargeException(MAX_EDITABLE_BYTES)
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Creates an empty file named [name] inside [parentUri] and returns its
     * URI, or `null` if the parent can't be resolved or the provider refuses
     * (e.g. a file with that name already exists).
     */
    suspend fun createFile(parentUri: Uri, name: String): Uri? = withContext(Dispatchers.IO) {
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return@withContext null
        if (parent.findFile(name) != null) return@withContext null
        // "application/octet-stream" avoids document providers rewriting or
        // appending an extension to [name] based on a guessed MIME type.
        parent.createFile("application/octet-stream", name)?.uri
    }

    /**
     * Creates a subdirectory named [name] inside [parentUri] and returns its
     * URI, or `null` if the parent can't be resolved or a file/folder with
     * that name already exists.
     */
    suspend fun createDirectory(parentUri: Uri, name: String): Uri? = withContext(Dispatchers.IO) {
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return@withContext null
        if (parent.findFile(name) != null) return@withContext null
        parent.createDirectory(name)?.uri
    }

    /** Persists read/write access to a tree the user picked via OpenDocumentTree. */
    fun takePersistablePermission(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    fun displayNameForTree(uri: Uri): String =
        DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "Project"
}
