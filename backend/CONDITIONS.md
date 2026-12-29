# Regional traffic and weather

[Navigation](../specs/004-navigation/spec.md) and the [departure brief](../specs/010-trip-intelligence/spec.md) can use fresh, approved public observations for the installed map edition. The [source list](conditions/catalog.json) ships empty. Both services start paused with zero allowance. No provider, region or license is claimed.

## Request from a registered Android panel

Send HTTPS `POST /v1/conditions` with the device bearer, JSON content type and a body up to 1 KiB. Omit Origin, cookies and query parameters. Send one service per action, after explaining the regional disclosure and receiving consent from the active unlocked driver. Do not infer consent from account, backup or history settings. Generate a fresh UUIDv4 for the action. Use the same ID only for a retry of that action.

```json
{
  "service": "weather",
  "region": "sample",
  "editionDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "consent": true,
  "requestId": "af928060-29f9-4cc4-912f-ead7fa06b25d"
}
```

The service is `weather` or `traffic`. The region slug matches `[a-z0-9][a-z0-9-]{0,47}`. The 64 lowercase hex digits identify the exact installed map manifest. Never include coordinates, stops, search terms, route geometry or driver identifiers. The API authenticates the registered device, checks the active account and reads the matching regional cache. It cannot verify a physical touch or a local profile change. Cancel the request and discard late results on driver, consent, route, edition or region changes.

HTTP 200 echoes `service`, `region`, `editionDigest` and returns `status`. Reject mismatches. Limit responses to 64 KiB.

| Status | Meaning |
|---|---|
| `uncovered` | No current approval for this service and edition |
| `unavailable` | No valid observation in the cache |
| `stale` | The last matching observation expired |
| `available` | A fresh observation as defined below, plus `source` and `attribution` for plain-text display |

Only `available` includes observations. Display age, source and attribution. Drop expired or future readings. Preserve offline guidance and identify its ETA separately on any failure. Match directed incidents locally within the approved bounds. Suppress unmatched reports. An empty report cannot establish free-flow traffic. Never treat a closure as a passable delay. Confirm elective diversions.

Errors return `code` and `correlationId`. Handle invalid input (400, 413, 415 or 422), missing or revoked credentials (401), missing consent or a forbidden caller (403), duplicate delivery (409), exhausted or paused service (429) and outage (503). Check `GET /v1/usage` for the effective limit, availability and UTC reset.

An available result commits one account quota unit and one device receipt in the same transaction. Weather and traffic have independent allowances. Other outcomes spend nothing. A lost response may follow a successful commit. A repeat ID on that panel cannot spend another unit while the receipt exists. Do not queue offline retries or generate a replacement ID automatically.

## Review a source before enabling a region

1. Record evidence for the exact service, edition, bounds and limitations in the [compatibility record](../docs/quality/compatibility.md). Verify free use, server-side caching, redistribution, retention, attribution, transformation, permitted request rate and renewal dates with the actual provider. Archive the review and terms. A string in configuration cannot establish rights.
2. Reference that review in the compiled list. Supply a fixed normalized JSON endpoint and public terms URL. Both must use canonical HTTPS domains without credentials, custom ports, query or fragment. Only enable a region after the deployed map catalog and panel agree on the edition, limits and rights. Test synthetic data first.
3. Use at most 64 entries, unique by service, region and edition. Bounds are inclusive WGS84 west, south, east and north in degrees. Use ordered bounds without crossing the antimeridian. Trim text, excluding controls and bidirectional overrides. Allow up to 80 characters for source, 240 for attribution and 120 for review reference.

This fictional entry illustrates the format.

```json
[{
  "service": "weather",
  "region": "sample",
  "editionDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "bounds": [70, 30, 71, 31],
  "url": "https://feeds.example.test/sample/weather.json",
  "source": "Synthetic weather",
  "attribution": "Fictional data for isolated testing",
  "rights": "freeRedistribution",
  "terms": "https://license.example.test/terms",
  "review": "Test fixture only",
  "validUntil": "2030-01-01T00:00:00Z"
}]
```

The normalized upstream response includes exactly one service object. Use UTC whole seconds with `observedAt <= now < expiresAt <= validUntil`.

```json
{
  "service": "weather",
  "region": "sample",
  "editionDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "observedAt": "2028-03-01T12:00:00Z",
  "expiresAt": "2028-03-01T12:30:00Z",
  "weather": {"temperatureC": 15.5, "condition": "cloudy"}
}
```

- Weather lasts at most 3,600 seconds. Temperature must be finite between −100 and 65 °C. Conditions are `clear`, `cloudy`, `rain`, `snow`, `fog`, `storm`, `dust` or `mixed`.
- Traffic lasts at most 300 seconds. Set the service to `traffic` and replace the weather field with `"traffic":{"incidents":[{"kind":"closure","from":[70.5,30.5],"to":[70.7,30.8],"delaySeconds":0}]}`. Accept up to 128 incidents. Each directed pair has distinct in-bounds longitude-latitude endpoints and occurs once. Kinds are `closure`, `congestion`, `construction` and `incident`. Delay is an integer from 0 to 21,600 seconds.

## Operation and withdrawal

Apply [migrations and API grants](README.md#configure-and-deploy). Create a separate unprivileged `velox_conditions` login and apply [worker grants](maintenance/conditions-grants.sql) as the migration owner. Give the worker only its own `DATABASE_URL` and restrict outbound access to PostgreSQL and the reviewed feed hosts. Maintain network restrictions even with the worker’s DNS checks. The HTTPS client disables proxies and redirects and uses only the addresses its resolver checked. A mixed answer containing a private, loopback, metadata or other special-use address fails the entire lookup. Catalog hosts ending in `.internal` or `.arpa` are rejected. The API can only read snapshots. The worker has no access to panel identities or receipts.

Schedule one non-overlapping `cargo run --locked -- refresh-conditions` job outside request handling. Set the interval within provider limits and below the observation lifetime, allowing for sequential requests. Each enabled feed receives a fixed GET with a five-second timeout, no redirects and a 48 KiB body limit. A lookup never contacts a provider. The worker skips paused services. Reject invalid catalogs, expired approvals and older or conflicting snapshots. Alert on failed jobs. A failed refresh leaves earlier data usable only until expiry.

Deploy API and worker from the same reviewed build. Any grant change selects a new cache key. The API treats an invalid catalog as uncovered. Choose an allowance through the audited staff controls and enable a service only after isolated verification. To withdraw rights, pause immediately, stop refresh, remove the entry, purge affected cached data as required and replace all running revisions before resuming other regions. Keep unavailable regions marked accordingly.

Run [cleanup](maintenance/cleanup.sql) regularly. It removes snapshots and retry receipts aged 24 hours or more. Receipts contain only a device reference, request UUID and creation time. Device removal cascades to receipts. Usage counters retain per-service totals without geography. Exclude all authorization, request and response data from logs, including gateway logs.

Run `cargo test --locked --features postgres-tests -- --test-threads=1` against an isolated local test cluster per the [backend instructions](README.md#check-a-local-build). Tests use fictional feeds, loopback HTTP and separate PostgreSQL roles. They do not establish provider rights, regional availability or production scheduling.
