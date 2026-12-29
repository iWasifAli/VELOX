# Web surfaces and Rust services

## Interfaces and ownership

The shared web stack uses React, TypeScript and Vite. Use Tailwind CSS, shadcn/ui with Radix primitives, Lucide icons and Motion for shared presentation. Use TanStack Query for remote state, React Hook Form and Zod for form validation, and TanStack Table for administrative grids where required. These are stack selections across the web applications. Each bundle should load only the pieces that its flow needs.

| Surface | Entry and responsibility | Authority boundary |
|---|---|---|
| Public website | `web/site` serves `/`, `/garage`, `/download`, `/login`, `/signup`, `/account` and `/scan`. Host on Vercel with deep-link fallback for site navigation. | Account-free product discovery and public download. Verify a driver before panel approval. |
| Passenger | A first-party invitation opens the scanning flow. An admitted browser can see the permitted titles and request songs in the companion experience. | No driver account, library access, audio files, route view or remote control. |
| Administration | Separate web console for limits, policy overrides, release controls and minimal audit history. | Staff role and MFA required on the server for every privileged operation. Hiding UI controls alone is insufficient. |

Design for phone, tablet, desktop, portrait, landscape and ultrawide head units. Preserve native form behavior, keyboard navigation, physical touch reach and reduced motion. Recommend stopping safely for tasks that require sustained attention. The [Android panel](android.md) checks identity, platform permissions and interruptions at the point of action.

## Public garage, first install, authentication and scanning

- **Garage.** Search the bundled Pakistan catalog and preview a car locally in the browser. Keep the example independent of the driver's saved vehicles, identity and panel commands.
- **Download.** Home and Download query the same-origin [release function](../../web/site/api/stable.ts). It reads public GitHub release metadata and the signed notice for a fully rolled out stable tag. It checks the signature, package, release and asset identity, declared APK digest, size and signing certificate pin. Only verified entries expose a first-party HTTPS download. Offline, stale or incomplete results cannot enable installation. Preview builds offer no downloads.
- **Sign up and log in.** The browser uses Supabase Auth directly with its publishable key. Registration may create an account. Sign-in must not silently create one. Verify the email code before exposing the account. Clear private state on logout. Only public configuration may appear in the built JavaScript.
- **Scan.** Start the camera on explicit interaction in a secure browser context. Decode camera or image data locally, with a paste fallback. Accept exactly one recognized VELOX token on an exact first-party scan URL. Treat it as a reference for inspection. Do not follow arbitrary links. Stop capture on completion, exit and loss of visibility.
- **Panel pairing.** Show the panel name and expiry returned for the authenticated account. Ask for explicit confirmation. A successful approval accepts a pending challenge for a specific panel. Only the originating panel can exchange its separate secret for a device-bound session, while eligible. Do not place a driver refresh token in a QR.
- **Passenger entry.** Request admission without requiring driver sign-in. A request ID signals pending admission. Track selection becomes available only after the authorized host approves this browser. A participant cannot access host routes, phone numbers or another participant's requests.

The public site depends on actual release metadata, authorized Supabase settings and [pairing services](contracts.md). Treat missing configuration, unavailable backends, denied permissions and expired codes as normal recovery cases. Website deployment alone cannot create a signed APK or complete a panel handshake.

### Public configuration boundary

| Website inputs | Responsibility |
|---|---|
| `VELOX_PUBLIC_DOWNLOADS`, `UPDATE_PUBLIC_KEY_B64`, `ANDROID_SIGNER_SHA256` | Server-only settings for the production website. Enable the stable channel explicitly after release clearance. Supply only the notice verification key and public signer fingerprint. |
| `VITE_SUPABASE_URL`, `VITE_SUPABASE_PUBLISHABLE_KEY` | Browser identity operations. Only the publishable project key belongs in the client. |
| `VITE_API_ORIGIN` | Trusted HTTPS destination for panel and passenger inspection and confirmation. Never derive this origin from scanned content. |

Vite compiles only the public client inputs into the website. A new stable release needs no client rebuild. Withdraw an offer at the release source and invalidate cached responses. See [publication and cache rules](../../web/site/README.md#publish-a-stable-apk). Restrict requests to approved origins and review retention for browser sessions on shared panels. Publishing metadata does not sign or validate the actual file. Verify the artifact against the release record during publication and again on the Android installation path.

## Service platform

Deploy one modular Rust application using the [official Vercel Rust runtime and Axum integration](https://github.com/vercel/vercel/tree/main/examples/axum). Keep a standard HTTP entry point for local tests and portable hosting. Use Tokio for async I/O, Tower for middleware and request limits, Serde for typed payloads, Utoipa for OpenAPI generation, SQLx for checked PostgreSQL access and tracing for redacted operational signals.

| Service module | Responsibility |
|---|---|
| API and shared | Version routing, typed errors, correlation IDs, request limits, timeouts, validation and infrastructure adapters |
| Authentication, accounts, devices | Verify Supabase identity, bind panel challenges, manage linked devices, authorize revocation and deletion |
| Profiles and synchronization | Category consent, revision checks, mutation receipts, restore and deletion propagation |
| Passenger | Invitation expiry, guest approval, catalog authorization and durable request status |
| Administration, quotas and audit | Policy evaluation, atomic usage reservations, active overrides, pause/resume and accountable changes |
| Updates and regional data | Optional managed rollout selection, signed notices for restricted channels, region manifest lookup, free authorized traffic and weather cache |

### Request lifecycle

1. Accept only the intended method, origin and version. Set a correlation ID and bounded request size. Verify the credential type, scope, active device, session expiry, consent and role at the relevant boundary.
2. Validate typed input, check idempotency and evaluate policy in PostgreSQL. For metered work reserve available capacity transactionally. Keep transactions short and release the connection during remote I/O.
3. Bound outgoing calls, handle known failures explicitly and finalize the durable result. Settle successful usage once. Release failed or abandoned reservations safely. Commit before acknowledging. A retried operation retrieves the recorded outcome.
4. Deliver scoped change notifications through Supabase Realtime. Subscribers re-read current authorized state after reconnect. Keep logs free from URLs containing tokens, personal data, transcripts and credentials.

## Serverless boundaries

Use Supabase PostgreSQL with a limited SQLx pool compatible with the selected connection pooler. Keep essential state, revocations, budgets and job claims in durable storage. Treat a warm instance cache as disposable. Separate private backup objects from public maps and other assets in Cloudflare R2. Stable application packages and their [signed notices](contracts.md) come directly from GitHub Releases and remain available independently of the Rust service. Restrict private access by object, owner, lifetime and purpose. Send large bytes directly to storage.

Do not use Vercel request handlers for persistent sockets, unbounded background loops, map generation or APK signing. Use durable job entries with leases for resumable work and invoke bounded batches from scheduled automation within platform allowances. Enforce expiry in the request path even if cleanup is late.

The Hobby deployment assumes a personal non-commercial launch. Verify current terms, project quotas, email delivery and service policies before any real rollout. Limit hosted extras first during budget pressure. Preserve local functions, accurate eligibility and public status. See [operations](../operations/service-operations.md), [security](../security/privacy-and-security.md) and [data ownership](data.md).
