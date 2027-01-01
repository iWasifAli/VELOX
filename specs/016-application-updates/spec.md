# Feature Specification — Automatic application updates and versioned releases

**Feature directory** `specs/016-application-updates`\
**Created** 2026-12-29\
**Status** Draft\
**Input** Each approved stable version is offered to every compatible panel. After the first signed installation, drivers receive eligible app updates through Settings. The panel checks and downloads automatically when internet returns. Installation waits for a safe opportunity and honors Android policy.

## User Scenarios & Testing

### User Story 1 - Receive the next update automatically (Priority: P1)

A driver leaves an underground garage and reconnects to a mobile hotspot. VELOX quietly prepares an eligible release while the driver follows directions.

**Why this priority** The driver should never have to find another APK in a browser or file manager to perform an ordinary update.

**Independent Test** Start with a signed-out panel on an older release. Connect, interrupt the transfer, reconnect and inspect Settings. Repeat with unmetered-only downloads and with automatic updates disabled.

**Acceptance Scenarios**

1. **Given** the panel is offline, **When** VELOX starts, **Then** Home responds normally and the previous installed version remains usable.
2. **Given** a compatible release offered to this panel, **When** internet returns on a metered connection with default settings, **Then** VELOX checks eligibility and automatically downloads the update without an account or driving prompt.
3. **Given** an interrupted download, **When** the same eligible release becomes reachable again, **Then** VELOX resumes valid partial content or safely restarts the transfer if resumption is unavailable.
4. **Given** unmetered-only downloading, **When** a hotspot is reported as metered, **Then** Settings shows the update as available and explains why transfer is waiting.
5. **Given** automatic updates are disabled, **When** the driver opens Settings, **Then** manual check, download and installation remain available subject to the same safeguards.

### User Story 2 - Finish installation safely (Priority: P1)

After finishing a trip the driver approves restarting VELOX. Android can install the verified update without a second prompt where permitted or request system approval.

**Why this priority** Restarting the launcher must never interrupt an active driving task or conceal a factory warning.

**Independent Test** Stage a valid release on a test rig. Deny GPS and simulate changing speed. Separately trigger a call, guidance, focus loss and camera takeover. Test both unattended and system-confirmed installation on eligible hardware.

**Acceptance Scenarios**

1. **Given** active guidance, a call, loss of focus or a factory takeover, **When** the update becomes ready, **Then** installation and any permission or confirmation prompts wait.
2. **Given** an idle panel with restart approval and Android authorization for unattended installation, **When** eligibility and package checks still pass, **Then** VELOX initiates the update and restores the driver's settings and safe state after restart.
3. **Given** Android requires installer permission or user approval, **When** VELOX has foreground focus, **Then** the driver can open the required system step from Settings without locating an APK.
4. **Given** approval is refused or an interruption occurs before submission, **When** VELOX checks the current state, **Then** the old version remains usable and the update waits for another safe attempt.
5. **Given** a wrong signer, different app, altered file, older build or incompatible panel, **When** verification runs, **Then** VELOX rejects the update and offers a safe recovery path.

### User Story 3 - Publish a version to every eligible panel (Priority: P1)

A maintainer pushes a new stable version after private acceptance. The release process checks the build and publishes a signed package and signed update notice for the entire eligible audience. A driver who was offline discovers it on reconnection.

**Why this priority** A maintainer should be able to reach every compatible installation with one release. Drivers can keep their existing accounts, settings and local data.

**Independent Test** In an isolated repository, publish a newer stable version. Try a branch push, preview version, repeated version, lower version, missing signing material and failed check. Compare connected, offline and incompatible test panels. Separately test an explicitly managed rollout and a corrected build.

**Acceptance Scenarios**

1. **Given** a new stable version tag, **When** an authorized maintainer pushes it, **Then** release checks start automatically and publication requires their success and the configured signing credentials.
2. **Given** successful verification, **When** the signed package and matching signed notice are published, **Then** every eligible compatible panel can discover the release at its next successful check without joining a cohort.
3. **Given** an offline panel, **When** it reconnects after several releases, **Then** it checks for the latest compatible upgrade and preserves the current version if there is no safe upgrade path.
4. **Given** an ordinary branch push, preview tag, repeated or decreasing version, failed check or missing signing credential, **When** the release process evaluates it, **Then** it cannot replace the current stable offer.
5. **Given** a separate managed channel, **When** two panels on opposite sides of the rollout threshold recheck without a policy change, **Then** only the included compatible panel receives that channel's offer.
6. **Given** a managed update downloaded but not submitted, **When** the administrator pauses it, **Then** the next eligibility check prevents submission even if the package was already verified.
7. **Given** an affected installed version, **When** a corrected signed release with a higher version becomes eligible, **Then** affected panels can update in place without erasing local data.
8. **Given** an unauthorized account, **When** it attempts to alter release policy or publish a version, **Then** the change is refused and the current distribution remains intact.

