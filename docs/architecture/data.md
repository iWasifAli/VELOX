# Data ownership and synchronization

A driver can start locally and later link an account. The panel owns its live driving state. The account owns only explicitly authorized cloud data. A cloud outage cannot prevent local changes or delete a working setup.

## Logical model

| Records | Identity and relation | Storage and disclosure |
|---|---|---|
| Users and devices | A verified identity links one account to many revocable panel registrations. | Supabase Auth holds identity. PostgreSQL holds account and device state. Personal session credentials use protected storage. |
| Driver profiles and settings | A local profile separates appearance, controls, permissions, destinations, playback and journals. An optional account links selected records across panels. | Room and DataStore locally. Share only selected categories. Guest activity is ephemeral. |
| Vehicles and scenes | A profile selects a catalog entry, options, sound preset and named sets of actions. | Sync permitted references and settings. Keep personal model files and unsupported panel options local unless explicitly supported by a separate agreement. |
| Trips and places | A profile owns trip summaries, parking point, favorite destinations and optional precise tracks. | Personal summaries default local. Exact track recording and each cloud category have independent consent. Hide sensitive endpoints on sharing previews. |
| Backups and revisions | Each record has an owner, category, stable ID, revision and deletion state. A backup references a verified snapshot or protected object. | PostgreSQL for metadata and changes. Use private, encrypted object storage for larger data. |
| Passenger sessions, participants and queue requests | One host profile, time-limited session, approved collection, browser-specific admission and unique request IDs. | Retain temporary authorized metadata and deduplication receipts. Keep music, full libraries, navigation and account content off passenger interfaces. |
| Service policies, overrides and usage | A service has a default policy, optional per-account override, effective dates, units and metering period. | PostgreSQL transactions across all of a driver's devices. Expose the driver's own usage, reset time and available storage. |
| Releases, regions and artifacts | A release channel and compatible build or region edition reference immutable artifacts and their verified metadata. | GitHub Releases hosts cleared stable packages and signed notices. R2 hosts regional files. Managed builds use separate access. |
| Audit, receipts and work items | An actor, affected scope, reason and effective policy change. Operation IDs identify accepted writes and work claims. | Record only required operational metadata. Keep protected data and raw diagnostic content out of administrative logs. |

Apply server-side ownership checks and PostgreSQL row-level security. Isolate private objects, privileged staff functions and participant data. Deny cross-account references even when object IDs are known. Keep service-role credentials in approved backend runtimes only.

## Local persistence and sync protocol

1. **Change locally.** Persist the record and a unique pending operation together in a Room transaction when its category is authorized. Keep the base revision, category, device, stable record ID and operation ID. Coalesce safe repeated preference edits. Never queue calls, voice requests or one-time confirmations for replay.
2. **Prepare.** WorkManager starts bounded retries after connectivity returns. Authenticate and verify the active device, profile, latest category consent and current account generation before submitting. Paused services or storage limits keep local changes visible with a specific reason.
3. **Commit.** The server verifies ownership, consent and idempotency. Apply an accepted mutation and advance its revision in one transaction. A retry of the same operation returns its previous result. A same-ID request with different content cannot replace an accepted write.
4. **Reconcile.** Pull authorized changes since the recorded cursor and persist each page before advancing the cursor. Resolve independent changes separately. Preserve both versions of a conflicting edit and ask the driver to choose while parked. Submit that choice against the latest revision. Show pending, complete, blocked and conflicting states.
5. **Restore.** Sign in by approved QR or verified email and select categories. Restore committed data with managed encryption at rest and in transit. No separate recovery code is required. Re-request permissions, pairing and provider credentials locally. A missing asset or unsupported preset uses a compatible display fallback without replacing the stored preference.
6. **Revoke.** Turning off a category stops queued transfers immediately and offers removal of its cloud copies. Reject stale consent versions during commit. Revoke linked access before processing offline uploads. Account deletion leaves a deletion marker to reject old pending data and prevent resurrection during restore. A disconnected panel may retain a local copy until local removal.

Exclude AI secrets, access tokens, PINs, paired phones, copied contacts, wake audio, transient conversations and local diagnostic exports from synchronization and OS backup. Protect saved account sessions and provider credentials using the device lock or protected profile PIN and Android Keystore. Account recovery does not unlock the contents of a different driver's local session.

## Concurrent usage and passenger requests

An active service pause takes precedence over account overrides. A valid temporary override replaces its own service default until expiry. Retain usage already accrued across policy changes. Count daily or monthly windows in UTC and show reset times in the driver's locale. A storage reduction blocks additional uploads above the cap and preserves existing backups. Two concurrent requests for a final unit cannot both consume it.

When a passenger requests a song, create one durable request under the active participant and approved catalog. Revalidate membership and track availability at the host. In one local transaction append the queue entry and record its request ID. A duplicate returns the previous result. Announce success only after the panel confirms the append. Preserve playback and navigation. End access on expiry, host revocation, sign-out, profile change or trip closure. Ending guidance alone does not end a trip.

See [profile recovery](../../specs/011-profiles-cloud-sync/spec.md), [passenger access](../../specs/012-passenger-experience/spec.md), [administration](../../specs/013-admin-console/spec.md), [privacy and deletion](../security/privacy-and-security.md) and [service contracts](contracts.md).
