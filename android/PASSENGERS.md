# Passenger requests

Use the [linked panel](PANEL_LINK.md) and the [local player](MEDIA.md). Deploy the website, scanner, passenger browser and API together. A static website preview cannot admit guests. Configure public HTTPS `VELOX_API_ORIGIN` and `VELOX_SITE_ORIGIN` in the Android build. Leave them empty to disable connected features. Test only on a stationary rig until hardware qualification is complete.

## Host a listening session

1. While parked, link the panel, play local music and start a trip. An Android screen lock and recent device authentication are required.
2. Open **Settings → Passenger requests**. Choose the current queue, favorites or one playlist. Review the exact titles and artists and tap **Share**. A selection must contain 1–250 distinct available tracks. Missing title metadata can fall back to the filename, so check the preview for sensitive text.
3. Have one guest scan the invitation on their phone within two minutes. Compare the guest label on both screens. Approve only that browser. Each additional guest needs a fresh invitation and separate approval. Movement locks the page. Leaving the page hides the code. A hidden, unused code may still lead to a pending request until it expires.
4. Guests can request additions to the end of the local queue. They cannot control transport, volume, calls or the current source. Driver playback and queue edits remain available. Use **Revoke** to remove an individual guest while parked. If revocation fails the panel stops hosting.
5. Use **Stop sharing** on the driving screen or passenger page. Ending the trip, signing out, removing the local panel link or expiration stops local processing. A detected device lock also ends the session. Existing queue entries stay in place. Every session needs fresh admission and lasts at most four hours.

## Privacy and recovery

The service receives a generic panel label, fresh random track IDs, titles and artists. Files, local paths, album art, playlists and account credentials are excluded from the guest catalog. The phone receives no audio files. The panel keeps the mapping from random IDs to local files in memory only.

Status reads, receipts and session closure may reuse the active trip's unlocked authorization in memory after the five-minute Android credential window. Creating invitations and admitting or revoking a guest require fresh access to the device credential. Requests wait during calls. A missing or unsupported player, an unreadable file or a disconnected drive gives an unavailable outcome.

The panel records each decision with the queue in one private snapshot before sending a receipt. If a response is lost, the same session and request ID cannot append a second entry. Two different requests for the same track can create two entries. Removing an accepted entry does not invalidate its decision. A failed save keeps the receipt pending.

On network loss the panel retries active status checks with backoff. A local stop takes effect immediately. Remote closure needs connectivity. If the app exits unexpectedly, an invitation was created without a response, or closure fails, use **Close previous session** when reconnected. Alternatively revoke the panel from the driver account. Approved guests may still see the shared metadata until server closure, revocation or expiry. The panel never resumes a previous session on launch.

## Verification

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest :app:lintRelease`. The JVM fixtures cover selection privacy, queue persistence, lost replies, source changes, call deferral, revocation races, expiration and interrupted closure. On a locked physical panel, use two separate phone networks, verify admission labels, deny one user, request ten songs, disconnect a drive, retry an acknowledgment, interrupt a call, test the lock and end a trip. Verify exactly one addition per accepted request, no change of source or forced playback, no cross-session access and a connected acknowledgement p95 at most two seconds. These hardware and latency targets require measurement.
