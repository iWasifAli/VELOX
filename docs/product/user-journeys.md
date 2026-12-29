# End-to-end acceptance journeys

Test these as complete sequences in addition to the scenarios in each [individual specification](requirements.md). For each run record the panel build, account and permission state, starting screen, actual behavior and the point of failure. Use synthetic contacts, destinations and accounts.

## J01 · The underground garage

**001 / 003 / 011 / 014 / 015** · Start offline with a locked profile and no position fix. Put the car into reverse immediately during launch, again on wake and again during a model load. The factory view takes priority each time. Return to a neutral, responsive dashboard with speed unavailable. Connecting a familiar phone offers a profile. No previous destination or caller appears before access is established. A welcome animation cannot delay input or replay after the interruption.

## J02 · First trip without an account

**001 / 004 / 008 / 010 / 011** · Skip login and AI, choose units and download a covered region while parked. Disconnect the hotspot. Search an address, add a stop, choose an alternative and deliberately miss a turn in the simulator. Guidance must recalculate and speak locally. Lose positioning through a tunnel. Unknown speed replaces the number. On recovery the active trip continues once. At arrival, return to the vehicle view and offer the parked summary.

## J03 · A phone call just before a turn

**004 / 005 / 006 / 007 / 008** · Connect one phone for calls and a second for music where supported. Start guidance, then answer a call. Keep the next turn in front, show compact call controls, suspend assistant activity and quiet entertainment. End the call. Resume only what VELOX interrupted. Repeat with a manual pause, phone removal, factory call takeover and a panel limited to one device. A forced factory takeover must preserve route state for return.

## J04 · A request with three outcomes

**004 / 006 / 008 / 014** · Say “Find a petrol station on my route, avoid a long detour and turn the music down.” Verify the volume change, hear the proposed station and added travel time, and decline the stop. The original route remains. Repeat with two matching stations, an expired provider key and a cancelled request. A follow-up must refer to the intended option. No silent provider change, invented success or delayed route edit is acceptable.

## J05 · Night drive in the rain

**001 / 002 / 003 / 006 / 009** · While parked, choose a car, change paint and badge, move a favorite, and save a Night Drive scene with Elegant instruments, a sound preset and playlist. Simulate a permitted weather event. Dismiss a suggestion and verify it stays quiet. Later activate by voice. The essential controls stay in place. Change the preset manually and undo the scene. Preserve the later change. Repeat with reduced motion, a missing playlist and a lightweight vehicle view.

## J06 · Guest on a shared panel

**007 / 008 / 010 / 011 / 014** · Use the same panel first as a signed-in driver, then as Guest. Wake it with a known phone in range. The guest cannot read the previous driver’s calls, AI key, route, parking point or journal. A spoken export request cannot open private settings. Ending Guest removes guest activity. Returning to the personal profile requires the configured unlock.

## J07 · A passenger requests a song

**005 / 011 / 012 / 013** · Host a session while parked. Join over a different network, approve one phone, and request a permitted track. Refresh the phone and retry the acknowledgement. Only one queue entry appears. An unapproved browser gets no library. Revoke the approved phone and replay the invitation. No further request is accepted. Repeat with quota exhaustion and network loss during a call.

## J08 · A trip with privacy choices

**010 / 011 / 014** · End a personal trip with defaults. Find one local summary, no recorded track and no cloud copy. Enable detailed capture for a new trip. Separately enable summary backup only. Verify the track stays local. Preview a share card while parked, confirm endpoints are hidden and cancel. Save the parking point, revoke the device remotely and verify its account access is removed on reconnection.

## J09 · An administrator changes a limit

**004 / 008 / 011 / 012 / 013** · Give one test driver a temporary traffic override, use it up and compare a second account. Verify exact service, usage, reset and expiry information. Pause the service, then resume. Confirm the audit trail and that local maps, playback and personal AI remain accessible. Inspect admin screens for leaked content. Repeat with a storage limit below current use. Existing backups must not be destroyed.

## J10 · Testing the limits of a panel

**001 / 002 / 003 / 014 / 015** · Compare landscape, portrait and ultrawide profiles with both driver sides. Try unsupported pairing, a disappearing USB device and stale door data. Begin a parked edit then remove stationary evidence. The edit must relock, including through a shortcut or voice request. Exercise thermal load during navigation and verify adaptive graphics, uninterrupted factory functions and the [response targets](../quality/performance.md).
