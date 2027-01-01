package work.velox.launcher

import android.os.Looper
import android.view.View
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
@LooperMode(LooperMode.Mode.PAUSED)
class HomeStartupTest {
    @Test fun focusedGuestDockCountsBeforeSetupButNeverWhileLockedPausedOrOnAnotherPage() {
        val guest = Screen(unlocked = true)
        val resumed = Lifecycle.State.RESUMED
        assertTrue(guest.homeReady(true, resumed))
        assertFalse(guest.homeReady(false, resumed))
        assertFalse(guest.homeReady(true, Lifecycle.State.STARTED))
        assertFalse(guest.copy(unlocked = false).homeReady(true, resumed))
        assertFalse(guest.copy(page = Page.Settings).homeReady(true, resumed))
        assertFalse(guest.copy(page = Page.Location).homeReady(true, resumed))
    }

    @Test fun startupWorkRunsOnMainOnceAfterAnActualDrawWithoutWaitingForHome() {
        val view = View(RuntimeEnvironment.getApplication())
        val main = Looper.getMainLooper()
        val calls = mutableListOf<Looper?>()
        view.afterFirstDraw { calls.add(Looper.myLooper()) }
        view.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(main).idle()
        assertTrue(calls.isEmpty())
        repeat(2) { view.viewTreeObserver.dispatchOnDraw() }
        assertTrue(calls.isEmpty())
        shadowOf(main).idle()
        assertEquals(listOf(main), calls)
        view.viewTreeObserver.dispatchOnDraw()
        shadowOf(main).idle()
        assertEquals(listOf(main), calls)
    }
}
