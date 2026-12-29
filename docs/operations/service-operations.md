# Hosted service operations

Operate the Rust API and web applications on Vercel Hobby for personal, non-commercial use. Use Supabase for managed PostgreSQL, authentication and realtime delivery. Serve signed stable updates directly through GitHub Releases. Use Cloudflare R2 for maps, other assets and separately protected backup objects. These are planned dependencies. Verify current terms, regional availability, email delivery, allowances, recovery capabilities and Rust runtime support on the actual accounts before launch or a change in use.

## Capacity and cost

| Planning input | Initial objective |
|---|---|
| Registered accounts | 1,000 |
| Daily active users | 100 |
| Simultaneous panels | 25 plus connected passenger browsers |
| Qualification workload | 50 concurrent panels, twice expected peak, plus passenger and administrator activity |
| Monthly infrastructure | Start at USD 0 using included allowances. Ceiling USD 50 across all project services. |
| Navigation | No paid navigation APIs. Use authorized free traffic data by coverage. |
| Driver charges | No ads, subscriptions or project overage fees. A driver’s AI provider may bill that driver separately. |

Estimate costs with actual usage and current prices. Include database, compute, authentication email, realtime events, storage, requests, downloads, build jobs, backups and other recurring hosting charges. Estimate download volume by artifact size multiplied by installations, retries and regional updates. A free data license does not cover hosting.

Review usage before each stable tag and each managed rollout stage. Include the full eligible audience in stable release estimates. Set spending ceilings where available. Proposed thresholds are alerts at 50% and 75% of each allowance or spend cap, followed by optional workload restriction at 90% or earlier if the projected charge would breach the ceiling. Account for requests in flight and delayed provider billing. Avoid uncapped paid overages. Hold additional regions or rollout expansion until capacity is proven. Keep the last safe local installation and downloaded routes operational through a project pause.

## Per-service enforcement

- Administer traffic, weather, backup storage and passenger hosting independently. Record unit, window, effective allowance, temporary override, expiry and pause state. Choose actual launch allowances from measured costs and regional terms.
- Use UTC daily or monthly request windows and display the exact reset in the driver’s local time. Storage is a separate cap. Overrides replace the default until expiry. A pause applies regardless of remaining allowance. Preserve accrued usage across changes.
- Reserve the last available unit atomically across devices. Settle one successful operation once by its unique identifier. Release failed reservations and reject duplicate effects. Preserve existing backups when usage exceeds a reduced storage cap.
- If usage cannot be verified, report that hosted action unavailable. Keep unsynced local changes. Distinguish service interruption from an exhausted allowance and show recovery steps.
- Public app and region downloads use independent infrastructure protections. Keep account quotas away from public downloads, core functions and direct personal AI connections. Recheck publication status separately from update eligibility.

## Operational objectives

Measure [NFR-026 through NFR-033](../quality/non-functional-requirements.md) using synthetic requests and minimal service-side metrics. No automatic client telemetry.

| Target | Measurement |
|---|---|
| 99.5% monthly hosted availability | Successful service probes divided by scheduled probes, per critical endpoint. At 30 days this allows 216 unavailable minutes. Include platform pauses. Flag missing coverage. |
| Warm API p95 ≤ 300 ms | Measure request handling and database work on warm instances, excluding external provider time. Report end-to-end times separately. |
| Cold p95 ≤ 2 seconds | Include startup on confirmed cold invocations from the same test region. Record platform delays. |
| Connected passenger acknowledgement p95 ≤ 2 seconds | From approved browser submission to confirmed durable queue receipt on the panel over independent connections |
| Recovery time ≤ 24 hours | From disruption to revalidated service availability |
| Recovery point ≤ 24 hours | Age of the last complete, restorable cloud state when failure occurred |

Free tiers offer no guarantee that these objectives will be met. Meeting disaster recovery deadlines alone can still miss the monthly availability target. Record both. Track response class, timing, route template, safe correlation ID, quota consumption and backup age. Use synthetic checks for public releases, authentication availability, authorized sync and passenger delivery. Alert on outage, failing backups, unusual consumption and certificate expiry. Exclude raw request paths containing tokens and all private content under the [security policy](../security/privacy-and-security.md).

## Restore and failure drills

1. Schedule encrypted exports of the database, recovery metadata and referenced private objects outside interactive API requests. Aim for two complete recovery points a day to leave margin for failures. Check backup age and integrity after each run. Confirm the supported method for recovering identities and re-linking account ownership.
2. Retain protected copies separate from the primary failure domain with restricted restore access. Expire copies within the deletion window. Keep a protected, independently recoverable deletion record so an older snapshot cannot resurrect an account.
3. Quarterly, restore into an isolated environment. Recover database migrations and object versions, replay deletions and revocations, invalidate old invitations and sessions, and verify owner isolation before enabling access.
4. Compare expected accounts, authorized sync categories, object references and policies. Verify no expired override is revived. Exercise an offline panel reconnecting with pending updates and a deleted account. Reconcile by operation ID and revision.
5. Record backup timestamp, restore times, missing changes, affected services and remediation. A restore missing either objective needs a corrected process and retest. Use a reversible service deployment and preserve locally queued changes during outages.

A provider outage must leave core panel use independent. Keep direct AI access when its provider is reachable. On loss of managed realtime delivery show a pending or unavailable state, preserve playback and prevent cross-session replay. If release objects disappear, withdraw the website offer, alert the release operator and pause affected managed channels. Stable clients must defer installation when they cannot revalidate the signed GitHub offer.
