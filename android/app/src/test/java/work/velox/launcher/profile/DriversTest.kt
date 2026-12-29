package work.velox.launcher.profile

import org.junit.Assert.*
import org.junit.Test

class DriversTest {
    private val pin = "097328"
    private val default = Drivers.fresh()
    private val owner = default.items.single()
    private val secret = "local JVM fixture".toByteArray()
    private val signer = PinSigner { bytes ->
        javax.crypto.Mac.getInstance("HmacSHA256").run {
            init(javax.crypto.spec.SecretKeySpec(secret, "HmacSHA256"))
            doFinal(bytes)
        }
    }

    @Test fun firstUseIsOfflineAndSharedOrProtectedPanelsWakeNeutral() {
        assertEquals("local", default.onStart()?.id)
        val other = default.add("Sana", "", signer)
        assertNull(Drivers.read(other.json()).onStart())
        assertNull(default.protect(owner.id, pin, signer).onStart())
        assertNull(Drivers.read(default.copy(guest = true).json()).onStart())
    }

    @Test fun pinChecksArePerDriverAndSurviveRestartsWithoutSavingTheDigits() {
        val list = default.add("Sana", pin, signer)
        val driver = list.items.last()
        assertFalse(list.json().contains(pin))
        assertTrue(list.check(owner.id, "", 900, signer).accepted)
        assertTrue(Drivers.read(list.json()).check(driver.id, pin, 900, signer).accepted)
        assertFalse(list.check(driver.id, "901123", 900, signer).accepted)
        assertFalse(list.check(driver.id, pin, 900, PinSigner { ByteArray(32) }).accepted)
        assertNotEquals(driver.id, owner.id)
    }

    @Test fun consecutiveFailedAttemptsPauseOnlyTheLockedIdentity() {
        var roster = default.add("Sana", pin, signer)
        val driver = roster.items.last()
        repeat(5) {
            val denied = roster.check(driver.id, "900000", 1000, signer)
            assertFalse(denied.accepted)
            roster = Drivers.read(denied.next.json())
        }
        assertTrue(roster.check(owner.id, "", 1001, signer).accepted)
        assertFalse(roster.check(driver.id, pin, 30999, signer).accepted)
        val unlocked = roster.check(driver.id, pin, 31001, signer)
        assertTrue(unlocked.accepted)
        assertEquals(0, unlocked.next.items.last().failed)
    }

    @Test fun aRemovalIsHiddenWhileErasureIsPendingAndNeverReusesItsIdentifier() {
        val two = default.add("Sana", "", signer)
        val removed = two.items.last()
        val pending = Drivers.read(two.removing(removed.id).json())
        assertEquals(removed.id, pending.erasing)
        assertNull(pending.onStart())
        assertEquals(listOf(owner), pending.items)
        assertThrows(IllegalArgumentException::class.java) { pending.check(removed.id, "", 0, signer) }
        val clean = pending.cleaned()
        assertNull(clean.erasing)
        assertNotEquals(removed.id, clean.add("Sana", "", signer).items.last().id)
        val last = default.removing(owner.id).cleaned()
        assertTrue(last.items.isEmpty())
        assertNull(last.onStart())
        assertNotEquals(owner.id, last.add("Driver", "", signer).items.single().id)
    }

    @Test fun ambiguousNamesMalformedStorageAndInvalidPinsAreRejected() {
        for (name in listOf("", " ", "Driver", "dRIVER", "Guest", "A\nB", "a".repeat(40)))
            assertThrows(IllegalArgumentException::class.java) { default.add(name, "", signer) }
        for (digits in listOf("000", "abcdef", "٠١٢٣٤٥", "1234567890123"))
            assertThrows(IllegalArgumentException::class.java) { default.protect("local", digits, signer) }
        assertThrows(IllegalArgumentException::class.java) { Drivers.read(default.json().replace("local", "../other")) }
        assertThrows(Exception::class.java) { Drivers.read("{}") }
    }
}
