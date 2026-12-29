package work.velox.launcher.media

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

private const val AUTHORITY = "com.android.externalstorage.documents"

fun folderFor(uri: Uri): Folder? {
    if (uri.scheme != "content" || uri.authority != AUTHORITY || !DocumentsContract.isTreeUri(uri)) return null
    if (uri.pathSegments.size != 2 || uri.pathSegments.first() != "tree") return null
    val root = DocumentsContract.getTreeDocumentId(uri)
    val volume = root.substringBefore(':')
    if (volume.isBlank() || ':' !in root) return null
    val label = root.substringAfter(':').substringAfterLast('/').take(90)
    return Folder(uri.toString(), volume, label.ifBlank { "Music folder" })
}

internal fun abandonedRoots(saved: List<Folder>, grants: List<Folder>): List<Folder> {
    val retained = saved.mapTo(mutableSetOf()) { it.uri }
    return grants.filterNot { it.uri in retained }
}

internal const val MAX_DIRECTORIES = 1_024
internal const val MAX_ROWS = 25_000
internal const val MAX_FILES = 20_000
internal const val MAX_TRACKS = 5_000

internal class ScanLimit : IllegalStateException()

// A refresh shares one budget across every root. Count malformed and repeated
// rows before accessing provider columns, and audio candidates before metadata.
internal class ScanBudget {
    private var directories = 0
    private var rows = 0
    private var files = 0
    private var tracks = 0
    fun directory() { if (++directories > MAX_DIRECTORIES) throw ScanLimit() }
    fun row() { if (++rows > MAX_ROWS) throw ScanLimit() }
    fun file() { if (++files > MAX_FILES) throw ScanLimit() }
    fun audio() { if (++tracks > MAX_TRACKS) throw ScanLimit() }
}

internal class ScanQueue(root: String, private val budget: ScanBudget) {
    private val seen = mutableSetOf<String>()
    private val pending = ArrayDeque<String>()
    init { add(root) }

    fun add(directory: String) {
        if (directory in seen) return
        budget.directory()
        seen.add(directory)
        pending.add(directory)
    }
    fun next() = pending.removeFirstOrNull()
}

class Storage(private val app: Context) {
    private val resolver = app.contentResolver
    private val fields = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)

    fun readable(song: String) = try {
        val uri = Uri.parse(song)
        uri.scheme == "content" && uri.authority == AUTHORITY &&
            resolver.openAssetFileDescriptor(uri, "r")?.use { true } == true
    } catch (_: IOException) { false } catch (_: RuntimeException) { false }

    // Music is the only owner of persistent, read-only external-storage tree grants.
    // An interrupted scan or failed book write can leave a grant with no Forget button.
    fun reconcile(saved: List<Folder>): Boolean = try {
        val roots = resolver.persistedUriPermissions.mapNotNull {
            if (it.isReadPermission && !it.isWritePermission) folderFor(it.uri) else null
        }
        abandonedRoots(saved, roots).forEach(::release)
        true
    } catch (_: RuntimeException) {
        false
    }

    fun acquireRead(folder: Folder): Boolean {
        val uri = Uri.parse(folder.uri)
        if (resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) return false
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return true
    }

    fun release(folder: Folder) {
        try { resolver.releasePersistableUriPermission(Uri.parse(folder.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* Permission was already revoked. */ }
    }

    internal suspend fun scan(folder: Folder, budget: ScanBudget): List<Track> {
        val grant = Uri.parse(folder.uri)
        check(folderFor(grant) == folder)
        if (resolver.persistedUriPermissions.none { it.uri == grant && it.isReadPermission }) throw SecurityException()
        val root = DocumentsContract.getTreeDocumentId(grant)
        val directories = ScanQueue(root, budget)
        val songs = mutableListOf<Track>()
        while (true) {
            currentCoroutineContext().ensureActive()
            val parent = directories.next() ?: break
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(grant, parent)
            val cursor = resolver.query(children, fields, null, null, null) ?: throw IOException()
            cursor.use {
                while (it.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    budget.row()
                    val mime = it.getString(2) ?: continue
                    if (mime != Document.MIME_TYPE_DIR) budget.file()
                    val id = it.getString(0) ?: continue
                    if (id.length > 4096) throw ScanLimit()
                    if (mime == Document.MIME_TYPE_DIR) directories.add(id)
                    else if (mime.startsWith("audio/")) {
                        budget.audio()
                        val name = it.getString(1) ?: continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(grant, id)
                        songs.add(track(uri, name, folder))
                    }
                }
            }
        }
        return songs.sortedBy { it.title.lowercase() }
    }

    private fun track(uri: Uri, file: String, source: Folder): Track {
        val title = file.substringBeforeLast('.').ifBlank { file }.take(160)
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(app, uri)
            fun text(key: Int) = reader.extractMetadata(key)?.trim()?.take(160).orEmpty()
            Track(uri.toString(), source.uri,
                text(MediaMetadataRetriever.METADATA_KEY_TITLE).ifBlank { title },
                text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                text(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        } catch (_: RuntimeException) {
            Track(uri.toString(), source.uri, title, available = false)
        } finally { try { reader.release() } catch (_: IOException) { } }
    }
}

// Cancellation can occur after the provider returns but before its result reaches the UI thread.
// Keep ownership until the library has actually accepted the folder.
internal suspend fun scanWithGrant(
    acquireRead: () -> Boolean,
    scan: suspend () -> List<Track>,
    accept: (List<Track>) -> Unit,
    release: () -> Unit
) {
    var acquired = false
    var accepted = false
    try {
        val tracks = withContext(Dispatchers.IO) {
            acquired = acquireRead()
            scan()
        }
        currentCoroutineContext().ensureActive()
        accept(tracks)
        accepted = true
    } finally {
        if (acquired && !accepted) withContext(Dispatchers.IO + NonCancellable) { release() }
    }
}
