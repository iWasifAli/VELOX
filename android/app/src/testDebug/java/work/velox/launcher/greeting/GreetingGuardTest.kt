package work.velox.launcher.greeting

import android.app.KeyguardManager
import android.media.AudioManager
import android.os.Looper
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class GreetingGuardTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(AudioManager::class.java)!!
    private val personal = GreetingChoice(true, "Sam")

    @Test fun mutedOrActiveMusicStayUntouched() {
        val p = GreetingPlayer(app)
        var result: GreetingResult? = null
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        p.start(personal, { true }) { result = it }
        assertFalse(p.active)
        assertEquals(GreetingResult.Busy, result)
        assertEquals(0, manager.getStreamVolume(AudioManager.STREAM_MUSIC))
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 4, 0)
        shadowOf(manager).setIsMusicActive(true)
        result = null
        p.start(personal, { true }) { result = it }
        assertFalse(p.active)
        assertEquals(GreetingResult.Busy, result)
        assertEquals(4, manager.getStreamVolume(AudioManager.STREAM_MUSIC))
        p.close()
    }

    @Test fun keyguardAndIdentityGatePrecedeAnyPlayback() {
        val p = GreetingPlayer(app)
        val results = mutableListOf<GreetingResult>()
        p.start(personal, { false }) { results.add(it) }
        shadowOf(app.getSystemService(KeyguardManager::class.java)!!).setIsDeviceLocked(true)
        p.start(personal, { true }) { results.add(it) }
        p.start(personal.copy(enabled = false), { true }) { results.add(it) }
        assertEquals(List(3) { GreetingResult.Interrupted }, results)
        assertFalse(p.active)
        p.close()
    }

    @Test fun stopDuringInitializationDisposesTheAttemptAndDoesNotEmitALine() {
        val p = GreetingPlayer(app)
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 4, 0)
        val results = mutableListOf<GreetingResult>()
        val lines = mutableListOf<Int>()
        p.start(personal, { true }, onSpoken = { lines.add(it) }) { results.add(it) }
        assertTrue(p.active)
        p.stop()
        p.close()
        assertFalse(p.active)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(18))
        assertTrue(lines.isEmpty())
        assertEquals(listOf(GreetingResult.Interrupted), results)
    }
}
