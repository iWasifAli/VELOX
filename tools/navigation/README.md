# Offline region pilot

Build and check one small region locally from a single snapshot. This exercises [navigation](../../specs/004-navigation/spec.md) and the [region design](../../docs/architecture/navigation.md) with a real Valhalla graph, MapLibre vector tiles and offline SQLite search. Every manifest has `pilotOnly: true`. Keep these packs out of public catalogs, release assets and Android defaults. No hosted service, account, driver data or API key is involved.

To refresh reviewed build dependencies, update `requirements.in`, then run `uv pip compile --python-version 3.12 --generate-hashes --no-header requirements.in -o requirements.txt` here. Review the complete transitive diff before installing the lock.

## Run a private pilot

Use Linux x86-64, CPython 3.12 and SQLite with FTS4, Unicode61 and R-tree. These are the tested build host settings. Install the native tools in an isolated environment. Once installed, the following commands run offline.

```sh
cd tools/navigation
python3.12 -m venv .venv
. .venv/bin/activate
python -m pip install --require-hashes --only-binary=:all: -r requirements.txt
python -m unittest -v test_region

work=$(mktemp -d)
pin=$(python pack.py build pilot.osm pilot.json "$work/one")
python pack.py verify "$work/one" --sha256 "$pin" --version-code 1
python pack.py install "$work/one" "$work/store" --sha256 "$pin" --version-code 1

sed 's/"edition": 1/"edition": 2/' pilot.json > "$work/two.json"
next=$(python pack.py build pilot.osm "$work/two.json" "$work/two")
python pack.py install "$work/two" "$work/store" --sha256 "$next" --version-code 1
python pack.py rollback "$work/store" --version-code 1
```

The fictional six-node grid was written for these tests. Never import it into OpenStreetMap or use it for driving. The smoke route starts on Pilot Road, ends at Voyage Station and measures about 2.2 km. Tests also take a detour, insert a stop, check an address, a place and an empty viewport, reject an uncovered waypoint, corrupt and truncate each payload, and simulate interruption just before activation.

**Trust boundary.** The builder prints the SHA-256 of the exact manifest bytes. The example trusts that local process. For a transferred pack obtain the digest independently from an authenticated source. Never trust a digest supplied alongside an untrusted download. A production client must authenticate its catalog before installation. The local program provides no network downloader, signature service or publication command.

Use a separate private, application-owned store for each region. Installation reserves space for the staged bytes plus a MiB, rejects additional files and links, validates bounded payloads before parsing native formats, syncs the verified directory and atomically replaces `state.json` under a single writer lock. Each edition directory is named for its manifest digest. A failed switch can be retried. Explicit rollback rechecks the previous edition and keeps the highest accepted edition number to prevent replay. Keep readers pinned to their original digest until guidance ends. This tool never edits or removes existing editions. Clean up unused directories and abandoned staging files offline when no readers or writers remain.

## Android v1 contract

Read the five fixed files from app-private storage. Reject unsupported schemas, untrusted hashes, unavailable capabilities and incompatible versions. Block `pilotOnly` in production. Finish installation while parked and pin each route to one edition. The CLI models a local handoff. It cannot determine vehicle state.

| Manifest field | Meaning |
|---|---|
| `schema`, `pilotOnly` | Integer 1 and boolean true. The manifest is single-line UTF-8 JSON with sorted keys and one trailing LF. Verify the raw bytes before parsing. |
| `region`, `edition`, `minVersionCode` | Lowercase ID matching `[a-z][a-z0-9-]{0,47}`, strictly increasing positive integer and smallest accepted Android version code. |
| `bounds` | Inclusive [west, south, east, north] in WGS84 degrees. Individual points use [longitude, latitude]. The envelope does not guarantee routable streets everywhere. |
| `source` | Snapshot name, `kind` of `synthetic` or `osm`, lowercase SHA-256, license and visible attribution. |
| `checks` | One literal search word in `query` and two endpoint coordinates in `route`. Only include public or artificial checks. |
| `files` | Exactly four keys as below. Each contains integer `bytes` and lowercase hex `sha256`. Limit each to 128 MiB and manifest to 16 KiB. Sum payload lengths plus manifest length for total bytes. |
| `components` | `map=pmtiles-v3`, `search=fts4-rtree-v1`, `routing=valhalla-3.6.1`. |
| `services` | `map`, `search`, `routing` true for these probes. `lanes`, `traffic` false. No validated boundaries between different packs. |

