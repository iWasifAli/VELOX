# Security and privacy controls

This policy specifies the behavior required by [NFR-019 through NFR-025](../quality/non-functional-requirements.md) and the controls that protect updates and cloud operations. Verify the boundaries using synthetic accounts, trips, audio and device records. Production privacy, retention, road-use and data-transfer obligations require review for each launch market.

## Who can do what

| Subject | Allowed | Deny and test |
|---|---|---|
| Guest driver | Local essentials and temporary personal choices | No previous contacts, home address, queue, provider or journal. Clear guest activity on exit. |
| Local driver | Own settings, local media and navigation, chosen AI provider | A recognized phone suggests identity only. Never unlock private content by phone proximity or voice. |
| Signed-in driver | Explicitly selected cloud categories, device management, own usage and passenger hosting | Revoke hosted access before the next request or reconnection. Block changes from another account or revoked panel. |
| Passenger browser | Request additions from a session’s approved list after host approval | No downloads, playback control, account rights, route, raw files, other sessions or broader library. |
| Service administrator | Manage scoped allowances and inspect minimal audit events after MFA | No access to backup contents, credentials, precise locations, private settings, contacts or conversation content. |
| Release administrator | Advance, suspend or correct releases within the assigned scope after MFA | Log changes and require explicit approval. No private signing key in the browser, source tree or API response. |

Use database row-level policies for all client-accessible private records. Authenticate each request, enforce account and device membership server-side and validate expiry, issuer, audience and scope. Scope realtime subscriptions to the current session. Validate access again on reconnect. Keep privileged service credentials confined to trusted server processes with narrowly scoped privileges. Rate-limit sign-in, code resend, pairing and enrollment operations. Do not reveal whether an email address is registered through error wording.

## Release credentials and update trust

Restrict stable tag creation and changes to authorized maintainers. Protect the `android-release` environment with deployment restrictions and review of the exact revision before granting access. Keep the unsigned Android build and pull requests isolated from signing credentials. Restrict release write permissions to the publication job. Keep private keys out of build artifacts, logs and website configuration.

Verify both the detached signature on the [stable notice](../architecture/contracts.md) and the APK against separately trusted signing identities. The notice cannot introduce its own trust anchor. Check package, size, digest, version and compatibility. Reject a changed tag, mixed release files, unknown signing identity or non-increasing build. Defer when a fresh offer cannot be verified. A public update check must work without sending a driver identifier, account token or trip information.

## Shared-device protection

- On the panel, persist cloud sessions and AI credentials only behind a secure device lock or a protected VELOX profile PIN. Use Android Keystore-backed protection and app-private storage. A device without a safe storage path retains local and guest use. Reverify after loss of protection and invalidate inaccessible secrets safely.
- Never put provider secrets, PINs, phone pairing records, copied contacts or session tokens in driver sync, automatic OS backups, exports, screenshots of protected screens or diagnostic artifacts. A restored panel requires local authorization and fresh credentials.
- Administrative changes, account changes, credential setup, pairing, edits to private sharing and manual exports require an authorized driver at the unlocked panel. Recheck the current driver, permissions, capability, safety state and action immediately before execution. Loss of eligibility closes private interactions. GPS and gear data cannot grant or revoke access.
- Treat speech, AI outputs, QR contents and scene actions as requests. Confirm outgoing calls and voluntary itinerary changes against an exact target. Cancel expired requests, ambiguity, competing driver changes or interruptions without replay. Automatic recalculation toward the same stops and deliberately answering a call retain their existing behavior.
- Activate the local wake phrase only after opt-in while VELOX is visible, unlocked and call-free. Release capture when that state changes. Keep ambient speech on device. Send only necessary, previously authorized context directly to the selected AI provider after activation. No silent fallback to another provider.

## Phone and Bluetooth permissions

