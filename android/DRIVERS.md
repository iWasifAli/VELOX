# Drivers on a shared panel

Open **Settings → Drivers** on the unlocked panel. A new installation starts offline with **Driver**. The original local driver retains the pre-profile layout, garage, music, sound presets, journal and linked panel credential. A separate driver gets a fresh cockpit with a new private identifier.

## Set up a family panel

1. Open **Set a PIN** to protect the current driver. Enter the same six to ten digits twice. Drivers without a PIN are selectable by anyone using the panel. Do not reuse a banking or phone PIN.
2. Tap **Add a driver** and choose a distinct display name. The name is visible in the driver picker. Provide a PIN if desired, then select **Create and switch**. Changing or removing an existing PIN requires its current value. Removing a PIN erases the driver’s [private phone favorites](CALLING.md#private-phone-favorites).
3. Select **Switch to guest** before lending the car. Guest controls, theme changes, garage previews and trips are temporary. The guest cannot open a personal library, saved presets, account link or passenger host. Returning to a driver starts a fresh cockpit without automatically resuming local audio.
4. Finish the current trip and resolve pending writes or passenger closure before changing drivers. A shared or PIN-protected panel starts in Guest after a cold start, screen-off, an observed Android lock or a wake broadcast. Select your driver again to regain access. Switching to another app and back while unlocked keeps your selection. A single unprotected driver may reopen without a prompt unless Guest was explicitly selected. A wake closes unfinished driver forms for everyone, including this driver.

The PIN controls local access inside VELOX. Android app isolation, a non-exportable Android Keystore key and per-driver authentication checks protect the verifier. Five consecutive incorrect attempts pause that driver for 30 seconds. Further failures increase the wait up to one hour. VELOX stores the retry state across restarts. Changing the panel clock cannot shorten or extend the pause. A new boot or an older wall-clock record starts the current penalty once from the next attempt. Panels that hide the boot count also restart this wait on process restart. New PINs use a salted PBKDF2-HMAC-SHA256 derivation before the Keystore check. Existing verifiers upgrade after a successful unlock.

If the PIN key goes missing, VELOX preserves the protected roster and offers Android app info. Unlock Android and retry first. If the loss is permanent, use Guest, revoke the panel from a phone and clear VELOX storage only if you accept losing all local profiles and unsynced data. Restore eligible cloud copies after signing in again.

Keep the screen lock enabled. Cloud credentials still require the [secure panel link](PANEL_LINK.md). A profile PIN alone does not enable cloud sign-in on unsupported hardware.

## Remove a driver

Revoke the panel link from the website or sign out in the account settings first. Open the driver, tap **Remove this driver**, enter the current PIN if protected and confirm local removal. This removes the local preferences, journal entries, linked credential, local backup queue, OpenAI key and settings, library, playback progress, sound presets and private phone favorites for that driver. Source audio, other drivers, cloud copies and external apps remain independent. A deletion marker lets VELOX retry incomplete removal without reopening that driver. Guest controls remain available if private storage cannot be read.

## Verify a shared panel

Use two test drivers with distinct themes, vehicles, favorites, playlists, sound presets and trips. Change one while offline, restart and confirm the other stays unchanged. Check a failed unlock, screen-off during playback, Android media controls, a folder shared between the two drivers and a failed deletion followed by recovery. Check lock and screen-off reporting on each panel model. Local unit tests cannot establish how a particular vendor handles suspend, background media or Android Keystore.

Open the driver form as Guest, enter part of a test PIN and put the panel to sleep. Wake it and confirm the form has disappeared. Repeat from a selected driver with a unique layout. Check the first visible frame and Android Recents for any trace of that driver. VELOX requests Android capture protection throughout a selected shared or protected session. Verify this on the panel itself. If the firmware hides both lock and screen events, switch to Guest before leaving the car.
