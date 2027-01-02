# Driver backup on Android

[Protocol and service setup](../backend/SYNC.md) · [Profile requirements](../specs/011-profiles-cloud-sync/spec.md)

Backup is optional and scoped to one unlocked driver, one verified cloud account and one panel registration. The driver can continue using local settings without a cloud account. A registered panel must still opt into each category independently.

## Back up or restore a driver

1. Unlock the panel and open **Settings → Link driver account**. A temporary guest cannot use personal backup. A build without the service origins continues to work locally.
2. Open **Settings → Cloud backup**. Review the last storage check. Choose **Appearance**, **Driving controls**, **Drive scenes**, **Trip summaries**, **Saved places** or **Exact tracks** and read which values can leave the panel. Allow each category separately.
3. For a one-time upload choose **Preview local backup**, review the items, then upload them. Trip summaries omit exact locations. Names of custom scenes can still reveal private details. Interrupted uploads stay queued. VELOX can retry these approved items while the same driver is unlocked and online. You can also retry from this page.
4. On a replacement panel, link the same account and allow the desired category. Use **Review cloud copies** and resolve competing versions before choosing **Restore on this panel**. Review deletions too. A deleted setting resets that category to defaults. A deleted scene, summary, saved place or segment removes only the matching local record. Unrelated local items stay in place.

   For **Appearance** and **Driving controls**, stay online through **Confirm**. The panel checks your access again and requests the complete current copy, including a deletion. If the copy changes, the check fails or the panel has a new edit in the same category, your local settings stay in place. Use **Review cloud copies** again before retrying. A successful restore keeps unrelated settings and does not queue an upload.

5. Choose **Turn off and discard pending changes** to stop a category on this panel. The server can receive an already dispatched request. Return to finish any pending withdrawal. Use **Erase cloud copies** with separate confirmation to remove the entire category from the account and disable its synchronization on all panels. This leaves local source data on each panel.

If the service is unreachable after a restart, the unlocked driver can still see saved category permissions and pending counts for the linked panel. Open **Cloud backup** to turn off a category and discard its pending changes immediately. When connected again, use **Refresh status** and retry the pending stop. Even when an earlier grant was confirmed only on the server, a later local stop stays pending for manual retry while the grant remains active. Offline status hides account details, usage and saved values. No uploads, downloads, permission grants or cloud erasure can start from that view. If the registration is rejected, the protected data is unreadable or the account cannot be identified uniquely, the offline view is unavailable.

Transfers require the unlocked driver’s explicit choice. Finish active or interrupted trips before previewing local journal data or restoring it. Local recording and cloud backup have separate permissions. [Saved destinations](TRIPS.md) include names, coordinates and save times. Exact tracks expose timestamped positions, which can identify home or work even without labels. Review the exact samples before approving an upload. Restoring a track never enables recording. New segments from other panels remain independent of local drives. Restoring a deleted summary leaves its local GPS segments available separately.

Local deletion leaves cloud copies and already queued backups in place. Turn the category off to discard pending changes. Review and remove the cloud copies separately.

## Back up future settings

On a connected build, open **Cloud backup** for your linked driver and allow **Appearance** or **Driving controls**. In each category you want, choose **Back up future changes automatically** and confirm. This panel starts in manual mode, including after upgrading from an older version. Enabling automatic backup does not upload the current layout. Use the manual preview if you also want to share it.

| When you save a change to | The panel can queue | Stays on the panel |
|---|---|---|
| Appearance | Theme, light mode, brightness and startup animation | Reduced motion and spoken greeting |
| Driving controls | Button order, driver side and distance units | App pins and preferred navigation app |

Each manual change queues the latest portable values in the selected category. Previewing a theme, applying a scene or restoring a cloud copy does not itself queue an edit. Changes to a different category, local-only settings, guest use, commands and journal data cannot trigger these uploads. To stop, choose **Turn off and discard pending changes**. Allow the category again to return to manual mode.

Edits save locally first. The separate protected queue needs an active, unlocked registration and writable private storage. If a lock, app interruption or storage failure prevents capture, review the saved layout and use the manual preview. Other panels start with manual review and restore. The parked preview has no connected service.

## Receive future settings

