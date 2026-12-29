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

    @Test fun setupNeverInterceptsSettingsOrExposesARestrictedProfile() {
        val setup = Welcome()
        assertFalse(setup.visible)
        setup.loaded(true)
        assertTrue(setup.visible)
        for (page in Page.entries) {
            assertEquals(page, setup.destination(page, authorized = true))
            assertEquals(if (page == Page.Welcome) Page.Drive else page,
                setup.destination(page, authorized = false))
        }
        setup.dismiss()
        assertFalse(setup.visible)
        assertEquals(Page.Welcome, setup.destination(Page.Welcome, authorized = true))
    }

    @Test fun lateStorageCannotReintroduceADismissedInvitation() {
        val setup = Welcome()
        setup.dismiss()
        setup.loaded(true)
        assertFalse(setup.visible)
        val previous = Welcome()
        previous.loaded(false)
        assertFalse(previous.visible)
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
