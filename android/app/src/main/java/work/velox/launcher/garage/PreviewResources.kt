package work.velox.launcher.garage

// A lost EGL context can also make individual destructors fail. Keep draining
// on the render thread, including the engine and Android-owned resources.
internal inline fun releasePreviewPart(release: () -> Unit) {
    try { release() }
    catch (_: RuntimeException) { }
    catch (_: LinkageError) { }
    catch (_: OutOfMemoryError) { }
}

internal class PreviewResources {
    private val releases = ArrayDeque<() -> Unit>(24)

    fun defer(release: () -> Unit) { releases.addLast(release) }

    fun <T> own(value: T, release: (T) -> Unit): T {
        defer { release(value) }
        return value
    }

    fun close() {
        while (releases.isNotEmpty()) releasePreviewPart(releases.removeLast())
    }
}

// Retain a new session only once its constructor and model load both finish.
internal inline fun <T> preparePreview(build: (PreviewResources) -> T): T {
    val resources = PreviewResources()
    var complete = false
    try {
        val result = build(resources)
        complete = true
        return result
    } finally {
        if (!complete) resources.close()
    }
}
