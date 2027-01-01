# Driver account privacy

[Driver requirements](../specs/011-profiles-cloud-sync/spec.md) · [Service setup](README.md) · [Backup protocol](SYNC.md) · [Retention policy](../docs/security/privacy-and-security.md)

## Owner controls

On the [public website](../web/site/README.md), open **Your account** on a trusted device. **Sign out** clears the browser session. [**Cockpit settings**](SYNC.md#signed-in-website) shows saved appearance and driving controls. Opening it does not give a panel permission to upload. **Linked panels** lets the owner revoke one panel and its passenger session while preserving cloud backups. **Privacy and data** offers a JSON export and permanent account deletion. Neither operation can erase an offline panel. Remove its local profile separately before lending or selling it.

The privacy endpoints require the configured site origin and a verified Supabase user bearer. The service checks the original OTP authentication timestamp in the verified token and the matching Supabase session's creation time in PostgreSQL. Both must be within ten minutes. Migration 0006 and the API permit at most five seconds of forward clock skew for session creation, OTP and email confirmation timestamps. The ten-minute lookback and expiration checks remain strict. Refreshing a token does not restart this window. A panel token, staff account, expired session, unsupported sign-in method or missing owner proof cannot authorize either operation. The request never selects an account by ID.

### Download

1. POST `/v1/account/export` with the JSON object `{}`. The response has `accountId`, `email`, `section`, `entries` and `next`. When `next` contains an object, send that object verbatim as the next POST body. Stop at null. Check the account on every page and discard the entire download on any error.
2. Pages cover panel registrations, hosted passenger catalogs, service usage, allowances, consent and portable backups including alternative choices. Bounded pages limit panel rows to 100, passenger catalogs to four and backup records to 16. The site builds one local JSON file and never uploads the export to an object store. The archive can contain exact routes. Store it privately.
3. Credentials, hashes, links, guest identifiers, staff records and retry receipts are excluded. Local-only files, external provider data and disaster recovery copies are outside this export. Panel and hosted-session lists reflect live state. A changed sync revision causes HTTP 409. Restart the download while other panels are idle. Requests are limited to 600 export pages per owner per minute.

### Close an account

After explaining the effect, the site requires the owner to type `DELETE` and press **Permanently delete account**. DELETE `/v1/account` accepts only `{"confirmation":"DELETE"}`. HTTP 202 confirms committed revocation and an outstanding Auth identity removal. A timeout leaves the outcome uncertain. Never retry a destructive action on the owner's behalf.

The transaction marks the account closed, revokes approved pairings and devices, cascades through passenger sessions, removes portable records and permissions, deletes usage and overrides and disconnects audit entries from the account. New enrollments and staff assignment fail for a closed ID. Existing user bearers lose access to VELOX even before Auth removes the identity. The service never calls an Auth administrator endpoint as part of a browser request.

## Provision the removal job before exposing these endpoints

1. Use the same Supabase project for PostgreSQL, email OTP and the Auth Admin endpoint. Validate that its verified driver tokens carry an `otp` authentication method with an epoch timestamp. Migration 0004 expects the standard `auth.sessions` columns `id`, `user_id`, `created_at` and `not_after`. The trusted migration owner needs permission to read these and maintain the private VELOX schema. Verify that anonymous and authenticated roles lack schema access, including through PostgREST. Review the fixed-search-path security definer functions and grants.
2. Create two separate unprivileged logins. Apply [API grants](maintenance/grants.sql) for `velox_api` and [removal worker grants](maintenance/privacy-grants.sql) for `velox_privacy`. The worker receives pending opaque IDs and can acknowledge removal only when the corresponding identity is absent. The API cannot read the removal ledger or Auth tables directly. Neither runtime role should own tables or bypass row security.
3. Run the compiled binary with the argument `erase-accounts` in a private, scheduled job. Set its `DATABASE_URL` to the worker login, `SUPABASE_URL` to the canonical project origin and `SUPABASE_SECRET_KEY` to a dedicated server secret beginning with `sb_secret_`. This high-privilege credential belongs only in the worker's secret manager. Keep it out of the regular API, browser builds, mobile app, console, logs and CI artifacts. Restrict outbound connections to the configured project and disable request-path logging.
4. The job sends a hard-delete request through [Supabase Auth Admin](https://supabase.com/docs/reference/javascript/auth-admin-deleteuser). It confirms absence in the same database after a success or 404. A wrong response, surviving identity, provider failure or blocked deletion leaves the request pending. Resolve provider-owned objects and other dependencies using the authorized project workflow. Test with synthetic accounts before activation. Keep staff provisioning separate from driver identities.
5. Run every few minutes with a single active worker and alert on errors, job absence or growing queue age. Monitor `count(*)` and `min(requested_at)` from `velox.pending_closures` without logging IDs. The operator must complete active personal-data removal within 24 hours. Provisioning and scheduling are external to the application.

## Recovery and verification

Replicate closure IDs and timestamps to an encrypted, access-restricted recovery ledger independently of ordinary database snapshots. Before serving a restored system, reconcile all later closures and revocations, remove any restored panel credentials, private rows and Auth identities, and recheck denial with stale tokens. Purge disaster copies within 30 days. Run [ledger retention](maintenance/privacy-retention.sql) as the maintenance owner after confirming older recovery copies have expired. It preserves unfinished requests.

The local PostgreSQL suite uses synthetic Auth sessions, isolated restricted roles and a loopback Auth service. It checks cross-account isolation, partial exports, confirmation, recent sessions, revocation, replay denial, staff exclusion and uncertain worker replies. Fake browser requests exercise complete downloads and cancellation on mobile and panel layouts. Live email, Supabase-specific gateway behavior, scheduler reliability, retention and restore drills need private deployment evidence before release.
