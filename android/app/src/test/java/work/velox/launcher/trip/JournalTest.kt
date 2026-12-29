package work.velox.launcher.trip

import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class JournalTest {
    private val first = Summary("a", 1000, 34000, 310.0, false)
    private val second = first.copy(id = "b", startedAt = 80000, meters = 515.0, partial = true)
    private val parked = Position(31.5, 74.3, 5000)

    @Test fun finishingAndRetryAreIdempotent() {
        val journal = Journal().checkpoint(first).finished(first)
        assertNull(journal.interrupted)
        assertEquals(listOf(first), journal.history)
        assertEquals(journal, journal.checkpoint(first))
        assertEquals(journal, journal.finished(first))
    }

    @Test fun optingOutLeavesEarlierEntriesAndClearsRecovery() {
        val optedOut = Journal().finished(first).checkpoint(second).saving(false)
        assertEquals(listOf(first), optedOut.history)
        assertNull(optedOut.interrupted)
        assertEquals(optedOut, optedOut.checkpoint(second).finished(second))
    }

    @Test fun guestDoesNotRetainAParkingPointOrTrips() {
        val guest = Journal.guest()
        assertEquals(guest, guest.saving(true).checkpoint(first).finished(first).park(parked, 5000, 300, true))
    }

    @Test fun milestonesFollowRetainedSummariesAndParkingIsIndependent() {
        val journal = Journal().finished(first).finished(second).park(parked, 5100, 500, true).favorite("a")
        assertEquals(825.0, journal.totalMeters, .001)
        assertEquals(2, journal.history.size)
        assertTrue(journal.history.last().favorite)
        assertEquals(515.0, journal.remove("a").totalMeters, .001)
        assertEquals(0.0, journal.remove(null).totalMeters, .001)
        assertNotNull(journal.parking)
        assertEquals(journal.parking, journal.remove(null).parking)
        assertEquals(journal, journal.park(parked, 8000, 601, true))
        assertEquals(journal, journal.park(parked, 5100, 601, false))
        assertEquals(journal.parking, Spot.decode(journal.parking!!.encode()))
    }

    @Test fun privateRowsRoundTripOnlyInTheirOwnProfileAndSlot() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val cipher = JournalCipher(key, "driver-a")
        val row = cipher.seal("spot", "private text")
        assertEquals("private text", cipher.read(row))
        assertFalse(String(row.value).contains("private text"))
        assertFalse(row.value.contentEquals(cipher.seal("spot", "private text").value))
        assertThrows(IllegalStateException::class.java) { JournalCipher(key, "driver-b").read(row) }
        assertThrows(java.security.GeneralSecurityException::class.java) {
            cipher.read(Record(row.owner, "open", row.value))
        }
    }
}