### Edge Cases

- A partial publication, unavailable notice or mismatched package must never trigger installation. Recheck the current offer before submitting an already downloaded build.
- An unreachable release service, stale policy or storage shortage leaves the installed app operational. Distinguish “unable to check” from “up to date.”
- A failed transfer or verification cannot replace an installed build. After an interrupted system installation, check the actual installed version before offering recovery.
- Once Android controls an installation, VELOX cannot promise cancellation. Recheck all safety and eligibility conditions immediately before submission and never cover a factory takeover.
- First launch after an upgrade must preserve compatible settings, offline regions, pending sync and trip records. Do not replay pending commands or restore private data before authorization.

## Requirements

### Functional Requirements

- **FR-001** VELOX MUST offer account-independent checks at startup, on reconnection, periodically when permitted and on demand, without delaying the cockpit.
- **FR-002** Settings MUST show installed version, latest eligible version, release notes, progress, last check result, waiting reason, retry, pause and resume. Enable automatic updates on any connection by default and offer an unmetered-only preference.
- **FR-003** VELOX MUST verify the release notice, file integrity, application identity, trusted signing identity, increasing build version, supported upgrade path and hardware compatibility. Reject failures before submission. Inspect packaged native dependencies for each supported ABI before signing. Keep universal and emulator-only installations on their matching update paths.
- **FR-004** Immediately before installation, VELOX MUST recheck rollout eligibility, foreground access and approval to restart. Defer during navigation, a call or a factory takeover. Neither speed nor access to location determines eligibility.
- **FR-005** Use unattended updating only with Android authorization. If user action is required, VELOX MUST offer the system permission or approval step from the foreground. Respect a denial and preserve retry access.
- **FR-006** Preserve the working version on download or verification failure. Confirm installation using the actual installed version. Preserve user data through supported upgrades and recover safely from interrupted data upgrades.
- **FR-007** Authorized release administrators MUST manage private testing, stable publication, minimum supported versions, panel compatibility and corrective releases. Keep percentage rollout, pause and resumption controls on a separate managed channel. Record each change and review the affected scope.
- **FR-008** Distribution MUST keep private or paused packages out of public download offers. Restrict stable first installs to releases explicitly cleared for general distribution. The owner may separately authorize a signed public prerelease for parked evaluation. It must have a distinct app ID and signer, carry a parked-only warning and stay outside Latest, the stable update channel and the Android Home role. Always preserve local driving access when an update service is unavailable.
- **FR-009** Each push of a new stable version tag MUST automatically start release checks. Publish the signed APK and matching signed update notice only after verification, with increasing versions and access for 100% of eligible compatible installations. Never force installation or require a signed-in driver.

### Key Entities

- A **release** identifies the application, signed build, supported upgrade routes, compatibility, verification information and release notes.
- A **rollout** sets the audience, stage, channel and paused state. A stable version reaches the entire eligible audience. An operator may separately choose a managed channel for a limited audience.
- An **update attempt** tracks the selected build, transfer, verification, eligibility, approval and installed result.

## Success Criteria

### Measurable Outcomes

- **SC-001** Every valid upgrade path in the test matrix completes without a manual APK search, file selection or required VELOX account.
- **SC-002** Zero test cases submit an unverified package or initiate installation while a restricted condition is present.
- **SC-003** Across transfer interruption, approval denial, paused rollout and corrective release tests, zero accepted records are lost and no stale command is replayed.
- **SC-004** Every rollout change has an attributable audit entry and every excluded test panel stays outside the release offer.
- **SC-005** In the release matrix every approved stable tag produces exactly one matching public release. All eligible panels discover it on their next successful check. Zero invalid, unauthorized, duplicate or failed attempts replace the stable release.

## Assumptions

The [delivery process](../../docs/operations/testing-and-delivery.md) defines the tag format and verification steps. A working Android build, configured signing credentials, public release hosting and an installed update client are prerequisites for end-to-end delivery. The [website](../017-public-website/spec.md) supports the first installation. Android 9–11 generally requires system approval for each update. Android 12 and later may allow unattended self-updates subject to permissions, target version, installer ownership, firmware and policy. Actual behavior requires [panel qualification](../015-device-compatibility/spec.md). The [safety rules](../014-safety-privacy/spec.md) and [administrative safeguards](../013-admin-console/spec.md) apply throughout.
