package work.velox.launcher.calls

import java.io.File
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.sync.openSnapshot
import work.velox.launcher.sync.protectSnapshot

class PhoneFavoritesTest {
    private val target = DialerTarget("org.test.phone", "org.test.phone.Dial", "a".repeat(64), 42)
    private val sam = PhoneFavorite("Sam", "+12025550123")
    private val other = PhoneFavorite("Sam", "02079460000")
    private val book = PhoneBook(target.identity, listOf(sam, other))

    @Test fun onlyPlainTelephoneNumbersAndReadableNames() {
        for (number in listOf("", "1", "112", "911", "1122", "123456", "0".repeat(10), "+01012345678",
            "1234567890123456", "1234567,9", "*21*123456789#", "12345+67", "1234567;1", "1234567 ext 2",
            "123456\n7", "１２３４５６７８", "tel:1234567", " 1234567", "1234567?foo", "%2b12345678")) {
            assertFalse(validPhoneFavorite("Sam", number))
        }
        for (name in listOf("", " ", "Sam\n", "\u202eSam", "123456", "A".repeat(33), "S\u0000am"))
            assertFalse(validPhoneFavorite(name, sam.number))
        assertTrue(validPhoneFavorite("علی خان", "03001234567"))
        assertTrue(validPhoneFavorite("Mia-Jo", "+123456789012345"))
        assertTrue(validPhoneFavorite("L".repeat(32), "1234567"))
    }

    @Test fun identicalNamesKeepExactDestinationsAndNeverLeakToLogs() {
        val saved = PhoneBook.read(book.json())
        assertEquals(listOf(sam, other), saved.entries)
        assertFalse(saved.toString().contains("Sam"))
        assertFalse(sam.toString().contains(sam.number))
        assertThrows(IllegalArgumentException::class.java) {
            PhoneBook(target.identity, listOf(sam, sam.copy(name = "Sibling")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneBook(target.identity, (0..MAX_FAVORITES).map { sam.copy(number = "8734000$it") })
        }
        assertThrows(Exception::class.java) { PhoneBook.read(book.json().replace(sam.number, "#1234")) }
    }

    private fun review() = DialReview("local", target, other, 1_000L)

    @Test fun reviewIsExactSingleUseTimeLimitedAndRequiresAnUnchangedBook() {
        val proposal = review()
        assertEquals(other, proposal.consume("local", target, book, 15_999))
        assertNull(proposal.consume("local", target, book, 15_999))
        assertNull(review().consume("local", target, book, 16_000))
        assertNull(review().consume("local", target, book, 999))
        assertNull(review().consume("local", target, book.copy(entries = listOf(sam)), 1_001))
        assertNull(review().consume("local", target, book.copy(entries = listOf(sam, other.copy(name = "New"))), 1_001))
        assertNull(review().consume("local", target, book.copy(identity = "b".repeat(64)), 1_001))
    }

    @Test fun cancellingChangingAppOrLeavingTheDriverAlwaysInvalidatesTheReview() {
        val cancelled = review()
        cancelled.cancel()
        assertNull(cancelled.consume("local", target, book, 1_001))
        for (owner in listOf(null, "other")) {
            val proposal = review()
            assertNull(proposal.consume(owner, target, book, 1_001))
            assertNull(proposal.consume("local", target, book, 1_002))
        }
        for (dialer in listOf(null, target.copy(packageName = "changed"), target.copy(activity = "Other"),
            target.copy(identity = "b".repeat(64)), target.copy(updated = 43))) {
            assertNull(review().consume("local", dialer, book, 1_001))
        }
    }

    @Test fun deadlineUsesElapsedTimeAndNeverReplaysAnExpiredAction() {
        val proposal = review()
        assertEquals(15_000L, proposal.remaining(1_000L))
        assertEquals(1L, proposal.remaining(15_999L))
        assertEquals(0L, proposal.remaining(16_000L))
        assertNull(proposal.consume("local", target, book, 16_001L))
        assertNull(proposal.consume("local", target, book, 1_001L))
        assertEquals(0L, proposal.remaining(1_001L))
    }

    @Test fun typedNumbersStayPrivateAndBoundToOneDriver() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val encrypted = protectSnapshot(key, "local", book.json())
        assertFalse(encrypted.toString(Charsets.UTF_8).contains(sam.number))
        assertEquals(book, PhoneBook.read(openSnapshot(key, "local", encrypted)))
        assertThrows(Exception::class.java) { openSnapshot(key, "other", encrypted) }
        encrypted[14] = (encrypted[14].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { openSnapshot(key, "local", encrypted) }
    }

    @Test fun panelOnlyOffersTheDialerWithoutDirectCallsOrPhoneBookPermissions() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.intent.action.DIAL"))
        assertTrue(manifest.contains("android:scheme=\"tel\""))
        assertFalse(manifest.contains("android.permission.CALL_PHONE"))
        assertFalse(manifest.contains("android.permission.READ_CONTACTS"))
        assertFalse(manifest.contains("android.permission.READ_PHONE_NUMBERS"))
        assertFalse(manifest.contains("android.permission.READ_CALL_LOG"))
    }
}
