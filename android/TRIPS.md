# Local trips and parking

Open **Settings → Trips and parking** after confirming that the car is parked. The current development build has one local driver. Anyone who can unlock this panel and enter the parked tools can read its journal. Use the temporary mode when protection is unavailable. Avoid saving personal journeys on a shared test panel.

## During a drive

Start a trip without choosing a destination. Tap **Done** to see distance and elapsed time above the instruments. Speed remains supplemental. Select metric or imperial units in Settings. Finish the trip from the same parked page. A brief stop or lost GPS does not finish it.

Distance integrates successive reliable GPS speeds using elapsed time. The timer continues during gaps, but missing readings, an interval over two seconds or leaving the foreground break the distance segment. An asterisk means partial distance. A new fix starts a fresh segment without bridging the missing interval. If you use an external map, VELOX loses the foreground and cannot measure that segment.

## What is saved

Personal summaries are enabled by default. Turn them off between trips to keep future arrivals out of the saved journal. Existing entries remain until you remove them. This build does not store a route trace or upload trip information. **Save parking spot** records only a fresh, explicitly requested GPS position and time. You can replace or remove it independently of the journal.

The journal stores encrypted rows in a local Room database. Android Keystore holds the key. A temporary trip remains available if the journal cannot open. Temporary drives have no saved summary, parking spot or recovery checkpoint. A failed write remains visible with a retry action. Never assume a pending change survived a restart.

When saving is enabled, the app writes recovery checkpoints at the start of a drive, every 15 seconds while visible and on focus loss. After a restart, review the interrupted drive while parked and choose resume or finish. The duration excludes the unknown time since the last checkpoint. Finalizing a drive replaces the checkpoint atomically. Mark favorites and remove entries individually or clear completed drives. Counts and distance totals use the retained summaries.

**Preview sharing** shows the exact one-line card. It contains only distance, a partial indicator when needed and duration. It omits dates, places, driver details, vehicle identity and coordinates. Selecting **Choose where to share** opens Android's share sheet for a separate recipient choice.

## Verification

The release unit suite covers GPS gaps, timing, restart, stale parking samples, temporary trips, favorites, deletion, share-card privacy, encrypted record binding and write failure. Verify Room recovery after abrupt power loss, Android Keystore availability, signal quality, share cancellation and screen re-locking on real stationary hardware before support. Per-driver unlock, optional exact tracks, favorite itineraries, departure briefs and cloud backup require separate integration.
