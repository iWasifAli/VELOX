package work.velox.launcher.diagnostics

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import work.velox.launcher.durableCopy

// Serialized, bounded per-driver diagnostic history under noBackupFilesDir.
// Never store diagnostics for Guest, never log private details, never include in sync/backups.
internal class DiagnosticStorage internal constructor(
    private val file: AtomicFile,
    private val now: () -> Long = System::currentTimeMillis,
    private val onRead: (() -> Unit)? = null
) {
    private val engine = Diagnostics(now, ::readBounded, ::replaceAtomically)

    fun record(kind: DiagnosticKind) = synchronized(lock) { engine.record(kind) }

    fun prune() = synchronized(lock) { engine.prune() }

    fun review(): DiagnosticReport = synchronized(lock) { engine.review() }

    // Lock-free so main-thread interruptions immediately revoke an in-flight read or export.
    fun cancel() = engine.cancel()

    fun export(report: DiagnosticReport, eligible: () -> Boolean, write: (ByteArray) -> Unit): Boolean =
        synchronized(lock) { engine.export(report, eligible, write) }

    private fun readBounded(): String {
        onRead?.invoke()
        val stored = file.baseFile.durableCopy() ?: return ""
        if (!stored.isFile || stored.length() > Diagnostics.MAX_BYTES) return OVERSIZED
        val buffer = ByteArray(Diagnostics.MAX_BYTES)
        var total = 0
        file.openRead().use { input ->
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            if (total == buffer.size && input.read() != -1) return OVERSIZED
        }
        return String(buffer, 0, total, Charsets.UTF_8)
    }

    private fun replaceAtomically(content: String) {
        if (content.isEmpty()) {
            file.delete()
            if (file.baseFile.durableCopy() != null) throw IOException("Could not clear diagnostic storage")
            return
        }
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size > Diagnostics.MAX_BYTES) throw IOException("Diagnostic history exceeds limit")
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw if (error is IOException) error else IOException(error)
        }
        if (file.baseFile.durableCopy() == null) throw IOException("Diagnostic storage write unverified")
    }

    companion object {
        private const val PREFIX = "velox.diagnostics.v1."
        private val OVERSIZED = "!".repeat(Diagnostics.MAX_BYTES + 1)
        private val lock = Any()
        private val instances = mutableMapOf<String, DiagnosticStorage>()
        private val crashHandlerInstalled = AtomicBoolean(false)
        @Volatile private var activeOwner: String? = null

        internal fun fileName(owner: String): String {
            require(owner.isNotBlank())
            val digest = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray(Charsets.UTF_8))
            return PREFIX + digest.joinToString("") { "%02x".format(it) }
        }

        internal fun fileFor(context: Context, owner: String): File =
            File(context.applicationContext.noBackupFilesDir, fileName(owner))

        fun forDriver(context: Context, owner: String, now: () -> Long = System::currentTimeMillis): DiagnosticStorage {
            val base = fileFor(context, owner)
            val key = base.absolutePath
            return synchronized(lock) {
                instances.getOrPut(key) { DiagnosticStorage(AtomicFile(base), now) }
            }
        }

        fun erase(context: Context, owner: String): Boolean {
            val base = fileFor(context, owner)
            val key = base.absolutePath
            return synchronized(lock) {
                instances.remove(key)?.cancel()
                val atomic = AtomicFile(base)
                atomic.delete()
                base.durableCopy() == null
            }
        }

        fun pruneAll(context: Context, now: () -> Long = System::currentTimeMillis) {
            val dir = context.applicationContext.noBackupFilesDir ?: return
            val bases = synchronized(lock) {
                dir.listFiles().orEmpty()
                    .map { it.name.removeSuffix(".bak") }
                    .filter { it.startsWith(PREFIX) }
                    .distinct()
                    .map { File(dir, it) }
            }
            for (base in bases) {
                runCatching {
                    synchronized(lock) {
                        val existing = instances[base.absolutePath]
                        if (existing != null) existing.prune()
                        else DiagnosticStorage(AtomicFile(base), now).prune()
                    }
                }
            }
        }

        fun setActiveOwner(owner: String?) {
            activeOwner = owner?.takeIf { it.isNotBlank() }
        }

        fun installCrashHandler(app: Application) {
            if (!crashHandlerInstalled.compareAndSet(false, true)) return
            val context = app.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val owner = activeOwner
                if (owner != null) {
                    runCatching { forDriver(context, owner).record(DiagnosticKind.Crash) }
                }
                previous?.uncaughtException(thread, throwable)
            }
        }

        private val exportLock = Any()

        fun writeExport(context: Context, uri: Uri, bytes: ByteArray) = synchronized(exportLock) {
            val resolver = context.applicationContext.contentResolver
            try {
                val stream = try {
                    resolver.openOutputStream(uri, "wt")
                } catch (_: IllegalArgumentException) {
                    resolver.openOutputStream(uri, "w")
                } ?: throw IOException("Export destination unavailable")
                stream.use { out ->
                    out.write(bytes)
                    out.flush()
                }
            } catch (error: Exception) {
                deleteExport(context, uri)
                throw when (error) {
                    is IOException, is SecurityException -> error
                    else -> IOException(error)
                }
            }
        }

        fun deleteExport(context: Context, uri: Uri): Boolean = synchronized(exportLock) {
            val resolver = context.applicationContext.contentResolver
            if (DocumentsContract.isDocumentUri(context, uri)) {
                val deletedDoc = runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
                if (deletedDoc) return true
            }
            return runCatching { resolver.delete(uri, null, null) > 0 }.getOrDefault(false)
        }

        internal fun resetCrashHandlerForTest(previous: Thread.UncaughtExceptionHandler?) {
            crashHandlerInstalled.set(false)
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }

        internal fun resetForTest() {
            synchronized(lock) {
                instances.values.forEach { it.cancel() }
                instances.clear()
                activeOwner = null
            }
        }
    }
}
