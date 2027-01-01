# HTTP and realtime contracts

**Status** Proposed v1 interfaces for implementation and testing. The public website has a client integration boundary. The presence of a contract does not imply a deployed service.

Use HTTPS, versioned REST paths, OpenAPI 3.1 and typed Kotlin and TypeScript clients. Keep one authoritative schema per operation. The initial machine-readable files are `contracts/openapi/velox.yaml` and `contracts/events/realtime.schema.json`. The first covers the four scanner requests below and the signed-in cockpit settings routes `GET /v1/account/settings` and `POST /v1/account/settings/edit`. The second describes private change notifications. Expand coverage before implementing the additional route families, compare Utoipa output in CI and version breaking changes separately.

## Website handoff

On the configured first-party origin, accept one fragment field in a scan URL. The driver flow is `/scan#pair=TOKEN` and the passenger flow is `/scan#join=TOKEN`. TOKEN matches `^[a-zA-Z0-9_-]{22,128}$`. The panel issues a different short-lived reference per purpose. Reject mixed, repeated, malformed, wrong-origin or expired invitations. Never follow arbitrary QR destinations.

| Method and path | Authorization | Success |
|---|---|---|
| GET `/v1/auth/pairing/{token}` | Active driver bearer session | 200 with `panelName` and `expiresAt` |
| POST `/v1/auth/pairing/{token}/approve` | Active driver bearer session and explicit user approval | 204 with no response body |
| GET `/v1/passenger/invitations/{token}` | Valid passenger invitation, no driver credentials | 200 with `panelName` and `expiresAt` |
| POST `/v1/passenger/invitations/{token}/join` | Valid invitation and explicit admission request | 202 with `requestId`, pending host approval |

Both POSTs accept an empty body. Inspection is read-only. Return a non-sensitive panel label and an absolute timestamp. Suppress caching. Confirm token scope, validity and expiry at the server immediately before each state change. Atomically consume a pending token once. Two passengers need separate invitations.

Pairing binds a phone approval to a waiting panel challenge. The panel holds a separate proof to complete exchange. Verify the current driver and unlocked state on-device before completing sign-in. Do not transfer the phone's session through the QR, route or response. If a challenge expires during email verification the driver must request a fresh one.

A passenger receipt is only an identifier. Bind subsequent approval to the requesting browser through a separate short-lived session, then restrict access to the host-approved collection. A guest grant must never yield account credentials. Support first-party cookie boundaries for browser binding with secure, HTTP-only, same-site delivery and origin checks. Recheck the binding and host membership on reconnect.

The API paths include sensitive references. Strip raw values from gateway, application, trace and error logs before enabling real invitations. Use a body-based exchange instead if the deployment gateway cannot suppress token-bearing request paths, updating clients and contracts together. See [security](../security/privacy-and-security.md).

## Stable Android update feed

The installed client checks `https://github.com/iWasifAli/VELOX/releases/latest/download/update.json` together with `update.json.sig` from the same directory. No user account, panel token, Realtime subscription or Rust API call is required. Verify the detached RSA SHA-256 signature over the original bytes with the trusted public key bundled into the client. Fetch the pair again if a change of latest release interrupts retrieval. Treat persistent mismatch, invalid data or unavailability as a failed check and retain the working installation.

The signed schema uses `schemaVersion` 1, `channel` stable and `rolloutPercent` 100. Check `versionName`, `versionCode`, `packageName`, `minSdk`, `signerSha256`, `apkSizeBytes`, `apkSha256`, `apkUrl` and `releaseNotesUrl`. Require the expected project and version in the release URLs. The APK path is `/iWasifAli/VELOX/releases/download/vMAJOR.MINOR.PATCH/velox.apk`. Confirm the APK's actual package, signing identity, size, digest and version independently. Check hardware and migration support locally. Recheck the current signed offer before installation.

## Service ownership

| Route family | Inputs and intent | Returned state |
|---|---|---|
| `/v1/auth` | Verify sessions, issue and redeem pairing challenges, reconcile sign-out. Web email OTP goes directly through Supabase Auth. | Authenticated subject and device scope or an expired challenge |
| `/v1/users` | Review personal account, request export or delete after reauthentication | Own state or operation receipt and deletion status |
| `/v1/devices` | Register, list and revoke linked panels | Own authorized devices and access status |
| `/v1/profiles` | Create or update profile, set categories and request restoration | Authorized categories and revisions |
| `/v1/sync` | Send unique mutation ID, record, expected revision and category. Pull from a cursor. | Account storage and daily write window, committed revision, a conflict or an authorized page and next cursor |
| `/v1/trips` | Manage opted-in summaries, places, tracks and deletions | Authorized records and restricted transfer references |
| `/v1/passenger` | Manage sessions, approvals, invitations, approved catalog, queue submissions and host receipts | Only the caller's allowed session view and request status |
| `/v1/usage` | Query active allowances | Per-service unit, amount used, availability, expiry and reset |
| `/v1/admin` | Apply scoped policy, pause, release or audit operations under staff MFA | Minimal affected scope, committed values and audit receipt |
| `/v1/releases` | Optional managed channels only. Check installed version, platform, cohort, eligibility and pause state | Eligible signed release metadata, no applicable update or service failure |
| `/v1/regions` | Query validated region editions and compatible components | Catalog, attribution, bytes and direct download metadata |
| `/v1/conditions` | Request permitted, coarse regional live conditions | Coverage, source freshness, allowed traffic or weather information |

## Reliability and errors

Validate request and response shapes at each boundary. Use stable error codes and a safe correlation ID. Distinguish malformed input (400), expired authorization (401), forbidden scope (403), unknown resource (404), conflicting revisions (409), expired or consumed invitation (410), rate or allowance limits (429) and temporary failure (503). Provide retry guidance where known. Do not disclose account existence, secret tokens, upstream request content or private records.

Retry safe reads using a bounded backoff. For retryable changes, bind a unique operation ID to the principal, resource and request fingerprint. Resolve an uncertain outcome before repeating a consequential operation. A QR that has already been consumed cannot be used to grant another session. Never automatically replay a call, approval or elective change to the active route.

## Realtime delivery

Use private Supabase Realtime channels authorized per owner, device or admitted browser. A versioned notification includes an event ID, kind, opaque resource ID, positive revision and occurrence time. The allowlist covers admission, catalog, queue request, session closure, profile revision, device revocation and allowance changes. Public and guest channels cannot subscribe to private profile changes. Never include credentials, media titles, account emails, trips, prompts or personal content in notifications.

Persist first, notify second. Deduplicate events, ignore superseded revisions and re-read authorized state after gaps, expiry or reconnect. Realtime transport alone cannot acknowledge a queued song. Only the host's durable receipt permits a queued status. Enforce revocation on the next request independently of event delivery. The [data model](data.md) defines transaction and ownership rules.

## Contract verification

Test the four scanner paths with a fake service before using a live account. Compare exact methods, absence or presence of the driver bearer, valid body types, empty 204 handling and the difference between 202 pending admission and an actual host approval. Reject invalid dates, mixed tokens, replay, an expired challenge and unrecognized origins. Simulate offline retries, stale and duplicate events, cross-account access, a final available quota unit and a deleted account attempting to sync.
