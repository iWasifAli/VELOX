# Compatibility and coverage

## Evidence today

| Candidate | Known | Unverified | Status |
|---|---|---|---|
| Owner's 2025 aftermarket Android panel | Aftermarket installation running Android | Model, firmware, Android API, resolution, RAM, graphics support, steering controls, sensors, cameras and factory integrations | Awaiting physical qualification |
| Launch regions | International scope, English interface | Country coverage, data rights, search quality, traffic, lane availability, region sizes | No verified coverage claims yet |

## Panel report

Create one dated report per actual firmware and hardware combination. Record model and build, Android version, memory, graphics capabilities, tested orientation, physical dimensions, system insets, display density, driver side, launch mode and exact VELOX build. Do not collect a VIN or private phone identifiers.

| Check | Exercise | Qualification |
|---|---|---|
| Launcher | Home selection, normal app launch, fallback to factory, startup and wake | Reliable Home or app mode |
| Navigation | Valid and lost positioning, downloaded routing and rerouting | Reliable core coverage under documented conditions |
| Local audio | Device file playback, USB removal, manual pause during interruption | Working local player and accurate source state |
| Touch | All default actions on each supported shape | One tap, zero scrolling and measured feedback |
| Factory priority | Start, reverse, warnings, wheel controls and app failure | No delayed or obscured safety function |
| Parking | Trusted Park, Drive at zero, conflicting signals, missing gear and stale data | Valid evidence and safe setup path documented |
| Optional equipment | Phone roles, radio, tuning, projection, lights, doors, voice and physical buttons | Report each separately |

For each optional function distinguish **direct**, **read-only**, **factory handoff**, **permission required**, **temporarily unavailable**, **unsupported** and **unverified**. Verify the actual effect after a request. Provide a recheck after permissions or equipment change. A shortcut opening a radio app only verifies the handoff.

For a panel lacking gear data, document the evidence source, minimum stationary interval, freshness cutoff and contrary signals. Test just below, at and above each boundary and after wake. A missing previously trusted gear feed cannot silently switch to a weaker rule. Without a validated path, report limited setup and keep detailed actions locked. A safety handoff failure rules out support.

## Region report

List map edition, update date, downloadable area, storage needs, attribution, supported address and place search, route types, spoken guidance, offline rerouting, lane data and live coverage separately. Run the offline trip in [J02](../product/user-journeys.md) and a cross-boundary trip. Explain any missing region before departure. Preserve the last usable region through an interrupted update. An unverified region cannot be advertised as fully supported.

Compare new panel and region releases against [the acceptance gates](release-criteria.md). Never imply uniform device support from a year, brand, OS number or screen diagonal alone.
