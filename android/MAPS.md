# Offline map regions

Open **Settings → Offline maps** while parked. Maps are shared by drivers on the panel and work without a VELOX account. A location or a destination is never needed to fetch a region. This build ships an empty approved catalog. Use **Choose external map app** for navigation until a verified edition is available.

## Install or update

- Review the edition, total bytes, attribution and lane coverage before choosing **Download or resume**. Downloads wait for an unmetered connection and sufficient storage. Android can defer background work or interrupt an attempt.
- A resumable transfer keeps its partial data in internal storage. On retry the panel checks completed files, requests a matching byte range and verifies the entire object. **Pause download** stops pending work. A download that has just finished can already be active.
- Each edition includes a map, style, searchable places and a route graph. The current edition changes only after every file passes verification. The panel retains the files of any edition in use during an update. Stop guidance before removing a region. Removal also deletes unfinished transfers for that region.
- An interrupted update leaves the previous edition selected. On a damaged installation, remove its files and download the region again. An unavailable or unsupported edition must never be treated as working coverage.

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

Run the release unit suite including `RegionsTest`. Check interrupted transfers, changing network type, insufficient storage, a bad object, failed updates while an older route is in use, power loss and removal on an actual panel. Inspect the published attribution and test representative streets, addresses, dangerous restrictions and boundary crossings before approving any region.
