package work.velox.launcher.voice

import android.view.KeyEvent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import work.velox.launcher.Preferences

class VoiceButtonTest {
    @get:Rule val files = TemporaryFolder()
    private val key = VoiceButton()

    private fun send(
        action: Int, code: Int = KeyEvent.KEYCODE_VOICE_ASSIST, device: Int = 3, down: Long = 100,
        at: Long = down + if (action == KeyEvent.ACTION_UP) 120 else 0,
        now: Long = at, repeated: Boolean = false, cancelled: Boolean = false,
        enabled: Boolean = true, active: Boolean = false
    ) = key.handle(code, action, device, down, at, now, repeated, cancelled, enabled, active)

    @Test fun onlyOneMatchingUncancelledReleaseStartsCapture() {
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 1L, at = 10L))
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN))
        assertEquals(VoiceKeyAction.Listen, send(KeyEvent.ACTION_UP))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP))
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN, down = 500))
        assertEquals(VoiceKeyAction.Listen, send(KeyEvent.ACTION_UP, down = 500))
    }

    @Test fun unrelatedAndUnsupportedKeysStayWithAndroid() {
        for (other in listOf(KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_HOME)) {
            assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN, other))
            assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, other))
        }
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN, device = -1))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN, enabled = false))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP))
    }

    @Test fun repeatsLongPressAndStaleOrCancelledReleasesNeverActivate() {
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN, down = 50L, repeated = true))
        send(KeyEvent.ACTION_DOWN)
        repeat(100) { assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN, repeated = true)) }
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_UP))
        for (down in listOf(500L, 1000L, 3000L, 4000L)) {
            send(KeyEvent.ACTION_DOWN, down = down)
            val decision = when (down) {
                500L -> send(KeyEvent.ACTION_UP, down = down, cancelled = true)
                1000L -> send(KeyEvent.ACTION_UP, down = down, at = down + 1800)
                3000L -> send(KeyEvent.ACTION_UP, down = down, now = down + 999)
                else -> send(KeyEvent.ACTION_UP, down = down, at = down - 1)
            }
            assertNotEquals(VoiceKeyAction.Listen, decision)
        }
    }

    @Test fun focusLossInterruptionDeviceSwitchAndRevocationInvalidateThePress() {
        send(KeyEvent.ACTION_DOWN)
        key.reset(160)
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_DOWN, down = 140, now = 170))
        send(KeyEvent.ACTION_DOWN, down = 300)
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 300, device = 5))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 300))
        send(KeyEvent.ACTION_DOWN, down = 700)
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 700, enabled = false))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 700))
    }

    @Test fun pressingWhileBusyCancelsWithoutStartingAgainOrApproving() {
        assertEquals(VoiceKeyAction.Cancel, send(KeyEvent.ACTION_DOWN, active = true))
        key.disarm()
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_UP))
        send(KeyEvent.ACTION_DOWN, down = 700)
        assertNotEquals(VoiceKeyAction.Listen, send(KeyEvent.ACTION_UP, down = 700, active = true))
    }

    @Test fun cancellationAndDuplicateDownDoNotRearm() {
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN))
        key.disarm()
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_UP))
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN, down = 500))
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_DOWN, down = 500))
        assertEquals(VoiceKeyAction.Hold, send(KeyEvent.ACTION_UP, down = 500))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_MULTIPLE, down = 1000))
        assertEquals(VoiceKeyAction.Pass, send(KeyEvent.ACTION_UP, down = 1000))
    }

    @Test fun optInNeverFollowsAnotherDriverOrARearrangedDock() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { files.root.resolve("$name.preferences_pb") }
        try {
            val driver = store("driver")
            val prefs = Preferences(driver)
            assertFalse(prefs.voiceButton())
            prefs.setVoiceButton(true)
            prefs.save { it.copy(rightDriver = true) }
            assertTrue(Preferences(driver).voiceButton())
            assertFalse(Preferences(store("guest")).voiceButton())
            prefs.setVoiceButton(false)
            assertFalse(Preferences(driver).voiceButton())
        } finally { job.cancelAndJoin() }
    }
}
