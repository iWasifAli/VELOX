# Android cockpit and device integration

## Runtime structure

Use a native Kotlin application with Gradle modules. The app composes dependencies with Hilt. Feature ViewModels expose immutable UI state through StateFlow. Compose sends typed intents to use cases. Repositories and adapters implement interfaces owned by the domain. Coroutine scopes follow the owning screen, service or durable job. A released screen cannot retain a car renderer, microphone or location listener.

| Layer | Selected tools and ownership |
|---|---|
| Presentation | Jetpack Compose, Material 3, Material Symbols, Compose Canvas for instruments, Compose Animation, AndroidX Navigation 3 for screen state and Coil for bounded artwork caches |
| Application | Hilt, Kotlin Coroutines, StateFlow and feature ViewModels. One dispatcher handles local actions and limits cross-feature dependencies. |
| Persistence | Room for transactional records, DataStore for small preferences, Android Keystore for protected key material and app-private storage for verified assets |
| Networking | OkHttp, Retrofit and Kotlin Serialization with separate first-party and provider clients, timeouts, cancellation and typed failures |
| Background work | WorkManager for retryable, constrained sync and downloads. Android foreground services only for eligible active playback or navigation with required declarations and notifications. |
| Optimization | Baseline Profiles for launch and common interactions, AndroidX Macrobenchmark and Perfetto on optimized release builds |

## First draw and re-entry

1. Offer the Android Home role where allowed and keep an ordinary launch entry. Display the essential dock, safe default theme and factory exit before network calls, large assets, maps, AI, or library scans.
2. Resolve local profile and protection, capabilities, regional units and safe layout. A known phone may suggest a profile. It cannot unlock a private session. On a panel without a secure device lock, require a VELOX PIN before persisting cloud sessions or provider credentials.
3. Restore an authorized driver's controls first. Offer to resume playback or a recent trip. Warm artwork, vehicle scene and speech independently. Restore directions in front if navigation remains active.
4. On process death recover durable state and a neutral surface until authorized. Discard interrupted confirmations, private dialogs, temporary parking evidence and command proposals. Never replay a call or route change on restart.

## One action path

```text
Touch · wheel · voice · scene · scoped passenger request
    ↓
Resolve action, initiator, active driver and intended target
    ↓
Check role, permissions, panel capability and current parking evidence
    ↓
Clarify ambiguity → obtain action-specific confirmation where needed
    ↓
Recheck context immediately before execution → adapter → verified result
    ↓
Present applied, pending, skipped, rejected or uncertain outcome
```

Factory events preempt every stage. A pending confirmation expires after 15 seconds or immediately on a relevant state change. Require confirmation for outgoing calls and elective edits to active itineraries. Keep answer and reject direct. Recalculating a missed turn preserves the same stops. Private changes and sharing require parked, unlocked screen interaction. Passenger credentials can propose an approved queue addition only.

A trusted Park signal must agree with other evidence. Where no gear source exists, use the validated panel-specific stationary window and freshness checks plus an explicit parked confirmation. A missing normally trusted input, stale reading, lone GPS zero or contradictory signal locks detailed tasks immediately. Keep minimal permission help and skip available. Document the measured thresholds per firmware in the [compatibility report](../quality/compatibility.md).

## Independent rendering budgets

All supported panels receive all six themes, the full range of customization and live 3D. Screen density, RAM and GPU capability choose starting budgets. Actual frame time, thermal state, memory pressure and concurrent workloads govern further adjustment. A 2 GB panel starts with a live model.

| Target | Android 9+ · 2 GB | Android 11+ · 4 GB | Android 13+ · 6–8 GB or more |
|---|---|---|---|
| CPU and graphics | ARM64, compatible OpenGL ES 3.0 | ARM64, GLES 3.1+ | ARM64, Vulkan where validated |
| Screen | Adaptive | HD reference | Full HD or larger reference |
| Controls | 30–60 fps | 60 fps target | 60 fps target |
| Animated guidance | At least 30 fps | 30–60 fps | 60 fps target |
| Live model during motion | 15–30 fps | 30–60 fps | 60 fps target |
| Car resolution scale | 50–75% | 75–100% | 100% |
| Texture sizes | 512–1024 px | 1024–2048 px | Up to 4096 px |
| Reflections and shadows | Baked or simplified | Hybrid, dynamic within budget | Enhanced within budget |

Use the 3D-only SceneView 4.88.0 module and its paired Filament 1.77.3 libraries and matching materials. Keep vehicle rendering on demand, with its own pacing. Changes to the model never force entire dashboard redraws. Preserve full-resolution text, touch areas and map readability. Reduce reflection cost, shadows, render scale, mesh detail and animation work before a still. A still is reserved for explicit preference, severe pressure or actual rendering failure. A critical warning always takes priority.

Prepare multilevel models in Blender. Export GLB, optimize with glTF Transform, validate with the Khronos glTF Validator and use KTX2 on compatible paths. Preserve editable parts and still fallbacks through optimization. See [vehicle guidelines](../design/3d-guidelines.md), [library pairing](../design/frontend.md) and [performance tests](../quality/performance.md).

## Adapter registry

Select adapters by tested hardware and firmware combination, permissions and live probes. Each capability records its scope, freshness and observed outcome. Report **direct**, **read-only**, **factory handoff**, **permission required**, **temporarily unavailable**, **unsupported** or **unverified** independently. A launch intent only proves handoff. Recheck on return, permission changes, firmware changes or disconnection.

| Domain | Primary integration | Fallback and safety rule |
|---|---|---|
| Local audio and USB | Media3 ExoPlayer in MediaLibraryService. Use Android storage grants, scan off the UI thread and maintain a durable queue. | Mark removed tracks unavailable. Never jump to a different source without intent. |
| Other music and radio | Authorized Android media sessions, supported transport actions and tested tuner adapters | Explain any required notification access. Open the installed player or factory radio where necessary. |
| Volume and tuning | Available stream controls, supported effects for the owned audio session and verified DSP integration | Show output scope. Open the factory DSP for unsupported equalizer, balance or fader paths. |
| Bluetooth and calls | Supported platform APIs or validated vendor interfaces. Treat call and music roles independently. | Offer explicit single-phone switching or factory controls. Keep calls active during unrelated changes. |
| Steering controls | Authorized media and exposed hardware key events | Leave other buttons with the factory. Do not consume safety keys. |
| Speed, doors and lights | Fresh GPS for supplemental speed and validated read-only vehicle readings | Unknown is distinct from zero or closed. Never write vehicle control signals. |
| Camera and alerts | Factory owner throughout | Yield without overlays, including during cold launch, resume and app failure. |
| Phone projection | Shortcut to an installed Android Auto or CarPlay connection app | Show missing state and restore VELOX on return. |

Route audio focus through a single interruption policy. Calls suspend assistant input and output and quiet entertainment. Keep visual directions foreground where the panel permits, with quiet spoken guidance by choice. Restore only VELOX-initiated changes when source, profile and manual intent still match. See [audio](../../specs/006-audio-controls/spec.md), [Bluetooth](../../specs/007-bluetooth-calling/spec.md) and [safety](../../specs/014-safety-privacy/spec.md).
