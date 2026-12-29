# VELOX website

A responsive React and TypeScript site for exploring the cockpit, previewing Pakistani vehicles, checking APK availability, verifying email, managing linked panels and reviewing panel or passenger QR codes. Use the site on a parked panel, phone, tablet or desktop.

[Website specification](../../specs/017-public-website/spec.md) · [Design](../../docs/design/website.md) · [Vehicle catalog](../../docs/design/vehicle-catalog.md) · [Service contracts](../../docs/architecture/contracts.md)

## Run locally

Use Node.js 24 with npm. Node.js 22.12 or later in the 22 series also works. From the repository root run the following.

```sh
cd web/site
npm ci
npm run dev
```

Open the loopback URL printed by Vite. No hosted credentials are required to explore `/`, `/garage` or `/download`. The site displays a pending release until configured. The `/signup`, `/login`, `/account` and `/scan` pages explain unavailable operations when their services are missing. The repository does not supply a production APK, email service or live pairing backend.

The hero and six theme concepts use lightweight artwork. The garage searches the shared `assets/vehicles/pakistan.json` catalog locally. The local 2016–2018 Civic X and 2007 Cultus have dedicated studies labeled as work in progress. Each uses a matching WebP poster and loads its GLB only on **3D view**. The Oriel and unspecified Civic X use the Civic study. The Cultus study leaves trim unspecified. All other trims and vehicles use a clearly labeled generic body preview with their actual selection and live paint controls. See the [artwork release gate](../../docs/quality/release-criteria.md). A preview saved in this browser may be visible to other people using it. Clear it separately from signing out. The browser never changes the Android profile’s primary car.

## GitHub Pages preview

Run `npm run build:pages` in `web/site` and publish the **contents** of `dist-pages/VELOX/` at the project site’s `/VELOX/` path. Include `.nojekyll`, `licenses.txt` and all route directories. This is a static, public preview. It ignores local environment files and injected Vite settings, uses monograms, and disables account access, pairing services and APK links. A local QR decode only recognizes links from this origin under `/VELOX/scan` with or without a trailing slash.

Run `npm run test:pages` after building to test the generated files on a plain loopback HTTP server. The test needs Python 3, Playwright and Chromium with WebGL support. It verifies direct navigation, refresh, assets, both 3D studies, home navigation and unavailable-service states. The usual `npm run build` keeps root paths for Vercel and writes to `dist/`. Both builds include dependency notices in `licenses.txt`.

## Public configuration

Copy `.env.example` to `.env.local` for local overrides, or set the same names in the hosting project. Restart Vite or rebuild after changes. All `VITE_*` settings are public build inputs. Keep signing keys, database passwords, service-role keys, SMTP credentials and other secrets out of them. Use HTTPS origins without paths, credentials, queries or trailing slashes.

| Variable | Meaning |
|---|---|
| `VITE_SUPABASE_URL` | Supabase project origin for email authentication |
| `VITE_SUPABASE_PUBLISHABLE_KEY` | Public project key beginning with `sb_publishable_` |
| `VITE_API_ORIGIN` | Origin of the VELOX pairing, device and passenger API, without `/v1` |
| `VITE_BADGE_MAKES` | Comma-separated catalog make names approved for this deployment. Leave unset for available logos during local development and monograms in production |
| `VITE_APK_PUBLISHED` | Set to `true` only after verifying the approved public release. Defaults to unavailable |
| `VITE_RELEASE_ORIGIN` | Approved public APK origin, normally `https://github.com` |
| `VITE_APK_PATH` | Absolute asset path beginning with `/` and ending in `.apk` |
| `VITE_APK_VERSION` | Display version without a leading `v` |
| `VITE_APK_SHA256` | SHA-256 digest of the signed APK, exactly 64 hexadecimal characters |

The build uses `car-brand-logos@1.0.0` for available brand artwork. Check rights for each mark, deployment and territory before enabling it. The package license alone cannot grant trademark rights. Use a production build for public previews and inspect the output for unintended badges.

## Enable email, linked panels and scanning

1. Enable Supabase email authentication, allow registrations for signup and configure production email delivery. Use the numeric `{{ .Token }}` in the applicable OTP email templates, including the magic-link template. Match the site's 6–10 digit input and the ten-minute expiry policy. Configure provider rate limits and test delivery with a real test mailbox.
2. Verify `/signup` can create an account and `/login` can only use an existing one. Both require successful code verification. The session uses browser session storage. Check sign-out on shared devices.
3. Deploy the [v1 endpoints](../../contracts/openapi/velox.yaml) and allow the exact website origin for CORS. Support authorization headers and preflight requests for authenticated pairing. Passenger requests use credentials without the driver's bearer token, so allow credentials for the approved origin. Redact invitation tokens from request logs.
4. Generate single-use codes with two-minute expiry. Accepted links use the current site origin followed by `/scan#pair=<token>` or `/scan#join=<token>`. Use 22–128 URL-safe letters, digits, underscores or hyphens. Host over HTTPS for camera access. Loopback works for development.

