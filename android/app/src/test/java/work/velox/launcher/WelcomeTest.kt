package work.velox.launcher

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences as Stored
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WelcomeTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun neverInterruptsDrivingOrReplaysAnInterruptedIntroduction() {
        val setup = Welcome()
        setup.loaded(true)
        for (page in Page.entries - setOf(Page.Settings, Page.Welcome)) {
            assertEquals(page, setup.destination(page, authorized = true))
        }
        assertEquals(Page.Settings, setup.destination(Page.Settings, authorized = false))
        assertEquals(Page.Drive, setup.destination(Page.Welcome, authorized = false))
        assertEquals(Page.Welcome, setup.destination(Page.Settings, authorized = true))
        assertTrue(Page.Welcome.mustReturnToDrive(stationary = false, audioBusy = false))
        assertTrue(Page.Welcome.mustReturnToDrive(stationary = true, audioBusy = true))
        assertEquals(Page.Settings, setup.destination(Page.Settings, authorized = true))
        assertEquals(Page.Welcome, setup.destination(Page.Welcome, authorized = true))
    }

    @Test fun slowStorageNeverBlocksOrOverridesAnExplicitVisit() {
        val setup = Welcome()
        assertEquals(Page.Settings, setup.destination(Page.Settings, authorized = true))
        assertEquals(Page.Welcome, setup.destination(Page.Welcome, authorized = true))
        setup.loaded(true)
        assertEquals(Page.Settings, setup.destination(Page.Settings, authorized = true))
        val dismissed = Welcome()
        dismissed.loaded(false)
        assertEquals(Page.Settings, dismissed.destination(Page.Settings, authorized = true))
        assertEquals(Page.Welcome, dismissed.destination(Page.Welcome, authorized = true))
    }

    @Test fun unavailableStorageKeepsSettingsReachable() = runBlocking {
        val broken = object : DataStore<Stored> {
            override val data: Flow<Stored> = flow { throw IOException("offline") }
            override suspend fun updateData(transform: suspend (t: Stored) -> Stored): Stored =
                throw IOException("offline")
        }
        val prefs = Preferences(broken)
        assertFalse(prefs.needsWelcome())
        assertFalse(prefs.dismissWelcome())
    }

    @Test fun dismissalStaysLocalToTheDriverAndSurvivesLayoutChanges() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { files.root.resolve("$name.preferences_pb") }
        try {
            val first = store("driver")
            val prefs = Preferences(first)
            assertTrue(prefs.needsWelcome())
            assertTrue(prefs.dismissWelcome())
            prefs.save { it.copy(miles = true) }
            assertFalse(Preferences(first).needsWelcome())
            assertTrue(Preferences(store("next")).needsWelcome())
        } finally { job.cancelAndJoin() }
    }
}
