package app.htmlcleaner.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.OutputStream

/**
 * Decides where exports go and writes them there.
 *
 * Rules (spec §27/§28):
 *  - explicitly configured default output folder always wins
 *  - no output folder configured + input was a local file → the input folder
 *  - no physical input (URL / Google workflow) → default output folder →
 *    last explicitly chosen output folder → Downloads/HTML Cleaner
 * Input and output folder URIs are stored and changed independently.
 */
class OutputDirectoryManager(private val context: Context, private val settings: SettingsRepository) {

    sealed class Target {
        data class Tree(val treeUri: Uri, val label: String) : Target()
        data object DownloadsFallback : Target()
    }

    enum class Reason { CONFIGURED_OUTPUT, INPUT_FOLDER, LAST_EXPLICIT_OUTPUT, DOWNLOADS_FALLBACK }

    data class Decision(val target: Target, val reason: Reason)

    data class Written(val uri: Uri, val displayPath: String, val bytes: Long)

    /** Pure decision logic – mirrored in [Resolver] for unit tests. */
    fun decide(inputTree: String?): Decision {
        val s = settings.current
        val r = Resolver.resolve(
            configuredOutput = s.outputTreeUri?.takeIf { hasWriteAccess(it) },
            inputFolder = inputTree?.takeIf { hasWriteAccess(it) },
            lastExplicitOutput = s.lastExplicitOutputTreeUri?.takeIf { hasWriteAccess(it) },
        )
        return when (r.first) {
            Reason.DOWNLOADS_FALLBACK -> Decision(Target.DownloadsFallback, r.first)
            else -> Decision(Target.Tree(Uri.parse(r.second), labelFor(Uri.parse(r.second))), r.first)
        }
    }

    object Resolver {
        fun resolve(configuredOutput: String?, inputFolder: String?, lastExplicitOutput: String?): Pair<Reason, String?> = when {
            configuredOutput != null -> Reason.CONFIGURED_OUTPUT to configuredOutput
            inputFolder != null -> Reason.INPUT_FOLDER to inputFolder
            lastExplicitOutput != null -> Reason.LAST_EXPLICIT_OUTPUT to lastExplicitOutput
            else -> Reason.DOWNLOADS_FALLBACK to null
        }
    }

    fun hasWriteAccess(treeUri: String): Boolean = runCatching {
        val u = Uri.parse(treeUri)
        context.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } &&
            DocumentFile.fromTreeUri(context, u)?.canWrite() == true
    }.getOrDefault(false)

    fun persist(treeUri: Uri, write: Boolean = true) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
    }

    fun labelFor(treeUri: Uri): String = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val (vol, path) = docId.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val volName = if (vol == "primary") Str.s(app.htmlcleaner.R.string.folder_internal) else vol
        if (path.isEmpty()) volName else "$volName/$path"
    }.getOrElse { DocumentFile.fromTreeUri(context, treeUri)?.name ?: treeUri.toString() }

    fun describe(target: Target): String = when (target) {
        is Target.Tree -> target.label
        Target.DownloadsFallback -> "Download/$FALLBACK_DIR"
    }

    /**
     * For a document opened via the Storage Access Framework, returns the tree URI
     * of its parent folder if this app holds a persisted permission covering it.
     */
    fun inputFolderFor(documentUri: Uri): String? = runCatching {
        if (!DocumentsContract.isDocumentUri(context, documentUri)) return null
        val docId = DocumentsContract.getDocumentId(documentUri)
        val parentId = docId.substringBeforeLast('/', missingDelimiterValue = docId.substringBefore(':') + ":")
        val authority = documentUri.authority ?: return null
        context.contentResolver.persistedUriPermissions.firstOrNull { p ->
            p.isWritePermission && p.uri.authority == authority &&
                runCatching { DocumentsContract.getTreeDocumentId(p.uri) }.getOrNull()?.let { tree ->
                    parentId == tree
                } == true
        }?.uri?.toString()
    }.getOrNull()

    /** Initial URI for the folder picker that points at the parent folder of [documentUri]. */
    fun parentFolderHint(documentUri: Uri): Uri? = runCatching {
        val docId = DocumentsContract.getDocumentId(documentUri)
        val parentId = docId.substringBeforeLast('/', missingDelimiterValue = docId.substringBefore(':') + ":")
        DocumentsContract.buildDocumentUri(documentUri.authority, parentId)
    }.getOrNull()

    /** Writes [source] with a unique name into the target and returns where it landed. */
    fun write(target: Target, baseName: String, ext: String, mime: String, source: File): Written {
        return when (target) {
            is Target.Tree -> writeToTree(target, baseName, ext, mime, source)
            Target.DownloadsFallback -> writeToDownloads(baseName, ext, mime, source)
        }
    }

    private fun writeToTree(target: Target.Tree, baseName: String, ext: String, mime: String, source: File): Written {
        val dir = DocumentFile.fromTreeUri(context, target.treeUri) ?: throw IllegalStateException(Str.s(app.htmlcleaner.R.string.err_folder_unavailable))
        val existing = dir.listFiles().mapNotNull { it.name }.toHashSet()
        var n = 1
        var name = FileNames.withCounter(baseName, ext, n)
        while (name in existing) { n++; name = FileNames.withCounter(baseName, ext, n) }
        // Use a neutral MIME type for unknown extensions so providers keep ".sdocx" intact.
        val doc = dir.createFile(mime, name) ?: throw IllegalStateException(Str.s(app.htmlcleaner.R.string.err_create_file, name))
        val finalName = doc.name ?: name
        val bytes = copy(source, context.contentResolver.openOutputStream(doc.uri, "w") ?: throw IllegalStateException(Str.s(app.htmlcleaner.R.string.err_no_write)))
        if (finalName != name) runCatching { doc.renameTo(name) }
        return Written(doc.uri, "${target.label}/${doc.name ?: name}", bytes)
    }

    private fun writeToDownloads(baseName: String, ext: String, mime: String, source: File): Written {
        val resolver = context.contentResolver
        val relPath = Environment.DIRECTORY_DOWNLOADS + "/" + FALLBACK_DIR
        var n = 1
        var name = FileNames.withCounter(baseName, ext, n)
        // MediaStore adds " (1)" itself on collisions, but we keep our own scheme predictable
        while (existsInDownloads(name)) { n++; name = FileNames.withCounter(baseName, ext, n) }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException(Str.s(app.htmlcleaner.R.string.err_downloads))
        val bytes = try {
            copy(source, resolver.openOutputStream(uri, "w") ?: throw IllegalStateException(Str.s(app.htmlcleaner.R.string.err_no_write)))
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }; throw e
        }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        val shownName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: name
        return Written(uri, "$relPath/$shownName", bytes)
    }

    private fun existsInDownloads(name: String): Boolean = runCatching {
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(name, Environment.DIRECTORY_DOWNLOADS + "/" + FALLBACK_DIR + "/"), null
        )?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    private fun copy(source: File, out: OutputStream): Long {
        var total = 0L
        out.use { o -> source.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n <= 0) break; o.write(b, 0, n); total += n } } }
        return total
    }

    companion object {
        const val FALLBACK_DIR = "HTML Cleaner"
    }
}
