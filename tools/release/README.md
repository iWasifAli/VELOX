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

Keep the preview for stationary evaluation. Beginning with the 0.1.0-alpha.2 candidate, the app no longer waits for a stationary fix to open features. GPS speed still needs a valid reading. The signed v0.1.0-alpha.1 release stays intact. Future releases use [preview.yml](../../.github/workflows/preview.yml). Run `gh workflow run preview.yml --ref main` for a nonpublishing rehearsal. The synthetic version does not reserve a tag. Each push to main also tests both unsigned architectures at the next sequence calculated from the highest public prerelease. See the run summary or use `python3 tools/release/preview.py next` with an authenticated gh CLI. Confirm the proposed tag is unused before creating it. At sequence 99 the rehearsal advances to the next stage, or the next base version after rc. Coordinate the actual stage and tag separately. This builds both unsigned preview architectures, tests and lints, and runs the separate disposable stable smoke test. Only a new matching tag push can enter preview publication.

1. Coordinate the next version with the development agent. Start at 0.1.0, use alpha, beta or rc and a sequence 1–99 without leading zeros. Code is `(stableCode - 1000) × 300 + stage × 100 + sequence` with stages 0, 1 and 2 respectively. The existing alpha.1 remains code 1. The Android ceiling still applies.
2. Fetch main and tags, review the exact commit and pass both independent reviews. After approval only, set TAG to the agreed version including v, run `python3 tools/release/preview.py version "$TAG"`, then `git tag -a "$TAG" origin/main -m "Parked evaluation $TAG"` and `git push origin "refs/tags/$TAG"`. For a separately qualified stable use the same tag procedure with a numeric stable TAG, `GITHUB_REF_NAME="$TAG" python3 tools/release/release.py version` and an accurate stable tag message. Never reuse or move a published tag.
3. GitHub restricts v tags to admins. Both Android environments require owner review with admin bypass disabled. Check the exact workflow and main ancestry before approving. Reserve android-preview for the three suffixed tag patterns. Reserve android-release for numeric tags only (one to four major digits and one to three digits each for minor and patch). Require all [release gates](../../docs/quality/release-criteria.md) before approving stable. A preview is for parked tests only.
4. Gradle uses `-PparkedPreview=true` and optionally `-PpreviewAbi=x86_64`. Both builds must pass identity, compiled isolation, stripped ELF and ZIP alignment checks. An incompatible emulator dependency stops publication. Only the ARM64 APK belongs on a panel. The preview job signs on a separate VM, checks both signatures and publishes only two APKs and their SHA-256 files as a prerelease with Latest disabled.
5. After publication the job fetches both APKs and their checksum files anonymously. It verifies signatures, identity, native compatibility, exact sidecars, URLs, sizes and GitHub digests. Only the original v0.1.0-alpha.1 is allowed two assets. A separate job with Actions write permission and no checkout dispatches main.yml on main. On failure after publication retry the website with `gh workflow run main.yml --ref main`. Never rerun publication over an existing release.
6. The Android check on main independently verifies the newest public prerelease in version-code order. Vercel bundles the six public ARM64 fields into the site and function. The function also receives a separate emulator size and digest pin. It rejects either file being replaced, even with a matching checksum. Deployment checks the version again before upload and promotion. A missing, invalid or older release than the repository pin fails the build. Stable remains separately verified and takes priority.
7. For the separate static Pages preview reproduce the artifact with `python3 tools/release/preview.py metadata "$TAG" > /tmp/parked-preview.json` using Build Tools 35 on PATH. Run `python3 tools/release/preview.py site` and check that arm matches this JSON. Submit the arm object for src/parked-preview.json and the emulator object for web/site/preview-emulator.json together through review. Never redirect output over the tracked file. Check the anonymous download after deployment.
8. For withdrawal first restrict the affected GitHub release, set web/site/src/parked-preview.json to `{}` through reviewed main, rebuild both sites and purge caches. This disables preview selection. Do not delete tags or reissue the same version. Never downgrade a panel.

## Import and recover existing identities

Run on the trusted machine holding the original offline backup, outside the checkout, with shell tracing disabled. Use a private temporary directory and the backup's existing recovery procedure. Verify the restored files against independently retained public fingerprints. Never regenerate keys to recover from missing credentials. Use an authenticated owner GitHub CLI. Check tag policies, reviewer and environment before writing. Pause releases during import and verify secret names with `gh secret list --env "$channel" -R iWasifAli/VELOX`.

Set channel to android-preview or android-release and store to the corresponding local keystore path. Read the alias and passwords from protected files without trailing newlines. Use these Bash commands separately per environment.

```bash
set -euo pipefail
set +x
repo=iWasifAli/VELOX
case "$channel" in android-preview|android-release) ;; *) exit 1 ;; esac
# Compare the printed certificate digest with the offline record before importing.
keytool -exportcert -keystore "$store" -alias "$(cat alias)" -storepass:file store-password | sha256sum
```

For preview the expected certificate is `24e23208e9f7c9b35d10dcd3df7e4283fde369877d7fcf96173bb94e99a6eea0`. Reject it for stable. After checking, import only the selected channel.

```bash
put_secret() { gh secret set "$1" --env "$channel" -R "$repo"; }
base64 -w0 "$store" | put_secret ANDROID_KEYSTORE_B64
put_secret ANDROID_KEY_ALIAS < alias
put_secret ANDROID_STORE_PASSWORD < store-password
put_secret ANDROID_KEY_PASSWORD < key-password
if [[ "$channel" == android-release ]]; then
  openssl pkey -in update-private.pem -pubout | cmp - update-public.pem
  openssl rsa -pubin -in update-public.pem -noout
  base64 -w0 update-private.pem | put_secret UPDATE_PRIVATE_KEY_B64
  keytool -exportcert -keystore "$store" -alias "$(cat alias)" -storepass:file store-password |
    sha256sum | cut -d' ' -f1 | tr -d '\n' | gh variable set ANDROID_SIGNER_SHA256 -R "$repo"
  base64 -w0 update-public.pem | gh variable set UPDATE_PUBLIC_KEY_B64 -R "$repo"
  gh variable set ANDROID_PACKAGE_NAME --env android-release -R "$repo" -b work.velox.launcher
fi
```

Keep encrypted recovery copies offline and remove temporary cleartext securely. A suspected compromise requires stopping publication, revoking access and assessing installed clients before rotating credentials. A new certificate or update pin needs a tested migration from the old trust anchor. Never put private keys in Vercel, Gradle, workflow artifacts, logs or repository secrets.