Open **Service usage** on `/account` to fetch the [driver’s current allowances](../../backend/src/usage.rs). Permit CORS preflight and `GET /v1/usage` with the signed-in driver’s bearer. The page shows service pauses, exact UTC resets, temporary limits and space remaining across all linked panels. A service allowance does not guarantee regional coverage. The view clears when hidden, on session change or before a new lookup. Refresh after five minutes or when an earlier reset or override is due.

On `/account`, open **Linked panels** to request active links from the [device API](../../backend/src/auth.rs). Allow `GET /v1/devices` and `DELETE /v1/devices/{id}` with the driver’s bearer token and CORS preflight. The list shows each name, the last eight characters of the device ID and the local expiry time. Confirm **Revoke access** to disconnect a panel. A confirmed response ends hosted access, including for an offline panel when it reconnects. Cloud data and local copies remain. Signing out of the website only ends the browser session.

On the same page, **Privacy and data** requires a fresh email code within ten minutes. The website verifies the active tab before each request. **Download my data** assembles a JSON file only after receiving all pages for the current account. **Delete account** requires typing `DELETE` and a separate confirmation. Access ends on acceptance and the site clears the tab session. Allow `POST /v1/account/export` and `DELETE /v1/account` with JSON bodies. Provision the [private account removal job](../../backend/ACCOUNT.md) before rollout. Keep all privileged keys out of browser configuration.

The scanner decodes frames or PNG, JPEG and WebP uploads locally. A pasted link follows the same checks. Pairing requires an authenticated lookup, visible panel name and explicit approval. Passenger admission remains pending until the host agrees. Leave the API unset until the service is ready. A locally decoded QR alone cannot authorize either action.

## Publish a stable APK

The website reads static release metadata at build time. It does not query GitHub for the latest version or verify the downloaded binary itself. Missing or malformed metadata keeps the package link hidden.

The GitHub Actions workflow in `.github/workflows/release.yml` targets new stable tags of the form `vMAJOR.MINOR.PATCH`. It needs the Android Gradle project, signing configuration and protected release environment before it can publish. It does not redeploy the site. For example, tag `v1.2.3` corresponds to display version `1.2.3`, origin `https://github.com` and path `/iWasifAli/VELOX/releases/download/v1.2.3/velox.apk`. This is an illustrative path with no claim of a published artifact.

1. Verify the Android package identity, signing certificate, compatibility and release approval. Calculate SHA-256 over the final signed bytes.
2. After the workflow publishes `velox.apk` to GitHub Releases, verify that an anonymous download matches the signed release digest. Use R2 for other large assets such as regional data.
3. Set the five APK settings together, rebuild and check `/download` while signed out. Confirm version, digest, attachment and parked setup guidance. If withdrawn, disable the offer at the source and rebuild with `VITE_APK_PUBLISHED=false`.

The [Android updater](../../specs/016-application-updates/spec.md) separately controls rollout eligibility, verification and parked installation.

## Build and test

Run inside `web/site` after installing dependencies.

```sh
npm test
npm run build
npm run test:e2e
npm run preview
```

The build type-checks and emits `dist`. Playwright starts a separate loopback Vite server on port 5183 with fake service domains and intercepted responses. Leave the port free. Set `CHROMIUM_PATH` to a local executable, use `/usr/bin/chromium` where available, or install the Playwright browser with `npx playwright install chromium`. Tests use fake download bytes and synthetic QR inputs. Verify live delivery, camera access on real hardware, graphics and panel compatibility separately.

## Deploy on Vercel

Import the whole repository with **Root Directory** set to `web/site`. Enable **Include source files outside of the Root Directory in the Build Step** so Vite can read `assets/vehicles`. Use the Vite preset, `npm ci`, the build command in `vercel.json` and output directory `dist`. That command builds the public site and copies the passenger app to `/passenger/` on the same host. Scope environment variables separately for preview and production deployments.

Keep the route rewrites and security headers in `vercel.json`. Verify direct visits and refreshes on all seven routes, including `/garage` and `/scan`. Check the deployed origin against the API allowlist and verify camera denial, QR photo input and local garage saves on a phone and a parked panel. Review the [hosting and service limits](../../docs/operations/service-operations.md) before public launch.
