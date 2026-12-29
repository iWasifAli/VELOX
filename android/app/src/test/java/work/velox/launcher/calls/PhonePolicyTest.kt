package work.velox.launcher.calls

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PhonePolicyTest {
    private val allowed = PhoneAccess(driver = "local", unlocked = true, foreground = true, optedIn = true,
        telecom = true, granted = true)

    @Test fun onlyTheCurrentUnlockedDriverCanReadOrOpenManagedCalls() {
        assertTrue(allowed.observe)
        assertTrue(allowed.openCall(managed = true, visible = true))
        assertFalse(allowed.openCall(managed = false, visible = true))
        assertFalse(allowed.openCall(managed = true, visible = false))
        for (denied in listOf(allowed.copy(driver = null), allowed.copy(unlocked = false),
            allowed.copy(foreground = false), allowed.copy(optedIn = false), allowed.copy(granted = false),
            allowed.copy(telecom = false))) {
            assertFalse(denied.observe)
            assertFalse(denied.openCall(managed = true, visible = true))
        }
    }

    @Test fun setupAndBluetoothNeverDependOnPhoneStatePermission() {
        val offline = allowed.copy(telecom = false, granted = false, optedIn = false)
        assertTrue(offline.configure(editable = true, busy = false))
        assertFalse(offline.configure(editable = false, busy = false))
        assertFalse(offline.configure(editable = true, busy = true))
        assertFalse(offline.copy(driver = null).configure(true, false))
        assertFalse(offline.copy(unlocked = false).configure(true, false))
        assertFalse(offline.copy(foreground = false).configure(true, false))
    }

    @Test fun aManagedCallBeforeTheNextPollBlocksEditsEvenInNormalAudioMode() {
        var fresh = PhoneState(AudioHint.Normal)
        fun editable(previous: PhoneState) = editorAudioFree(previous.managed) { fresh }
        val idle = fresh
        assertTrue(editable(idle))
        fresh = PhoneState(AudioHint.Normal, managed = true, observed = true)
        assertFalse(editable(idle))
        val active = fresh
        fresh = idle
        assertFalse(editable(active))
        assertTrue(editable(idle))
        fresh = PhoneState(AudioHint.Ringtone)
        assertFalse(editable(idle))
    }

    @Test fun modeHintsNeverClaimADirectCallControl() {
        for (hint in AudioHint.entries) {
            val view = PhoneState(hint, managed = false)
            assertFalse(view.managed)
            assertEquals(hint != AudioHint.Normal, view.busy)
        }
        assertTrue(PhoneState(AudioHint.Normal, managed = true).busy)
        assertFalse(PhoneState(AudioHint.Unavailable).interruption)
        assertTrue(PhoneState(AudioHint.Communication).interruption)
        assertTrue(PhoneState(AudioHint.Ringtone).interruption)
    }

    @Test fun pauseOncePerInterruptionAndNeverRequestResume() {
        val idle = PhoneState()
        val ring = PhoneState(AudioHint.Ringtone)
        val active = PhoneState(AudioHint.Call, managed = true)
        val communication = PhoneState(AudioHint.Communication)
        assertTrue(ring.startsAfter(idle))
        assertFalse(active.startsAfter(ring))
        assertFalse(communication.startsAfter(active))
        assertFalse(idle.startsAfter(communication))
        assertTrue(active.startsAfter(idle))
        assertFalse(active.startsAfter(active))
    }

    @Test fun onlyExplicitPhoneCommandsOpenThePhoneTools() {
        for (text in listOf(" Open phone! ", "open dialer", "Bluetooth settings", "phone controls"))
            assertEquals(PhoneRequest.Tools, phoneRequest(text))
        for (text in listOf("call Sam", "dial 12345", "redial", "call", "phone Alice"))
            assertEquals(PhoneRequest.NoDial, phoneRequest(text))
        for (text in listOf("never open phone", "open phone and call Sam", "stop music", "open settings"))
            assertNotEquals(PhoneRequest.Tools, phoneRequest(text))
    }

    @Test fun unknownOrUnverifiedRolesStayUnknown() {
        assertEquals("Unknown", profileLabel(null, true, "playing"))
        assertEquals("Connecting", profileLabel(1, true, "playing"))
        assertEquals("Connected", profileLabel(2, false, "playing"))
        assertEquals("Connected · playing", profileLabel(2, true, "playing"))
        assertEquals("Disconnected", profileLabel(0, false, "playing"))
        assertEquals("Unnamed device", displayName("\u202e\n"))
        assertEquals("Phone", displayName(" P\u202dhone\t "))
        assertEquals("Unnamed device", displayName("11:22:33:44:55:66"))
    }

    @Test fun manifestRequiresNeitherCallingPrivilegesNorTelephonyHardware() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.READ_PHONE_STATE"))
        assertTrue(manifest.contains("android.hardware.telephony\" android:required=\"false"))
        for (forbidden in listOf("CALL_PHONE", "READ_CONTACTS", "READ_CALL_LOG", "ANSWER_PHONE_CALLS",
            "MODIFY_PHONE_STATE", "READ_PHONE_NUMBERS", "BLUETOOTH_PRIVILEGED", "SYSTEM_ALERT_WINDOW"))
            assertFalse(manifest.contains("android.permission.$forbidden"))
    }
}
