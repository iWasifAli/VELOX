package work.velox.launcher

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import work.velox.launcher.profile.DriverHost
import work.velox.launcher.profile.driverPreferences

// The provisional Guest always uses Modern. Wait for a saved driver's actual
// header, since the model can change before Compose replaces the Guest tree.
internal fun AndroidComposeTestRule<*, MainActivity>.showSavedDesign(): DriverHost {
    val app = activity.applicationContext
    runBlocking { Preferences(app, "local").save { it.copy(theme = Theme.Clean) } }
    val host = runOnIdle { ViewModelProvider(activity)[DriverHost::class.java] }
    val header = onNode(hasText(Theme.Clean.name) and hasClickAction())
    waitUntil(10_000) {
        header.isDisplayed() && !host.busy && host.cockpit.owner == "local"
    }
    return host
}

// DriverStore caches DataStores for the life of the process. Keep real saves
// within a journey, then give the next activity the same fresh driver.
internal class IsolatedDriverPreferences : ExternalResource() {
    private fun reset() {
        val app = RuntimeEnvironment.getApplication()
        runBlocking { app.driverPreferences("local").updateData { emptyPreferences() } }
    }

    override fun before() = reset()
    override fun after() = reset()
}
