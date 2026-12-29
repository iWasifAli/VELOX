# Repository and delivery sequence

## Monorepo ownership

The tree describes the target boundaries. Some directories belong to future application work. Keep implementation plans scoped by [feature](../product/requirements.md) and preserve shared interfaces when splitting build work.

```text
android/
  app/
  core/
    common/  designsystem/  database/  network/  security/
    permissions/  safety/  hardware/  rendering/  synchronization/
  feature/
    dashboard/  launcher/  themes/  garage/  navigation/  media/
    audio/  bluetooth/  assistant/  scenes/  trips/  profiles/
    passenger/  settings/  updates/
  benchmark/
backend/
  api/  authentication/  accounts/  devices/  profiles/
  synchronization/  passenger/  administration/  quotas/
  updates/  regional-data/  audit/  shared/
web/
  site/  passenger/  admin/  shared/
assets/
  vehicles/  materials/  environments/  icons/  themes/
contracts/
  openapi/  events/
infrastructure/  map-pipeline/  tools/  tests/
docs/
  product/  design/  architecture/  security/  operations/  quality/
specs/  .specify/  .agents/  .github/workflows/
```

The application shell owns composition. Feature modules own screens, business decisions, isolated tests and dependency interfaces. Core modules own the shared safety rules, type contracts and platform adapters. REST schemas and scoped events cross language boundaries. Avoid importing Android modules into Rust or sharing unvalidated database rows directly with web clients.

## Private implementation sequence

| Phase | Work | Evidence before completion |
|---|---|---|
| 1 | Consolidate functional and non-functional requirements, architecture decisions and the website entry points. | Spec Kit checks, a readable linked edition and responsive website checks. Use honest unavailable states until the necessary services are deployed. |
| 2 | Establish monorepo build targets, CI jobs, reproducible environments and contracts. | Build each target from a fresh checkout and verify request, response and event compatibility. |
| 3 | Build Android Home, capability discovery, secure local state and the safety dispatcher. | Run without network or account. Check startup, access without GPS and camera takeover on real hardware. |
| 4 | Implement themes, vehicle assets and adaptive 3D. | Check all six designs with a live car on the minimum panel, including low-memory and hot conditions. |
| 5 | Add media, tuning, Bluetooth, call handling and factory adapters. | Exercise single and split phone roles, USB removal and interruptions. |
| 6 | Build regional generation, on-panel navigation and trip records. | Search, route, reroute and speak guidance offline. Recover from failed region updates. |
| 7 | Add local voice, AI providers and scene suggestions. | Demonstrate local commands, partial success, strict authorization, cancellation and provider failures. |
| 8 | Deploy Rust services in an isolated test environment, connect verified authentication, synchronization and site pairing. | Test account restoration, revocation and deletion, service outages and data isolation. |
| 9 | Complete the passenger, administration and public web flows. | Confirm browser-specific admission, queue deduplication, usage limits and administrative audit boundaries. |
| 10 | Connect the signed stable feed, restart approval and separate managed updates. | Validate the real distribution channel, interruption recovery, migration safety and Android-required approvals. |
| 11 | Qualify panels, failure cases, regional rights, cost, privacy and recovery. | Run all independent scenarios plus [cross-feature journeys](../product/user-journeys.md). Report uncovered configurations. |
| 12 | Complete private acceptance and publish the full release. | Verify [release gates](../quality/release-criteria.md), eligibility, artifacts, attribution, compatibility and support readiness. |

## Update integration

After private acceptance, pushing a new stable `vMAJOR.MINOR.PATCH` tag starts [GitHub release checks](../operations/testing-and-delivery.md). Only a complete verified release reaches the public stable feed. Every compatible eligible panel with the update client can discover it without registering a device, authenticating or using the Rust API. Online panels discover changes on their next successful check. Offline panels catch up when connectivity returns.

Keep the signed first-install offer separate from a panel's update eligibility. Publish a stable first-install offer only after general clearance. Keep test builds private. Start update checks on reconnect, application start, bounded WorkManager scheduling and a manual Settings action. Download on any connection by default with an unmetered option. Resume matching partial bytes, then check the manifest, digest, package identity, signer, version increase, upgrade compatibility and hardware.

Revalidate the signed offer, eligibility and restart approval immediately before handing off to Android. Defer during navigation, a call, loss of foreground access or a factory takeover. Use PackageInstaller with appropriate source authorization. Android 9–11 generally requires a system approval. On Android 12+ request unattended installation only when the panel, permissions, target SDK and installer policy allow it. Handle any pending user action from the foreground. Review [Android's installer conditions](https://github.com/aosp-mirror/platform_frameworks_base/blob/main/core/java/android/content/pm/PackageInstaller.java) against each tested OS.

Confirm the installed version after restart, run recoverable versioned data migrations and preserve pending edits and map editions. For a defective stable release, publish a corrected higher build through the same verification path. Stable tags always offer 100% coverage of the eligible audience. Use the separate managed API for private cohorts, staged percentages, pauses and resumption. The [update specification](../../specs/016-application-updates/spec.md) governs progress, recovery and administrative controls.

## Assurance

Use JUnit, MockK, coroutine tests, Compose UI Test, Espresso, Macrobenchmark, Baseline Profiles and Perfetto for Android. Use Rust tests, property tests, SQLx integration tests and generated API contract comparisons for services. Use Vitest, Playwright and k6 for web behavior and representative load. Validate models through the Khronos toolchain and device rendering tests. GitHub Actions, Dependabot and Cargo Audit support repeatable verification and dependency checks. Keep production secrets, private signing keys and personal test data outside the repository.

See [testing and delivery](../operations/testing-and-delivery.md) for the detailed verification gates and [service operations](../operations/service-operations.md) for cost and restore drills.
