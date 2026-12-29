# Local and USB music

Open **Settings → Music library** after the panel confirms stationary evidence. In **Folders**, choose a music folder on the panel or a removable drive. Android handles the folder picker. Leaving VELOX locks the parked tools. Return to Music while parked to review the selected source and tap **Save access and scan**.

The player accepts Android's local external-storage document provider, including removable drives exposed there. The app requests persistent read access to selected folders. It does not require all-files access or a broad audio permission. Cloud document providers and unmounted drives are unavailable. **Forget folder** removes that folder from the current driver’s music collection. Other drivers keep their own saved access. VELOX leaves the source files untouched.

## Scan size

One import or full refresh can visit up to 1,024 directories, including the selected roots, 25,000 provider rows, 20,000 files and 5,000 audio candidates. The player counts directories as soon as they enter the queue. The saved library holds up to 5,000 distinct tracks per driver, including missing entries kept for playlists. Older, larger libraries remain stored.

If a limit is reached, VELOX stops without adopting a partial scan or marking existing tracks missing. Try a smaller folder. **Forget folder** removes that folder’s library entries and references, so check your playlists first. Restored entries need a successful refresh before playback.

## Playback and storage

- Search by title, artist or album, filter by panel or removable storage and order the list. Missing titles use file names. Search is local. A damaged file or disconnected drive can make a song unavailable.
- Playing a song replaces the queue with the current list. **Queue** appends an item once. Use **Queue** or **Playlists** to reorder or remove entries. Favorites and playlists reference the original files.
- The first explicit local playback starts a private Android Media3 session. The dock and local voice commands target that source. Choose **Use panel player** while parked to stop local playback and return transport controls to Android. There is no automatic switch to a competing player.
- Playback can continue behind a map or other app. Finishing the launcher task closes the player. Media3 requests audio focus and responds to noisy-output events. Android may display the current track in system media controls. The library itself is private to the application.
- Each driver has a private library, playback position, queue, favorites and passenger request history. The original local driver keeps the existing library. Guest has no saved library. Changing profiles or locking a protected profile ends the local player and clears its track information. [Passenger requests](PASSENGERS.md) optionally share the selected titles and artists online. Distinct approved requests may repeat a queue entry. Restoring saved state never starts playback. Grant availability is checked again. Use **Refresh** if a drive reappears without a mount event.

Playback position, last track, shuffle and repeat are saved separately from the catalog. On first use after upgrading, VELOX copies each driver's old playback state before retiring those fields in the library file. Removing a driver clears both sets of private preferences.

Android shares persistent folder permissions across the app. When a driver forgets a folder or deletes a profile, VELOX checks every saved library before releasing access. On restart it also drops abandoned grants from interrupted imports. An unreadable library defers automatic cleanup to protect other drivers’ access. Removing the selected driver can still finish. The player retries the permission check on startup and reports failures in Music.

## After a phone call

When the dashboard detects a call or communication audio, it pauses VELOX music. Press **Pause** during the interruption to keep music paused. The dock keeps this control available while an automatic return is pending, even though the track is silent. A headset Pause or a system media command also cancels that return.

On Android 10 through 12L, the current output cannot be verified while a track is paused. After a verified call, the local track label can briefly show **Check output · Tap Play**. Check where the music will play, then use **Play** on the dock when ready. Playback stays paused until you ask. The cue needs the same driver, song and audio session, an unlocked dashboard in front, phone status enabled and one quiet second. It expires five seconds after the call.

On Android 13 and newer, VELOX can make **one** attempt to resume music it paused for a verified Android-managed call. This requires [phone status](CALLING.md) enabled for the current driver, an unlocked dashboard in front throughout the call, and the same available song, queue position, local audio session and identifiable panel or wired output. It waits for a full second of clear call status and quiet guidance. It abandons the attempt after five seconds without a safe opportunity or if Media3 cannot start immediately with audio focus.

Manual controls, reported focus loss, an output change or disconnect, storage removal, leaving the dashboard, switching drivers, Guest mode and uncertain call state cancel the return. Audio hints alone cannot authorize it. Older Android versions, Bluetooth outputs, multiple or unrecognized routes and factory music require manual playback. VELOX sends no automatic media key or command to another app. The pending decision stays in memory only. No caller information or Bluetooth identifier is needed.

## Verification

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease` from this directory. JVM tests check saved library relationships, removal, reconnect, search and reordering. They do not exercise an Android audio device or physical storage.

On a stationary test rig, grant and revoke folder access, deny the picker, remove a USB drive during playback, reconnect it, skip an unreadable item, switch sources, change output devices, pause during an interruption, and restart the panel. Confirm that no file is deleted and no unrelated player starts. Verify manufacturer-specific buttons, service notification behavior and actual audio focus handling before declaring a panel supported.

Test two drivers with one shared folder and one private folder each. Switch to Guest during playback and while importing a new folder. Inspect system media controls for stale titles and check the grants after restart. Delete one driver and confirm that only the surviving driver’s library and folder grants remain.

Run `CallRecoveryTest` and `PhonePolicyTest` with the release unit suite. On a stationary panel, compare a verified call ending remotely with a rejected ring, overlapping voice guidance, a manual pause while silent, another app taking focus, a USB disconnect and a Bluetooth transition. Verify a single return only on the unchanged supported local route. Verify no delayed restart after a refused focus request, an unanswered permission prompt, a foreground change or a manual pause.
