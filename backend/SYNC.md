# Opt-in driver backup

This implements the panel store for [driver sync](../specs/011-profiles-cloud-sync/spec.md). Authentication, local driver unlocking and permission to record a trip are separate from consent to back it up. The client must offer each category independently to the unlocked driver. Never upload a whole preferences file, device journal or pending command.

## Enable the service

1. Follow the [API setup](README.md) using PostgreSQL 15 or later. Apply migration 0003 and refresh [runtime grants](maintenance/grants.sql). Only the unprivileged API login should serve requests. Keep the `velox` schema private. Use verified TLS, managed encryption at rest and encrypted recovery copies. Disable body, query-parameter, credential and SQL bind logging.
2. Storage begins paused with zero allowance. Provision it through a reviewed staff policy. Existing backups remain readable and removable during a pause or after a reduction. Storage counts the UTF-8 bytes of retained compact JSON values, including conflicting alternatives. It excludes indexing, tombstone and retry metadata. Staff usage reserves whole MiB, rounded up. The driver receives exact bytes from sync and fractional MiB from the usage endpoint.
3. Verify a prepared panel against two independent test accounts. The API accepts a registered panel bearer via HTTPS without a browser Origin. It derives ownership from that registration, checks expiration and locks the device against concurrent revocation. Each transaction sets the row-security owner locally and serializes changes per account. No cloud account identifier supplied in a request body can select another owner.

## Signed-in website

`GET /v1/account/settings` accepts an active driver's verified web session. It returns only the default appearance and driving controls for that account. It uses the same verified identity as the device list. It accepts no selector or panel credential. The driver can view these settings without exporting the rest of the account. See the [response contract](../contracts/openapi/velox.yaml).

Each category includes the number of unexpired panel registrations with permission, the latest cloud revision, its value and up to four alternatives. A grant allows backup. It does not imply an active connection or automatic upload. Withdrawal and revocation leave existing cloud copies intact. A missing revision means no copy exists. A revision with a null value is a deletion. The website receives revisions as decimal strings to preserve all 64 bits. Keep this response out of persistent browser storage and discard it on session changes.

Reading settings cannot register a panel, grant permission, send commands, resolve a conflict or restore a layout. Browser sessions cannot call the native sync routes.

### Edit a saved setting

The API accepts an explicit online `POST /v1/account/settings/edit` from the configured website origin with the driver's verified session. The website supports [appearance](../web/site/README.md#edit-a-saved-appearance) and [driving controls](../web/site/README.md#edit-driving-controls) edits. Use [the account page](../web/site/README.md#choose-between-cloud-copies) or the Android backup flow to choose between competing versions. The stored dock order starts at the driver’s side. Mirror each row for the right-hand display only. Keep the wire value `Softer` for the button shown as Quieter. Use the driver's last reviewed account ID and revision as preconditions. The service chooses the owner from authentication and requires an unexpired panel with permission for the category.

```json
{
  "expectedAccountId": "1b2194ac-2413-41c4-a389-45b7b12e2394",
  "category": "appearance",
  "revision": "11",
  "resolve": false,
  "value": { "theme": "Elegant", "light": "Night", "brightness": 85, "skipStartupAnimation": true }
}
```

- An ordinary edit replaces an existing, unambiguous `appearance` or `controls` value. It cannot create a record, delete one or revive a deletion. The record ID is always `default`.
- To settle a conflict, show all choices for that revision. After separate confirmation, send `resolve: true` and exactly the selected stored value. A recorded deletion requires an explicit `value: null`. Never infer a choice from a missing field.
- A successful response contains the resulting revision as decimal text, for example `{"revision":"12"}`. An ordinary edit with an identical value keeps the revision without consuming a write. A resolution clears alternatives, advances the revision and consumes one write even when the driver keeps the current value or deletion. Changed copies share the account storage and daily write limits with Android. No panel receipt, permission or command is created. A panel must still review and restore the result.
- For a stale revision or an unavailable choice (409), keep the same driver's draft in memory and refresh. After an uncertain reply, compare the latest copy before asking for a new decision. Never silently rebase or resubmit a draft. Replaying a committed change against the old revision cannot charge twice.
- Stop on 401 or 403. Discard the draft if the session ends or the driver changes. Respect 429 and any supplied retry time. Recheck the panel's consent and storage status before retrying.

## Panel contract

The following endpoints use only the panel credential.

All success responses are HTTP 200 JSON with caching disabled. Send JSON POST bodies and use no query string. Version, revision, cursor and timestamp fields are non-negative signed 64-bit integers. The lightweight revision check uses decimal strings on the wire. Clients should keep operation state by account, registration and category. Never follow an authentication failure by replaying old changes under another account.

