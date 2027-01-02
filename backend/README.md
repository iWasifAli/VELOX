# VELOX handoff, passenger and staff API

Rust, Axum, SQLx and PostgreSQL serve the [public scanner](../contracts/openapi/velox.yaml), registered panels and passenger browsers. The service authenticates a driver against Supabase Auth, exchanges a one-use panel challenge, and limits each guest to an approved set of song titles. The Android host verifies the active driver, presents the approval controls and appends songs to its own queue.

[Service boundaries](../docs/architecture/cloud.md) · [Session rules](../docs/security/privacy-and-security.md) · [Driver accounts](../specs/011-profiles-cloud-sync/spec.md) · [Passenger experience](../specs/012-passenger-experience/spec.md)

## Check a local build

Use a current stable Rust toolchain with Cargo, Rustfmt and Clippy. Direct versions and the dependency graph are pinned in `Cargo.toml` and `Cargo.lock`. Run within `backend`.

```sh
cargo fmt --check
cargo clippy --locked --all-targets --all-features -- -D warnings
cargo test --locked
cargo build --locked
```

For integration tests, point `DATABASE_URL` at an isolated local PostgreSQL database using a role allowed to create temporary test databases and isolated test roles. Use PostgreSQL 15 or newer. Run `cargo test --locked --features postgres-tests`. SQLx provisions one database per test. The fixture creates a minimal test-only `auth.users` table and a loopback Supabase identity stub. This checks the HTTP handlers and migration against real PostgreSQL without a live account. Never use a production database for tests.

### Check the connected phone and passenger journey

