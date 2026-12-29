package work.velox.launcher.media

import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.calls.AudioHint
import work.velox.launcher.calls.PhoneState

class CallRecoveryTest {
    private val idle = PhoneState(observed = true)
    private val ringing = PhoneState(AudioHint.Ringtone, managed = true, observed = true)
    private val call = PhoneState(AudioHint.Call, managed = true, observed = true)
    private val track = LocalSound("driver", "song", 2, 37, 4)
    private val guard = CallRecovery()

    private fun sample(
        at: Long, phone: PhoneState, playing: Boolean = false, requested: Boolean = playing,
        sound: LocalSound? = track, quiet: Boolean = true
    ) = guard.sample(phone, sound, playing, requested, quiet, at)

    private fun interrupt() {
        assertEquals(RecoveryAction.None, sample(0, idle, true))
        assertEquals(RecoveryAction.Pause, sample(250, ringing, true))
        assertEquals(RecoveryAction.None, sample(500, call))
        assertTrue(guard.blocked)
        assertTrue(guard.automaticPending)
    }

    @Test fun simultaneousCallAndGuidanceWaitForOneQuietIntervalAndRestoreOnce() {
        interrupt()
        assertEquals(RecoveryAction.None, sample(750, idle, quiet = false))
        assertEquals(RecoveryAction.None, sample(1500, idle, quiet = false))
        assertEquals(RecoveryAction.None, sample(1750, idle))
        assertEquals(RecoveryAction.None, sample(2250, call))
        assertEquals(RecoveryAction.None, sample(2500, idle))
        assertEquals(RecoveryAction.None, sample(3499, idle))
        assertEquals(RecoveryAction.Resume, sample(3500, idle))
        assertFalse(guard.blocked)
        assertEquals(RecoveryAction.None, sample(5000, idle))
    }

    @Test fun manualPauseWhenAlreadyPausedCannotBeReplayedAfterHangup() {
        interrupt()
        guard.discard()
        assertEquals(RecoveryAction.None, sample(750, call))
        assertEquals(RecoveryAction.None, sample(1000, idle))
        assertEquals(RecoveryAction.None, sample(2000, idle))
    }

    @Test fun consentGuestForegroundAndSourceChangesAreIrrevocable() {
        for (other in listOf(null, track.copy(owner = "next"), track.copy(id = "other"),
            track.copy(index = 1), track.copy(session = 15), track.copy(output = 18))) {
            interrupt()
            sample(750, call, sound = other)
            sample(1000, idle)
            assertEquals(RecoveryAction.None, sample(2000, idle))
        }
    }

    @Test fun anUnverifiableOutputOnlyOffersManualPlayWhileQuietAndNeverResumes() {
        val manual = track.copy(output = null)
        sample(0, idle, true, sound = manual)
        assertEquals(RecoveryAction.Pause, sample(250, call, true, sound = manual))
        assertTrue(guard.watching)
        assertFalse(guard.automaticPending)
        assertEquals(RecoveryAction.None, sample(500, idle, sound = manual, quiet = false))
        assertEquals(RecoveryAction.None, sample(750, idle, sound = manual))
        assertEquals(RecoveryAction.None, sample(1749, idle, sound = manual))
        assertEquals(RecoveryAction.OfferPlay, sample(1750, idle, sound = manual))
        assertEquals(RecoveryAction.OfferPlay, sample(3500, idle, sound = manual))
        assertEquals(RecoveryAction.None, sample(5500, idle, sound = manual))
        assertFalse(guard.watching)
    }

    @Test fun aManualCueCannotSurviveCancellationOrBecomeAnAutomaticReturn() {
        val manual = track.copy(output = null)
        for (next in listOf(null, manual.copy(owner = "other"), manual.copy(session = 41), track, manual)) {
            sample(0, idle, true, sound = manual)
            sample(250, call, true, sound = manual)
            sample(500, idle, sound = manual)
            assertEquals(RecoveryAction.OfferPlay, sample(1500, idle, sound = manual))
            if (next == manual) guard.discard()
            assertEquals(RecoveryAction.None, sample(1750, idle, sound = next))
            assertFalse(guard.watching)
        }
        assertEquals("Check output · Tap Play", MusicState(local = true, offerPlay = true).playback)
        assertEquals("Playing", MusicState(local = true, playing = true, offerPlay = true).playback)
        assertEquals("Paused", MusicState(offerPlay = true).playback)
    }

    @Test fun audioHintsAndUnknownStatusNeverAuthorizeResumption() {
        for (unknown in listOf(PhoneState(), PhoneState(AudioHint.Call), PhoneState(AudioHint.Unavailable),
            PhoneState(AudioHint.Communication, observed = true))) {
            interrupt()
            sample(750, unknown)
            sample(1000, idle)
            assertEquals(RecoveryAction.None, sample(2000, idle))
        }
        sample(0, idle, true)
        assertEquals(RecoveryAction.Pause, sample(250, PhoneState(AudioHint.Call), true))
        sample(500, call)
        sample(750, idle)
        assertEquals(RecoveryAction.None, sample(1750, idle))
    }

    @Test fun preexistingPauseOrSuppressionDoesNotBecomePlayIntent() {
        for (requested in listOf(false, true)) {
            sample(0, idle, playing = false, requested = requested)
            val action = sample(250, call, playing = false, requested = requested)
            assertEquals(if (requested) RecoveryAction.Pause else RecoveryAction.None, action)
            sample(500, idle)
            assertEquals(RecoveryAction.None, sample(1500, idle))
        }
    }

    @Test fun focusReturnOrManualPlayDuringCallIsSuppressed() {
        interrupt()
        assertEquals(RecoveryAction.Pause, sample(750, call, true))
        sample(900, idle)
        assertEquals(RecoveryAction.None, sample(1900, idle))
    }

    @Test fun gapsBlockedOutputAndLongDeferralsDoNotPlayLater() {
        interrupt()
        sample(3000, idle)
        assertEquals(RecoveryAction.None, sample(4000, idle))
        interrupt()
        for (time in 1000L..7000L step 500) sample(time, idle, quiet = false)
        sample(7500, idle)
        assertEquals(RecoveryAction.None, sample(8500, idle))
        sample(9000, idle, true, sound = null)
        assertEquals(RecoveryAction.Pause, sample(9500, call, true))
        sample(10000, idle)
        assertEquals(RecoveryAction.None, sample(11000, idle))
    }
}
