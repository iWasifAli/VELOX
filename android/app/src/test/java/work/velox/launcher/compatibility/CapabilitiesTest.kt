package work.velox.launcher.compatibility

import org.junit.Assert.*
import org.junit.Test

class CapabilitiesTest {
    private val panel = PanelFacts(
        home = true, mapApp = true, bluetoothSettings = true, dialer = true,
        volumeFixed = false, gps = true, localSpeech = true, microphone = true,
        installer = false, phones = PhoneStatus(Access.ReadOnly)
    )

    private fun PanelFacts.access(name: String, precise: Boolean = true, fresh: Boolean = true): Access =
        report(precise, fresh).single { it.name == name }.access

    @Test fun handoffsNeverReportDirectVehicleOrPhoneControl() {
        for (name in listOf("Bluetooth settings", "Home selection", "Phone application", "Navigation")) {
            assertEquals(Access.Handoff, panel.access(name))
        }
        assertEquals(Access.Unknown, panel.copy(dialer = false).access("Phone application"))
        assertEquals(Access.Unknown, panel.access("Doors, lights and camera"))
        assertEquals(Access.Permission, panel.access("Update installation"))
        assertEquals(Access.Handoff, panel.copy(installer = true).access("Update installation"))
        assertEquals(Access.Unknown, panel.copy(installer = null).access("Update installation"))
    }

    @Test fun parkedPreviewNeverOffersHomeOrStableUpdatesEvenWithAndroidPermission() {
        val preview = panel.copy(parkedPreview = true, installer = true)
        assertEquals(Access.Unsupported, preview.access("Home selection"))
        assertEquals(Access.Unsupported, preview.access("Update installation"))
        assertEquals(Access.Handoff, preview.access("Navigation"))
    }

    @Test fun gpsAvailabilityOnlyAffectsThePositionReport() {
        val name = "Position and speed"
        assertEquals(Access.ReadOnly, panel.access(name))
        assertEquals(Access.Offline, panel.access(name, fresh = false))
        assertEquals(Access.Permission, panel.access(name, precise = false))
        assertEquals(Access.Unsupported, panel.copy(gps = null).access(name))
        assertEquals(Access.Offline, panel.copy(gps = false).access(name))
        val report = panel.report(true, true)
        assertFalse(report.any { it.name == "Parking" })
        assertEquals(report.filterNot { it.name == name }, panel.report(false, false).filterNot { it.name == name })
    }

    @Test fun distinguishMissingHardwareAndOptionalPermissions() {
        assertEquals(Access.Direct, panel.access("Local voice"))
        assertEquals(Access.Permission, panel.copy(microphone = false).access("Local voice"))
        assertEquals(Access.Unsupported, panel.copy(localSpeech = false).access("Local voice"))
        assertEquals(Access.Offline, panel.copy(localSpeech = null).access("Local voice"))
        assertEquals(Access.Handoff, panel.copy(volumeFixed = true).access("Music volume"))
        assertEquals(Access.Offline, panel.copy(volumeFixed = null).access("Music volume"))
    }

    @Test fun callScreenAvailabilityNeverClaimsFactoryControl() {
        for (access in listOf(Access.Permission, Access.Handoff, Access.Unknown)) {
            val status = panel.copy(phones = PhoneStatus(access))
            assertEquals(access, status.access("Android call screen"))
            assertEquals(Access.Handoff, status.access("Phone application"))
        }
    }

    @Test fun absentDriversAndUnknownHardwareNeverAdvertiseFactoryControl() {
        val here = panel.copy(pairedAccess = Access.Permission)
        assertEquals(Access.Permission, here.access("Paired accessories"))
        val guest = here.report(true, true, tuningReady = true, driver = false)
        for (name in listOf("Paired accessories", "Local music", "Local sound tuning", "Android call screen"))
            assertEquals(Access.Offline, guest.single { it.name == name }.access)
        val ready = here.report(true, true, tuningReady = true)
        assertEquals(Access.Direct, ready.single { it.name == "Local sound tuning" }.access)
        assertEquals(Access.Offline, here.access("Local sound tuning"))
        for (name in listOf("Factory call and music roles", "Factory radio", "Steering controls", "Phone projection"))
            assertEquals(Access.Unknown, here.access(name))
    }

    @Test fun bluetoothDoesNotTurnUnknownOrPendingIntoConnected() {
        assertEquals("Unknown", connectionName(-1))
        assertEquals("Disconnected", connectionName(0))
        assertEquals("Connecting", connectionName(1))
        assertEquals("Connected", connectionName(2))
        assertEquals("Disconnecting", connectionName(3))
        assertEquals("Unknown", connectionName(4))
    }
}