On a connected build, open **Settings → Cloud backup**. Choose **Appearance** or **Driving controls**. Allow the category and upload or restore one matching copy. Select **Receive future changes automatically** and confirm. Repeat separately on each panel and for each category. Sending changes and receiving them are independent. Both default to off. Upgrading keeps the existing send choice and never turns receiving on.

When the same driver opens Settings on a validated network, the panel can apply a newer matching revision. The Cloud backup tile shows **Settings updated** when all advertised changes apply. If one category still needs review, the tile names it. This works on the Settings overview only. The panel waits during navigation, calls, voice interaction, active trips, scene changes and pending local saves. Leaving Settings or switching connections interrupts the check.

A new appearance leaves units, the dock, navigation and other local choices alone. A saved startup choice affects the next eligible cold start. Reduced motion on this panel always takes priority. Receiving driving controls can change units, driver side and all eight dock positions. It preserves appearance, reduced motion, app shortcuts and the preferred maps app. Neither update creates an upload. Local edits, unconfirmed copies, deletions and competing versions stay available for review.

**Stop automatic updates** stops incoming changes without discarding uploads. It also works from the offline backup list with the category named on the stop button. If the stop cannot be saved, the running app blocks incoming updates for that category and retries the stop on the next protected cache read. Restore writable storage and verify the stop before restarting. A restart loses the in-memory block.

## Check for changes from another device

On a connected build, open **Settings** with the same driver unlocked. The **Cloud backup** tile can show **New appearance**, **New controls** or **New look and controls**. Open the named category and choose **Review cloud copies** to compare the versions. A newer copy can include a conflict or a deletion. In manual mode choose **Restore on this panel** and confirm.

