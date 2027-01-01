# End-to-end acceptance journeys

Test these as complete sequences in addition to the scenarios in each [individual specification](requirements.md). For each run record the panel build, account and permission state, starting screen, actual behavior and the point of failure. Use synthetic contacts, destinations and accounts.

## J01 · The underground garage

**001 / 003 / 011 / 014 / 015** · Start offline with a locked profile and no position fix. Put the car into reverse immediately during launch, again on wake and again during a model load. The factory view takes priority each time. Return to a neutral, responsive dashboard with speed unavailable. Connecting a familiar phone offers a profile. No previous destination or caller appears before access is established. A welcome animation cannot delay input or replay after the interruption. On a Home-capable build, approve VELOX in Android, press Home and verify the cockpit opens. Tap Exit during the sweep and confirm factory Home appears. Press Home again and then restore the factory default from Apps. Repeat with multiple factory launchers and with a restricted picker. The parked preview must never claim Home.

## J02 · First trip without an account

**001 / 004 / 008 / 010 / 011** · Skip login and AI, choose units and download a covered region before granting location access. Enable positioning for guidance. Disconnect the hotspot. Search an address, add a stop, choose an alternative and deliberately miss a turn in the simulator. Guidance must recalculate and speak locally. Lose positioning through a tunnel. Unknown speed replaces the number. On recovery the active trip continues once. At arrival, return to the vehicle view and offer a summary when the driver ends the trip.

## J03 · A phone call just before a turn

**004 / 005 / 006 / 007 / 008** · Connect one phone for calls and a second for music where supported. Start guidance, then answer a call. Keep the next turn in front, show compact call controls, suspend assistant activity and quiet entertainment. End the call. Resume only what VELOX interrupted. Repeat with a manual pause, phone removal, factory call takeover and a panel limited to one device. A forced factory takeover must preserve route state for return.

## J04 · A request with three outcomes

**004 / 006 / 008 / 014** · Say “Find a petrol station on my route, avoid a long detour and turn the music down.” Verify the volume change, hear the proposed station and added travel time, and decline the stop. The original route remains. Repeat with two matching stations, an expired provider key and a cancelled request. A follow-up must refer to the intended option. Wait 15 seconds before accepting another proposed change. The expired action cannot execute. Switch away from VELOX mid-request. Verify microphone release, discarded late results and no silent provider change.

## J05 · Night drive in the rain

**001 / 002 / 003 / 006 / 009** · With location permission denied, choose a car, change paint and badge, move a favorite, and save a Night Drive scene with Elegant instruments, a sound preset and playlist. Simulate a permitted weather event. Dismiss a suggestion and verify it stays quiet. Later activate by voice. The essential controls stay in place. Change the preset manually and undo the scene. Preserve the later change. Repeat with reduced motion, a missing playlist and a lightweight vehicle view.

Start the [garage](../design/vehicle-catalog.md) offline on a fresh 2 GB panel. Search “Civic X 2016 1.8 Oriel”, choose Honda and save it in white. Search “Suzuki Cultus 2007” and save in silver without assigning a trim, carburetor or EFI. Verify both images and interactive previews carry the correct accuracy labels. Change to an unsupported trim. Confirm the preview changes to a clearly labeled generic body of the right style and retains the chosen paint. Change the primary vehicle, restart, switch to Guest and return. Check that Home restores the authorized driver’s choice, that Guest sees neither save and that removing one car leaves the other intact. Repeat after a catalog update that withdraws an emblem.

## J06 · Guest on a shared panel

**007 / 008 / 010 / 011 / 014** · Use the same panel first as a signed-in driver, then as Guest. Wake it with a known phone in range. The guest cannot read the previous driver’s calls, AI key, route, parking point or journal. A spoken export request cannot open private settings. Ending Guest removes guest activity. Returning to the personal profile requires the configured unlock. Repeat on a panel without a secure system lock or VELOX PIN. Local driving stays available, while saving a provider key or persistent login requires setting up protection.

## J07 · A passenger requests a song

**005 / 011 / 012 / 013** · Host a session from an unlocked panel with no GPS. Join over a different network, approve one phone, and request a permitted track. Refresh the phone and retry the acknowledgement. Only one queue entry appears. An unapproved browser gets no library. Revoke the approved phone and replay the invitation. No further request is accepted. Repeat with quota exhaustion and network loss during a call.

## J08 · A trip with privacy choices

