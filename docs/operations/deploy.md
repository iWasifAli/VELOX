# Website, API and preview delivery

[Production](https://velox-sepia-pi.vercel.app/) serves both the [public site](../../web/site/README.md) and [passenger client](../../web/passenger/README.md). [Main checks](../../.github/workflows/main.yml) validate pushes to main, main pull requests and manual retries on main. Web runs specs, reader, tooling, development artwork, both web builds and Chromium including Pages. Android runs strict JVM tests, lint and unsigned compilation. Neither job receives deployment secrets. Every push to main, including a documentation change, also starts the [preview workflow](../../.github/workflows/preview.yml). It waits for successful website and API runs at the same commit before signing. It publishes a test prerelease, downloads and verifies the six public assets, then dispatches main checks again to refresh the website. A manual website retry does not publish another APK. Stable Android releases require [separate protected tags](../../tools/release/README.md).

## Confirm the public download

After a website promotion, the [anonymous Chromium check](../../.github/workflows/verify-pages.yml) runs in a separate job with read-only repository access. A superseded deployment skips this check. The browser opens [Download](https://velox-sepia-pi.vercel.app/download) without cache-busting parameters and compares the response from `/api/stable` with the preview that the Android job verified. A valid stable response takes priority. The browser checks the displayed offer, follows the link and compares the filename, size and SHA-256 of the downloaded file. This check does not install it.

The check allows up to three minutes for old page metadata to expire. A failed download fails the job on the first attempt. A failure leaves the promoted site in place. Check the selected version, GitHub release availability, public function status and cache before retrying the website workflow on current main. For a bad release follow the [withdrawal steps](../../web/site/README.md#publish-a-stable-apk).

## First automatic preview rollout

On 30 December 2026, [PR 2](https://github.com/iWasifAli/VELOX/pull/2) delivered [`16e16cb`](https://github.com/iWasifAli/VELOX/commit/16e16cb74b5e1d55dae9b8c6a1c3ee25c3dd5190). The following evidence belongs to that revision. To check today's release, compare the [preview tag](https://velox-sepia-pi.vercel.app/api/preview) with the output of `python3 tools/release/preview.py site` and verify the [anonymous download](https://velox-sepia-pi.vercel.app/download).

| Stage | Verified result |
|---|---|
| [PR rehearsal](https://github.com/iWasifAli/VELOX/actions/runs/52725243703) | Strict Android builds and disposable signing passed without publishing. |
| [API deployment](https://github.com/iWasifAli/VELOX/actions/runs/52726506644) | [Health](https://velox-api-alpha.vercel.app/health) and [readiness](https://velox-api-alpha.vercel.app/ready) returned 200. Anonymous devices returned 401. Hosted passenger sessions returned 503 with invitations disabled. |
| [Website deployment](https://github.com/iWasifAli/VELOX/actions/runs/52726506583) | Web and Android checks passed and Vercel promoted the site. |
| [Preview publication](https://github.com/iWasifAli/VELOX/actions/runs/52726506613) | [v0.1.0-alpha.2](https://github.com/iWasifAli/VELOX/releases/tag/v0.1.0-alpha.2) shipped at 10:10:13 UTC as a prerelease. Both APKs, their checksums, `preview.json` and its detached signature passed anonymous verification. |
| [Website refresh](https://github.com/iWasifAli/VELOX/actions/runs/52728064912) | The [download API](https://velox-sepia-pi.vercel.app/api/stable) offered the preview. The browser download matched the signed ARM64 file. |

Both APKs used `work.velox.launcher.preview`, version code 2 and Android 10 minimum. The public APK certificate SHA-256 was `d9ec2228eb1c6c37f7958f333bd937321cb42c04842571f2d2ccf9f9f69e8092`.

| Artifact | Bytes | SHA-256 |
|---|---:|---|
| [ARM64 panel](https://github.com/iWasifAli/VELOX/releases/download/v0.1.0-alpha.2/velox-preview.apk) | 87,471,640 | `bfb635d93c65b886b19ee6ff2d346b9a28813dea4373e1726a3a16fff385bc36` |
| [x86_64 emulator](https://github.com/iWasifAli/VELOX/releases/download/v0.1.0-alpha.2/velox-preview-x86_64.apk) | 86,504,960 | `bdf359dd807d3631829f60eb5bf786f24d27ee1a0b83bd1d0883281a5e4fcff9` |

Live Chromium checks covered direct visits and reloads of the nine routes below at 390 × 844, 1024 × 600 and 1280 × 720. All 54 requests returned 200. Checks included camera restrictions and WebGL rendering. A JVM probe using the Kotlin client accepted the live signed notice, selected the correct asset for each simulated compatible older installation and reported alpha.2 current. The [original alpha.1 requires reinstallation](../../android/UPDATES.md). Physical installation, upgrade and data retention still need a [parked test](../quality/parked-evaluation.md).

Both preview signing environments passed setup. The encrypted backup was restored and both the APK and independent notice signing identities were checked. Keep the archive and unlock material in separate offline custody. Follow the [release runbook](../../tools/release/README.md#parked-evaluation) for recovery, interrupted drafts and withdrawal. Leave stable downloads disabled until separate stable credentials, artwork clearance and panel qualification are complete.

## Production configuration

Use the [velox project](https://vercel.com/iwasifalis-projects/velox) without a Git connection. Only Actions promotes main. The checked-in `git.deploymentEnabled` setting also disables automatic Git builds if the repository is reconnected. Confirm the project has no Git connection after any import. Use Vite, Node 24, root `web/site`, install `npm ci`, output `dist` and include files outside the root. From the monorepo root the sparse upload includes both web clients, `web/connect-policy.ts` and `assets/vehicles`. Keep the [build command, SPA rewrites and headers](../../web/site/vercel.json). Leave connected configuration unset until the API and identity service are verified. Never put private material in VITE variables. Keep stable distribution off pending [qualification](../quality/release-criteria.md).

Restrict GitHub environment **production** to the main branch. Load VERCEL_ORG_ID and VERCEL_PROJECT_ID as environment secrets from the verified project's accountId and id. The pinned authentication action exchanges GitHub OIDC for a short-lived VERCEL_TOKEN. Never store the CLI login or a permanent token in Actions. Only the production job has id-token write. The Vercel CLI policy **velox-main-production** permits deploy and promote for velox only. To reproduce after a migration, verify the team, project and repository ID first. Do not add overlapping policies.

```sh
vercel oidc-policies create --name velox-main-production --project velox \
  --issuer https://token.actions.githubusercontent.com --claim aud=https://github.com/iWasifAli \
  --claim repository=iWasifAli/VELOX --claim repository_id="$(gh api repos/iWasifAli/VELOX --jq .id)" \
  --claim ref=refs/heads/main --claim environment=production \
  --claim workflow_ref=iWasifAli/VELOX/.github/workflows/main.yml@refs/heads/main \
  --command deploy --command promote
```

## Verify and recover

Production waits for both checks, serializes builds, checks the current main SHA before upload and again before promotion, and builds without assigning domains. Missing IDs, denied exchanges, failed builds and failed promotions fail the job. For a superseded run check the newer main run. For an exchange failure compare the policy claims, audience, branch and environment. For a build failure inspect Vercel logs and check shared inputs, route patterns and both lockfiles. Retry with `gh workflow run main.yml --ref main`. Verify the promotion summary, production alias and direct visits plus reloads of /, /download, /garage, /scan, /login, /signup, /account, /passenger/ and /api/stable. Check camera policy only permits /scan, load a real GLB and compare the anonymous download with the approved digest.

For an incident, pause promotion by disabling the production OIDC policy or removing the project ID secret and cancel pending deploys. From a linked monorepo root confirm `vercel project inspect` identifies velox, inspect the last healthy production URL and run `vercel rollback <healthy-deployment-url> --yes`. Verify the alias and routes again. If there is no healthy predecessor fix forward. Correct or revert the source, restore access and retry current main. Never restore withdrawn download offers. See [service limits](service-operations.md) for separate backend operations.

## Rust API

[API CI](../../.github/workflows/backend.yml) runs formatting, locked Clippy and SQLx tests against temporary PostgreSQL 16 on PRs and main. The production job deploys only current main to [velox-api](https://vercel.com/iwasifalis-projects/velox-api), a separate Axum project rooted at `backend` with system variables enabled and Git deployment disabled. The Rust builder expects the binary name `main`. Use the same main-only setup above with environment `api-production`, that project's VERCEL_ORG_ID and VERCEL_PROJECT_ID environment secrets, policy name `velox-api-production`, the API project and workflow_ref ending in `backend.yml@refs/heads/main`. Never reuse the website project ID.

The environment variable API_ORIGIN is `https://velox-api-alpha.vercel.app`. API_MODE is the expected state. Before promotion the Rust build hook checks mode and runs the release binary against its configured router. Connected mode must pass a database probe. After promotion the job probes the public alias. A mismatch fails the job after the alias has moved. Inspect the deployment and use the rollback procedure above from the API project if needed. Retry with `gh workflow run backend.yml --ref main`.

1. During provisioning set Vercel production VELOX_MAINTENANCE=1 and GitHub API_MODE=maintenance. [Liveness](https://velox-api-alpha.vercel.app/health) then reports maintenance. Readiness and all user routes return 503. This mode does not use a database.
2. Follow the setup in `backend/README.md` on the dedicated Supabase project. Apply migrations, least-privilege grants and cleanup. Set DATABASE_URL for velox_api, SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY and SITE_ORIGIN in API production only. Verify TLS, identity delivery, abuse limits, deletion jobs, same-site secure cookies and gateway path redaction on synthetic traffic before enabling real invitations. Separate vercel.app hosts do not establish same-site cookie behavior.
3. For cutover set VELOX_MAINTENANCE=0, set API_MODE=connected and redeploy. Require /health status ok and /ready status ready. Readiness checks PostgreSQL connectivity, runtime role and device-table access. Test identity and browser flows separately before configuring clients. Re-enable maintenance and redeploy to close access during an incident. Deployment never runs production migrations.

The dedicated Supabase project runs PostgreSQL in Mumbai. The private velox schema uses the six checked-in migrations and their SHA-384 SQLx history. The migration table denies browser access. Three PL/pgSQL functions also pin their search path to empty (revoke_staff_sessions, change_storage, record_publication). Keep this setting during restore. The velox-expiry pg_cron job runs `backend/maintenance/cleanup.sql` every three minutes. Check cron.job_run_details after recovery. The job does not erase Auth accounts.

Use the project's Supavisor session connection, including its project-qualified runtime username. Set PGSSLROOTCERT to the official Supabase CA certificate in PEM format. Keep full hostname verification and the five service settings confined to the backend project. Verify /ready and the 401 from an anonymous GET /v1/devices. The app returns 503 on hosted pairing and passenger routes unless VELOX_INVITATIONS is explicitly set to enabled. Leave this unset until gateway log redaction and secure same-site cookies pass. Keep public clients offline until email OTP delivery, deletion processing, consent and recovery have been tested. Never test with personal invitations or real driver data.
