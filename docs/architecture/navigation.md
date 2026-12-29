# Offline navigation and trip state

## A region is one versioned unit

A signed-out driver can download maps, search, calculate a route, miss a turn and receive spoken directions with the hotspot disconnected. VELOX uses OpenStreetMap-derived data and open-source software to remove any dependency on paid routing, search or navigation calls. Processing, storage and transfer still consume the operating budget.

| Function | Selected component | Integration condition |
|---|---|---|
| Map | MapLibre Native Android and a regional PMTiles archive | Package vector styles, glyphs, sprites and fonts locally. Link attribution and verify offline rendering. |
| Search | SQLite FTS plus a spatial index of addresses and points of interest | Search in-region and near the current viewport locally. Include region and locality to disambiguate names. |
| Routing | Valhalla Mobile embedded on the panel | Match route graph tiles and indexes to the installed edition. Offload calculation to a bounded background dispatcher. |
| Guidance | Kotlin progress tracker over local Valhalla OSRM responses | Keep one confirmed itinerary, suppress stale guidance and reuse the local provider on a sustained missed turn. Verify lane and maneuver metadata. |
| Position | Android LocationManager | Accept current permitted measurements. Mark poor or stale fixes and suppress invalid speed. |
| Speech | Installed offline Android text-to-speech voice | Supply bundled original maneuver prompts when no offline voice is available. Keep visual directions usable throughout. |
| External option | Supported Android navigation intent, including installed Google Maps | Confirm destination handoff, designate a single source of guidance and restore the dashboard on return. |

See the [MapLibre PMTiles implementation](https://github.com/maplibre/maplibre-native/blob/main/platform/android/docs/data/PMTiles.md), [Valhalla Mobile](https://github.com/Rallista/valhalla-mobile), [route options](https://github.com/valhalla/valhalla/blob/master/docs/docs/api/route/api-reference.md) and [Ferrostar provider interface](https://github.com/stadiamaps/ferrostar/blob/main/guide/src/route-providers.md). Package availability does not establish low-memory suitability. Verify native library size, ARM64 page alignment, 16 KB page compatibility, supported data versions and offline speech on real panels.

## Android implementation and qualification

The [Android route planner](../../android/MAPS.md) uses the local Valhalla response directly. The original Ferrostar proposal remains an option to evaluate on the target hardware. The compatible native library candidate requires a newer Android Gradle Plugin and Kotlin toolchain, as recorded in the [dependency checks](../../tools/navigation/README.md). The current progress tracker is tested on synthetic itineraries. Confirm route matching, lane information, rerouting quality, memory use and audio timing on real streets before using it for driving.

## Build, publish and update

Use the [local region pilot](../../tools/navigation/README.md) to build and verify one small map, search index and routing graph from the same snapshot. Synthetic and private pilot editions stay outside the production catalog.

```text
Authorized regional OSM snapshot
  ├─ vector tiles → PMTiles + styles, fonts and sprites
  ├─ routable network → Valhalla graph and boundary metadata
  └─ addresses and places → text and spatial indexes
                 ↓
Versioned region manifest + checksums + attribution
                 ↓
Object storage → staged local download → verified active edition
```

1. Start with a compact, repeatable pilot extract. Select coverage by evidence. Record data origin, edition, ODbL and attribution obligations, redistribution rights for accompanying resources and the required data offers. Build from authorized extracts. Keep batch generation outside Vercel request handlers, using dedicated build jobs.
2. Generate neighboring regions from the same underlying edition. Preserve compatible tile identifiers and boundary connections. Test cross-border travel and routes extending outside the installed area. Reject incompatible combinations with clear information about additional downloads.
3. Publish immutable artifacts to Cloudflare R2. Advertise validated coverage, bytes, supported app versions, component versions, integrity metadata and update availability. Separate public map downloads from individual hosted-service quotas.
4. Check free space including staging, resume against the same object version and verify all files before activation. Atomically switch editions while retaining a working previous version. Keep an active route on its existing edition until safe to switch. Defer deletion of assets that are in use.
5. Keep permission loss, partial downloads, damaged archives and a missing data provider isolated from Home. Offer retry or removal while parked. Verify the offline scenario independently of the server.

## Route and trip lifecycles

- Search by address, place or saved destination. Compare duration, distance, stops and avoidances. Show alternative routes only for supported calculations, including eligible individual legs when multi-stop alternatives are unavailable. Preserve other stops.
- During guidance show the next maneuver, distance, remaining journey and available lane instructions. A voluntary itinerary change presents its detour and requires confirmation. Automatic recovery after a missed turn retains the itinerary.
- A trip can run independently from a route. Cancelling guidance restores the vehicle view. It leaves the trip record and any eligible passenger session active. Parked trip closure produces at most one summary and ends passenger access.
- Track valid distance and elapsed time across restart. Flag measurement gaps. Save an explicit parking point and generate milestones from retained summaries. Sensitive endpoints stay hidden on share previews by default.

## Live conditions

Only signed-in, permitted drivers with available allowance can request fresh weather or traffic. Fetch authorized free regional feeds with bounded requests and caching. Use the least precise geographic scope needed. Avoid sending a full private itinerary for background refresh. Match traffic to a compatible map edition and suppress unmatched or stale readings. Apply estimates locally. A change that would divert the driver requires confirmation.

If a feed is unavailable, the UI identifies the missing coverage and continues local estimates. No fallback to a paid provider. Weather and traffic suggestions use the same freshness and consent checks as the brief. Confirm terms and coverage per region in the [compatibility record](../quality/compatibility.md).

Test [navigation](../../specs/004-navigation/spec.md) and [trips](../../specs/010-trip-intelligence/spec.md) together under J02, J03, J04 and J08 in [the journey suite](../product/user-journeys.md).
