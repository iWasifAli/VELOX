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

Open the loopback URL printed by Vite. No hosted credentials are required to explore `/`, `/garage` or `/download`. The site displays a pending release when neither a stable release nor a parked evaluation is configured. The `/signup`, `/login`, `/account` and `/scan` pages explain unavailable operations when their services are missing. The repository does not supply a production APK, email service or live pairing backend.

The hero and six theme concepts use lightweight artwork. The garage searches the shared `assets/vehicles/pakistan.json` catalog locally. The local 2016–2018 Civic X, 2007 Cultus and 2011 Corolla XLi facelift have dedicated studies labeled as work in progress. Each uses a matching WebP poster and loads its GLB only on **3D view**. The Oriel and unspecified Civic X use the Civic study. The Cultus study leaves trim unspecified. The Corolla study requires the local 2011 E140 facelift and XLi 1.3 VVT-i trim. All other trims and vehicles use a clearly labeled generic body preview with their actual selection and live paint controls. See the [artwork release gate](../../docs/quality/release-criteria.md). A preview saved in this browser may be visible to other people using it. Clear it separately from signing out. The browser never changes the Android profile’s primary car.

## Customize a parked preview

Choose a paint color and **Gloss**, **Satin** or **Matte** finish, then try **Bright**, **Graphite** or **Bronze** wheel faces. **Original** restores the studio finish for the chosen paint or the model’s original wheels. The removable **Text badge** shows the selected make or model over either view. It uses plain text and leaves the artwork label visible.

The optional **Number plate** accepts up to 12 ASCII letters and digits with single spaces or hyphens between groups. It displays uppercase on both bumpers in 3D and as a small inset on the fixed image. **Plate design** offers Islamabad by default, Punjab, Sindh, Khyber Pakhtunkhwa, Balochistan, Gilgit-Baltistan, Azad Jammu and Kashmir and Plain. The [shared styles](../../assets/vehicles/plate-styles.json) use decorative regional patterns without registration seals. **Clear** removes the plate and restores the default design. Changing vehicle, year or variant, reloading or leaving the garage clears it too. VELOX keeps this text in memory and excludes it from browser storage, URLs and network requests. Check the front and rear mounts in [the shared placement table](../../assets/vehicles/plates.json) after revising any model.

Use **Save preview** to keep one selection in this browser. **Revert appearance** restores the saved look for this vehicle or the starting look for a new selection, keeping year and trim edits. Old saves open with original finishes and no text badge. Without WebGL the reference image keeps its original colors. Settings and the badge still work.

The [Three.js studio](src/studio.ts) redraws on demand. [Reviewed index groups](src/garageMaterials.ts) separate wheel faces from trim without copying or rewriting geometry. They require a matching model digest and Web Crypto, available over HTTPS or loopback. If verification is unavailable, the original wheels remain visible. On every model revision recheck the groups and SHA-256 pins against the Android garage, then run the [surface tests](src/garageMaterials.test.ts) and the Pages browser checks.

## GitHub Pages preview

Run `npm run build:pages` in `web/site` and publish the **contents** of `dist-pages/VELOX/` at the project site’s `/VELOX/` path. Include `.nojekyll`, `licenses.txt` and all route directories. This is a static, public preview. It ignores local environment files and injected Vite settings, omits manufacturer images, and disables account access, pairing services and live stable release checks. Only the locally pinned parked evaluation can appear on Download. A local QR decode only recognizes links from this origin under `/VELOX/scan` with or without a trailing slash.

Run `npm run test:pages` after building to test the generated files on a plain loopback HTTP server. The test needs Python 3, Playwright and Chromium with WebGL support. It verifies direct navigation, refresh, assets, the Civic and Cultus 3D studies, home navigation and unavailable-service states. The usual `npm run build` keeps root paths for Vercel and writes to `dist/`. Both builds include dependency notices in `licenses.txt`.

## Public configuration

Copy `.env.example` to `.env.local` for local overrides, or set the same names in the hosting project. Restart Vite or rebuild after changes. All `VITE_*` settings are public build inputs. Keep signing keys, database passwords, service-role keys, SMTP credentials and other secrets out of them. Use HTTPS origins without paths, credentials, queries or trailing slashes.

| Variable | Meaning |
|---|---|
| `VITE_SUPABASE_URL` | Supabase project origin for email authentication |
| `VITE_SUPABASE_PUBLISHABLE_KEY` | Public project key beginning with `sb_publishable_` |
| `VITE_API_ORIGIN` | Origin of the VELOX pairing, device and passenger API, without `/v1` |
| `VITE_BADGE_MAKES` | Comma-separated, exact-case catalog makes with approval for this deployment. Local development defaults to all studies. Production defaults to none. Pages always omits them. |

