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
import work.velox.launcher.greeting.GreetingChoice
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreferencesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun greetingAndLastSpokenLineAreLocalAndNeverEnableTheMicrophone() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { temp.root.resolve("$name.preferences_pb") }
        val local = store("local")
        val one = Preferences(local)
        val choice = GreetingChoice(true, "Mr. Wasif")
        try {
            assertEquals(GreetingChoice() to null, one.greeting())
            assertFalse(one.saveGreeting(choice) { false })
            assertFalse(one.saveGreeting(GreetingChoice(true)) { true })
            assertTrue(one.saveGreeting(choice) { true })
            one.rememberGreeting(2)
            one.save { it.copy(rightDriver = true) }
            assertEquals(choice to 2, Preferences(local).greeting())
            assertEquals(GreetingChoice() to null, Preferences(store("other")).greeting())
            assertFalse(one.voiceButton())
            assertNull(one.wakePhrase.first())
            assertTrue(one.saveGreeting(GreetingChoice()) { true })
            assertEquals(GreetingChoice() to 2, one.greeting())
        } finally { job.cancelAndJoin() }
    }

    @Test fun callIndicatorRequiresAnIndependentChoiceForEachDriver() = runBlocking {
        val job = SupervisorJob()
        fun driver(name: String) = Preferences(PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { temp.root.resolve("$name.preferences_pb") })
        val one = driver("first")
        val two = driver("second")
        try {
            assertFalse(one.callIndicator.first())
            one.setCallIndicator(true)
            one.save { it.copy(rightDriver = true) }
            assertTrue(one.callIndicator.first())
            assertFalse(two.callIndicator.first())
            one.setCallIndicator(false)
            assertFalse(one.callIndicator.first())
        } finally { job.cancelAndJoin() }
    }

    @Test fun aSavedWakePhraseNeverEnablesAnAudioSessionOrTransfersBetweenDrivers() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { temp.root.resolve("$name.preferences_pb") }
        val local = store("local")
        val one = Preferences(local)
        try {
            val phrase = requireNotNull(work.velox.launcher.voice.WakePhrase.custom("Hey Cultus"))
            one.setWakePhrase(phrase)
            assertEquals("hey cultus", Preferences(local).wakePhrase.first())
            assertNull(Preferences(store("other")).wakePhrase.first())
            assertFalse(one.voiceButton())
            one.setWakePhrase(null)
            assertNull(Preferences(local).wakePhrase.first())
        } finally { job.cancelAndJoin() }
    }

    @Test fun theStartupChoiceSurvivesReopeningWithoutEditingGreetingOrMotion() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { temp.root.resolve("$name.preferences_pb") }
        val driver = store("driver")
        val legacy = Preferences(driver)
        try {
            val greeting = GreetingChoice(true, "Driver")
            assertTrue(legacy.saveGreeting(greeting) { true })
            legacy.save { it.copy(theme = Theme.Clean) }
            val original = legacy.layouts.first()
            assertTrue(original.startupAnimation)
            val draft = original.appearance.copy(startupAnimation = false)
            assertFalse(draft.reset().startupAnimation)
            legacy.save(draft::applyTo)
            val reopened = Preferences(driver)
            assertEquals(original.copy(startupAnimation = false), reopened.layouts.first())
            assertEquals(greeting to null, reopened.greeting())
            assertTrue(Preferences(store("other")).layouts.first().startupAnimation)
            reopened.save { it.copy(reducedMotion = true, startupAnimation = true) }
            assertEquals(original.copy(reducedMotion = true), legacy.layouts.first())
        } finally { job.cancelAndJoin() }
    }

    @Test fun reducedMotionIsLocalToEachDriverAndSurvivesReopening() = runBlocking {
        val job = SupervisorJob()
        fun store(name: String) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + job)
        ) { temp.root.resolve("$name.preferences_pb") }
        val first = store("driver")
        val other = Preferences(store("other"))
        try {
            assertEquals(LightMode.Night, Preferences(first).layouts.first().light)
            Preferences(first).save { it.copy(light = LightMode.System) }
            assertEquals(LightMode.System, Preferences(first).layouts.first().light)
            val choices = Layout(Theme.Futuristic, LightMode.Day, brightness = 70, reducedMotion = true)
            Preferences(first).save(choices.appearance::applyTo)
            val again = Preferences(first)
            assertEquals(choices, again.layouts.first())
            assertEquals(Layout(), other.layouts.first())
            again.save { it.copy(reducedMotion = false) }
            assertEquals(choices.copy(reducedMotion = false), again.layouts.first())
        } finally { job.cancelAndJoin() }
    }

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
