# VELOX panel updates

Use **Settings → App updates** on a build with updater support. A configured release shows the installed version, the last check, any newer signed version, its size, a link to release notes and download progress. Debug builds and builds without configured public pins show an unavailable channel. The working installation stays usable when a check fails.

## What runs automatically

The first foreground launch each process queues a check. Android WorkManager also schedules a connected check every 12 hours. A validated default network becoming available or switching between metered and unmetered service queues another check. Android can delay work. A sleeping or disconnected panel receives the offer on a later successful check. No account, panel ID or bearer token is required.

Checks and downloads default to any connection, including mobile hotspots. Drivers can restrict downloads to unmetered networks or turn off automatic checks and downloads. Manual checks remain available. Pausing cancels a transfer and persists across process restarts. Resuming or retrying restarts a partial file from the beginning. A completed package is reused only after verification against the current offer. Low space, network interruption and rejection have separate recovery messages.

If a connection drops or the file ends early after the release check, Settings keeps the version and release notes visible and offers **Retry download**. VELOX discards the incomplete file and checks the offer again. With automatic downloads off, a changed offer waits for a new tap. After a process restart, **Resume download** with no saved offer checks for updates first. If only **Check for updates** is visible, use it to refresh the offer. No failed transfer grants restart approval.

## Parked previews from alpha.2

