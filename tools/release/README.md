# VELOX stable Android releases

A push creating a tag such as `v1.2.3` runs `.github/workflows/release.yml`. A successful run publishes a signed APK and an independently signed update notice. All compatible panels with a working update client can discover that notice on their next check. A tag cannot contact installed panels directly.

**Readiness** The [Android client](../../android/README.md) requires two public verification pins. The signing identities, protected environment and public distribution repository must be configured before shipping. The release gate checks Spec Kit integrity, complete generic vehicle coverage and approval of every included dedicated study. Run `python3 tools/check_art.py --list` to see outstanding reviews. The workflow fails without the build or required configuration. Keep development builds private. The separately approved [parked evaluation](#parked-evaluation) has its own package and distribution path.

## Configure once

1. Keep the workflow and `tools/release/` together. Protect the default branch, workflow files, release scripts and creation of `v*` tags. Restrict changes and deletion of published tags. Allow releases only from reviewed commits on the default branch. Reserve stable GitHub Releases and the Latest pointer for this feed.
2. Configure the **android-release** GitHub environment for release tags only. Restrict release access to trusted maintainers. Use required reviewers when appropriate. Set signing secrets only on this environment. The unsigned build runs on a different VM without these credentials.
3. Use the checked-in Gradle wrapper in `android/` with Java 17. The build consumes `-PversionName` and `-PversionCode`, runs release unit tests and lint, then assembles one aligned, non-debuggable universal APK at `android/app/build/outputs/apk/release/app-release-unsigned.apk` supporting Android 9 (API 28). The workflow uses Android build tools 35.0.0 for inspection and signing.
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

The unsigned job uses Android NDK 27.0.12077973 for native symbol stripping. On Linux, install GNU binutils and run `python3 tools/release/native.py path/to/app-release-unsigned.apk` to verify the universal APK. It must contain exactly the eight [required native libraries](native.py) for each of `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. The verifier checks each shared object for ZIP compression, the correct ELF machine and class, little-endian byte order, stripped debug information and load segment alignment of at least 16 KiB on 64-bit targets and 4 KiB on 32-bit targets. The ARMv7 check rejects the hard-float calling convention, even for libraries filed under `armeabi-v7a`. Android uses the base calling convention for this ABI. ARM floating-point instructions are supported. The updater also checks the ELF flags on installed and incoming packages. Run a real install and exercise native features on each target firmware.

The release job separately checks ZIP alignment and confirms that Android can extract the compressed libraries at installation. Leave `android:extractNativeLibs` unset or set it to `true`. These checks run before the job accesses signing credentials. Android build tools 35.0.0 provide `dexdump` to inspect all compiled DEX files. The release check requires exactly one public final `BuildConfig` in the application package, with the three public static final string values for the repository, signer and manifest key. Other classes containing these strings cannot satisfy that check. This verifies packaged configuration and does not establish that every code path uses those values.

## Publish and recover

Use new stable tags in strictly increasing order. Push one release at a time. The tag `v1.2.3` produces version name `1.2.3` and code `1002003`. The formula is `major × 1000000 + minor × 1000 + patch`. Minor and patch range from 0 through 999. The code must be 1 through 2100000000. Leading zeros, suffixes and build metadata are invalid.

The protected job checks public visibility, tag identity, branch ancestry and previous stable versions. It checks package identity, native libraries, ZIP alignment and the expected updater values on the app’s generated `BuildConfig` class before accessing signing secrets, pins the keystore certificate, signs via `apksigner` and verifies the signed package again. OpenSSL signs and verifies the exact manifest bytes. The workflow reserves an unused tag in the release list, uploads all three files by repository and draft ID, then checks the tag, ordering, asset names, sizes, upload state and SHA-256 digests before marking that same release Latest. A conflicting draft or prerelease stops publication. Inspect and resolve the existing release before retrying.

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

On Linux with the [Android build prerequisites](../../android/README.md), set `ANDROID_HOME` and add `$ANDROID_HOME/build-tools/35.0.0` and the JDK to `PATH`. Run `python3 tools/release/smoke.py` from the repository root. The script copies build inputs to a temporary directory and generates two disposable keys. It runs release unit tests, builds a universal APK with the public pins, checks the compiled settings, signs the APK and verifies the package, certificate, alignment, manifest signature and digest. It deletes the temporary directory at exit. Initial Gradle downloads may require internet access. It never creates a GitHub release. This rehearsal cannot establish production identity, approval, delivery or installation on hardware.

## Parked evaluation

Only test distribution is authorized. Keep the vehicle parked. The owner authorized a new preview identity and automatic publication on each successful main push. Preserve the original alpha.1 release. It has a different signer and no updater. Before removing an old installation, save any data you need. Uninstalling clears local profiles and settings. New installations keep the package work.velox.launcher.preview and cannot claim Home or install stable builds.

1. Only admins can update main. Review the exact commit and record both independent passes. The [preview workflow](../../.github/workflows/preview.yml) waits for the preceding main push and any still-running ancestors before selecting a version. This keeps consecutive releases in source order even when GitHub starts jobs out of order. If a run is missing, restore the workflow and inspect push history before retrying. Rerun timed-out jobs after the backlog clears. A PR or `gh workflow run preview.yml --ref main` exercises both APKs and disposable signing without reserving a version or publishing.
2. CI selects the next preview using `python3 tools/release/preview.py next`. Use alpha, beta or rc and sequence 1–99. Code is `(stableCode - 1000) × 300 + stage × 100 + sequence` with stages 0, 1 and 2. After 99 advance to the next stage, then to the next patch after rc. The Android ceiling still applies. Stage names confer no production qualification.
3. Build with strict verification, Java 17, SDK 35, NDK 27.0.12077973 and `-PparkedPreview=true`. Use `velox-preview.apk` on panels. The verifier expects ARM64 only for 0.1.0-alpha.1 through alpha.5 and the same four ABIs as stable from alpha.6 onward. The existing `arm` metadata field continues to identify this primary APK. Use `-PpreviewAbi=x86_64` for the separate emulator-only `velox-preview-x86_64.apk`. Both builds must pass identity, compiled pin, ELF and ZIP checks. The automatic release waits for successful main.yml and backend.yml push runs at that SHA. The website continues serving the prior verified release during signing.
4. Only the separate signing job enters **android-preview-main**. Restrict that environment to branch main, disable admin bypass and retain the admin-only main update rule. Allow creation of preview tags by the workflow token and forbid tag updates and deletion. Keep stable tags admin-only. Never put these keys in the PR, build, website or API environments. The manual tag fallback uses **android-preview** with owner approval. Both preview environments hold the same preview identities. Coordinate any manual tag with the release owner and wait for automatic publication to finish first.
5. The job checks the previous release's ancestry and verifies all six files of the latest published preview. It signs both APKs, signs preview.json separately and runs the [2 GB lab](../lab/README.md). Both API 29 and 35 must install and launch the signed primary APK and separately upgrade the previous preview on its own channel before automatic tag reservation or publication. Each upgrade must open in Guest mode with the default dock, then restore a synthetic driver’s theme, lighting and mirrored dock after explicit selection. Repeat both checks after stopping and restarting the preview process. The job then reserves the exact tag at the triggering commit, verifies the draft and publishes a prerelease with Latest disabled. Only alpha.1 has two assets. Later versions have two APKs, two exact checksum files, preview.json and preview.json.sig. Never publish a production update.json here.
6. After publication CI re-downloads all files anonymously, checks the published metadata via gh and dispatches main.yml. Website CI independently verifies the same files before deploying. The production site checks all six GitHub digests at runtime. A stable offer has priority for the website. The [preview discovery route](../../web/site/api/preview.ts) returns only a validated preview tag for installed previews. Recheck this route, both APKs and the download page. The static Pages copy needs a reviewed pin change from the arm and emulator objects returned by `python3 tools/release/preview.py site` in web/site/src/parked-preview.json and web/site/preview-emulator.json respectively.
7. If a check fails before tag reservation or publication, fix that check and rerun it first. Use `gh run rerun RUN_ID --failed` for transient failures. A reserved tag can only be reused at its original commit before a release exists. If an interrupted draft exists, pause preview.yml, inspect its SHA and verify every asset before owner-led recovery. Never overwrite a draft or move a tag. If already published, retry the site with `gh workflow run main.yml --ref main`. Publish fixes at a higher version.
8. For withdrawal disable preview.yml first, restrict the affected GitHub release, set web/site/src/parked-preview.json to `{}` through reviewed main, rebuild both sites and purge caches. Reconcile reserved tags and ensure the next version exceeds every installed code before resuming. Never downgrade a panel.

## Import and recover existing identities

Run on the trusted machine holding the original offline backup, outside the checkout, with shell tracing disabled. Use a private temporary directory and the backup's existing recovery procedure. Verify the restored files against independently retained public fingerprints. Never regenerate keys to recover from missing credentials. Use an authenticated owner GitHub CLI. Check tag policies, reviewer and environment before writing. Pause releases during import and verify secret names with `gh secret list --env "$channel" -R iWasifAli/VELOX`.

Set channel to android-preview-main, android-preview or android-release and store to the corresponding local keystore path. Read the alias and passwords from protected files without trailing newlines. Use these Bash commands separately per environment.

```bash
set -euo pipefail
set +x
repo=iWasifAli/VELOX
case "$channel" in android-preview-main|android-preview|android-release) ;; *) exit 1 ;; esac
# Compare the printed certificate digest with the offline record before importing.
keytool -exportcert -keystore "$store" -alias "$(cat alias)" -storepass:file store-password | sha256sum
```

From alpha.2 the preview fingerprint is `d9ec2228eb1c6c37f7958f333bd937321cb42c04842571f2d2ccf9f9f69e8092`. Reject this and the former alpha.1 signer for stable. Keep the AES256 OpenPGP archive and its unlock file in separate owner-controlled offline locations. Recover with `gpg --decrypt preview.tar.gpg | tar -xf -` inside private temporary storage, entering the passphrase through the local prompt. Verify preview.jks and compare the public key derived from preview-update.pem with android/app/preview-public.b64 in a trusted checkout. Set checkout to that checkout's absolute path. Stop on any mismatch. Import only the selected channel.

```bash
if [[ "$channel" = android-preview* ]]; then
  openssl pkey -in preview-update.pem -pubout | base64 -w0 | cmp - <(tr -d '\n' < "$checkout/android/app/preview-public.b64")
fi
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
else
  base64 -w0 preview-update.pem | put_secret PREVIEW_UPDATE_PRIVATE_KEY_B64
fi
```

Keep encrypted recovery copies offline and remove temporary cleartext securely. A suspected compromise requires stopping publication, revoking access and assessing installed clients before rotating credentials. A new certificate or update pin needs a tested migration from the old trust anchor. Never put private keys in Vercel, Gradle, workflow artifacts, logs or repository secrets.
