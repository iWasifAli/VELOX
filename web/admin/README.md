# VELOX Admin

Staff web console for [hosted service administration](../../specs/013-admin-console/spec.md) and [application updates](../../specs/016-application-updates/spec.md). The production build is locked by default. The [Rust service](../../backend/README.md#staff-console) provides staff sign-in, scoped policy review, persistent audit records and passenger quotas. Live configuration, deployment, and provider-specific enforcement still need qualification. No action in this local demonstration changes an account, APK or real rollout.

## Try locally

Use Node 24 and run these commands from `web/admin`.

```sh
npm ci
npm run demo
```

Open the printed loopback address at `/admin/` using `127.0.0.1`. Look up `demo-01` or `demo-02`, review a temporary override, confirm and inspect the audit log. All tabs share the same fictional operator and in-memory data. Restart the demo after signing out or to reset changes. Keep it on loopback.

- `npm run dev` starts the ordinary client with no demo provider.
- `npm test` checks policy rules and the local request handler.
- `npm run test:e2e` starts a dedicated loopback demo on port 5193 and runs Chromium tests. Set `CHROMIUM_PATH` or install Chromium with `npx playwright install chromium` if needed.
- `npm run build` type-checks the client, tests and demo before building `dist/`. The local handler runs only under the Vite development server in demo mode.

## Same-origin API

Serve the client under `/admin/` on a dedicated staff origin. Deploy the [protected backend](../../backend/README.md#staff-console) with `ADMIN_ORIGIN` set to this exact origin. Route `/v1/admin/*` to it, preserving cookies and the original Origin header. Apply the database migrations and grants, enroll staff MFA, then test the role restrictions before setting `VITE_ADMIN_ENABLED=true` at build time. This public switch enables requests only. The included Vercel configuration handles static files and response headers. It does not deploy or proxy the API.

The [strict schemas](src/model.ts) define JSON fields, enums and integer ranges. All times use UTC. All POSTs require a verified Origin. Authenticated JSON POSTs also require a secure staff cookie and `X-CSRF-Token` from the snapshot. Return JSON with `Cache-Control: private, no-store`. Only interactive login may redirect.

| Method and path under `/v1/admin/` | Request and response |
| --- | --- |
| GET `login` | Serve the sign-in form with a CSRF value bound to a five-minute login cookie. |
| POST `login` | Verify the form CSRF value, email, password and authenticator code. Set the short-lived Secure, HttpOnly, SameSite staff cookie and redirect to `/admin/`. |
| GET `snapshot` | Return `snapshotSchema` with verified actor, `aal2`, expiry, revision, CSRF token, authorized service and release projections and up to 100 recent audit events. Use null for inaccessible projections. |
| POST `accounts/lookup` | Accept one account UUID (the local demo uses fictional short IDs). Return `accountSchema` with matching revision, aggregate usage and overrides. Requires services access. |
| POST `preview` | Validate `proposalSchema` including revision, operation UUID, reason and typed change. Return `previewSchema` with before and after, scope, affected count and a short-lived review ID. No policy mutation. |
| POST `commit` | Accept only operation UUID, review ID and revision. Recheck the actor, scope, reviewed values, expiry and revision. Apply once, append one audit event atomically and return an updated snapshot including that receipt. |
| POST `logout` | Accept an empty object, revoke the session and return `{"signedOut":true}`. |

Enforce the staff role, MFA and service or release permission on every privileged request. Return 401 for missing or expired sessions, 403 for forbidden scope, 428 for missing MFA and 409 for conflicts. Bind reviews to the session and operation. Never automatically replay uncertain writes. Restrict identifiers and audit data to the listed fields, retain minimal audit metadata for 180 days and exclude driver content and credentials from logs.

Count successful traffic and weather requests, passenger sessions and stored backup MiB across linked panels. Apply pauses before active overrides and shared defaults. Preserve usage when a policy changes. A lower storage cap blocks new uploads while leaving existing backups accessible. The signed release workflow owns stable publication. Import verified events with the owner-only procedure in the [service guide](../../backend/README.md#usage-and-release-operations). Only managed and private policies can change in this console.
