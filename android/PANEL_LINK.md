# Link a driver account

Set both `VELOX_API_ORIGIN` and `VELOX_SITE_ORIGIN` to public HTTPS origins without paths, ports, query strings or trailing slashes. Use the same production site and Rust API as the phone. Leaving both environment values empty disables panel linking. Do not point a production QR at a static preview without authentication.

Use **Settings → Link driver account** while parked. An eligible panel requires an Android screen lock, a recently authorized device credential and a hardware-backed Android Keystore AES key. If Android prompts for an unlock, return to parked Settings after confirmation. On unsupported hardware local controls remain available. Android 9 and 10 use the platform's timed authentication policy. Android 11 and later explicitly request the device credential. The authentication window lasts five minutes.

1. Choose a panel name and create a sign-in code. Ask the driver to scan it on a phone, sign in and confirm the matching panel name.
2. The code contains the website's `/scan#pair=…` invitation. The separate proof stays in memory on this panel. A two-minute monotonic deadline and the service's expiration apply. Leaving the screen stops polling. There is no automatic retry of an uncertain approval.
3. The panel submits the proof only to the configured API. A confirmed response is sealed in private non-backup storage with authenticated encryption bound to the API and site. If the panel leaves parked Settings during redemption or cannot protect the returned credential, it attempts revocation. Review linked devices on the phone if a response was lost or cleanup could not reach the server.
4. **Sign out and revoke panel** deletes the remote device, ending associated passenger sessions. A connection failure preserves the local key for retry. **Forget on this panel only** destroys the local copy without promising remote revocation. Revoke the device from the account website as well when selling or lending the panel.

The authenticated `PanelLink` client supports opening, discovering and closing a passenger session, generating a separate `/scan#join=…` invitation, admitting or revoking guests, reading song requests and acknowledging queued or unavailable outcomes. Share only an explicitly selected catalog with per-session opaque IDs. Never use a local content URI as a track ID. The caller owns parking checks and must persist the local queue decision before sending its receipt. Linking does not enable profile synchronization.

## Email alternative

To let an existing driver use an email code, supply both `VELOX_SUPABASE_ORIGIN` and `VELOX_SUPABASE_PUBLISHABLE_KEY` at build time. Both values are public. Use the same Supabase project as the API. Set the email template to send a numeric code, configure a ten-minute expiry and rate limits, and check provider delivery before enabling sign-in. Never use an admin key in a panel build.

The panel requests an email code without creating an account. It checks parking and the challenge deadline before exchanging an approved identity for a device credential. It attempts to sign out just this temporary Supabase session afterward. A network interruption can prevent that cleanup. VELOX never stores the email code, user access token or refresh token in the device vault. Only the scoped device credential is retained.

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest :app:lintRelease`. The fixture suite exercises the QR payload, clock rollback, pending and expired challenges, revocation, cancellation, authenticated storage and host request shapes. Use a locked physical panel and a separate test deployment to verify actual Keystore authentication, screenshot protection, motion interruption, guest admission and a lost redemption response.

## Review account limits

While parked and unlocked, open **Settings → Link driver account → Check service limits**. This reads an account snapshot on demand. Traffic and weather count requests, passenger hosting counts sessions and cloud backup uses MiB. Each row shows the effective cap, amount used, remaining allowance and status. A paused service stays unavailable even with allowance left. Daily and monthly resets and any temporary limit expiry appear in panel time with the time zone.

Choose **Refresh service limits** for a new reading. A failed refresh clears the previous reading. A lower cap can leave existing usage above the new limit. To free storage, review the category in [Cloud backup](BACKUP.md) and confirm **Erase cloud copies**. This keeps local files and ends synchronization for that category across panels. Service limits leave local music, offline navigation, map downloads, app updates and personal AI credentials available.
