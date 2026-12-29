# Local and USB music

Open **Settings → Music library** after the panel confirms stationary evidence. In **Folders**, choose a music folder on the panel or a removable drive. Android handles the folder picker. Leaving VELOX locks the parked tools. Return to Music while parked to review the selected source and tap **Save access and scan**.

The player accepts Android's local external-storage document provider, including removable drives exposed there. The app requests persistent read access to selected folders. It does not require all-files access or a broad audio permission. Cloud document providers and unmounted drives are unavailable. **Forget folder** removes that folder from the current driver’s music collection. Other drivers keep their own saved access. VELOX leaves the source files untouched.

## Playback and storage

- Search by title, artist or album, filter by panel or removable storage and order the list. Missing titles use file names. Search is local. A damaged file or disconnected drive can make a song unavailable.
- Playing a song replaces the queue with the current list. **Queue** appends an item once. Use **Queue** or **Playlists** to reorder or remove entries. Favorites and playlists reference the original files.
- The first explicit local playback starts a private Android Media3 session. The dock and local voice commands target that source. Choose **Use panel player** while parked to stop local playback and return transport controls to Android. There is no automatic switch to a competing player.
- Playback can continue behind a map or other app. Finishing the launcher task closes the player. Media3 requests audio focus and responds to noisy-output events. Android may display the current track in system media controls. The library itself is private to the application.
- Each driver has a private library, playback position, queue, favorites and passenger request history. The original local driver keeps the existing library. Guest has no saved library. Changing profiles or locking a protected profile ends the local player and clears its track information. [Passenger requests](PASSENGERS.md) optionally share the selected titles and artists online. Distinct approved requests may repeat a queue entry. Restoring saved state never starts playback. Grant availability is checked again. Use **Refresh** if a drive reappears without a mount event.

Android shares persistent folder permissions across the app. When a driver forgets a folder or deletes a profile, VELOX checks every saved library before releasing access. On restart it also drops abandoned grants from interrupted imports. An unreadable library defers automatic cleanup to protect other drivers’ access. Removing the selected driver can still finish. The player retries the permission check on startup and reports failures in Music.

## Verification

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease` from this directory. JVM tests check saved library relationships, removal, reconnect, search and reordering. They do not exercise an Android audio device or physical storage.

On a stationary test rig, grant and revoke folder access, deny the picker, remove a USB drive during playback, reconnect it, skip an unreadable item, switch sources, change output devices, pause during an interruption, and restart the panel. Confirm that no file is deleted and no unrelated player starts. Verify manufacturer-specific buttons, service notification behavior and actual audio focus handling before declaring a panel supported.

Test two drivers with one shared folder and one private folder each. Switch to Guest during playback and while importing a new folder. Inspect system media controls for stale titles and check the grants after restart. Delete one driver and confirm that only the surviving driver’s library and folder grants remain.