The panel checks on a validated connection while Settings is open, then 15 seconds after each successful check. It compares [revision numbers](../backend/SYNC.md#check-for-newer-settings) for appearance and controls that the driver has already enabled on this panel. Manual backup permission is sufficient. The revision check reads no cloud values and consumes no backup writes. Only a separate opt-in permits a follow-up download. The client attempts a particular revision once per category during that Settings visit on that connection. The comparison uses the newest copy known to the panel, so a review can clear the hint even if you decide against restoring the copy.

Closing Settings, losing focus or losing the network removes the hint. The panel also clears the hint and stops the current check if the service rejects access, even when Android cannot clear the rejected credential. If the service is unavailable or too old, use the existing manual review. A missing hint does not guarantee the local layout matches the cloud. A parked preview without a connected service cannot check for account changes.

## When an upload resumes

The dashboard watches Android’s validated default network while this driver is active and the app has focus. A connected network can trigger a retry on entry, after unlock, after a call or voice session, or when leaving the profile, account or backup page. Saving an eligible edit can also trigger an attempt on an already connected network. Changing Wi-Fi or mobile networks cancels the old attempt. If the Android credential has expired, unlock again before retrying. System restrictions on connection monitoring leave manual retry available.

An automatic upload retry can send only a reviewed upload or a queued settings change authorized above. It never restores data, selects a conflict winner, submits a deletion, or changes a permission. The client rechecks the current registration, account, server pause and category consent before sending. A conflict stops the upload. Open **Review cloud copies** to fetch the versions. Review any permission changes or blocked categories on this page.

Turning off a category queues the local withdrawal before waiting for network access. Leaving the screen cannot cancel this local discard. If private storage cannot save it, VELOX tries to remove the discarded category’s local transfer cache. If even deletion fails, all clients in the running app must finish that local discard before reopening the queue. A full process restart loses this in-memory safeguard. If you cannot confirm the stop, keep the panel offline and revoke its registration from another online device before reconnecting. Restore writable storage before linking again. Cloud erasure always needs its own confirmation.

## Check backup through the Android screens

From `android/`, run the [Compose journey](app/src/testDebug/java/work/velox/launcher/sync/ConnectedSettingsTest.kt) with a local test profile.

```sh
./gradlew --dependency-verification strict --max-workers=2 :app:testDebugUnitTest \
  --tests '*ConnectedSettingsTest'
```

The eleven scenarios run on simulated Android 10 and 15 at 1024 × 600. They exercise the activity, driver switcher, local preferences, backup screen and Android network callback. The test supplies a temporary registration, an in-memory backup store and a simulated server. No real account or API origin is needed.

Before connecting the simulated account, wait for the selected driver’s layout to load and the foreground panel to accept sync. For the mirrored dock check, tap the clickable **Settings** control once per visit. The screen also uses “Settings” as a heading. Wait for **Done** before acting on the page. The speed row may still show km/h while Compose draws the incoming layout. Locate the row under either label and require **Speed in mph** and **Driver on right** on screen together. Check all eight positions, the local shortcut and the upload count after returning to Home.

For cases that interrupt a download, open Settings once and wait until Done is visible and the panel can receive settings before simulating a validated network. Wait for the server to receive the pull before interrupting it. A previously approved upload can already leave the queue empty, so an empty queue alone cannot establish that this download started.

- Cancel incoming appearance once and then approve it. Apply a newer copy in Settings without echoing an upload.
- Interrupt the receipt for a new theme after Android saves it. Switch to Guest and back, then select the original theme offline. Verify that reconnecting keeps both versions for review and that choosing a cloud version does not change the cockpit until restore.
- Approve only incoming driving controls. Check speed units, driver side, all eight mirrored dock buttons and a pinned app. Confirm that sending stays off.
- Change the units locally while a different controls copy is downloading. Check that the local edit wins, then review and apply the other copy manually.
- Reject a panel credential while its protected store cannot clear it. The hint must disappear and further polling must stop.
- Switch networks during a download. Keep the current theme until the replacement network is validated and a fresh check succeeds.
- Lose focus before a theme download completes. Verify that a later deletion stays available for manual review across checks and a denied download clears the hint.
- Allow manual appearance backup. Check that the hint waits for network validation, disappears after connection or window focus loss and returns on reconnection. Verify the saved layout and backup cache stay unchanged.
- Allow appearance only, cancel automatic backup once, then confirm. Save distance units and a theme offline. Switch to Guest, choose another theme and reopen the original driver. A validated connection should upload the driver's appearance exactly once. The units and guest theme stay local.
- Allow controls only. Interrupt access to the registration after saving the units, then return to the app. The local change survives. Saving a shortcut alone cannot trigger backup. A later driver-side change uploads the current controls without shortcuts. Reviewing and restoring another cloud copy leaves the shortcut intact and sends no new edit.
- Review a theme and change it on the server before confirming. Repeat with a local edit during confirmation. Both attempts must keep local settings. Review again and check that an unchanged copy applies once without an upload.

Reopening a driver creates a new cockpit and backup client in the same test process. Repeat process termination, power interruption, Android Keystore and real connectivity checks on hardware.

### Repeat the control journeys

For intermittent UI failures, run [SettingsReplay](../tools/lab/SettingsReplay.java) from `android/` on a Linux development host with JDK 17. Use the same Android SDK, Robolectric dependencies and permissions as for the debug test suite. The generated classpath stays on this machine.

```sh
./gradlew --dependency-verification strict --max-workers=2 :app:backupTestClasspath
cd app
java -Xmx1800m --class-path "$(cat build/backup-test.classpath)" ../../tools/lab/SettingsReplay.java
```

The replay runs 25 cycles of four scenarios covering the mirrored dock, a local edit during download, focus loss and a network switch on both simulated SDKs. Robolectric names API 29 with `[29]` and leaves API 35 unsuffixed. Each of the 200 attempts must run exactly one test. The process reports every failed cycle and exits unsuccessfully on a missing, skipped or failed test. Keep failures even if the next cycle passes. Record whether a second build was running alongside it. This is a host diagnostic and cannot establish panel performance.

The test queues Compose work on its clock so an IO callback cannot start a competing test frame. Each tap is sent once. Scrolling advances one overlapping page at a time within the existing ten-second wait. The network-switch test gives the panel a frame to process the loss of validation before the old response returns. The real app still uses its normal dispatchers.

## Run the two-panel backup test

From the repository root, run `tools/test-connected --backup`. Prepare the [Android build tools](README.md) with `JAVA_HOME` pointing to JDK 17, install Node and use the [isolated PostgreSQL test setup](../backend/README.md#check-the-connected-phone-and-passenger-journey). The database must be disposable and listen on 127.0.0.1. The test creates its own registrations and needs no real account.

The test runs two Kotlin backup clients against the Rust API. The first client loses a successful receipt, restarts and retries. The test checks that both clients see one revision and the account pays for one write. The second client verifies, restores and records the first theme. It approves incoming appearance, receives the next advertised theme and preserves unrelated local controls without uploading. Both clients then enable automatic uploads, edit their themes offline, restart and reconnect in sequence. The test checks that the latest edits compete, the driver can review the conflict and both clients agree on the winner. Revision checks detect the initial upload, the competing edit and the winner without modifying either queue. The second client cannot restore the earlier theme after the competing edit. It can confirm the reviewed winner. Finally the owner revokes the first panel with a change pending and the test checks for a denied discovery before any upload.

The JVM clients use in-memory storage and a loopback HTTP adapter. Android Keystore, production HTTPS, network callbacks, touchscreen operation and physical panels need separate checks. The helper and its credentials stay outside the app.

For a browser-to-panel check, also prepare the [browser clients and Chromium](../backend/README.md#check-the-connected-phone-and-passenger-journey) and run `tools/test-connected --cockpit` from the repository root. After a driver confirms both edits in Chromium, the harness passes a disposable panel registration, loopback port and two exact revisions over stdin to [BrowserRestore](app/src/testDebug/java/work/velox/launcher/sync/BackupJourney.kt) on the host JVM. The client checks that it sends no revision request before local consent. It enables each category, detects the new version, pulls one copy for review, rechecks it in full at confirmation and applies the restore to an in-memory layout. After both reviews, another lookup finds no newer versions. It checks Clean, Night, 85% brightness and startup animation off before restoring miles, a right-hand driver and Home first in the saved order. It verifies one-row and two-row mirroring, keeps local pins, navigator and reduced motion, and uploads no records.

The same JVM then enables incoming appearance alone. Chromium saves Modern, changes distance units and replaces Modern with Clean in Day mode while re-enabling startup animation. The panel rejects the superseded theme, applies the new one with startup enabled but reduced motion still active and preserves a local pin added during the download. Driving controls still need review. The harness checks the saved revisions, upload count and pending records before confirming success to the browser and SQLx. This test runs without installing an APK or operating an Android screen.

## Access controls and transport

- Construct one `BackupClient` per unlocked owner. Keep guests out of this flow. The transport supplies the current panel credential over HTTPS, checks the expected registration and unlocked owner before each call, and cancels requests on loss of permission. Never log headers, request bodies, replies, file contents or identifiers.
- Call `refresh(deviceId)` to discover the current account and byte limits. An expired registration or changed account invalidates the session. On a lock, unlink, driver switch or loss of foreground access, call `detach()` and clear private views. After stopping work for a removed driver, call `BackupClient.clearProfile` to delete that owner's protected snapshots and key.
- Show category labels, pending changes, conflicts and blocked states. Preview any names or locations before sharing. A saved place and an exact track have their own consent and require an eligible local data source. A trip summary never authorizes either. The adapter accepts track chunks of up to 256 ordered samples with stable IDs.
- Enabling a category leaves the upload and restore decisions to the driver. Disabling interrupts transfers, clears the local transfer journal for the category and requests withdrawal. It leaves local source data untouched. Erasing that category across the account requires a distinct confirmation. Pending consent records preserve this distinction for retries.
- Offer restore only when the **current** `pull` result sets `loaded` to the chosen category. Reject unresolved conflicts or local changes before applying a preview. Settings adapters return new values without executing scenes, starting trips, applying permissions or activating local shortcuts. Applying a tombstone can reset a setting or remove a matching item. Review the result first.
- For appearance and controls, require `verifySetting` on each confirmation. The refreshed registration, grant, full [pull from cursor zero](../backend/SYNC.md) and local transaction check protect the reviewed category. A successful incremental read with no rows cannot prove that the reviewed copy still exists. A change on another device after the final server response can still occur. Check for newer revisions on the next visit.
- Show all choices, including deletion, for conflicts. Send the reviewed revision to `resolve` with index zero for the current remote version and indices one onward for alternatives. Reconcile again after a race.
- If the cloud choices omit queued edits, show every unsent value in the confirmation and explain that accepting the cloud winner removes that backup attempt. Pass the exact ordered list of reviewed edits as `discardPending` only after confirmation. Cancelling preserves the queue and its retry ID. Choosing a version changes the cloud record. Applying it locally requires a separate restore or an eligible incoming update.

## Recovery and storage

For appearance and driving controls, the protected category cache stores the last setting this driver applied or successfully uploaded from this panel. A cloud review, conflict decision or deletion leaves the panel layout unchanged. An explicitly restored deletion records the revision of the reset. Changing a setting offline and undoing it back to this reset leaves the cloud deletion intact.

Turning off the category or losing its permission version clears this history. If the protected write fails, the client tries to discard the local category. If both operations fail, it blocks reads and retries the discard in the same process. This retry marker cannot survive a restart without writable storage. Upload still requires checking the current cloud grant.

A new automatic edit uses that saved revision only if the portable fields still match the local starting values. Without a match, including after an upgrade from an older cache, it uses revision zero so the server can retain competing edits. An interrupted restore may save preferences before this history reaches storage. Review the cloud copy again if the panel reports a local-only restore. Incoming updates require a matching applied revision with no pending edits or conflicts. The client checks the registration and grant again, pulls one complete non-deleted copy at the advertised revision, compares the portable fields inside the preference write and only then saves the new agreement. The client saves an interruption marker before writing preferences. If the marker cannot be saved, the incoming update stops before changing the layout.

If the final receipt fails, **Review update** appears beside the affected category when connected. Restore a reviewed copy or back up this panel’s settings. Incoming changes wait until the panel confirms a restore or an upload. If automatic sending was on, an offline edit uses revision zero, even if it returns to the original theme or units. If a different device has already settled the conflict, retrying may return the earlier conflict receipt. Check the current cloud copies before restoring. The panel keeps its local settings while you review them.

Before sending, successive settings edits replace the unsent snapshot and keep its original base revision. A refresh cannot silently advance that revision. If an earlier request lost its reply, its exact ID and body must finish first. A later setting waits separately. Only an acknowledgement of the panel’s own settings upload can advance the waiting edit. A competing cloud edit requires manual review.

The client persists each complete mutation before dispatch. A retry uses the original operation ID and body. A successful page is saved with its cursor. A failed page cannot become a completed restore. The next ordinary retry is due at `retryAt` in Unix milliseconds. Backoff grows from one second to 128 seconds. After connecting early, the client waits once for the longest valid delay across pending categories. Further failures wait for another connection, eligible session or manual retry. Check consent and quotas again before resuming. A remote reset invalidates the old queue. The driver must separately choose any later upload.

The last check shows used and free storage and, on newer servers, the account’s daily write count and midnight UTC reset. The panel extends backoff for a refused write only when the server’s `Retry-After` date matches the discovered reset within the next day. Reopening the panel or repeating the queued upload preserves the retry ID. A full meter by itself cannot block replay of a lost receipt. Withdrawal remains available. A pause or byte limit has no scheduled reset. Review cloud copies before removing unneeded items.

Snapshots use AES-GCM with an Android Keystore key per owner and bind ciphertext to the account, registration and category. The key requires an unlocked secure device and hardware support. Snapshot files are app-private, excluded from Android backup, atomically replaced and capped at 16 MiB per category. Missing secure storage, corruption or a failed durable write stops the operation. Local data remains available through its original feature.

## Verification

The JVM checks include saving two themes while the account lookup waits, closing the preferences file and reopening it. Use two physical panels with a connected test build and synthetic accounts before production. Keep the vehicle stationary for this exercise.

1. Link the same test driver on both panels. Start with manual backup. Save a theme, open Cloud backup immediately and confirm no new upload.
2. Allow automatic appearance changes on the first panel only. Disconnect it, save two themes and change the driver side. Reopen the panel offline. After unlocking, verify one pending appearance change and no controls upload.
3. Reconnect and review cloud copies on the other panel. Verify the final theme, untouched controls and no local shortcuts. Apply the theme explicitly. Edit again without switching networks and check that the new copy arrives.
4. Allow automatic appearance on the second panel. Change both themes offline from the same version, then reconnect one panel at a time. Confirm both alternatives survive, cancel once, then choose a winner. Check the working layouts separately from the cloud winner.
5. Queue a change offline and stop that category before reconnecting. Verify the queue stays empty and complete the stop manually. Repeat with credential expiry, a driver switch, guest use and remote revocation. Use a different test account to verify isolation. Check hardware key availability, locking, loss of focus, interrupted writes and restore on a replacement panel.
6. Restore an appearance, restart the panel and review a newer copy without applying it. Edit the original theme offline, then reconnect. Check that the new cloud copy survives and the driver can review both. Repeat with a deletion and verify that only an explicit restore resets local settings.
