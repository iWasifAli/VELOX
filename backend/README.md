# VELOX handoff and passenger API

Rust, Axum, SQLx and PostgreSQL serve the [public scanner](../contracts/openapi/velox.yaml), registered panels and passenger browsers. The service authenticates a driver against Supabase Auth, exchanges a one-use panel challenge, and limits each guest to an approved set of song titles. An Android host still needs to verify parking, present the approval controls and append songs to its own queue.

[Service boundaries](../docs/architecture/cloud.md) · [Session rules](../docs/security/privacy-and-security.md) · [Driver accounts](../specs/011-profiles-cloud-sync/spec.md) · [Passenger experience](../specs/012-passenger-experience/spec.md)

## Check a local build

Use a current stable Rust toolchain with Cargo, Rustfmt and Clippy. Direct versions and the dependency graph are pinned in `Cargo.toml` and `Cargo.lock`. Run within `backend`.

```sh
cargo fmt --check
cargo clippy --locked --all-targets --all-features -- -D warnings
cargo test --locked
cargo build --locked
```

For integration tests, point `DATABASE_URL` at an isolated local PostgreSQL database using a role allowed to create temporary test databases. Use PostgreSQL 15 or newer. Run `cargo test --locked --features postgres-tests`. SQLx provisions one database per test. The fixture creates a minimal test-only `auth.users` table and a loopback Supabase identity stub. This checks the HTTP handlers and migration against real PostgreSQL without a live account. Never use a production database for tests.

## Configure and deploy

Use the server environment or a secret manager to export the names in `.env.example`. No browser bundle needs the database connection string.

| Name | Expected value |
|---|---|
| `DATABASE_URL` | PostgreSQL connection URL for the same Supabase project. Remote connections require full TLS certificate and hostname verification |
| `SUPABASE_URL` | Canonical HTTPS project origin with no path or trailing slash |
| `SUPABASE_PUBLISHABLE_KEY` | The project's `sb_publishable_` key. Never pass an admin key |
| `SITE_ORIGIN` | Exact HTTPS origin hosting the scanner and passenger app, without a path or trailing slash |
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

Only the opaque token appears in the displayed `/scan#pair=TOKEN` URL. Keep the proof on the initiating panel. Confirm the panel label before approving. Redeem only while parked and unlocked. Stop polling on interruption or expiration. Generate a new challenge after two minutes, cancellation or a lost redemption response. Store persistent panel credentials only behind device lock or VELOX PIN protection.

The phone uses a Supabase bearer token. The API checks project issuer, audience, role and expiry, verifies the exact bearer online through the project's `/auth/v1/user` endpoint and requires the same verified, non-anonymous user. Device tokens are separately scoped opaque values with a `vpx_` prefix, a 30-day default lifetime and server-side revocation. Store only digests of opaque credentials in the handoff tables. Explicitly revoke the panel token on sign-out. Removing an account from `auth.users` cascades to its devices and sessions.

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
| Host | `POST /passenger/sessions/{sessionId}/guests/{requestId}` with `status` set to `approved` or `revoked` | 204. Compare the temporary guest label and approve only while parked, before the invitation deadline |
| Browser | `GET /passenger/requests/{requestId}` | 200 with `pending` or `approved` status, label, expiry, tracks and this guest's requests. Pending guests see empty arrays |
| Browser | `POST /passenger/requests/{requestId}/songs` with UUID `id` and `trackId` | 202 with song request `id`, `trackId` and status. Reuse the same ID for an uncertain delivery |
| Host | `POST /passenger/sessions/{sessionId}/songs/{id}` with `status` set to `queued` or `unavailable` | 204. A retry cannot change a final decision |
| Host | `DELETE /passenger/sessions/{sessionId}` | 204. End access on trip closure or profile change |

A track consists of `id` (1–64 ASCII letters, digits, underscore or hyphen), `title` and `artist` (1–160 characters each). Share 1–250 distinct IDs and no paths or URLs. The host validates current availability and atomically records the request ID with the local queue append before acknowledging. Poll for receipts until the state changes. A server-side pending request never implies successful playback.

## Limits and operations

- Initial defaults are 30 enrollment attempts per minute per network address, 10 device grants per minute per driver, 12 invitations per minute per session, 10 new songs per minute per guest and 500 new songs per session per UTC day. The loopback server shares one local enrollment counter.
- `velox.host_policy` starts at 24 new sessions per driver per UTC day. A current row in `velox.host_allowances` overrides that quota. The global pause blocks new sessions and guest operations while leaving revocation and closure available. These are engineering defaults for testing and capacity review.
- The application timeout is nine seconds. The upstream Auth call has a four-second limit and refuses redirects. Keep JSON under 128 KiB. Errors use `code` and an opaque `correlationId`. Handle invalid input, expired authentication (401), forbidden scope (403), conflicting state (409), consumed or expired access (410), limits (429) and temporary service failure (503). Never replay a one-use approval automatically.
- The API covers panel enrollment, device access and passenger hosting. Hosted account administration, profile sync, deletion workflows, Realtime notifications, navigation feeds and panel playback remain separate integrations.
