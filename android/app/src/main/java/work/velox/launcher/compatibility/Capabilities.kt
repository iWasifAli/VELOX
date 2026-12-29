package work.velox.launcher.compatibility

enum class Access(val label: String) {
    Direct("Direct controls"),
    ReadOnly("Read only"),
    Handoff("Factory or Android app"),
    Permission("Permission needed"),
    Offline("Temporarily unavailable"),
    Unsupported("Unsupported"),
    Unknown("Unverified")
}

data class Capability(val name: String, val access: Access, val detail: String)

data class PhoneStatus(val access: Access)

data class PanelFacts(
    val home: Boolean,
    val mapApp: Boolean,
    val bluetoothSettings: Boolean,
    val dialer: Boolean,
    val volumeFixed: Boolean?,
    val gps: Boolean?,
    val localSpeech: Boolean?,
    val microphone: Boolean,
    val installer: Boolean?,
    val phones: PhoneStatus,
    val pairedAccess: Access = Access.Unknown,
    val parkedPreview: Boolean = false
) {
    fun report(
        precise: Boolean, fresh: Boolean, stationary: Boolean,
        tuningReady: Boolean = false, driver: Boolean = true
    ): List<Capability> {
        val position = when {
            gps == null -> Access.Unsupported
            !precise -> Access.Permission
            !gps || !fresh -> Access.Offline
            else -> Access.ReadOnly
        }
        fun handoff(found: Boolean) = if (found) Access.Handoff else Access.Unknown
        return listOf(
            if (parkedPreview) Capability("Home selection", Access.Unsupported,
                "Open the parked test from Apps. Your current Home app stays in place.")
            else Capability("Home selection", handoff(home),
                "While parked, open Android Home settings to select VELOX or restore the original launcher."),
            Capability("Position and speed", position,
                "Precise GPS is required. A missing reading never counts as zero speed."),
            Capability("Parking", when {
                position != Access.ReadOnly -> position
                !stationary -> Access.Offline
                else -> Access.ReadOnly
            }, "No verified gear input. Needs 15 seconds of steady GPS, readings within 2 seconds and confirmation."),
            Capability("Navigation", handoff(mapApp),
                "External maps use an installed app. Check Offline maps for supported local regions."),
            Capability("Music volume", when (volumeFixed) {
                true -> Access.Handoff
                false -> Access.Direct
                null -> Access.Offline
            }, if (volumeFixed == false) "Android music stream only." else "Use factory audio controls."),
            Capability("Local music", if (driver) Access.Direct else Access.Offline,
                "Select a driver and choose a readable music folder while parked."),
            Capability("External players", Access.Handoff, "Android sends media keys to the active player."),
            Capability("Local sound tuning", if (driver && tuningReady) Access.Direct else Access.Offline,
                "Needs active VELOX playback and a detected equalizer. Factory audio stays separate."),
            Capability("Factory radio", Access.Unknown, "Check the panel's radio application in Apps."),
            Capability("Bluetooth settings", handoff(bluetoothSettings),
                "Pair, switch or forget devices in the panel's own settings."),
            Capability("Paired accessories", if (driver) pairedAccess else Access.Offline,
                "Review Android headset and media links in Phone and Bluetooth with a driver selected."),
            Capability("Factory call and music roles", Access.Unknown,
                "Confirm which phone handles each role in the factory interface."),
            Capability("Phone application", handoff(dialer),
                "Use the dialer or factory phone controls. No private contacts are read."),
            Capability("Android call screen", if (driver) phones.access else Access.Offline,
                "Optional per-driver shortcut for Android-managed calls. Factory Bluetooth calls may be invisible."),
            Capability("Local voice", when (localSpeech) {
                null -> Access.Offline
                false -> Access.Unsupported
                true -> if (microphone) Access.Direct else Access.Permission
            }, "Requires a microphone and Android on-device speech or the optional English fallback in Settings. Availability depends on memory."),
            if (parkedPreview) Capability("Update installation", Access.Unsupported,
                "The parked test does not receive stable updates.")
            else Capability("Update installation", when (installer) {
                null -> Access.Unknown
                false -> Access.Permission
                true -> Access.Handoff
            }, "Android controls installation. A signed release and parked confirmation are still required."),
            Capability("Steering controls", Access.Unknown, "Use the panel's factory button mappings."),
            Capability("Phone projection", Access.Unknown,
                "Look in Apps for an existing Android Auto or CarPlay connection app."),
            Capability("Doors, lights and camera", Access.Unknown,
                "No verified vehicle signals. Test factory warnings and the reversing camera while parked.")
        )
    }
}

fun connectionName(state: Int) = when (state) {
    0 -> "Disconnected"
    1 -> "Connecting"
    2 -> "Connected"
    3 -> "Disconnecting"
    else -> "Unknown"
}
