package work.velox.launcher.greeting

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GreetingTest {
    @Test fun onlyColdStartAndSustainedScreenSleepArmOneShortWelcomeWindow() {
        val window = StartupGreeting(100)
        assertTrue(window.take(150))
        assertFalse(window.take(151))
        window.screenOn(250)
        assertFalse(window.take(250))
        window.screenOff(300)
        window.screenOn(60_299)
        assertFalse(window.take(60_300))
        window.screenOff(62_000)
        window.screenOn(122_000)
        assertTrue(window.take(122_010))
        assertFalse(window.take(122_020))
        assertFalse(StartupGreeting(0).take(30_000))
        assertFalse(StartupGreeting(60).take(59))
    }

    @Test fun timeComesFromThePlaybackHourAndTransitionsAtMidnightNoonAndFive() {
        val choice = GreetingChoice(true, "Mr. Wasif")
        for (hour in 0..23) {
            val expected = when (hour) {
                in 0..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                else -> "Good evening"
            }
            assertTrue(choice.phrase(hour)!!.startsWith("$expected, Mr. Wasif. "))
        }
        assertNull(choice.phrase(-1))
        assertNull(choice.phrase(24))
        assertNull(choice.phrase(7, -1))
        assertNull(choice.phrase(7, GREETING_LINES))
    }

    @Test fun consentAndPersonalNamesAreExplicitAndNeverAppearInLogs() {
        assertNull(GreetingChoice().phrase(7))
        assertNull(GreetingChoice(false, "Wasif").phrase(7))
        assertEquals(GreetingChoice(), GreetingChoice().normalized())
        for (name in listOf("Wasif", "A", "Dr. Zoya", "Nūr", "علی", "D’Arcy", "Anne-Marie", "A".repeat(32))) {
            val choice = GreetingChoice(true, name)
            assertTrue(choice.phrase(12)!!.startsWith("Good afternoon, $name. "))
            assertFalse(choice.toString().contains(name))
        }
        assertEquals("Ms. Noor Ali", GreetingChoice(true, "  Ms. Noor   Ali ").normalized()?.name)
        assertEquals("Wasif", GreetingChoice(true, " Wasif ").normalized()?.name)
        for (bad in listOf("", " ", "A".repeat(33), "A\nB", "Dr.", "A<break>", "A\u202eB",
            "A\u2066B", "A\u0000B", "Name,", "Alice 123", "A. B. C", "--", "A . B", "A-")) {
            assertNull(GreetingChoice(true, bad).normalized())
            assertNull(GreetingChoice(true, bad).phrase(22))
        }
    }

    @Test fun allLinesAreReachableAndNeverImmediatelyRepeat() {
        val rng = Random(56)
        val choice = GreetingChoice(true, "Wasif")
        assertTrue(GREETING_LINES >= 8)
        val lines = (0 until GREETING_LINES).map { choice.phrase(16, it)!! }
        assertEquals(GREETING_LINES, lines.distinct().size)
        assertTrue(lines.all { "seat belt" in it && it.length <= 142 })
        for (previous in listOf(null, -1, Int.MAX_VALUE) + (0 until GREETING_LINES)) {
            val draws = List(500) { selectGreeting(previous, rng) }
            assertEquals((0 until GREETING_LINES).filterNot { it == previous }.toSet(), draws.toSet())
        }
    }

    @Test fun voiceQualityTakesPriorityButOnlyForInstalledOfflineEnglish() {
        val fast = LocalVoice("fast", "en", 200, 10, installed = true, network = false)
        val best = fast.copy(id = "best", quality = 500, latency = 110)
        val choices = listOf(fast, best.copy(id = "slow", latency = 250), best,
            fast.copy(id = "cloud", quality = 600, network = true),
            fast.copy(id = "uninstalled", quality = 700, installed = false),
            fast.copy(id = "other", quality = 800, language = "es"))
        assertEquals("best", bestVoice(choices))
        assertNull(bestVoice(choices.takeLast(3)))
        assertNull(bestVoice(emptyList()))
    }

    @Test fun lateSetupSpeechAndInterruptedSessionsCannotOverrunTheirDeadlines() {
        val session = GreetingWindow(100)
        assertNull(session.end(3099, true))
        assertEquals(GreetingResult.TimedOut, session.end(3100, true))
        assertEquals(GreetingResult.Interrupted, session.end(101, false))
        assertEquals(GreetingResult.Interrupted, session.end(99, true))
        assertTrue(session.queue(1000))
        assertFalse(session.queue(1200))
        assertTrue(session.started(1200))
        assertFalse(session.started(1201))
        assertFalse(session.queue(1201))
        assertEquals(GreetingResult.Interrupted, session.end(1300, false))
        assertNull(session.end(14999, true))
        assertEquals(GreetingResult.TimedOut, session.end(15000, true))
        val waiting = GreetingWindow(20)
        assertFalse(waiting.started(30))
        assertTrue(waiting.queue(100))
        assertEquals(GreetingResult.TimedOut, waiting.end(2500, true))
        assertFalse(waiting.started(2501))
        assertFalse(GreetingWindow(10).queue(3010))
    }

    @Test fun musicStaysQuietAndStopsAfterBothVoiceAndBed() {
        val samples = greetingBed()
        assertEquals(BED_RATE * BED_MS / 1000, samples.size)
        assertTrue(BED_MS in 2000..3000)
        assertEquals(0, samples.first().toInt())
        assertEquals(0, samples.last().toInt())
        assertTrue(samples.maxOf { abs(it.toInt()) } in 700..2900)
        val short = GreetingWindow(0)
        assertTrue(short.queue(0))
        assertTrue(short.started(50))
        short.speechDone = true
        assertNull(short.end(BED_MS + 49L, true))
        assertEquals(GreetingResult.Finished, short.end(BED_MS + 50L, true))
        val long = GreetingWindow(0)
        assertTrue(long.queue(0))
        assertTrue(long.started(50))
        assertNull(long.end(9000, true))
        long.speechDone = true
        assertEquals(GreetingResult.Finished, long.end(9000, true))
    }
}
