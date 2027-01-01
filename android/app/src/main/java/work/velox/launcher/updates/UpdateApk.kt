package work.velox.launcher.updates

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

// ELF class and e_machine must match the library's ABI directory.
private enum class Cpu(val abi: String, val directory: String, val wide: Boolean, val machine: Int) {
    Arm("armeabi-v7a", "arm", false, 40),
    Arm64("arm64-v8a", "arm64", true, 183),
    X86("x86", "x86", false, 3),
    X86_64("x86_64", "x86_64", true, 62);

    fun matches(header: ByteArray) = header[0] == 0x7f.toByte() &&
        header[1] == 'E'.code.toByte() && header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
        header[4].toInt() == (if (wide) 2 else 1) && header[5].toInt() == 1 && header[6].toInt() == 1 &&
        header[16].toInt() == 3 && header[17].toInt() == 0 && // ET_DYN, little-endian
        header[18] == machine.toByte() && header[19].toInt() == 0 &&
        // Android's armeabi-v7a uses softfp. EF_ARM_ABI_FLOAT_HARD (0x400)
        // is bit 2 of the second byte of the little-endian ELF32 e_flags at 36.
        (this != Arm || header[37].toInt() and 0x04 == 0)
}

private val libraries = setOf(
    "libfilament-jni.so", "libgltfio-jni.so", "libmaplibre.so", "libvalhalla-wrapper.so",
    "libandroidx.graphics.path.so", "libdatastore_shared_counter.so", "libjnidispatch.so", "libvosk.so"
)

// Bound expansion and read only short headers, including on 32-bit processes.
private fun File.nativeCpus(compressed: Boolean = false, extract: Boolean = true): Set<Cpu>? = try {
    ZipFile(this).use { archive ->
        val found = mutableMapOf<Cpu, MutableSet<String>>()
        val header = ByteArray(40)
        var remaining = 512L * 1024 * 1024
        for (entry in archive.entries()) {
            if (!entry.name.startsWith("lib/")) continue
            val parts = entry.name.split('/')
            if (parts.size != 3 || parts[2] !in libraries || entry.size !in 64L..remaining) return@use null
            if (compressed && entry.method != ZipEntry.DEFLATED) return@use null
            if (!extract && entry.method != ZipEntry.STORED) return@use null
            remaining -= entry.size
            val cpu = Cpu.entries.find { it.abi == parts[1] } ?: return@use null
            if (!found.getOrPut(cpu) { mutableSetOf() }.add(parts[2])) return@use null
            DataInputStream(archive.getInputStream(entry)).use { it.readFully(header) }
            if (!cpu.matches(header)) return@use null
        }
        found.keys.takeIf { found.isNotEmpty() && found.values.all { names -> names == libraries } }
    }
} catch (_: IOException) {
    null
}

internal enum class UpdateApk(val apkFileName: String) {
    Primary("velox-preview.apk"),
    Emulator("velox-preview-x86_64.apk");

    fun accepts(file: File, extract: Boolean): Boolean =
        file.nativeCpus(compressed = this == Primary, extract = extract) == when (this) {
            Primary -> Cpu.entries.toSet()
            Emulator -> setOf(Cpu.X86_64)
        }
}

internal fun installedUpdateApk(
    source: File, nativeLibraryDir: String?, supportedAbis: Array<String>, is64Bit: Boolean, preview: Boolean
): UpdateApk? {
    // A translated host can advertise several ABIs. Keep universal x86_64 off the companion feed.
    val cpus = source.nativeCpus() ?: return null
    val dir = nativeLibraryDir?.trimEnd('/')?.substringAfterLast('/')
    val running = Cpu.entries.find { it.directory == dir || it.abi == dir }
    val possible = cpus.filter { it.abi in supportedAbis && it.wide == is64Bit }
    if (possible.isEmpty() || (running != null && running !in possible)) return null
    return when (cpus) {
        Cpu.entries.toSet(), setOf(Cpu.Arm64) -> UpdateApk.Primary
        setOf(Cpu.X86_64) -> if (preview) UpdateApk.Emulator else null
        else -> null
    }
}
