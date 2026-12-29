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
        assertTrue(list.check(owner.id, "", 900, signer, 1).accepted)
        assertTrue(Drivers.read(list.json()).check(driver.id, pin, 900, signer, 1).accepted)
        assertFalse(list.check(driver.id, "901123", 900, signer, 1).accepted)
        assertFalse(list.check(driver.id, pin, 900, PinSigner { ByteArray(32) }, 1).accepted)
        assertNotEquals(driver.id, owner.id)
    }

    @Test fun consecutiveFailedAttemptsPauseOnlyTheLockedIdentity() {
        var roster = default.add("Sana", pin, signer)
        val driver = roster.items.last()
        repeat(5) {
            val denied = roster.check(driver.id, "900000", 1000, signer, 1)
            assertFalse(denied.accepted)
            roster = Drivers.read(denied.next.json())
        }
        assertTrue(roster.check(owner.id, "", 1001, signer, 1).accepted)
        assertFalse(roster.check(driver.id, pin, 30999, signer, 1).accepted)
        val unlocked = roster.check(driver.id, pin, 31001, signer, 1)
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
        assertThrows(IllegalArgumentException::class.java) { pending.check(removed.id, "", 0, signer, 1) }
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

    @Test fun legacyDeadlineRebasesOnceAndOnlyASuccessfulUnlockMigratesTheProof() {
        val salt = "AAAAAAAAAAAAAAAAAAAAAA=="
        val value = signer.sign("velox.driver.v1|local|$salt|$pin".toByteArray())
        val old = Driver("local", "Driver", salt, java.util.Base64.getEncoder().encodeToString(value),
            failed = 5, lockedUntil = Long.MAX_VALUE, version = 1)
        val json = org.json.JSONObject(Drivers(listOf(old)).json())
        json.getJSONArray("drivers").getJSONObject(0).remove("proof")
        val first = Drivers.read(json.toString()).check("local", pin, 100, signer, 3)
        assertEquals(30L, first.waitSeconds)
        assertFalse(first.accepted)
        assertEquals(1, first.next.items.single().version)
        val restored = Drivers.read(first.next.json())
        assertEquals(1L, restored.check("local", pin, 30099, signer, 3).waitSeconds)
        val reboot = restored.check("local", pin, 90000, signer, 4)
        assertEquals(30L, reboot.waitSeconds)
        val success = Drivers.read(reboot.next.json()).check("local", pin, 120000, signer, 4)
        assertTrue(success.accepted)
        assertEquals(2, success.next.items.single().version)
        assertTrue(Drivers.read(success.next.json()).check("local", pin, 120001, signer, 4).accepted)
    }

    @Test fun missingKeystoreKeyCanOnlyBeCreatedForAnUnprotectedRoster() {
        default.requireNewPinKeySafe()
        val shared = default.add("Other", pin, signer)
        assertThrows(MissingPinKey::class.java) { Drivers.read(shared.json()).requireNewPinKeySafe() }
        val stale = shared.items.last().copy(failed = 100, lockedUntil = Long.MAX_VALUE, boot = 5)
        val denied = Drivers(listOf(stale)).check(stale.id, pin, 240L, signer, 5)
        assertEquals(3600L, denied.waitSeconds)
        assertEquals(3600240L, denied.next.items.single().lockedUntil)
    }
}
