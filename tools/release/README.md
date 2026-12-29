# VELOX stable Android releases

A push creating a tag such as `v1.2.3` runs `.github/workflows/release.yml`. A successful run publishes a signed APK and an independently signed update notice. All compatible panels with a working update client can discover that notice on their next check. A tag cannot contact installed panels directly.

**Readiness** The [Android client](../../android/README.md) requires two public verification pins. The signing identities, protected environment and public distribution repository must be configured before shipping. The release gate checks Spec Kit integrity, complete generic vehicle coverage and approval of every included dedicated study. Run `python3 tools/check_art.py --list` to see outstanding reviews. The workflow fails without the build or required configuration. Keep development builds private. The separately approved [parked evaluation](#parked-evaluation) has its own package and distribution path.

## Configure once

1. Keep the workflow and `tools/release/` together. Protect the default branch, workflow files, release scripts and creation of `v*` tags. Restrict changes and deletion of published tags. Allow releases only from reviewed commits on the default branch. Reserve stable GitHub Releases and the Latest pointer for this feed.
2. Configure the **android-release** GitHub environment for release tags only. Restrict release access to trusted maintainers. Use required reviewers when appropriate. Set signing secrets only on this environment. The unsigned build runs on a different VM without these credentials.
3. Use the checked-in Gradle wrapper in `android/` with Java 17. The build consumes `-PversionName` and `-PversionCode`, runs release unit tests and lint, then assembles one aligned, non-debuggable ARM64 APK at `android/app/build/outputs/apk/release/app-release-unsigned.apk` supporting Android 9 (API 28). The workflow uses Android build tools 35.0.0 for inspection and signing.
4. Set both public pins as repository variables so the unsigned build and the signing job share the same values. The Android build uses `UPDATE_REPOSITORY` from the repository name and `VELOX_REQUIRE_UPDATE_PINS=true` to reject missing settings. Keep the secrets in the protected environment only. Use single-line standard base64 for binary files and PEM text. Store keys securely outside the repository and back them up. Keep both public pins in the Android client independently of the feed.

| Kind | Name | Value |
|---|---|---|
| Environment variable | `ANDROID_PACKAGE_NAME` | `work.velox.launcher` |
| Repository variable | `ANDROID_SIGNER_SHA256` | SHA-256 of the DER signing certificate, 64 hex digits without colons |
| Repository variable | `UPDATE_PUBLIC_KEY_B64` | Base64 of the separately trusted RSA public PEM in SubjectPublicKeyInfo format |
| Secret | `ANDROID_KEYSTORE_B64` | Base64 of the production signing keystore |
| Secret | `ANDROID_KEY_ALIAS` | Signing key alias |
| Secret | `ANDROID_STORE_PASSWORD` | Keystore password |
| Secret | `ANDROID_KEY_PASSWORD` | Signing key password |
| Secret | `UPDATE_PRIVATE_KEY_B64` | Base64 of the separate RSA private PEM, unencrypted for unattended OpenSSL signing |

### Connected clients and native libraries

Set the repository variables `VELOX_API_ORIGIN` and `VELOX_SITE_ORIGIN` together for [panel linking](../../android/PANEL_LINK.md) and passenger requests. For panel email verification, also supply `VELOX_SUPABASE_ORIGIN` and `VELOX_SUPABASE_PUBLISHABLE_KEY`. These values ship in the APK. Use only the public project key. Leaving all four unset creates a local-only client with account linking disabled. Software updates work independently of account sign-in.

The unsigned job uses Android NDK 27.0.12077973 for native symbol stripping. On Linux, install GNU binutils and run `python3 tools/release/native.py path/to/app-release-unsigned.apk` to verify the packaged ARM64 libraries. This checks for required rendering and routing dependencies, debug information and ELF load segment alignment. The separate ZIP alignment check remains necessary. Both checks precede use of the release signing credentials. Android build tools 35.0.0 provide `dexdump` to inspect all compiled DEX files. The release check requires exactly one public final `BuildConfig` in the application package, with the three public static final string values for the repository, signer and manifest key. Other classes containing these strings cannot satisfy that check. This verifies packaged configuration and does not establish that every code path uses those values.

## Publish and recover

Use new stable tags in strictly increasing order. Push one release at a time. The tag `v1.2.3` produces version name `1.2.3` and code `1002003`. The formula is `major × 1000000 + minor × 1000 + patch`. Minor and patch range from 0 through 999. The code must be 1 through 2100000000. Leading zeros, suffixes and build metadata are invalid.

The protected job checks public visibility, tag identity, branch ancestry and previous stable versions. It checks package identity, ARM64 library coverage, 16 KiB ELF and ZIP alignment, stripped symbols and the expected updater values on the app’s generated `BuildConfig` class before accessing signing secrets, pins the keystore certificate, signs via `apksigner` and verifies the signed package again. OpenSSL signs and verifies the exact manifest bytes. The workflow reserves an unused tag in the release list, uploads all three files by repository and draft ID, then checks the tag, ordering, asset names, sizes, upload state and SHA-256 digests before marking that same release Latest. A conflicting draft or prerelease stops publication. Inspect and resolve the existing release before retrying.

Publication runs are serialized. GitHub can replace a pending job if multiple tags arrive together. Inspect interrupted runs and incomplete drafts before retrying. Retry a failed run only if no equal or newer version has shipped. A later successful release supersedes older pending ones. For a bad release, stop distribution, remove its public offer and ship a higher corrective code. Keep the previous installed app usable. No automatic downgrade is supported.

## Panel contract

Fetch `https://github.com/OWNER/REPO/releases/latest/download/update.json` and its `.sig` sibling over HTTPS without credentials. Limit response sizes. Verify the raw JSON bytes with the pinned RSA key and the binary detached signature using `SHA256withRSA` (PKCS#1 v1.5). If Latest changed between requests, discard both and retry the pair. Never follow a URL from unverified JSON.

The signed fields are `schemaVersion` (1), `channel` (stable), `rolloutPercent` (100), `versionName`, `versionCode`, `packageName`, `minSdk`, `signerSha256`, `apkSizeBytes`, `apkSha256`, `apkUrl` and `releaseNotesUrl`. Require the configured repository's exact `/releases/download/vMAJOR.MINOR.PATCH/velox.apk` URL. Support GitHub's HTTPS asset redirects. Verify size, SHA-256, package, signing certificate, version increase, supported upgrade path and device compatibility before installation.

Check at startup, on reconnect, periodically and on request from Settings. Recheck the current signed offer immediately before installation. Defer on a missing or stale offer, loss of focus, navigation, calls or factory takeover. Honor user network preferences and Android installation approvals. The [Android update client](../../android/app/src/main/java/work/velox/launcher/updates/) stages eligible downloads in private cache. The driver approves restarting VELOX before installation. Android decides whether another approval is required. The signed package must fit the 256 MiB download limit.

## Dependency checks

Gradle verifies the checked-in SHA-256 list in `android/gradle/verification-metadata.xml` for plugin, library and metadata files. The initial list records artifacts from the Linux CI-compatible build cache, including debug tests, KSP and lint. Compare new checksums with the publishers’ artifacts before accepting changes. On another platform, review any missing host-specific tooling in the Gradle verification report and add only verified entries. Never disable verification to ship.

## Offline verification

With Python 3.11+ and OpenSSL, run `python3 -m unittest discover -s tools/release -v` from the repository root. Tests cover ordering, package and certificate failures, missing secrets, draft promotion and real signature tampering with a temporary test key. With `javac`, `d8` and `dexdump` on PATH they also build and inspect positive and negative multidex fixtures. They do not publish, sign a production app or exercise the Android installer.

## Local signing rehearsal

On Linux with the [Android build prerequisites](../../android/README.md), set `ANDROID_HOME` and add `$ANDROID_HOME/build-tools/35.0.0` and the JDK to `PATH`. Run `python3 tools/release/smoke.py` from the repository root. The script copies build inputs to a temporary directory and generates two disposable keys. It runs release unit tests, builds an ARM64 APK with the public pins, checks the compiled settings, signs the APK and verifies the package, certificate, alignment, manifest signature and digest. It deletes the temporary directory at exit. Initial Gradle downloads may require internet access. It never creates a GitHub release. This rehearsal cannot establish production identity, approval, delivery or installation on hardware.

## Parked evaluation

The preview channel is for stationary evaluation only. The `0.1.0-alpha.2` candidate replaces the earlier parking prompt with direct feature access. The testing restriction still applies. Preserve the original `v0.1.0-alpha.1` tag, assets and signing identity. Use the [separate Android build](../../android/README.md#parked-evaluation-package). Reserve `work.velox.launcher`, its keys, the stable tag pattern, the Latest marker and both update notice files for qualified releases. The evaluation package has no automatic update channel.

1. Run the strict Android checks on the exact reviewed source. Inspect the unsigned APK with `aapt dump badging` and `aapt dump xmltree`. Expect `work.velox.launcher.preview`, version `0.1.0-alpha.2`, code 2, minimum SDK 29, ARM64, the Parked Test label and no debuggable flag. Only package queries may refer to the Home category. Reject installer permissions, active production pins or connected origins.
2. Check `zipalign -c -P 16 4` and `python3 tools/release/native.py` on the APK. Sign with `apksigner` and the dedicated preview keystore outside the checkout. Supply passwords with file or protected input. Keep separate protected backups of both signing identities and the stable update key.
3. Repeat inspection on `velox-preview.apk`. Check `apksigner verify --verbose --print-certs` against the independently stored preview certificate, then generate `velox-preview.apk.sha256` using `sha256sum velox-preview.apk`.
4. Tag the reviewed main commit `v0.1.0-alpha.2` and attach only the APK and checksum to a GitHub **prerelease**. Keep Latest disabled. Include the parked-only restriction, minimum requirements, package, certificate and SHA-256 in the notes.
5. Download both assets anonymously. Verify the published bytes against the signed original before enabling the site. Remove the website offer if the release is withdrawn. A new preview needs an increased version code and the same preview signer to preserve its local data.
