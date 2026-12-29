package work.velox.launcher.audio

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.Page

class SoundTest {
    private val bass = 60_000
    private val treble = 14_000_000
    private val flat = mapOf(bass to 0, treble to 0)
    private val first = SoundPreset("Dawn", flat + (bass to 150))

    private inner class FakeBands(initial: EffectState = EffectState(false, flat)) : LocalBands {
        override val range = -1200..1200
        var current = initial
        var writes = 0
        var released = false
        var corruptNext = false
        var failWrite = false
        override fun read() = current
        override fun write(settings: EffectState) {
            writes++
            check(!failWrite)
            current = if (corruptNext) settings.copy(levels = flat) else settings
            corruptNext = false
        }
        override fun release() { released = true }
    }

    @Test fun zeroOrMissingLocalSessionCanNeverAffectTheGlobalMix() {
        assertNull(localSessionId(0, true))
        assertNull(localSessionId(-1, true))
        assertNull(localSessionId(32, false))
        assertEquals(32, localSessionId(32, true))
    }

    @Test fun savedPresetRetainsFrequenciesAndStableIdAfterRename() {
        val presets = listOf(first).replace(first.copy(name = "  Night  "))
        val restored = decodePresets(presets.encode())
        assertEquals(listOf(first.copy(name = "Night")), restored)
        assertEquals(emptyList<SoundPreset>(), decodePresets(emptyList<SoundPreset>().encode()))
        for (name in listOf(" ", "nIGht", "A\nB", "x".repeat(49))) {
            assertThrows(IllegalArgumentException::class.java) { restored.replace(SoundPreset(name, flat)) }
        }
        assertThrows(IllegalArgumentException::class.java) { restored.replace(SoundPreset("Bad", emptyMap())) }
        assertThrows(IllegalArgumentException::class.java) { restored.replace(SoundPreset("Bad", mapOf(0 to 0))) }
    }

    @Test fun previewAlwaysReturnsToLastConfirmedSettings() {
        val device = FakeBands()
        val session = ListeningSession(device)
        session.apply(first.levels, preview = false)
        session.apply(mapOf(treble to 300), preview = true)
        assertEquals(EffectState(true, mapOf(bass to 150, treble to 300)), device.read())
        session.apply(mapOf(bass to -300), preview = true)
        assertEquals(EffectState(true, mapOf(bass to -300, treble to 0)), device.read())
        assertTrue(session.previewing)
        session.cancel()
        assertEquals(EffectState(true, first.levels), device.read())
        assertFalse(session.previewing)
        session.release()
        assertEquals(EffectState(false, flat), device.read())
        assertTrue(device.released)
    }

    @Test fun neverEnableStaleGainsOrForceUnknownControls() {
        val original = EffectState(false, flat + (treble to 1000))
        val device = FakeBands(original)
        val session = ListeningSession(device)
        val result = session.apply(mapOf(bass to -100, treble to 1250, 120_000 to 150), preview = true)
        assertEquals(Applied(1, 2), result)
        assertEquals(flat, session.baseline)
        assertEquals(EffectState(true, mapOf(bass to -100, treble to 0)), device.read())
        session.cancel()
        assertEquals(original, device.read())
        assertEquals(Applied(0, 1), session.apply(mapOf(1_000_000 to 200), preview = false))
        assertEquals(2, device.writes)
    }

    @Test fun incorrectReadbackRestoresPreviousSettings() {
        val device = FakeBands()
        val session = ListeningSession(device)
        session.apply(first.levels, preview = false)
        device.corruptNext = true
        assertThrows(IllegalStateException::class.java) { session.apply(mapOf(bass to 400), preview = true) }
        assertEquals(EffectState(true, first.levels), device.read())
        assertFalse(session.previewing)
    }

    @Test fun lossOfControlStillReleasesEffect() {
        val device = FakeBands()
        val session = ListeningSession(device)
        session.apply(first.levels, preview = true)
        device.failWrite = true
        assertThrows(IllegalStateException::class.java) { session.release() }
        assertTrue(device.released)
    }

    @Test fun leaveExistingEffectsUntouched() {
        val device = FakeBands(EffectState(true, first.levels))
        assertThrows(IllegalArgumentException::class.java) { ListeningSession(device) }
        assertEquals(0, device.writes)
    }

    @Test fun lostParkedEvidenceAndCallsDismissSoundEditor() {
        assertFalse(Page.Sound.mustReturnToDrive(stationary = true, audioBusy = false))
        assertTrue(Page.Sound.mustReturnToDrive(stationary = false, audioBusy = false))
        assertTrue(Page.Sound.mustReturnToDrive(stationary = true, audioBusy = true))
    }
}
