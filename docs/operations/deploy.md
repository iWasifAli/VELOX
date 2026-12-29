# Website operations

[Production](https://velox-sepia-pi.vercel.app/) serves both the [public site](../../web/site/README.md) and [passenger client](../../web/passenger/README.md). [Main checks](../../.github/workflows/main.yml) validate pushes to main, main pull requests and manual retries on main. Web runs specs, reader, tooling, development artwork, both web builds and Chromium including Pages. Android runs strict JVM tests, lint and unsigned compilation. Neither job receives deployment secrets. Android publication uses separate protected tag workflows.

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
