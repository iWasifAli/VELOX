# Main checks and website deployment

[The main workflow](../../.github/workflows/main.yml) runs on pushes to `main` and manual runs on that branch. It checks the specifications and development artwork, runs the public and passenger web tests and builds, exercises Chromium journeys, and runs Android JVM tests, lint and an unsigned build. A failure blocks deployment. Missing Vercel secrets leave the checks active and write a deployment skip to the run summary.

## Connect one Vercel project

1. Create or select the production website project. Set **Root Directory** to `web/site`, enable **Include source files outside of the Root Directory in the Build Step**, select Vite and Node.js 24, use `npm ci` for installation and `dist` for output. Keep the [repository build command, headers and rewrites](../../web/site/vercel.json). The CLI uploads from the repository root so the build can read `assets/vehicles`, `web/connect-policy.ts` and `web/passenger`. The passenger app ships at `/passenger/` on the same host.
2. Set production configuration in Vercel using the [website guide](../../web/site/README.md) and [passenger guide](../../web/passenger/README.md). Keep private credentials out of `VITE_*`. Confirm the public site origin is allowed by the API and authentication provider. Disable any separate automatic Git production deployment for this project so it cannot bypass the checks or use a second build.
3. In GitHub **Settings → Environments**, restrict the `production` environment to `main`. Add the three Actions secrets below. Keep branch protection and reviews enabled for changes to the workflow and build inputs.

| Secret | Value |
| --- | --- |
| `VERCEL_ORG_ID` | ID of the Vercel account or team that owns the project |
| `VERCEL_PROJECT_ID` | ID of the existing production website project |
| `VERCEL_TOKEN` | Expiring Vercel access token limited to the owning account or team |

The same secret names can be set at repository level. Prefer environment secrets to restrict where they can be read. Rotate the token before expiry. The deployment job installs Vercel CLI 69.10.0 separately from the source tree. It serializes production deploys and checks the current `main` SHA immediately before upload. A superseded run records a skip. The build runs remotely with Vercel's production settings.

## Verify and recover

Use **Actions → VELOX main checks and website → Run workflow** on `main` for a retry. A configured retry can redeploy the current site. Check the deployment step and Vercel production status. Verify direct loads and refreshes of `/`, `/download`, `/garage`, `/scan`, `/login`, `/signup`, `/account` and `/passenger/`. Check camera denial and expired links. Confirm the signed release status on the download page. Review [service limits](service-operations.md) before opening access.

If a deployment is unhealthy, restore the last known good production deployment in Vercel, then revert or correct the change on `main`. Check any pending workflow before restoring. Remove the deployment token to pause future automatic publication.

This workflow covers the public site and passenger UI. The backend, database and staff console have separate operations. Android signing and panel update publication stay in the [stable tag workflow](../../.github/workflows/release.yml) for [versioned releases](../../tools/release/README.md). Main pushes never publish an APK or an update manifest.
