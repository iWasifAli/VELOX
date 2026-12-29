package work.velox.launcher

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreferencesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun rapidEditsApplyToTheLatestStoredLayout() = runBlocking {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            temp.root.resolve("cockpit.preferences_pb")
        }
        val prefs = Preferences(store)
        try {
            // No UI collector can deliver an updated snapshot between taps.
            listOf<(Layout) -> Layout>(
                { it.copy(rightDriver = true) },
                { it.copy(miles = true) },
                { it.copy(navigator = "maps/Main") },
                { it.pin("a", true) },
                { it.pin("b", true) },
                { it.move(Dock.Voice, 1) },
                { it.move(Dock.Voice, 1) }
            ).map { edit -> launch { prefs.save(edit) } }.forEach { it.join() }
            val saved = prefs.layouts.first()
            assertTrue(saved.rightDriver)
            assertTrue(saved.miles)
            assertEquals("maps/Main", saved.navigator)
            prefs.save { it.copy(navigator = null) }
            assertNull(prefs.layouts.first().navigator)
            assertEquals(setOf("a", "b"), saved.pins.toSet())
            assertEquals(Dock.Voice, saved.order[2])
        } finally {
            job.cancelAndJoin()
        }
    }
}