### Check for newer settings

`GET /v1/sync/revisions` takes the registered panel bearer without a browser Origin. The [response](../contracts/openapi/velox.yaml) contains at most the two portable setting revisions. A panel with just an appearance backup might receive `{"appearance":"9007199254740993"}`. Preserve the exact decimal text or parse to a positive signed 64-bit integer. No account is created, permission changed or daily write consumed.

- The service checks enabled permissions for this registration and returns the current revision of each stored default record. A conflict and a recorded deletion also carry revisions. An erased category, a missing copy or a category without permission is omitted. An empty object is valid.
- A revision alone grants no permission to apply the setting. Before pulling, check the active driver, local consent and the current registration and permission version. A response can become stale. An absent key, a lost reply or an old server without this route cannot justify clearing queued edits, advancing a cursor or applying defaults.
- Stop checking on authentication failure. Keep the existing manual restore and offline queue available under their normal safeguards. The [Android Settings screen](../android/BACKUP.md#check-for-changes-from-another-device) checks again 15 seconds after each successful response on a validated connection. By default a restore requires discovery and explicit review. With [separate permission to receive changes](../android/BACKUP.md#receive-future-settings), Android can check the current grant and pull the full setting at that exact revision. A conflict or deletion still requires manual review.

### Discover and consent

`GET /v1/sync` returns `accountId` (opaque UUID), `categories`, `usedBytes`, `limitBytes`, `paused` and `dailyWrites`. Every category maps to `{"enabled":false,"version":0}` on a fresh account. A new panel must request its own consent even if another panel has already shared a record.

`dailyWrites` reports `used`, `limit` and `resetAtMs` for the linked account across all its panels and website edits. The 6,000 daily write limit resets at midnight UTC. The reset is a Unix timestamp in milliseconds. Clients can omit the meter for older servers that lack this field. New committed panel mutation IDs and committed changes to website settings consume this allowance. A retry of a recorded mutation returns its receipt even when the allowance is exhausted. Consent changes and reads remain available.

`POST /v1/sync/consent` takes the category's latest version.

```json
{"category":"appearance","version":0,"enabled":true,"erase":false}
```

The reply contains the current `enabled` and `version`. Persist it before transferring anything. Re-read state after an uncertain reply. A stale attempt gets 409. To stop, cancel pending transfers locally immediately and submit `enabled:false`. This leaves existing cloud copies available to authorized panels. Only after separate explicit confirmation submit `enabled:false, erase:true` to remove that category's cloud values, alternatives and receipts across the account. Erasure disables consent on every registration and advances the category reset version. An earlier pending grant or upload cannot repopulate erased data. A driver who opts in again must deliberately choose any fresh local upload.

### Upload a record

`POST /v1/sync` accepts one mutation. Use a new random UUID per intent. Persist the complete body before dispatch and retry the same operation after a lost response. An initial write uses base revision zero. Subsequent edits use the most recently reconciled record revision.

For [automatic panel edits](../android/BACKUP.md#recovery-and-storage), an applied revision can differ from the newest record the panel has read. A retry can acknowledge an earlier local upload even after another device has edited the record. Preserve the newer record for review and use the receipt only for the values it acknowledged. A confirmed cloud resolution does not imply that the selected settings have been applied to a panel.

```json
{
  "category":"appearance",
  "version":1,
  "mutationId":"7a1d7952-86d7-4536-a2eb-403c8bda1b6c",
  "recordId":"default",
  "baseRevision":0,
  "value":{"theme":"Modern","light":"System"},
  "resolve":false
}
```

The response contains `status` (`complete` or `conflict`) and `revision`. Retries with identical input, registration and valid consent receive the original result even if the record later changed. A reused operation ID with different content returns 409. Mutation receipts retain a fingerprint, identifiers and the result only. They expire with the panel registration or category erasure.

To remove an existing record send explicit `value:null`. A tombstone keeps its ID and revision so older panels see the deletion. A stale edit retains the current value and up to four distinct alternatives. A deletion can itself be a competing choice. During a pause or quota reduction, an explicit resolution may keep or reduce the stored byte count. A new tombstone must free bytes. Equivalent JSON numbers such as `31` and `31.0` match an existing choice and preserve its stored representation. Pull the current record, show every option to the unlocked driver and submit the chosen value unchanged with `resolve:true`, a fresh mutation ID and the latest record revision. A further race or fifth alternative returns 409. Keep the pending local change, refresh and ask again. No client should silently choose a winner.

### Restore and reconcile

`POST /v1/sync/pull` accepts `{"category":"appearance","version":1,"cursor":0}`. Start at zero on first restore. Only the requested authorized category is returned.

When a driver confirms a reviewed appearance or controls restore, the Android client repeats discovery and requests the full category with cursor zero. It requires the same permission version, exactly one matching default record, no alternatives and no further pages. A different revision, deletion or value needs another review. A deletion the driver already reviewed can reset that category. The local write checks for intervening edits separately. This is a point-in-time check. It does not lock the server while the panel writes its preferences.

```json
{
  "records":[{"recordId":"default","revision":2,"value":{"theme":"Modern","light":"System"},"alternatives":[]}],
  "nextCursor":2,
  "more":false
}
```

Apply the page and advance the local cursor together. While `more` is true, request the next page with that cursor. Pulls return current records in increasing revision order, including tombstones and conflicts. A page has at most 16 records and 192 KiB of encoded record data. This is a resumable view of latest values. A record edited between pages can reappear at a higher revision. A valid mutation reply does not establish that unrelated records were downloaded.

## Portable fields

A value is a complete object of at most 24 KiB, or a tombstone. All listed fields are required except those marked optional. Omit absent optional fields. The two settings categories use the literal record ID `default`. Every other record requires a stable, nonzero, lower-case hyphenated UUID.

| Category | Portable value |
|---|---|
| `appearance` | `theme` (Modern, Clean, Futuristic, Elegant, Simple or Sport), `light` (System, Day or Night), optional `brightness` (50, 70, 85 or 100), optional `skipStartupAnimation` (only `true`) |
| `controls` | Boolean `rightDriver`, boolean `miles`, `order` containing Voice, Home, Maps, Softer, Louder, Mute, Play and Next exactly once each |
| `scenes` | `name` up to 36 characters and boolean `startTrip`. Optional `theme`, `light`, `brightness` and `suggestHour` (0–23). At least one portable action is required |
| `places` | `name` up to 80 characters, `lat`, `lon` and `at` |
| `summaries` | `startedAt`, `elapsed` in milliseconds (up to 366 days), `meters` from 0 to 1 billion, boolean `partial` and `favorite` |
| `tracks` | `points` with 1–256 samples of `lat`, `lon` and `at`, ordered by non-decreasing time. Use one UUID per chunk and separate explicit exact-track consent |

For both panel uploads and website edits, omit `skipStartupAnimation` to keep the animation enabled or turn it back on. Existing copies with the field omitted remain unchanged. To skip the animation, send the JSON boolean `true` in `appearance` only. The service rejects `false`, `null` and non-boolean values for this field. Preserve the choice when editing other appearance fields. Reduced motion and spoken greetings are independent.

Older panels and browsers that check every field reject an appearance copy or alternative containing `skipStartupAnimation`. Update the service and clients before sharing an opt-out across devices.

Timestamps are Unix milliseconds. Latitude ranges from −90 to 90 and longitude from −180 to 180. Labels must be trimmed, contain at least one letter and use letters, numbers, spaces or `-'(),.#`. Scene names can also use `&/%_`. Credential markers are checked at the start of a word, so ordinary names such as `Spin Class` and `Task-1` remain available. Validation rejects unfamiliar fields, URLs and common credential patterns. A label can still contain private words. Preview names before sharing. Exclude access tokens, PINs, phone pairings, local app identifiers, credentials, contact records, media paths and permissions from all client projections. Restoring a scene never authorizes executing it.

## Recovery and verification

- A 401 means the panel is invalid, expired or revoked. Stop before any further transfer. A 403 includes disabled or replaced consent. Drop authorization and check the current account state. Do not automatically opt in again.
- A 400 or 422 indicates invalid data. A 409 requires reconciliation. A 413 exceeds the transport limit. A 429 from a new write at the daily limit includes the reset as an HTTP date in `Retry-After`. A storage pause or byte limit has no scheduled reset and carries no such header. Consult sync state and `GET /v1/usage` for allowance and override details. Preserve unsent edits. Retry transient 5xx and connectivity failures with backoff.
- Remote sign-out removes that registration. It does not erase local files or the owner's backups. Deleting the Supabase Auth identity cascades through active device credentials, category grants, cloud copies, receipts and usage. No service-role Auth deletion route is exposed by this store. The [account removal workflow](ACCOUNT.md) and disaster recovery process must enforce the [deletion schedule](../docs/security/privacy-and-security.md), including replaying removals before opening a restored database.
- Run `cargo test --locked --features postgres-tests` against an isolated disposable PostgreSQL instance as described in the API guide. The fixtures use synthetic records and identity responses. Verify runtime grants, locked and revoked panels, offline consent changes and backup restoration on a test deployment before allowing production data.