The 3D viewer places the selected make’s transparent logo on both ends of each dedicated or generic body. An unavailable logo leaves the mount empty. The optional text label is separate. The [regional plate designs](../../assets/vehicles/README.md#decorative-plate-art) include white Punjab and yellow Sindh options. Stills and 3D textures share the Android stroke paths and base artwork.

Check [emblem provenance](../../assets/vehicles/README.md) and rights for each deployment and territory. Inspect both hosted and Pages outputs before publication. A collection license does not grant trademark rights.

## Enable email, linked panels and scanning

1. Enable Supabase email authentication, allow registrations for signup and configure production email delivery. Use the numeric `{{ .Token }}` in the applicable OTP email templates, including the magic-link template. Match the site's 6–10 digit input and the ten-minute expiry policy. Configure provider rate limits and test delivery with a real test mailbox.
2. Verify `/signup` can create an account and `/login` can only use an existing one. Both require successful code verification. The session uses browser session storage. Check sign-out on shared devices.
3. Deploy the [v1 endpoints](../../contracts/openapi/velox.yaml) and allow the exact website origin for CORS. Support authorization headers and preflight requests for authenticated pairing. Passenger requests use credentials without the driver's bearer token, so allow credentials for the approved origin. Redact invitation tokens from request logs.
4. Generate single-use codes with two-minute expiry. Accepted links use the current site origin followed by `/scan#pair=<token>` or `/scan#join=<token>`. Use 22–128 URL-safe letters, digits, underscores or hyphens. Host over HTTPS for camera access. Loopback works for development.

On `/account`, open **Cockpit settings** to review [saved appearance and driving controls](../../backend/SYNC.md#signed-in-website). Allow authenticated `GET /v1/account/settings` for the website origin. Each category shows the number of panels with backup permission, the saved version and any competing copies. A panel can have permission while offline. A deleted setting restores the category defaults. An empty category has no backup to restore.

The website checks again 15 seconds after each successful read while the section stays open. Use **Refresh settings** to check immediately. Hiding the page, switching drivers or ending the session closes the view. The browser keeps these copies in memory. Use [Cloud backup on the panel](../../android/BACKUP.md#back-up-or-restore-a-driver) to grant permission, resolve conflicts or restore a copy. A linked Android panel can show a [new version on its Cloud backup tile](../../android/BACKUP.md#check-for-changes-from-another-device) while Settings is open. By default the driver restores each copy manually. A driver can [allow future changes per category](../../android/BACKUP.md#receive-future-settings) on a supported panel. The panel checks while its Settings overview is open.

Open **Service usage** on `/account` to fetch the [driver’s current allowances](../../backend/src/usage.rs). Permit CORS preflight and `GET /v1/usage` with the signed-in driver’s bearer. The page shows service pauses, exact UTC resets, temporary limits and space remaining across all linked panels. A service allowance does not guarantee regional coverage. The view clears when hidden, on session change or before a new lookup. Refresh after five minutes or when an earlier reset or override is due.

On `/account`, open **Linked panels** to request active links from the [device API](../../backend/src/auth.rs). Allow `GET /v1/devices` and `DELETE /v1/devices/{id}` with the driver’s bearer token and CORS preflight. The list shows each name, the last eight characters of the device ID and the local expiry time. Confirm **Revoke access** to disconnect a panel. A confirmed response ends hosted access, including for an offline panel when it reconnects. Cloud data and local copies remain. Signing out of the website only ends the browser session.

On the same page, **Privacy and data** requires a fresh email code within ten minutes. The website verifies the active tab before each request. **Download my data** assembles a JSON file only after receiving all pages for the current account. **Delete account** requires typing `DELETE` and a separate confirmation. Access ends on acceptance and the site clears the tab session. Allow `POST /v1/account/export` and `DELETE /v1/account` with JSON bodies. Provision the [private account removal job](../../backend/ACCOUNT.md) before rollout. Keep all privileged keys out of browser configuration.

The scanner decodes frames or PNG, JPEG and WebP uploads locally. A pasted link follows the same checks. Pairing requires an authenticated lookup, visible panel name and explicit approval. Passenger admission remains pending until the host agrees. Leave the API unset until the service is ready. A locally decoded QR alone cannot authorize either action.

### Edit a saved appearance

1. On the linked panel, allow **Appearance** in **Cloud backup** and upload a copy. On a trusted browser, sign in with the same account and open **Cockpit settings → Edit appearance**. Editing requires a saved appearance, an active permission and no competing versions.
2. Select a theme, lighting and brightness. **Panel** leaves brightness to the device. The sample dial illustrates the theme. Its speed is fixed and **System** uses the browser's light preference for the preview. **Startup animation** defaults to on for older copies. Turn it off to skip the animation. Reduced motion on the panel always skips it. The spoken greeting has its own setting.
3. Choose **Review changes** to compare with the current backup. **Back** returns to the draft. **Cancel** discards it. **Save to cloud** sends the reviewed version once. A successful change counts against the shared write limit. Allow authenticated JSON POSTs to [the edit endpoint](../../backend/SYNC.md#edit-a-saved-setting).
4. In manual mode on Android, review the new copy and select **Restore on this panel** to apply it. If you already enabled automatic appearance updates on the panel, open **Settings** there to check for the change. Resolve competing copies on Android or [on this website](#choose-between-cloud-copies).

The browser keeps unsaved choices in memory and drops them when the section closes, the tab is hidden or the session ends. A stalled reply can mean the server already saved your change. Cancel and refresh the cloud copy before deciding whether to edit again. An offline browser never queues a save. A change on another device invalidates the reviewed revision.

### Edit driving controls

1. On the linked Android panel, allow **Driving controls** in **Cloud backup** and upload a copy. In the same driver’s web account, open **Cockpit settings → Edit driving controls**. Each category needs its own active permission and saved copy. Resolve competing versions before editing that category.
2. Choose **Kilometers** or **Miles** and the **Left** or **Right** driver side. The illustration shows two rows. Each starts at the driver’s edge. The panel may fit a different number of buttons per row.
3. Select a button, then choose **Earlier** to move it toward the start of the order or **Later** to move it toward the end. The selected button stays selected when it crosses rows. Use Tab to reach the buttons and Enter or Space to activate them. All eight actions stay in the dock.
4. Choose **Review changes** to compare both layouts. **Back** preserves the draft. **Cancel** discards it. **Save to cloud** sends only the reviewed controls. In manual mode select **Restore on this panel** after reviewing the cloud copy in Android. This leaves the theme, pinned apps, navigation provider and reduced-motion preference alone.

The same session and connection rules apply to both editors. After a lost reply, refresh and check the saved version before trying again. A change to the theme alone leaves a driving controls draft valid.

### Choose between cloud copies

When edits from different devices compete, the signed-in driver can open **Resolve appearance** or **Resolve driving controls** under **Cockpit settings**. This requires a current panel grant for that category. Without a grant you can read the retained versions.

1. Inspect the latest copy and each competing version. On a short panel scroll the list or use the arrow keys. Nothing is selected initially.
2. Select one version, then choose **Review choice**. **Back** keeps the selection. **Cancel** discards the selection without changing any backup.
3. **Keep this copy** removes the other cloud versions of that category. **Keep deletion** appears only for an existing deletion. It keeps a record of the deletion and removes the competing values. Either confirmation uses one daily write, even when you keep the latest version.
4. A supported panel can receive the chosen copy in Settings if its driver opted in and the local settings still match the last agreed version. Restoring a deletion resets the corresponding category to its defaults. Check pending offline changes on each device before restoring.

A new revision or withdrawn permission blocks confirmation. If a reply is lost, cancel and refresh the backup to check the result. The browser never chooses a replacement or retries the decision automatically.

## Offer the parked evaluation

The [local manifest](src/parked-preview.json) pins one reviewed prerelease. Set it to `{}` to disable the offer. The [preview validator](src/parkedPreview.ts) accepts one public build for parked evaluation on Android 10+ panels. It has its own application ID, cannot become the Home launcher and receives no stable updates. The site displays the file checksum and certificate fingerprint for manual comparison.

The optional compatibility check uses the target panel's Android API and supported ABI list. Values live only in the current page. A known mismatch hides the preview link and install steps. Unknown values leave the offer available with guidance. Codes 1–5 require ARM64. Subsequent primary packages include ARM64, ARMv7 with NEON, x86 and x86_64 under the [release verifier](../../tools/release/preview_apk.py). Verify NEON, available storage and the actual firmware separately.

**Check downloaded APK** compares the selected file with the current offer. The [browser check](src/useApkCheck.tsx) rejects a size mismatch and calculates SHA-256 in 512 KiB chunks on the device. It keeps the file and its name out of requests and storage. A new release clears the previous result. This check does not inspect the Android signing certificate or guarantee installation. Verify the signer with the [parked evaluation procedure](../../docs/quality/parked-evaluation.md).

Use the [preview publication procedure](../../tools/release/README.md#parked-evaluation) to produce the manifest from the anonymous signed download. On Vercel a protected release triggers a rebuild of current main and CI rechecks the newest signed prerelease before bundling it. The repository pin remains the minimum version. Review a pin update in a pull request for static Pages. The validator checks the exact package, preview certificate, version range, tag-derived GitHub URL, digest format and size. Keep the production verification pins and private credentials out of the preview.

On Vercel the release function first checks the stable channel if enabled. Before returning a configured preview it verifies that the GitHub release remains public, published and marked as a prerelease and that the primary file still matches its verified metadata. It checks both checksum files and the independently pinned emulator and signed notice digests for newer releases. /api/preview returns the verified tag alone for panels. Legacy alpha.1 has no feed. Failed validation, including GitHub rate limits, closes the download. Allow up to two minutes for CDN revalidation. The static Pages copy cannot check revocation at runtime.

Rebuild each site after changing the manifest. Pages and development builds have no live stable lookup. On Vercel the preview appears only when the endpoint returns a verified preview matching the bundled URL, size and digest. A withdrawn or replaced preview stops being offered on the next check even in older tabs. Checking, offline, failed and unverifiable states suppress downloads. A verified stable release takes precedence. When stable distribution starts, remove the preview manifest contents and rebuild Pages too. For urgent withdrawal, restrict the GitHub release first, restore `{}`, rebuild and purge cached deployments.

The [public download workflow](../../.github/workflows/verify-pages.yml) checks Pages after a Pages build or a manual dispatch on main. After promoting Vercel, main calls the same workflow with the Android job’s verified preview. A [fresh Chromium session](tests/download.public.ts) checks the public mobile page and [verifies the file](tests/publicDownload.ts) against the approved offer. The Vercel check respects stable priority. See [deployment recovery](../../docs/operations/deploy.md#confirm-the-public-download). Offline browser tests intercept the link and use synthetic files.

## Publish a stable APK

The [Vercel release function](api/stable.ts) serves `GET /api/stable` on the public website’s origin. It needs no driver account, GitHub token, Rust API or APK proxy. Leave distribution disabled until the release owner has approved the protected stable publication process for public first installs.

1. In the website project’s **Production** environment, set `ANDROID_SIGNER_SHA256` to the lowercase SHA-256 fingerprint of the pinned Android signing certificate. Set `UPDATE_PUBLIC_KEY_B64` to the base64-encoded public RSA PEM, matching the [release workflow](../../tools/release/README.md). Never provide signing secrets to the website.
2. Set `VELOX_PUBLIC_DOWNLOADS=stable` only when publishing a protected, fully rolled out stable tag constitutes explicit clearance for public distribution. Deploy the function and website together. Keep private testing on separate channels. Pages, development and Vercel preview builds have no stable APK offer.
3. Each approved stable publication can then reach Home and Download without another website build. The function reads public GitHub metadata for `iWasifAli/VELOX` and fetches the two small tag-specific notice files. It verifies the detached RSA signature, the package, signer, SDK, version, rollout and exact URLs. The uploaded APK’s size and GitHub SHA-256 digest must match the signed notice. Missing digests fail closed.
4. Verify a first installation using a separately downloaded APK on a parked test panel. Use **Check downloaded APK** for a local size and checksum comparison. Independently verify the signing certificate fingerprint shown on Download. Actual file and installed-package checks remain part of release qualification and the [Android updater](../../specs/016-application-updates/spec.md).

Only Home and Download request release status. The browser clears offers on loss of connectivity, while hidden and on failed revalidation. A loaded visible page checks again after two minutes. The public CDN cache lasts up to two minutes. For an urgent withdrawal remove public access to the affected APK and release at GitHub, purge the deployment cache and verify the direct asset link is gone. To stop stable offers, unset the production switch and redeploy the function. Clear any pinned preview before disabling stable distribution. Keep the browser download link disabled if the endpoint is absent, rate-limited or unverifiable.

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

Keep the route rewrites and security headers in `vercel.json`. The scanner alone receives camera permission. Entering and leaving it reloads the production document so the new policy takes effect. Both site and passenger builds use [the shared Vite plugin](../connect-policy.ts) to pin connections to the same origin and configured HTTPS services before loading scripts. The passenger build excludes the identity provider. Preserve that meta policy if changing the HTML pipeline. Verify direct visits and refreshes on all seven routes, including `/garage` and `/scan`. Check the deployed origin against the API allowlist and verify camera denial, QR photo input and local garage saves on a phone and a parked panel. Review the [hosting and service limits](../../docs/operations/service-operations.md) before public launch.