- **map.pmtiles** contains gzip-compressed MVT roads at zoom 13. **style.json** is an offline style without labels, glyphs, fonts or sprites. Set `sources.region.url` programmatically to `pmtiles://` followed by the absolute app-private file URI, replacing the template `pmtiles://file://{REGION}/map.pmtiles`. See [MapLibre PMTiles](https://github.com/maplibre/maplibre-native/blob/main/platform/android/docs/data/PMTiles.md). Check attribution in the UI. The small street layer omits many details required for real driving.
- **search.sqlite** contains `places(id INTEGER PRIMARY KEY, name TEXT, address TEXT, locality TEXT, lat REAL, lon REAL)`, `places_fts(name,address,locality,category)` using FTS4 Unicode61 with `docid=id`, and `places_geo(id,minLon,maxLon,minLat,maxLat)` using R-tree. Use read-only access. Check these SQLite extensions on each Android build. See `region.search` for a parameterized viewport query. Search indexes nodes and valid closed areas with an address or a named shop or amenity. Area pins are interior points. They do not establish driveway access. Fuel suggestions require a name and the OSM tag `amenity=fuel`. The builder excludes restricted and conditional vehicle access from suggestions. Check forecourt access, approachable roads and duplicate pins as part of regional review. Fuel grade, stock and opening hours remain unknown. Earlier editions remain usable for ordinary search and directions. Rebuild, verify and pin a new edition number to enable fuel suggestions.
- **valhalla.tar** is an uncompressed USTAR of graph tiles. Open it directly as `mjolnir.tile_extract` with `tile_dir` empty. Never unpack it. Request auto costing and OSRM format. The probe requires a positive distance and duration, maneuver steps on every leg and waypoints within 100 m of their requested positions. This cutoff is for build checks. No administrative, timezone or live data is bundled.

## Data and redistribution

Use only reviewed local inputs. Copy `pilot.json` outside the repository, assign an actual region and edition, and provide a small `.osm.pbf` with the independently checked SHA-256 of the exact bytes. Set `source.kind` to `osm`, `source.license` to `ODbL-1.0` and attribution to `© OpenStreetMap contributors`. Record the source URL, snapshot date, processing steps and permissions separately. Pick a boundary containing every input node, a matching indexed word and two known reachable road positions. The pilot limits inputs to 16 MiB and one degree on each axis inside ±85° latitude without crossing the antimeridian. Run native compilers in a constrained build environment with no secrets.

A local check against the [Valhalla test extract](https://github.com/valhalla/valhalla/tree/master/test/data) for Liechtenstein exercised a real PBF. No external extracts or generated tiles are shipped. Before any redistribution, review [OSM copyright and attribution](https://www.openstreetmap.org/copyright), [ODbL](https://opendatacommons.org/licenses/odbl/1-0/), database share-alike and data-offer obligations, third-party notices and any separate source terms. The manifest fields do not confer rights.

### Islamabad test extract

A private build used an [OpenStreetMap snapshot from western Islamabad](https://github.com/sajjadgill720/Nust-map-view/blob/f607627bcd1ebe52f237265156be410e2a090d6b/map.osm) attributed to © OpenStreetMap contributors under ODbL 1.0. The test converted nodes and ways to PBF with Osmium, omitted contributor fields and held the input and all outputs outside the project. Use the OSM license and attribution above for independent checks.

The test used bounds `[72.836,33.619,73.049,33.683]`, a `Hospital` search and waypoints `[[73.004587,33.6426185],[72.9953034,33.6563699]]`. Both directions returned route steps. Including closed areas expanded the search index from 64 to 115 entries and recovered a forecourt absent from the node-only results. This is a desktop compiler check. Neither the snapshot nor a redistributable map edition ships with VELOX. No road, entry point or regional completeness has been verified.

## Android dependency evidence

Maven Central POMs, AAR manifests, Gradle AAR metadata and ARM64 ELF load segments were inspected for the API 28 minimum, compile SDK 35 project. These observations require integration builds and physical panel tests before release.

| Candidate | Findings |
|---|---|
| [MapLibre Android 12.3.1](https://repo.maven.apache.org/maven2/org/maplibre/gl/android-sdk/12.3.1/) | `org.maplibre.gl:android-sdk:12.3.1`, min API 23, Kotlin 2.0.20, ARM64 16 KiB load alignment. PMTiles support is documented from 11.7.0. |
| [Valhalla Mobile 0.3.1](https://repo.maven.apache.org/maven2/io/github/rallista/valhalla-mobile/0.3.1/) | `io.github.rallista:valhalla-mobile:0.3.1`, min API 26, Kotlin 2.0.20, ARM64 16 KiB alignment. Its library reports 3.6.1 and measures about 133 MB before stripping. Include `com.stadiamaps:osrm-openapi:0.0.10` for OSRM models. Version 0.6.6 requires compile SDK 36. Verify the fork reads each generated graph before qualification. |
| [Ferrostar core 0.46.0](https://repo.maven.apache.org/maven2/com/stadiamaps/ferrostar/core/0.46.0/) | `com.stadiamaps.ferrostar:core:0.46.0` includes a custom route provider. Min API 25, ARM64 16 KiB alignment including JNA 5.17.0, core library desugaring with `com.android.tools:desugar_jdk_libs:2.1.5`. Kotlin 2.2.21 requires [Android Gradle Plugin 8.10 or later](https://developer.android.com/build/kotlin-support) for supported processing. The project currently uses 8.9.2 and Kotlin 2.1.20. Older 0.36.0 and 0.38.0 libraries showed 4 KiB alignment. |

Check resolved dependencies, actual APK alignment, size, memory on a 2 GB panel, route-provider conversion, speech, coverage and missed turns under [J02](../../docs/product/user-journeys.md). No Android or road-test certification follows from these host checks.
