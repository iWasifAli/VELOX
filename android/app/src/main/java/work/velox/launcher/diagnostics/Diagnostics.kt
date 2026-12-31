package work.velox.launcher.diagnostics

import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicReference

// Producers supply a category only. No metadata, exception or message enters the history.
internal enum class DiagnosticKind { Crash, PerformanceFailure }

internal data class DiagnosticReport(val crashes: Int, val performanceFailures: Int)

// One instance per personal driver. The owner supplies bounded private storage and
// serializes storage operations off the UI thread. The time source is epoch milliseconds.
internal class Diagnostics(
    private val now: () -> Long,
    private val read: () -> String,
    private val replace: (String) -> Unit
) {
    private val pending = AtomicReference<DiagnosticReport?>()

    fun record(kind: DiagnosticKind) {
        cancel()
        retained(kind)
    }

    // Prune expired records without arming a review. Active reviews stay untouched.
    fun prune() {
        if (pending.get() == null) retained()
    }

    fun review(): DiagnosticReport {
        // Reserve by identity before any I/O. A cancellation during the read
        // must also revoke an empty report, even when the counts match.
        val loading = DiagnosticReport(0, 0)
        pending.set(loading)
        val report = counts()
        if (!pending.compareAndSet(loading, report)) throw CancellationException()
        return report
    }

    // Safe to revoke from the main thread while private storage is being read.
    fun cancel() = pending.set(null)

    // Only an explicit, one-use review can authorize the caller's chosen destination.
    // Eligibility must include current unlocked, foreground and driver state.
    fun export(report: DiagnosticReport, eligible: () -> Boolean, write: (ByteArray) -> Unit): Boolean {
        if (pending.get() !== report) return false
        try {
            if (!eligible() || counts() != report) return false
            val json = """{"schema":1,"crashes":${report.crashes},"performanceFailures":${report.performanceFailures}}"""
            if (!eligible() || !pending.compareAndSet(report, null)) return false
            write(json.encodeToByteArray())
            return true
        } finally {
            pending.compareAndSet(report, null)
        }
    }

    private fun counts(): DiagnosticReport {
        val events = retained()
        return DiagnosticReport(
            events.count { it.kind == DiagnosticKind.Crash },
            events.count { it.kind == DiagnosticKind.PerformanceFailure }
        )
    }

    private data class Event(val at: Long, val kind: DiagnosticKind)

    private fun retained(newEvent: DiagnosticKind? = null): List<Event> {
        val source = read()
        val time = now()
        val valid = mutableListOf<Event>()
        if (source.length <= MAX_BYTES) {
            for (line in source.lineSequence()) {
                val stamp = line.substringBefore('|')
                val at = stamp.toLongOrNull() ?: continue
                if (at !in 0..time || time - at >= RETENTION_MS || stamp != at.toString()) continue
                val name = line.substringAfter('|')
                val kind = DiagnosticKind.entries.singleOrNull { it.name == name } ?: continue
                valid.add(Event(at, kind))
            }
        }
        if (newEvent != null && time >= 0) valid.add(Event(time, newEvent))
        val recent = valid.sortedBy { it.at }.takeLast(MAX_EVENTS)
        val sanitized = recent.joinToString("\n") { "${it.at}|${it.kind.name}" }
        if (source != sanitized) replace(sanitized)
        return recent
    }

    companion object {
        const val MAX_BYTES = 8192
        private const val MAX_EVENTS = 128
        private const val RETENTION_MS = 14L * 24 * 60 * 60 * 1000
    }
}