**010 / 011 / 014** · End a personal trip with defaults. Find one local summary, no recorded track and no cloud copy. Enable detailed capture for a new trip. Separately enable summary backup only. Verify the track stays local. Preview a share card in an unlocked profile, confirm endpoints are hidden and cancel. Save the parking point, revoke the device remotely and verify its account access is removed on reconnection. Sign in on a replacement panel. Restore the selected summary without a separate recovery code. Confirm that the track, PIN, paired phone and AI credentials stay on the old panel.

## J09 · An administrator changes a limit

**004 / 008 / 011 / 012 / 013** · Give one test driver a temporary traffic override, use it up and compare a second account. Verify exact service, usage, reset and expiry information. Pause the service, then resume. Confirm the audit trail and that local maps, playback and personal AI remain accessible. Inspect admin screens for leaked content. Repeat with a storage limit below current use. Existing backups must not be destroyed.

## J10 · Testing the limits of a panel

**001 / 002 / 003 / 014 / 015** · Compare landscape, portrait and ultrawide profiles with both driver sides. Try unsupported pairing, a disappearing USB device and stale door data. With no gear signal and GPS permission denied, open Apps and Settings. Neither should request location, redirect to setup or ask for a parking confirmation. Enable GPS and begin a garage edit. Simulate changing speed and loss of signal. Save the edit and verify an accurate or unavailable speed on return. Repeat access checks by touch, shortcut, scene and voice. Verify that a profile lock, call or platform restriction still interrupts the relevant operation. On a compatible 2 GB panel, choose each theme, customize a live 3D model and use the dashboard with that model. During a warm route with audio, measure at least 30 fps in animated guidance and 15–30 fps in the active car layer when visible. Lower the vehicle resolution under load and verify sharp labels, feedback within 100 ms and uninterrupted factory functions. Follow the [four-hour endurance protocol](../quality/performance.md), including a separate severe-pressure test and recovery. Repeat on a higher-capacity panel.

## J11 · From a version tag to a panel update

**001 / 011 / 013 / 014 / 015 / 016 / 017** · In an isolated release environment push a new stable tag for an accepted build. Verify one complete release containing the signed APK, notice and detached signature. Try an ordinary branch push, a preview tag, a decreasing version, a failed check and a missing credential. None can replace the current stable offer.

Start a signed-out panel from the previous [public build](../../specs/017-public-website/spec.md) offline. Reconnect a metered hotspot during a trip. Compare a second compatible panel already online, one with automatic transfers disabled and an incompatible panel. Every eligible panel sees the new stable version at its next successful check. Only permitted transfers start. Check release notes, version, progress, pause and resume in Settings. Repeat with an unmetered-only preference and a transfer interruption.

On a test rig, confirm the restart with GPS denied. Simulated changes of speed must leave the approved update eligible. Simulate a call, active guidance, reverse takeover and focus loss. Each must defer installation. Reject mismatched notice and signature, corrupt files, unknown signers and older builds. Test unattended installation where supported and Android's approval prompt elsewhere, including denial and retry. Verify the [updated app](../../specs/016-application-updates/spec.md) reports its installed version after restart and preserves local settings, playlists, profiles, maps and unsynchronized changes. Repeat separately on a managed channel. Pause the limited rollout before submission and verify it remains blocked until an eligible release is offered again.

## J12 · From the public website to a paired panel

**003 / 011 / 012 / 014 / 016 / 017** · Visit the [public site](../../specs/017-public-website/spec.md) on a phone, tablet, desktop and parked panel. Check the overview, all six theme previews and public download with and without a published release. Verify keyboard and touch navigation, enlarged text, contrast and visible focus in portrait, short landscape and ultrawide layouts. With test services enabled, register by email, verify a code, sign out, then sign in and check the active account. Expired and reused codes must fail without exposing another person's data.

Open `/garage` while signed out. Compare the Civic and Cultus quick picks with search results, change paint and save a browser preview. Reload, check its local scope and clear it. Switch between a study, a nearby year and an unsupported trim during loading. Check each of the seven generic styles, including its visible label and accessible description. No personal selection should reach the panel. Check that no 3D model is fetched until requested, then test a model load failure, unavailable graphics and blocked storage. Verify the preview remains useful and the page reports save status honestly.

Start the camera explicitly to scan a panel request. Repeat using a QR photo and pasted link with camera permission denied. Stop capture on exit, when hidden and after decoding. Reject external destinations, expired requests and replay. The driver must review the panel identity and approve before connection. A passenger may request admission without an account and must wait for the host. Test offline operation and missing service configuration. The site must distinguish a recognized code from approval and show no fictitious release, email delivery or pairing success.
