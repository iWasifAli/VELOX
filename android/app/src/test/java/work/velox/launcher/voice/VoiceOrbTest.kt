package work.velox.launcher.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceOrbTest {
    @Test fun onlyAnActiveTurnInAnAvailableCockpitHasAnOrb() {
        fun phase(mic: Boolean = false, waiting: Boolean = false, thinking: Boolean = false,
                  reply: Boolean = false, safe: Boolean = true) =
            voicePhase(safe, mic, waiting, thinking, reply)
        assertNull(phase())
        assertNull(phase(mic = true, waiting = true))
        assertNull(phase(mic = true, safe = false))
        assertNull(phase(reply = true, safe = false))
        assertEquals(VoicePhase.Listening, phase(mic = true))
        assertEquals(VoicePhase.Thinking, phase(thinking = true))
        assertEquals(VoicePhase.Replying, phase(reply = true))
    }

    @Test fun textProcessingAndRepliesCannotReuseTheLastMicPeak() {
        val mic = VoicePulse()
        val speech = VoicePulse()
        assertSame(mic, VoicePhase.Listening.source(mic, null))
        assertNull(VoicePhase.Thinking.source(mic, speech))
        assertNull(VoicePhase.Replying.source(mic, null))
        assertSame(speech, VoicePhase.Replying.source(mic, speech))
    }

    @Test fun samplesAreClampedAndDieAwayAfterTheLastCallback() {
        val pulse = VoicePulse()
        pulse.sample(2f, 1L)
        assertEquals(1f, pulse.level(1L))
        pulse.sample(Float.NaN, 2L)
        assertEquals(.5f, pulse.level(210_000_001L), .001f)
        assertEquals(0f, pulse.level(320_000_002L))
        pulse.sample(-9f, 330_000_001L)
        assertEquals(0f, pulse.level(330_000_001L))
    }

    @Test fun offlineLevelUsesOnlyTheReadSamplesAndHandlesFullScalePower() {
        val meter = VoicePulse()
        val samples = ShortArray(1280) { if (it < 640) 0 else Short.MIN_VALUE }
        meter.pcm(samples, 640)
        assertEquals(0f, meter.level())
        meter.pcm(samples, samples.size)
        assertTrue(meter.level() > .99f)
    }

    @Test fun fullVolumeLeavesEveryBitmapEdgeTransparentAtBothQualityLevels() {
        for (size in listOf(112, 192)) {
            val orb = LiquidMetal(size)
            repeat(16) { frame ->
                orb.render(frame * .41f, 1f, (frame % 2).toFloat())
                val pixels = orb.pixels
                for (i in 0 until size) {
                    val border = pixels[i] or pixels[pixels.lastIndex - i] or
                        pixels[size * i] or pixels[size * i + size - 1]
                    assertEquals(0, border ushr 24)
                }
                assertEquals(255, pixels[(size / 2) * size + size / 2] ushr 24)
            }
        }
    }

    @Test fun reducedMotionFreezesReflectionsButStillDistinguishesTurns() {
        val motion = OrbMotion(VoicePhase.Listening)
        val surface = LiquidMetal(112)
        fun draw(phase: VoicePhase, level: Float, animate: Boolean): IntArray {
            motion.advance(phase, level, .06f, animate)
            motion.draw(surface)
            return surface.pixels.clone()
        }
        val still = draw(VoicePhase.Listening, 0f, false)
        assertArrayEquals(still, draw(VoicePhase.Listening, 1f, false))
        val listening = draw(VoicePhase.Listening, 1f, true)
        assertFalse(still.contentEquals(listening))
        val reply = draw(VoicePhase.Replying, 1f, false)
        assertArrayEquals(reply, draw(VoicePhase.Replying, 0f, false))
        assertTrue(still.sumOf { it shr 8 and 255 } > still.sumOf { it shr 16 and 255 })
        assertTrue(reply.sumOf { it shr 16 and 255 } > reply.sumOf { it shr 8 and 255 })
        assertEquals(0, reply[0] ushr 24)
    }
}
