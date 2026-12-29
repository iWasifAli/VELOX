package work.velox.launcher.voice

import android.Manifest
import android.content.Intent
import android.media.AudioManager
import android.telephony.TelephonyManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30])
class WakeInterruptionsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val call get() = Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED)

    @Test fun phoneEventsAndScreenOffStopOnlyTheOriginalSession() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)
        val before = shadowOf(app).getReceiversForIntent(call)
        var stops = 0
        val first = app.watchWakeInterruptions(audio) { stops++ }
        val listener = (shadowOf(app).getReceiversForIntent(call) - before.toSet()).single()
        listener.onReceive(app, Intent(Intent.ACTION_SCREEN_ON))
        assertEquals(0, stops)
        listener.onReceive(app, call)
        listener.onReceive(app, call)
        assertEquals(1, stops)
        first()
        val next = app.watchWakeInterruptions(audio) { stops++ }
        listener.onReceive(app, call)
        assertEquals(1, stops)
        val current = (shadowOf(app).getReceiversForIntent(call) - before.toSet()).single()
        current.onReceive(app, Intent(Intent.ACTION_SCREEN_OFF))
        assertEquals(2, stops)
        next()
        assertEquals(before, shadowOf(app).getReceiversForIntent(call))
    }

    @Test fun missingPhoneAccessAndCancellationLeaveNoLiveListener() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_PHONE_STATE)
        val before = shadowOf(app).getReceiversForIntent(call)
        assertThrows(IllegalStateException::class.java) { app.watchWakeInterruptions(audio) {} }
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)
        val cancel = app.watchWakeInterruptions(audio) { fail("Cancelled watcher") }
        val stale = (shadowOf(app).getReceiversForIntent(call) - before.toSet()).single()
        cancel()
        cancel()
        stale.onReceive(app, call)
        assertEquals(before, shadowOf(app).getReceiversForIntent(call))
    }
}
