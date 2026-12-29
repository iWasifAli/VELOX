# VELOX passenger music

This browser client lets an approved guest search the driver's shared titles and request queue additions. It has no driver account, file access, music downloads or playback controls. The Android host remains responsible for checking the host’s identity, confirming each guest, appending each accepted request once and acknowledging it.

## Deploy with the public site

Use Node.js 22.12+ or 24 and npm. Supply `VITE_API_ORIGIN` at build time as an exact HTTPS origin, for example `https://api.example.com`. Omit the trailing slash. Missing or invalid configuration disables requests.

```sh
npm ci
npm test
npm run test:e2e
npm run build
```

Install Chromium for Playwright or set `CHROMIUM_PATH` to its executable. The browser tests use local mock routes and a reserved test origin. They do not exercise physical panels.

Serve the contents of `dist/` at **/passenger/** under the scanner's HTTPS site, ahead of any site-wide SPA fallback. Keep the browser and API same-site so the guest cookie works. Configure CORS for the exact website origin, credentials, GET, POST and JSON preflight. Prevent caching of responses containing personal data. Suppress raw guest paths in request logs, traces and error reporting. The page loads no third-party resources.

## Browser handoff

1. The public scanner asks the passenger to join. The API consumes the invitation and sets its secure, HTTP-only `__Host-velox_guest` cookie. The scanner opens `/passenger/#request=UUID` with the non-secret receipt from that response.
2. The guest page removes the fragment before contacting the API. Only the receipt ID is retained in tab-scoped session storage for reloads. The binding cookie is required independently. No invite, track metadata, credentials or song history is written by this client.
3. The page shows the temporary guest label while waiting. The panel must approve this guest before the catalog can appear. Missing permissions, an expired receipt and a closed session hide the list. A new invitation requires fresh approval.

The API root below is `/v1/passenger/requests/{requestId}`. Each request sends the guest cookie using credentialed fetch with no authorization header, cache, redirects or referrer.

| Call | Contract |
| --- | --- |
| GET the root | 200 returns `status` (pending or approved), `label`, ISO `expiresAt`, `tracks` and this guest's `requests`. Both lists must be empty while awaiting admission. Each track has `id`, `title` and `artist`. |
| POST to `/songs` under the root | Send JSON with a new UUID `id` and the selected `trackId`. A 202 response must echo both fields and the status. Pending means the panel has yet to acknowledge it. Queued and unavailable are terminal. Reuse the same ID on a lost response. |
| Errors | 401 or 403 blocks access. 404 or 410 ends the session. A song conflict (409) makes the track unavailable. A 429 response pauses requests for the supplied Retry-After seconds or five seconds by default. Other interruptions require a fresh status check. |

The visible page checks every two seconds during admission, every 750 ms while a song awaits acknowledgement and every ten seconds otherwise. Network or visibility changes initiate a fresh read. A local expiry timer hides the catalog without waiting for another response. The backend enforces a two-minute invitation window and four-hour session limit.

For an integrated check, start a session on a parked test panel, share two tracks, scan the invite on a separate phone, confirm the guest label and approve it. Request one track, confirm a pending state and observe queued only after the host appends it. Verify an unavailable source returns unavailable, then revoke the browser and confirm a new request is refused. Repeat across independent internet connections before making latency claims.
