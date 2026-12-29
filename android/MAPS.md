# Offline map regions

Open **Settings → Offline maps** while parked. Maps are shared by drivers on the panel and work without a VELOX account. A location or a destination is never needed to fetch a region. This build ships an empty approved catalog. Use **Choose external map app** for navigation until a verified edition is available.

## Install or update

- Review the edition, total bytes, attribution and lane coverage before choosing **Download or resume**. Downloads wait for an unmetered connection and sufficient storage. Android can defer background work or interrupt an attempt.
- A resumable transfer keeps its partial data in internal storage. On retry the panel checks completed files, requests a matching byte range and verifies the entire object. **Pause download** stops pending work. A download that has just finished can already be active.
- Each edition includes a map, style, searchable places and a route graph. The current edition changes only after every file passes verification. The panel retains the files of any edition in use during an update. Stop guidance before removing a region. Removal also deletes unfinished transfers for that region.
- An interrupted update leaves the previous edition selected. On a damaged installation, remove its files and download the region again. An unavailable or unsupported edition must never be treated as working coverage.

## Route planning and guidance

1. Open **Settings → Plan an offline route** while parked and unlocked. Choose an installed region. The panel checks the edition before opening the read-only address index or the route graph. Wait for a reliable GPS position.
2. Search for a place or address. Review its locality, choose a destination and optionally add up to eight stops. Choose **Remember destination** to keep a named place after confirming the exact location. Guests can keep places in memory only for the current session. Leave the search box blank for **Show saved destinations** or type a name and choose **Search saved destinations**. Only places in the selected region appear. Use **Earlier** and **Later** to put them in order. Select any toll, highway and ferry avoidances before comparing routes.
3. Compare local time and distance estimates. The router can offer an alternative for a direct route. Multi-stop routes use one continuous itinerary. Preview the selected route before choosing **Start guidance**. A new plan requires confirmation to replace active guidance. Optionally start a [trip](TRIPS.md) alongside guidance. Exact GPS recording always requires separate consent.
4. During guidance the map replaces the vehicle view. Follow the next turn, lane hints where supported, distance, speed and estimated arrival. **Quiet** silences spoken turns. The audio dock remains available. A stale GPS fix hides the position and turn estimate. Sustained deviations trigger a local recalculation through the remaining stops.
5. **End** returns to the car view. Arrival also ends guidance. This leaves trip recording independent. The Maps dock control keeps active offline guidance in front. End it before opening an external navigator. Call interruptions, hidden activities and microphone use silence spoken cues.

Route comparison and active guidance always use offline estimates. The optional parked brief can show a second ETA with reported delays. The current implementation uses Android SQLite FTS4, MapLibre Native 12.3.1 with local PMTiles, Valhalla Mobile 0.3.1 and a Kotlin progress tracker. A fixed vocabulary of English directions uses an installed offline Android voice or [locally synthesized fallback clips](../tools/navigation/voices.py). Turn cues contain no road names, destinations or coordinates. View [software notices](app/src/main/assets/navigation/NOTICE.txt) from **Offline maps → Map software licenses**.

The route editor and its search history are temporary. While in use, the planner and map share an immutable region edition. The routing and display code needs real ARM64 device qualification, especially for low-memory panels. Verify the loaded style, 16 KB memory-page compatibility, private map file access, built-in audio focus and native route outputs on every supported build.

## Check conditions before departure

With a linked account, select a route while parked and unlocked. **Share region for weather** or **Share region for traffic** requests one report for the installed edition. Each request discloses the map region and edition to VELOX. Stops, GPS points and route geometry stay on this panel. Guests use the local estimate. A fresh report counts once toward that service’s allowance even if no incidents match. There is no automatic refresh. See the [regional service contract](../backend/CONDITIONS.md) for coverage and retention. The approved feed list is currently empty.

The brief shows the observation time and source. Weather covers a region. Traffic matches direction locally and counts the longest delay on overlapping sections. A detected closure blocks starting that route in the brief while the report is current. Choose another route and obey local signs. Missing reports do not establish clear roads. Reports expire after at most five minutes for traffic or one hour for weather. A refresh failure discards live estimates and preserves a current closure warning. Switching plans or leaving the planner discards the brief. Guidance remains offline and does not monitor closures.

## Ask for a fuel stop

With active offline guidance and a supported [on-device recognizer](VOICE.md), tap **Voice** and say “Find a petrol station on my route, avoid a long detour and turn the music down.” The last part requests one immediate media volume step. The panel reports its actual outcome separately. You can omit that part or just say “Find fuel.”

1. VELOX searches the current map edition for explicitly tagged stations on the way to the next planned stop or destination. A short detour must add at most five estimated driving minutes. The original route stays active.
2. An installed offline English voice reads the short public station name, approximate distance ahead and estimated extra driving time, plus any volume result. This does not include refueling time. No audio, names, positions or itineraries go to a voice provider. Muted guidance, missing local speech or an interrupted announcement leaves the route unchanged.
3. After the announcement, tap **Voice** again and say “What about the next one?” to skip this suggestion, “No thanks” to decline, or “Add this stop” to approve. You can also tap the named offer or **No**. The offer expires 15 seconds after its announcement starts. Changing plans, losing a reliable position, approaching a turn, leaving the dashboard or taking a call clears the request. Declining leaves any completed volume adjustment in place.

Listings identify mapped fuel stations. Confirm suitable fuel, opening hours and legal access on arrival. Area pins can fall inside the site, away from its entrance. The search examines up to 96 nearby tagged entries and routes up to three candidates from 300 m to 10 km ahead, within 1 km of the current leg. It compares real local route estimates with the remaining trip and keeps the existing stops, destination and avoidances. It cannot establish fuel stock or opening hours. Editions without fuel categories, unrecognizable station labels or a full eight-stop itinerary can yield no suggestion.

## Prepare an approved catalog

The signed application bundles the catalog at [app/src/main/assets/navigation/catalog.json](app/src/main/assets/navigation/catalog.json). An empty JSON array is valid. Each approved row needs the following fields.

| Field | Meaning |
|---|---|
| region | Stable lowercase region identifier from the manifest |
| edition | Positive integer. Keep previously supported editions in the catalog during upgrades |
| label | Plain-language coverage area |
| sha256 | Lowercase hex SHA-256 of the exact manifest bytes |
| base | HTTPS origin and optional path ending with a slash. No credentials, redirects, ports, query strings or fragments |

Place each manifest beside the catalog, named with the digest followed by `.json`. The APK supplies the trusted digest and manifest. Serve the immutable public objects below `{base}{region}/{edition}/`. Preserve exact byte lengths, identity encoding and HTTP range support. The launcher sends no account credential and ignores server-supplied filenames. Publish only editions checked against the [navigation acceptance criteria](../specs/004-navigation/spec.md), with documented rights, attribution and service limitations. Retain old editions while supported. Review storage and removal of retired editions before removing their pins.

The [pilot compiler](../tools/navigation/README.md) produces private test data. Its manifests and all synthetic sources are explicitly rejected in ordinary Android builds. No live coverage, lane availability or route safety is inferred from the pilot.

## Verification

Run the release unit suite including `RegionsTest` and `DetourTest`. On a test panel, check fuel requests with a tagged edition, expired provider credentials, rejected speech focus, interrupted announcements, a second matching station, changed drivers and late callbacks. Check interrupted transfers, changing network type, insufficient storage, a bad object, failed updates while an older route is in use, power loss and removal on an actual panel. Inspect the published attribution and test representative streets, addresses, dangerous restrictions and boundary crossings before approving any region.
