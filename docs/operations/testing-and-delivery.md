# Verification and versioned delivery

The pipeline below is the required release process. A documented stage does not establish that the corresponding runner, account, package or service exists. Retain results for the exact build under the [release record](../quality/release-criteria.md).

## Test ownership

| Layer | Tools | Required checks |
|---|---|---|
| Android core | JUnit, MockK, coroutine test utilities | Command authorization, timed expiry, lost permissions, quotas, real and missing vehicle data, interrupted migrations |
| Android UI | Compose UI Test, Espresso | One-touch essentials, large text, navigation during calls, role switches, installation approval and refusal |
| Performance | Macrobenchmark, Perfetto, Baseline Profiles | Cold and warm starts, input latency, separate map and car frames, memory and thermal endurance |
| 3D assets | Khronos glTF Validator and target viewer | Rights, geometry, part selection, compression, full and reduced detail, rejected imports and recovery |
| Navigation | Fixed regional fixtures and recorded synthetic traces | Offline search, routing, missed turns, changing coverage, no stale data, interrupted region swap |
| Rust and database | Cargo tests, SQLx integration tests, property tests | Type and query validation, transactional limits, ownership policies, conflicts, idempotency, migrations and rollback safety |
| API and events | OpenAPI 3.1 validation, generated Kotlin and TypeScript clients, event fixtures | Compatible schemas, authenticated and denied operations, version skew, duplicate and reordered events |
| Web | Vitest and Playwright | Public, passenger and admin paths, keyboard and screen sizes, camera lifecycle, unavailable services, invalid codes and safe retries |
| Load | k6 with synthetic clients | 25 and 50 panels, separate cold and warm samples, concurrent quota exhaustion and subscriber recovery |
| Supply chain | Dependabot, Cargo Audit and dependency scanning | Review advisories, transitive licenses, locked inputs, secret exposure and release provenance |
| Physical panel | Safe stationary rig | Camera and warning baseline, wheel controls, phone roles, firmware restrictions, installer and real resource costs |

## Continuous integration

1. In GitHub Actions, check out an identified revision with locked toolchains and dependencies. Run the Spec Kit document and link checks, then build and test affected applications and validate dependency boundaries. Keep untrusted changes away from production credentials and signing jobs.
2. Validate service contracts against both web clients, the public site and supported installed panels. Run database migrations against a fresh database and each supported previous version with synthetic data. Exercise interruption and recovery before promoting a schema.
3. Deploy isolated previews using test accounts. Label the public test APK for parked evaluation only. Exercise direct navigation and refresh for `/`, `/garage`, `/download`, `/login`, `/signup`, `/scan` and `/account`. Run browser fixtures for complete, invalid and missing services. Report live verification separately from fixtures.
4. Build release candidates with recorded dependencies, artifact hashes, rights records, test reports and matching release notes. Keep map generation and large asset builds outside Vercel request handlers. Execute the physical matrix and complete private acceptance before publication.
5. Separate signing and publishing authority from routine builds. Verify each signed APK against the trusted application and signing identity. Publish immutable artifacts and a verified release notice. Check the public files from a signed-out client immediately after promotion.

## Stable GitHub releases

The `.github/workflows/release.yml` workflow starts on a newly pushed stable `vMAJOR.MINOR.PATCH` tag. Reserve those tags for accepted revisions. Protect tag creation, the default branch and the `android-release` environment before enabling production credentials. Ordinary branch pushes and preview tags cannot publish a stable release.

1. **Validate the version.** Derive the Android version name from the tag without the leading v. The version code is `major × 1,000,000 + minor × 1,000 + patch`. Minor and patch must each be 0–999. Require a code from 1 through 2,100,000,000 and a strict increase over previous stable releases. For example, `v1.2.3` produces `1.2.3` and `1002003`.
2. **Build without production credentials.** Run the release utility tests and the Android release unit tests, lint and unsigned APK build with the derived version. Missing app sources, wrapper, build output or failing tests must stop publication.
3. **Verify and sign.** In the protected environment confirm a public repository, an unchanged tag and a commit on the default branch's history. Check alignment, package name, supported Android version, build version and production flags. Sign and verify the APK against its pinned certificate. Use a separate signing key for the update notice.
4. **Publish one complete release.** Upload `velox.apk`, `update.json` and `update.json.sig` to a draft. Serialize promotion and recheck version order and tag identity before marking it latest. Never reuse a published version. Investigate a failed draft before retrying. Verify the public [stable feed](../architecture/contracts.md) with an independent client.

Every eligible compatible installation can discover the release at its next successful check. Stable tags always target **100%**. This is an offer to installed clients. Publication cannot wake a disconnected panel, override transfer preferences or bypass Android. A working Android project and installed update client, signing keys, configured GitHub protections and a public release are still required for end-to-end delivery.

## APK delivery and corrective releases

Visitors can download the [signed parked preview](../../tools/release/README.md#parked-evaluation) without login. The [website](../../specs/017-public-website/spec.md) gives a verified stable APK priority only after general release approval. Keep the first-install offer independent of private and percentage-based [update](../../specs/016-application-updates/spec.md) cohorts. With build-time release configuration, withdrawing an offer requires removing the public metadata, rebuilding, invalidating stale cached responses and withdrawing access to a paused artifact. Verify from a fresh browser. A previously downloaded file cannot be recalled.

Check for updates on startup, reconnection, explicit request and Android-permitted periodic work. Download eligible builds on any connection by default. Respect automatic-update opt-out and the unmetered-only choice. Exercise partial transfers, insufficient storage, pause, resume and retry. Keep driving tasks off the download and verification path.

Before submission, verify notice authenticity, checksum, signer, package, monotonic version, compatibility, supported migration path and current rollout status. Require foreground access, approval to restart, no active guidance or call and no factory takeover. If policy cannot be rechecked, defer. Android 9–11 generally requires approval. On Android 12+ request unattended installation only when authorized by Android and device policy. If Android requires action, surface its prompt from the foreground. Never require a manual APK search for an ordinary update.

Test interruption before and after Android takes ownership. Verify the actual installed version, preserved driver data and locally stored maps at next launch. Prevent queued private commands from replaying. Keep private content locked.

For a separate managed channel using the planned `/v1/releases` API, advance a cohort from **5% to 25%, 50% and 100%** only after reviewing test results, voluntary redacted exports, synthetic health checks, supported hardware coverage and costs. No automatic client reporting. Record operator, release, stage, reason, time and affected scope. Pause managed delivery on safety regression, privacy exposure, signing mismatch, failed upgrade, data loss or unexplained failure of a core requirement. Revalidate staged devices before submission. A managed pause cannot recall an already published GitHub release. Correct a defective stable version with a higher signed version, recheck public download metadata and verify affected installations can upgrade. Preserve a tested, compatible web and backend deployment for rollback.
