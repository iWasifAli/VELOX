# Local trips and parking

Open **Settings → Trips and parking** after confirming that the car is parked. Each [local driver](DRIVERS.md) has a separate journal. Set a driver PIN before sharing this panel. Anyone with panel access can select a driver without a PIN. Guest trips are temporary.

## During a drive

Start a trip without choosing a destination, or select **Start trip and save summary** in the [offline route preview](MAPS.md). When summary saving is off, choose **Start temporary trip** instead. Ending guidance keeps the trip active. Tap **Done** to see distance and elapsed time above the instruments. Speed remains supplemental. Select metric or imperial units in Settings. Finish the trip from the same parked page. A brief stop or lost GPS does not finish it.

Distance integrates successive reliable GPS speeds using elapsed time. The timer continues during gaps, but missing readings, an interval over two seconds or leaving the foreground break the distance segment. An asterisk means partial distance. A new fix starts a fresh segment without bridging the missing interval. If you use an external map, VELOX loses the foreground and cannot measure that segment.

## What is saved

Personal summaries are enabled by default. Turn them off between trips to keep future arrivals out of the saved journal. Existing entries remain until you remove them. A new trip starts with exact recording off. Saving a summary never authorizes a [cloud transfer](BACKUP.md). **Save parking spot** records only a fresh, explicitly requested GPS position and time. You can replace or remove it independently of the journal.

The journal stores encrypted rows in a local Room database. Android Keystore holds the key. A temporary trip remains available if the journal cannot open. Temporary drives have no saved summary, parking spot or recovery checkpoint. A failed write remains visible with a retry action. Never assume a pending change survived a restart.

When saving is enabled, the app writes recovery checkpoints at the start of a drive, every 15 seconds while visible and on focus loss. After a restart, review the interrupted drive while parked and choose resume or finish. The duration excludes the unknown time since the last checkpoint. Finalizing a drive replaces the checkpoint atomically. Mark favorites and remove entries individually or clear completed drives. Counts and distance totals use the retained summaries.

**Preview sharing** shows the exact one-line card. It contains only distance, a partial indicator when needed and duration. It omits dates, places, driver details, vehicle identity and coordinates. Selecting **Choose where to share** opens Android's share sheet for a separate recipient choice.

## Saved destinations and exact tracks

Save a named destination from your parking spot or the offline route planner while parked. Review or remove it under **Saved destinations**. A destination has its own copy of the coordinates, so clearing parking leaves saved destinations intact. A guest can only keep temporary destinations in memory until that session closes. This panel accepts up to 256 destinations per driver.

For a personal drive, keep summaries enabled, start a trip, then choose **Record this trip’s GPS track** while parked. This stores precise coordinates and times, including possible home and work locations. **Recording GPS** appears above the instruments. VELOX samples reliable positions at most once every ten seconds while visible and unlocked. Gaps in GPS reception leave gaps in the track. The app never constructs missing locations. Recording ends on **Stop recording**, loss of foreground or precise location access, locking, a restart or trip completion. Resuming a drive requires a fresh recording choice. Stopping keeps the samples already taken. Check the journal for storage errors.

**GPS segments** lets you review the exact positions and times or delete recordings without deleting summaries. The app saves up to 128 positions per new segment and up to 128 segments per driver. Recording stops at that limit. Free space by removing segments after finishing the drive. Deleting a completed trip removes its local segments. Deleting all history also removes independent restored segments and keeps any active or interrupted trip. Parking, destinations, pending backups and cloud copies have their own removal controls.

An exact track, a saved destination and a summary need separate backup choices. The share card contains none of the recorded positions. **Saved places** backup includes the name, position and time. **Exact tracks** backup contains timestamped coordinates, without the local trip association. On another panel, restored segments appear independently of trip summaries. Review all points and endpoints before sending.

## Favorite routes and milestones

After comparing offline routes, choose **Add to favorite routes**, name the plan and confirm. A favorite stores the chosen stops and destination (including exact coordinates) and your avoidances. It leaves out the starting point, driven path and previous road selection. A personal journal holds up to 32 named favorites. Guests cannot store them. They stay on this panel, separate from cloud backups, recorded tracks and share cards.

Review [departure estimates and optional regional checks](MAPS.md#check-conditions-before-departure) before starting. Reports are temporary and are never saved to the journal or favorites.

Open the route planner in a region that covers all the chosen points. **Choose a favorite route** replaces the current draft. Review the ordered stops, recalculate from your current position and confirm before changing active guidance. Remove a route from **Trips and parking → Favorite routes**. Deleting trip history leaves the saved plans intact.

The journal shows the highest trip count and distance milestones reached by retained summaries, starting at five trips and 50 km or miles. Deleting summaries or switching units refreshes the displayed achievements.

## Verification

The release unit suite covers GPS gaps, timing, restart, stale parking samples, temporary trips, favorites, deletion, share-card privacy, encrypted record binding, write failure, track consent and interruption, chunk boundaries and independent backup categories. Verify Room recovery after abrupt power loss, Android Keystore availability, signal quality, share cancellation and screen re-locking on real stationary hardware before support. Verify recording indicators, lock interruptions and consent on a stationary panel before testing with real journeys.
