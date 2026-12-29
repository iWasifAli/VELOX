# Phone and Bluetooth

Open **Settings → Phone and Bluetooth** after selecting a driver, unlocking the panel and confirming that you are parked. Use your handset or the factory phone controls if an option is missing. Keep the factory phone app available.

## Make and receive calls

**Open phone app** asks Android for its dialer without passing a number. Choose the phone, check the intended contact and confirm the call there. Contacts, recent calls, favorites and duplicate names stay in the phone app. VELOX does not become the default dialer. **Open system Home** returns to the single detected system launcher. If neither a dialer nor a unique system launcher is available, **Browse installed apps** lets you look for the factory phone software.

On supported Android 12 or newer panels, say **Open phone** or **Bluetooth settings** after tapping Voice. These local commands open the parked tools. A request such as “call Sam” prompts you to choose the recipient in the phone app. VELOX never sends a dialing instruction to a voice provider or carries a number into another screen.

For a shortcut during Android-managed calls, follow these steps on each driver's profile.

1. If Android Telecom is available, tap **Allow phone status** and review the Android permission prompt. This grants phone-state access to the app. It is optional.
2. Reopen the parked phone page and choose **Enable for this driver**. Each driver starts with this setting off. **Disable for this driver** stops their checks. To revoke the Android permission across drivers, use **Open app settings**.
3. When Android Telecom reports a managed call, the dashboard can show **Call controls**. Tap it to ask Android to show the current call without the keypad. Use the controls provided there to answer, reject, mute the microphone or hang up. A panel can decline the request. VELOX sends no call-control command or simulated hardware button.

Android can report ringing or communication audio even when the dialer is unavailable. These hints can also come from other apps. A hint alone never enables the call shortcut. A detected interruption stops listening, cancels assistant work and pauses local VELOX playback in the foreground. A verified managed call can permit [one local music restart](MEDIA.md#after-a-phone-call) on a compatible panel. Use **Pause** to cancel it. A hint alone leaves music paused. Android audio focus and the factory player govern other playback. The dock's media mute never changes the microphone.

## Check the connection

- **Manage connections** asks you to review the current route before opening Android Bluetooth settings. Use that screen or the factory panel to pair, select, switch or forget a device. On a single-phone panel, a switch may disconnect the current phone. Confirm each role on the panel before driving.
- **Check paired devices** reads Android pairings while this page is open. Android 12 or later requires optional Nearby devices access. Reopen the page after a permission prompt. **Hide devices** clears the list. A fresh check runs about every two seconds while the list is visible.
- **A2DP output** shows Android's connection to an audio accessory and can report playback. **Headset** shows the Android headset profile and can report an audio link. Both roles can be unavailable. Neither identifies a phone feeding a factory radio. A connected headset alone does not establish a call.
- VELOX keeps the names in memory during the check. It saves no Bluetooth identifiers, call history, numbers or contact entries. The phone page blocks screenshots. Leaving the page, locking, switching drivers or losing parking evidence closes device inspection. Guest cannot access the page or the call shortcut.

## Verification and limits

Run the Android release unit tests and lint. The tests cover profile consent, permission and lock gates, voice commands, state transitions, pairing labels and the absence of direct calling permissions. A parked rig is still required to verify the real Bluetooth stack, phone hardware, permissions and call UI.

Test with an Android-managed call, a factory-only phone and two paired devices. Revoke each permission, switch to Guest, lock the panel, disconnect a device while reviewing a switch and exercise incoming, rejected and remotely ended calls. Check that a manual pause survives the call and no previous name or pending action returns. Verify steering controls and map behavior separately. Built-in guidance stays visual while VELOX remains in front. VELOX cannot overlay an external navigator or factory call UI, or force a factory audio route.
