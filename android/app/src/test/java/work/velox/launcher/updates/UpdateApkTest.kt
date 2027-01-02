package work.velox.launcher.updates

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val machines = mapOf("armeabi-v7a" to 40, "arm64-v8a" to 183, "x86" to 3, "x86_64" to 62)
private val libraries = listOf("filament-jni", "gltfio-jni", "maplibre", "valhalla-wrapper",
    "androidx.graphics.path", "datastore_shared_counter", "jnidispatch", "vosk")

private fun header(abi: String) = ByteBuffer.allocate(64)
    .putInt(0x7f454c46).put(if (abi.contains("64")) 2 else 1).put(1).put(1)
    .order(ByteOrder.LITTLE_ENDIAN).putShort(16, 3).putShort(18, machines.getValue(abi).toShort()).array()

internal fun TemporaryFolder.nativeApk(
    abis: Set<String> = machines.keys,
    stored: Boolean = false,
    dex: ByteArray = byteArrayOf(),
    entry: (String, String) -> ByteArray? = { abi, _ -> header(abi) }
): File = newFile().also { file ->
    ZipOutputStream(file.outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("classes.dex"))
        zip.write(dex)
        for (abi in abis) for (name in libraries) {
            val bytes = entry(abi, name) ?: continue
            val library = ZipEntry("lib/$abi/lib$name.so")
            if (stored) {
                library.method = ZipEntry.STORED
                library.size = bytes.size.toLong()
                library.crc = CRC32().apply { update(bytes) }.value
            }
            zip.putNextEntry(library)
            zip.write(bytes)
        }
    }
}

class UpdateApkTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun eachAndroidProcessStaysOnItsInstalledUpdatePath() {
        val primary = temp.nativeApk()
        val companion = temp.nativeApk(setOf("x86_64"), stored = true)
        for ((abi, dir) in mapOf("armeabi-v7a" to "arm", "arm64-v8a" to "arm64", "x86" to "x86", "x86_64" to "x86_64")) {
            for (preview in listOf(false, true)) {
                val bits = abi.contains("64")
                assertEquals(abi, UpdateApk.Primary, installedUpdateApk(primary, "/lib/$dir", arrayOf(abi), bits, preview))
                assertNull(installedUpdateApk(primary, "/lib/$dir", arrayOf(abi), !bits, preview))
            }
        }
        val translated = arrayOf("arm64-v8a", "x86_64")
        assertEquals(UpdateApk.Emulator, installedUpdateApk(companion, "/lib/x86_64", translated, true, true))
        assertNull(installedUpdateApk(companion, "/lib/arm64", translated, true, true))
        assertNull(installedUpdateApk(companion, "/lib/x86_64", translated, true, false))
        assertNull(installedUpdateApk(primary, "/lib/arm64", arrayOf("x86_64"), true, true))
        assertEquals(UpdateApk.Primary, installedUpdateApk(primary, null, arrayOf("x86_64", "x86"), false, true))
        assertNull(installedUpdateApk(primary, null, arrayOf("riscv64"), true, false))
        assertEquals(UpdateApk.Primary, installedUpdateApk(temp.nativeApk(setOf("arm64-v8a")), "/lib/arm64", translated, true, true))
    }

    @Test fun extractionAndPackageTypeMustMatchTheLibraries() {
        val primary = temp.nativeApk()
        val emulator = temp.nativeApk(setOf("x86_64"))
        assertTrue(UpdateApk.Primary.accepts(primary, extract = true))
        assertFalse(UpdateApk.Primary.accepts(primary, extract = false))
        assertFalse(UpdateApk.Primary.accepts(temp.nativeApk(stored = true), extract = true))
        assertFalse(UpdateApk.Emulator.accepts(primary, extract = true))
        assertTrue(UpdateApk.Emulator.accepts(emulator, extract = true))
        assertFalse(UpdateApk.Emulator.accepts(emulator, extract = false))
        assertTrue(UpdateApk.Emulator.accepts(temp.nativeApk(setOf("x86_64"), stored = true), extract = false))
        assertFalse(UpdateApk.Primary.accepts(emulator, extract = true))
        assertFalse(UpdateApk.Primary.accepts(temp.nativeApk(setOf("arm64-v8a")), extract = true))
    }

    @Test fun armv7HardFloatIsIncompatibleEvenInsideAnOtherwiseCompleteUniversalApk() {
        fun withFlags(flags: Int) = temp.nativeApk { abi, name ->
            header(abi).also {
                if (abi == "armeabi-v7a" && name == "vosk")
                    ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(36, flags)
            }
        }
        for (flags in listOf(0x05000400, 0x05000600)) {
            val bad = withFlags(flags)
            assertFalse(UpdateApk.Primary.accepts(bad, extract = true))
            assertNull(installedUpdateApk(bad, "/lib/arm", arrayOf("armeabi-v7a"), false, true))
        }
        assertTrue(UpdateApk.Primary.accepts(withFlags(0x05000200), extract = true))
    }

    @Test fun damagedMissingAndMislabeledLibrariesNeverQualify() {
        assertFalse(UpdateApk.Primary.accepts(temp.newFile(), extract = true))
        assertFalse(UpdateApk.Primary.accepts(temp.nativeApk(emptySet()), extract = true))
        assertFalse(UpdateApk.Primary.accepts(temp.nativeApk(machines.keys - "x86"), extract = true))
        for (missing in libraries) {
            val partial = temp.nativeApk { abi, name ->
                if (abi == "armeabi-v7a" && name == missing) null else header(abi)
            }
            assertFalse(missing, UpdateApk.Primary.accepts(partial, extract = true))
        }
        for (wrong in listOf(ByteArray(0), ByteArray(64), header("x86"), header("arm64-v8a"))) {
            val swapped = temp.nativeApk { abi, _ -> if (abi == "x86_64") wrong else header(abi) }
            assertFalse(UpdateApk.Primary.accepts(swapped, extract = true))
        }
    }
}
