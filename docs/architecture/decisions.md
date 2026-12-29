# Architecture decision records

These accepted design choices translate the [product decisions](../product/decisions.md) into boundaries and technologies. The evidence column describes what must be demonstrated before launch. Preserve prior records when a decision changes and link its replacement.

| ID | Decision and rationale | Consequence and evidence |
|---|---|---|
| ADR-01 | A Kotlin and Compose Home app with a normal launcher entry gives direct Android access and a way back to the factory system. | No assumed privileged permissions. Qualify every capability, reverse takeover and firmware combination. |
| ADR-02 | Isolate feature use cases and hardware adapters inside a modular monolith. Route actions through one local safety controller. | Test identical permissions and confirmations from touch, voice, scenes, wheel buttons and remote requests. |
| ADR-03 | Use SceneView 4.88.0 with Filament 1.77.3 and an independent rendering budget. All supported 2 GB panels get rich visuals. | Measure live 3D, animated guidance, touch and thermal stability together. Preserve the [verified dependency pairing](../design/frontend.md). |
| ADR-04 | Render with MapLibre and route locally with Valhalla Mobile and Ferrostar. Keep Google Maps an external option. | No paid navigation API. Maintain coherent OSM-derived regional editions and verify distribution rights. Limit traffic to authorized free coverage. |
| ADR-05 | Local Vosk handles wake and core commands. Advanced requests connect directly to the chosen provider. | Validate speech model redistribution, cabin noise, microphone release, context controls, provider compatibility and the 15-second confirmation limit. |
| ADR-06 | Use Rust, Axum, Tokio and SQLx for one stateless API with explicit error handling and typed boundaries. | Vercel Hobby serves short requests under personal non-commercial terms. Check eligibility, deployed runtime and cold start. Separate realtime connections and long-running jobs. |
| ADR-07 | Supabase provides PostgreSQL, Auth and private Realtime. Cloudflare R2 stores maps, large assets and backups. | Start with free tiers, cap total operation at USD 50 per month, verify service terms and plan a tested portable restore. |
| ADR-08 | Local driving and selective backup coexist. Account sign-in restores authorized cloud data with managed encryption. | No separate recovery key. Protect cloud sessions and AI credentials locally. Test cross-device conflicts, opt-out, guest isolation and deletion. |
| ADR-09 | Reuse React, TypeScript and Vite across the public site, passenger and admin experiences. Keep server-enforced roles separate. | Public downloads work without a login. Require identity and explicit approval for pairing. Passenger access never confers driver rights. Test mobile, tablet, desktop and head-unit browsers. |
| ADR-10 | Stable version tags publish a signed APK and signed notice on GitHub Releases for every eligible compatible installation, independent of Google Play. | Keep managed percentage rollouts separate. Automate panel checks and downloads, defer installation to a safe window, respect Android confirmation and test corrective releases. |
| ADR-11 | Keep diagnostics local with intentional manual export. Use aggregate service counters and limited administrative audits. | No automatic client reporting. Evaluate releases using private tests, synthetic checks and consented manual reports. |
| ADR-12 | Apache 2.0 covers VELOX-owned software. Distinct permissions govern data, artwork and partner content. | Publish required notices, original fallback content and explicit rights evidence. Hold public launch until all features pass private acceptance. |

## Review triggers

Revisit hosting before commercial use, sustained quota pressure or a missed recovery target. Recheck native graphics, speech and navigation dependencies on platform or ABI changes. Revisit distribution before adding a store channel. Recheck privacy policy and contracts before expanding personal data collection, sync categories or administrative access.

Use [the system map](overview.md) to find detailed decisions and [the delivery sequence](delivery.md) to identify where evidence belongs.