Android grants permissions to the whole application. The [phone controls](../../android/CALLING.md) require separate driver consent to show the system call shortcut. Request `READ_PHONE_STATE` only from setup when the panel exposes Android Telecom. Check only for a managed call while the opted-in driver is unlocked and VELOX is visible. Disabling the shortcut stops observation for that driver. Revoke Android permission from app settings to withdraw it for every driver. The dialer and Bluetooth settings handoffs remain independent.

Request Nearby devices access on Android 12 or later only to inspect paired accessories. Keep their names in memory on the protected screen. No phone number, contact, call log, device identifier or Bluetooth pairing record belongs in cloud backup or diagnostics. Check permission denial, revocation, calls on a factory-only panel and Guest behavior before each release.

## Web, camera and network

Use verified TLS for remote connections. A keyless service on the panel’s own loopback interface is the only cleartext AI exception. Never send credentials to a different host following a redirect. Protect cloud databases, backups and private objects with managed encryption at rest. Signing in restores selected content without an additional recovery key. State this account-based recovery model clearly to users.

[Public website](../../specs/017-public-website/spec.md) login and signup use separate email verification paths. A completed email challenge establishes web identity. A panel pairing challenge additionally requires a signed-in driver to identify and approve the named panel. A passenger invitation requests host approval without authenticating the passenger as a driver. Bind every challenge to one purpose and consume it at most once. Expiry and authorization are enforced by the service.

Request camera access only in response to a user action in a secure context. Stop capture on completion, leaving the scanner, lost visibility or error. Decode camera frames and selected photos locally. Validate a pasted or decoded first-party invitation without navigating to arbitrary destinations. Clear temporary data on exit. Remove invitation fragments from browser history after consumption. Keep private responses out of shared caches. Use a restrictive content security policy, no third-party tracking and no referrer disclosure on sensitive routes. Redact token-bearing paths before gateway logging. If a host cannot redact an invitation secret, change the exchange transport before public activation.

## Data and retention

The following are initial policy defaults. Verify expiry server-side and on the panel where applicable, including just before, at and after the deadline. Confirm external provider settings before production use.

| Record | Default or maximum lifetime | Required outcome |
|---|---|---|
| Voice confirmation | 15 seconds | Invalidate earlier on cancellation, interruption or a changed target |
| Login QR | 2 minutes | Single use, bound to the waiting device |
| Email verification code | 10 minutes | Reject reuse and enforce attempt limits |
| Passenger invitation | 2 minutes | One guest approval flow, independent of account pairing |
| Passenger session | 4 hours maximum | End earlier on trip end, revocation, sign-out or driver change |
| Personal trip summary | Local on by default until user deletion or profile removal | Allow opt-out, isolate profiles and hide endpoints on share cards by default |
| Exact track and cloud backup | Each requires separate opt-in | Stop capture or pending transfers on withdrawal. Offer removal of stored copies. |
| Client diagnostics | At most 14 days on device | No automatic analytics or crash uploads. Manual redacted export by the unlocked driver. |
| Administrative audit metadata | 180 days | Retain scoped reason, actor, time and policy change only. Minimize identifiers on account deletion. |
| Deleted account | Access revoked immediately, active personal data removed within 24 hours | Reject queued uploads and block stale restores |
| Deleted data in disaster backups | Purged within 30 days | Apply the deletion record before reopening restored services |

Remote sign-out cannot erase copies on a disconnected panel. Explain the distinction between revocation, local deletion and cloud deletion. Separate a driver's selected sync categories from operational disaster backups.

## Verification evidence

Use controlled test sentinels for credentials, contacts, scanner tokens, destinations, track titles, email addresses and AI prompts. Inspect local diagnostics, browser history, hosted logs, service counters, exported reports, network destinations and restored records. Require zero unauthorized exposure. Run cross-role denial tests against API, direct database access and realtime sessions. Demonstrate that denying microphone, camera or location access leaves unrelated tasks usable. Include expiry, profile switching, backup restoration and revocation races in [J04, J06–J09 and J12](../product/user-journeys.md).