The original alpha.1 installer cannot update itself. Its key was lost. Preserve any needed data before uninstalling an old-key build and installing a new-key preview from the [public site](https://velox-sepia-pi.vercel.app/download). Uninstalling erases local profiles and settings. Do not override a signature warning.

New signed previews use the same check schedule and consent controls on a separate channel. The site returns a tag at /api/preview. This is a hint only. The panel verifies the tag-specific preview.json and preview.json.sig on GitHub with the independently pinned preview public key. The signed offer binds both primary and emulator file hashes and sizes, SDK 29, preview package, APK signer and increasing version. Neither the stable feed nor a login is used. Approve a safe restart in Settings → App updates and confirm Android prompts. Preview builds never request unattended installation.

The public panel download through alpha.5 requires an ARM64 system. Starting with code 6 the primary APK contains all four supported ABIs. The companion stays x86_64-only. Both use the same application ID. Keep universal installations on the primary feed even when running on x86_64. [UpdateApk.kt](app/src/main/java/work/velox/launcher/updates/UpdateApk.kt) checks the installed package, supported ABI list and process bitness. The primary candidate must allow extraction and contain every compressed native dependency with the expected ELF class and machine for each ABI. A short download is retryable. An incorrect digest or identity blocks installation.

## Configure a stable release

See the [protected release procedure](../tools/release/README.md). Gradle reads these public environment values in the unsigned build job.

| Variable | Purpose |
|---|---|
| `UPDATE_REPOSITORY` | GitHub owner and repository, default `iWasifAli/VELOX`. |
| `UPDATE_PUBLIC_KEY_B64` | Single-line base64 of an RSA SubjectPublicKeyInfo public PEM, 2048–8192 bits. |
| `ANDROID_SIGNER_SHA256` | SHA-256 of the single trusted Android signing certificate in DER form, 64 hexadecimal digits. |
| `VELOX_REQUIRE_UPDATE_PINS` | Set to `true` in release CI to reject missing pins. |

Keep both public values identical to those used by the protected signing job. Either pin supplied on its own fails configuration. Never provide a keystore, private key or password to Gradle. The signed notice cannot introduce a new trust anchor. Rotating either identity requires an explicit migration plan.

## Verification and installation

1. The client fetches `update.json` and its detached signature over HTTPS from the repository’s latest stable release. It verifies the original bytes with RSA SHA-256 before parsing any field. A mismatched pair gets one complete retry. Redirects are restricted to GitHub and its release asset hosts. The limits are 16 KiB for the notice and 1 KiB for the signature.
2. Schema 1 requires the [published fields](../docs/architecture/contracts.md#stable-android-update-feed), an exact stable tag, full rollout, matching app and signer, an increasing Android version code, a supported native ABI and a compatible minimum SDK. The client expects the release tool’s flat ASCII strings and decimal integers. This channel assumes every shipped stable version can migrate directly from all earlier supported versions. A breaking data migration needs a new eligibility rule before release.
3. Before downloading, VELOX checks for twice the declared APK size plus 16 MiB of free space. Android’s installer needs its own copy. Native library extraction and optimization may require additional storage. The app streams up to 256 MiB into private cache storage. It checks byte count, digest, package, version name and code, SDK, signing certificate and native ABI. Split and debuggable APKs are rejected. The verified file atomically replaces the previous staged file. A verified download needs space for one further copy plus 16 MiB before installation.
4. Approve restarting VELOX in App updates. Confirm there is no active guidance, call or factory warning. If Android requires permission to install from VELOX, grant it in Android and return to Settings. Confirm again. Android cannot always detect external navigation and factory overlays. The driver’s confirmation supplements focus and audio checks. GPS is optional.
5. The installer rechecks eligibility and the staged package, streams a second verified copy into a private PackageInstaller session and fetches the signed offer again before submission. Losing eligibility, focus or permission blocks the handoff. On Android 12+ the app requests completion without an additional prompt where authorized. Android can still require confirmation. Only a matching session may open a system approval in the foreground. Android controls an accepted session and cancellation is no longer guaranteed.
6. Before streaming the APK, VELOX records the Android session ID in private storage. A restart never replays approval. If Android still reports that session, open Settings → App updates and choose **Cancel pending installation** to discard the interrupted attempt. VELOX checks that the session belongs to this app. If Android refuses cancellation, VELOX keeps tracking it and prevents a second attempt until the first session closes.
7. After submission, the running version code on restart determines whether the requested version installed. Check again if the process was interrupted. A denial, offline service or missing package never authorizes a downgrade or browser fallback.

If Android reports an incompatible, invalid or conflicting package, the signed offer changes or a package check fails, VELOX removes the install action and clears restart approval for that offer. Choose **Check for updates** to verify eligibility again. If Android removed the cached file, download the signed update again. A matching cached file can be verified again after a connection failure. The installer verifies the bytes as it copies them into its private session. A delayed result for an older version cannot withdraw a newer download.

If space runs low, free storage and check again. Settings keeps the eligible version, size and release notes visible and clears any earlier restart approval. The budget uses currently free space because reclaiming cache could delete the staged APK. A matching verified download can be reused if Android has kept it in cache. A check removes abandoned partial files and can reclaim an installed APK when its bytes match the signed notice for the running version. If the offer changes, VELOX keeps one compatible cached update newer than the installed app until its replacement verifies or Android evicts it. That file still takes space. Only a fresh signed offer matching the cached bytes and identity can make it installable. An invalid copy of the offered version is discarded.

## Verification scope

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest :app:lintRelease` in this directory. Offline tests use ephemeral RSA keys, in-memory release responses and temporary files. They exercise authorization gates, tampering, changed offers, interrupted transfers, metering, cache reuse and hardware compatibility. Run `./gradlew --max-workers=1 :app:testDebugUnitTest --tests 'work.velox.launcher.updates.*'` for simulated installer sessions and callbacks on API 29–35. The suite also exercises the Settings retry controls on API 29 and 35. The host ARMv7 case uses synthetic universal APKs with native headers and simulated package identities. These tests use local fixtures without submitting an APK to a real Android installer.

Before distribution, use the [update acceptance journey](../docs/product/user-journeys.md) on a stationary test panel with a private test identity. Confirm an actual signed upgrade preserves local data. Test access without GPS and with simulated speed changes. Separately test loss of focus, active calls, guided routes, camera takeover, approval denial, interrupted sessions, metering changes and low storage. Verify package parsing, Android prompts, device-specific unattended eligibility and WorkManager timing on every supported firmware. Local tests do not establish those outcomes.
