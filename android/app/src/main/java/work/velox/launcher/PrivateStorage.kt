package work.velox.launcher

import java.io.File

// AtomicFile.openRead restores the backup before using the base on Android 9–10.
// Preflight the very same candidate, including a missing base or a partial rewrite.
internal fun File.durableCopy(): File? {
    val backup = resolveSibling("$name.bak")
    return when {
        backup.exists() -> backup
        exists() -> this
        else -> null
    }
}