For a separate two-panel test, run [the Android backup journey](../android/BACKUP.md#run-the-two-panel-backup-test) with `tools/test-connected --backup`. It uses the same loopback PostgreSQL requirements and the Android toolchain. The default command still runs the browser journey below.

To verify both web edits through the Android backup client, prepare both test setups and run `tools/test-connected --cockpit`. This local option uses JDK 17 and the Android SDK to build the debug test classpath, then selects `tests::postgres::browser_to_android_restore`. It requires the [Kotlin restore check](../android/BACKUP.md#run-the-two-panel-backup-test) to restore both saved categories, then accept a later theme while leaving new driving controls for manual review. The browser replaces an earlier theme during the check to exercise stale revision handling. The default browser command does not need Java.

The [API workflow](../.github/workflows/backend.yml) runs the default browser journey on pull requests and before production promotion. It uses a disposable password and a PostgreSQL listener bound to IPv4 loopback. The browser test uses the same synthetic publishable key format as the [website tests](../web/site/tests/environment.ts).

From the repository root, install locked dependencies in `web/site` and `web/passenger` with `npm ci` in each. Install Playwright Chromium or set `CHROMIUM_PATH` to a compatible browser. Set `DATABASE_URL` to an isolated PostgreSQL test role at `127.0.0.1` without query parameters, then run [`tools/test-connected`](../tools/test-connected). The script builds both clients into a temporary directory and runs the explicitly selected SQLx browser test. Ordinary Cargo test runs skip this test.

Two Chromium contexts navigate reserved HTTPS test hosts. The harness sends their API requests to an ephemeral loopback Axum server with a fresh PostgreSQL database. It checks approval before redemption, a pending passenger’s restricted view, a song request and queue receipt, and loss of both panel and guest access after revocation. With 1 MiB enabled in the test database, the driver also sees an empty backup, a panel upload on manual refresh and the result of a confirmed change to the theme and startup animation. The simulated panel checks the [permitted revision numbers](SYNC.md#check-for-newer-settings) before pulling each browser edit and the later controls deletion. It checks that revocation also ends revision access. The simulated panel retrieves the new version, checks that startup is off with lighting and brightness unchanged and verifies that the change used one write. The driver then changes units, driver side and button order. The test checks the exact settings and write count after that edit. A competing offline theme appears on automatic refresh while driving controls remain editable. The browser resolves the competing theme, then confirms an existing controls deletion. The simulated panel checks both results, including the empty alternatives and one write per decision. A new controls backup and a later theme conflict remain visible after revocation removes both permissions. The test substitutes an identity fixture for email delivery and an HTTP client for the Android panel. Verify actual TLS, CORS preflight, email, Keystore, camera use and playback on a separate integration system.

## Configure and deploy

Use the server environment or a secret manager to export the names in `.env.example`. No browser bundle needs the database connection string.

| Name | Expected value |
|---|---|
| `DATABASE_URL` | PostgreSQL connection URL for the same Supabase project. Remote connections require full TLS certificate and hostname verification |
| `SUPABASE_URL` | Canonical HTTPS project origin with no path or trailing slash |
| `SUPABASE_PUBLISHABLE_KEY` | The project's `sb_publishable_` key. Never pass an admin key |
| `SITE_ORIGIN` | Exact HTTPS origin hosting the scanner and passenger app, without a path or trailing slash |
| `ADMIN_ORIGIN` | Optional canonical HTTPS staff origin, separate from the public site. Leave unset to reject staff requests |
| `PORT` | Optional local listener port, default 3100 |

1. Use a fresh Supabase development project with email OTP. Connect directly as the migration owner and run `cargo run --locked -- migrate`. The foreign keys require Supabase's real `auth.users`. Do not expose the private `velox` schema through browser data APIs.
2. Provision a separate login named `velox_api` without administrative privileges. Apply [runtime grants](maintenance/grants.sql) as the owner. Configure the service with that login. Pooling is limited to four connections per instance and prepared statement caching is disabled. Check total database connections under concurrent cold starts.
3. Schedule [cleanup](maintenance/cleanup.sql) at least every few minutes as the owner through PostgreSQL scheduling, or run `cargo run --locked -- cleanup` from a trusted external scheduler. Expired rows lose access immediately even if deletion runs late. Run cleanup after restoring a database. Reconcile any revocations and deletions before reopening access.
4. For local serving use `cargo run --locked` and check `http://127.0.0.1:3100/health`. This endpoint checks process liveness only. Use local HTTPS termination to test the browser's secure cookie. Keep scanner and passenger pages on one origin and the API on the same site, such as separate subdomains of one controlled domain.
5. For Vercel, import the repository with **Root Directory** set to `backend` and the [official Rust runtime](https://vercel.com/docs/functions/runtimes/rust). Keep system environment variables enabled. With `VERCEL=1` the entry point uses the official Axum adapter. Verify direct routing of `/health` and `/v1/*`, the trusted edge header `x-vercel-forwarded-for`, TLS trust and CORS on a private deployment using synthetic invitations. Separate preview and production settings. Set the public site's `VITE_API_ORIGIN` to this API origin.
6. Validate log redaction at every gateway before enabling real QR codes. The scanner contract includes raw one-time references in paths. If the host cannot suppress those paths, keep the integration disabled and migrate the API and clients to a body-based exchange together. Keep credentials, cookies, payloads and user information out of traces.

Public behavior requires the configured identity provider, real HTTPS domains, protected database and Android integration. No migrations run at request startup. A deployment does not provision these external dependencies.

## Panel sign-in

All paths below start with `/v1`. Use JSON for nonempty bodies. Never log QR links, proofs, email codes, cookies or bearer credentials. The API sends `Cache-Control: no-store` on application responses.

| Step | Request | Result |
|---|---|---|
| Create | `POST /auth/pairing` with `{"panelName":"Front display"}` | 201 with `token`, separate `proof` and `expiresAt` |
| Inspect | `GET /auth/pairing/{token}` with driver bearer | 200 with public `panelName` and `expiresAt` |
| Approve | `POST /auth/pairing/{token}/approve` with driver bearer and no body | 204 once. The phone receives no panel credential |
| Redeem | `POST /auth/pairing/{token}/exchange` with `{"proof":"…"}` | 202 with `status: pending` until approval. Then 200 once with `deviceId`, `accessToken` and `expiresAt` |
| Email fallback | Native `POST /devices` with verified driver bearer and `panelName` | 201 with the same device fields |
| List | `GET /devices` with driver bearer | 200 with the driver's active `devices` and public labels |
| Revoke | `DELETE /devices/{deviceId}` with driver bearer or the matching panel bearer | 204. Revocation cascades to hosted sessions |

Only the opaque token appears in the displayed `/scan#pair=TOKEN` URL. Keep the proof on the initiating panel. Confirm the panel label before approving. Redeem on the unlocked panel under the initiating driver. Stop polling on interruption or expiration. Generate a new challenge after two minutes, cancellation or a lost redemption response. Store persistent panel credentials only behind device lock or VELOX PIN protection.

The phone uses a Supabase bearer token. The API checks project issuer, audience, role and expiry, verifies the exact bearer online through the project's `/auth/v1/user` endpoint and requires the same verified, non-anonymous user. Device tokens consist of `vpx_` and 43 unpadded base64url characters. They have a 30-day default lifetime and server-side revocation. Calls authenticated with panel tokens, including self-revocation, require an active driver and omit browser `Origin`. Invalid or expired panel credentials return 401. A driver trying to revoke an absent or unrelated device receives 410. Driver identity verification finishes before the usage handler borrows a database connection. Store only digests of opaque credentials in the handoff tables. Explicitly revoke the panel token on sign-out. Removing an account from `auth.users` cascades to its devices and sessions.

## Music invitations and queue receipts

The native host sends its device bearer without browser headers. Browser fetches use `credentials: 'include'` with no driver bearer. Every mutation from a passenger browser must carry the approved origin. Responses expose titles and artists only after approval.

| Caller | Request | Result |
|---|---|---|
| Host | `POST /passenger/sessions` with `panelName` and an explicit array of `tracks` | 201 with `sessionId` and `expiresAt`. One active session per device, four hours maximum |
| Host | `GET /passenger/sessions/current` | 200 with the same device's active `sessionId` and `expiresAt` or 410 if absent. Recover a lost start response and allow closure even during a pause |
| Host | `POST /passenger/sessions/{sessionId}/invitations` | 201 with `token` and `expiresAt`. Show `/scan#join=TOKEN` |
| Browser | `GET /passenger/invitations/{token}` | 200 with `panelName` and `expiresAt` |
| Browser | `POST /passenger/invitations/{token}/join` | 202 with `requestId` and a Secure, HttpOnly, SameSite=Strict host cookie. The receipt alone grants no access |
| Host | `GET /passenger/sessions/{sessionId}` | 200 with `expiresAt`, `guests` containing request ID, temporary label and status, and song `requests` |
| Host | `POST /passenger/sessions/{sessionId}/guests/{requestId}` with `status` set to `approved` or `revoked` | 204. Compare the temporary guest label and approve only that browser before the invitation deadline |
| Browser | `GET /passenger/requests/{requestId}` | 200 with `pending` or `approved` status, label, expiry, tracks and this guest's requests. Pending guests see empty arrays |
| Browser | `POST /passenger/requests/{requestId}/songs` with UUID `id` and `trackId` | 202 with song request `id`, `trackId` and status. Reuse the same ID for an uncertain delivery |
| Host | `POST /passenger/sessions/{sessionId}/songs/{id}` with `status` set to `queued` or `unavailable` | 204. A retry cannot change a final decision |
| Host | `DELETE /passenger/sessions/{sessionId}` | 204. End access on trip closure or profile change |

A track consists of `id` (1–64 ASCII letters, digits, underscore or hyphen), `title` and `artist` (1–160 characters each). Share 1–250 distinct IDs and no paths or URLs. The host validates current availability and atomically records the request ID with the local queue append before acknowledging. Poll for receipts until the state changes. A server-side pending request never implies successful playback.

## Limits and operations

- Initial defaults are 30 enrollment attempts per minute per network address, 10 device grants per minute per driver, 12 invitations per minute per session, 10 new songs per minute per guest and 500 new songs per session per UTC day. The loopback server shares one local enrollment counter.
- The passenger policy starts at 24 new sessions per driver per UTC day. An active account override replaces that quota. The global pause blocks new sessions and guest operations while leaving revocation and closure available. These are engineering defaults for testing and capacity review.
- The application timeout is nine seconds. The upstream Auth call has a four-second limit and refuses redirects. Keep JSON under 128 KiB. Errors use `code` and an opaque `correlationId`. Handle invalid input, expired authentication (401), forbidden scope (403), conflicting state (409), consumed or expired access (410), limits (429) and temporary service failure (503). Never replay a one-use approval automatically.
- The API also serves [driver backups](SYNC.md) and [account export and deletion](ACCOUNT.md). Provision the isolated identity-removal job before enabling account deletion. Realtime notifications, navigation feeds and panel playback remain separate integrations.

## Staff console

Use the [admin frontend](../web/admin/README.md) on its own HTTPS origin. Set `ADMIN_ORIGIN` to that exact origin. Route `/v1/admin/*` through a same-origin reverse proxy to this service. Protect the origin and suppress query, body, cookie and authentication logs at every layer. Do not cache responses. Keep `VITE_ADMIN_ENABLED` off until this integration has passed private acceptance. Browser CORS for the public site does not include administrative resources.

Apply all migrations and refresh [runtime grants](maintenance/grants.sql) before accepting traffic. As migration owner, provision a dedicated, verified Supabase staff user through an authorized identity workflow. Enroll and verify an authenticator TOTP factor before granting access. The login form uses that account's password and first verified TOTP factor. The ordinary driver OTP flow does not grant staff access.

Grant the minimum scopes on the server, substituting the actual Supabase UUID. A services operator cannot see rollout history. A releases operator cannot inspect account usage. Updating or deleting a staff row invalidates its sessions and pending reviews. Apply migration 0006 before deploying the API. It binds each MFA challenge to the original staff grant. Changes during sign-in require a new challenge. Invalid credentials, missing or failed MFA, and non-staff identities all return 401. The server checks staff membership before issuing an MFA challenge.

```sql
INSERT INTO velox.staff(id, services, releases)
VALUES ('STAFF_USER_UUID', true, false);
```

Interactive login verifies the exact MFA bearer against the configured Supabase project and requires `aal2`. The short-lived staff session is independent of driver sign-in. It expires after ten minutes or at upstream token expiry, whichever comes first. The service stores a digest of the opaque cookie. Each privileged POST checks the browser origin, current role and session-bound CSRF token. A preview is session-bound and expires after 60 seconds at most. Commit recomputes scope under a database lock. One transaction applies the change, advances the revision and records the receipt. Duplicate or stale commits fail. Query the snapshot after an uncertain response. Do not replay a write blindly.

Use [cleanup](maintenance/cleanup.sql) to remove expired sessions, reviews and audit events older than 180 days. The audit contains scoped before and after values, reason, time and opaque actor or account identifiers. Deleting an account clears its audit target. The runtime has no permission to edit the audit, add staff or register releases.

## Usage and release operations

- `GET /v1/usage` accepts a verified driver bearer or the driver's active native device bearer. Each service reports its unit, effective period, use, limit, remaining allowance, next UTC reset, override expiry and availability. No account ID parameter is accepted. The admin lookup accepts a single UUID and supplies daily, monthly and storage counts independently.
- Active overrides replace the default. Pauses take precedence. Successful passenger session creation charges the account in the same transaction. An unsuccessful request does not spend an allowance. Changing the period preserves the daily and monthly totals. The first migration from the earlier passenger counter carries forward today's available usage. Already purged historical days cannot be reconstructed.
- Traffic, weather and storage start paused with zero allowances until provisioned. The [opt-in driver sync API](SYNC.md) enforces shared storage quotas, per-panel consent, conflict resolution and deletion. Its current payloads are bounded PostgreSQL records. The [regional conditions API](CONDITIONS.md) charges once per available traffic or weather result. Its reviewed source list ships empty. Keep both policies paused until licensed regional coverage and the refresh job are verified.
- The [signed publication workflow](../tools/release/README.md) owns public APKs. After independently verifying a publication, a trusted migration owner can import its metadata using `SELECT velox.record_publication(gen_random_uuid(), 'stable', '1.2.3', 9);`. Substitute the actual version and minimum Android release. This records a receipt and changes the console projection only. There is no automatic GitHub ingestion. The same function registers `private` or `managed` versions at zero percent and paused. Only those two channels can be adjusted in the console. Their delivery service remains a separate integration.

For verification run the PostgreSQL suite above. It exercises both the public flows and staff transactions against a loopback Supabase fixture. Test the actual MFA provider, cookie handling, permissions, logged-out behavior, response headers, origin separation and retention jobs in staging before enabling real operators.
