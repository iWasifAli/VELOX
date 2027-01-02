# Responsiveness and endurance protocol

**Status** Qualification targets. No Android application or panel timings have been measured. The [requirements register](non-functional-requirements.md) assigns NFR-001 through NFR-009 to these checks.

## Driver-visible timing

| Measure | Start and end | Target |
|---|---|---|
| Cold Home | Android hands off a fresh process through the first visible, responsive dock | ≤ 2 seconds |
| Warm resume | Android resumes VELOX through a responsive current dashboard | ≤ 500 ms |
| Touch feedback | Received touch through the first visible acknowledgement | ≤ 100 ms |
| Animated guidance | Sustained moving map with active local playback and the selected visual tier | ≥ 30 frames per second |
| High-capability motion | Same moving workload on capable hardware | Aim for 60 fps where sustainable |
| Frequent task | From a driving view to triggering an available default essential | One touch, zero scrolls |
| Local voice | Final local recognition result through dispatch or a required confirmation prompt | p95 ≤ 300 ms |
| Local reads | Request through materialized result for profile, current playlist page and saved-place list | p95 ≤ 50 ms per query class |
| Theme change | Selection through visibly applied cached theme with active controls | ≤ 500 ms |
| Offline reroute | Confirmed route departure through a usable new maneuver toward the same stops | p95 ≤ 5 seconds within published coverage |

Exclude panel boot, mandatory factory takeover and remote provider completion from the relevant local metric. Report them separately when they affect perceived usability. A press acknowledgement cannot imply the requested external action succeeded.

## Independent graphics budgets

All supported panels must offer all six themes, interactive customization and live vehicle graphics. RAM selects a starting point. Runtime load determines adjustments.

| Target | 2 GB | 4 GB | 6 GB and above |
|---|---|---|---|
| Dashboard during motion | 30–60 fps | Aim for 60 fps | Aim for 60 fps |
| Animated guidance | ≥ 30 fps | 30–60 fps | Aim for 60 fps |
| Active 3D scene | 15–30 fps | 30–60 fps | Aim for 60 fps |
| Car layer linear resolution | 50–75% | 75–100% | 100% |
| Typical texture dimension | 512–1024 px | 1024–2048 px | Up to 4096 px |
| Reflections | Baked or simplified | Hybrid | Enhanced |
| Shadows | Baked or limited | Dynamic where sustainable | Enhanced |

Texture dimensions and resolution ranges are engineering defaults for tuning. Never downsample the dock, guidance, gauges or text with the vehicle layer. A stopped or occluded scene renders only on demand. Count actual changes in a moving scene independently from map frames and display refreshes.

Use GPU capabilities, available RAM, density, measured frame times, memory pressure, concurrent workloads and thermal status where available. First reduce reflections and shadows, then resolution, model detail and motion cadence within the appropriate budgets. Recover detail gradually when headroom returns. A still vehicle is reserved for explicit preference, a failed asset or renderer, or severe resource pressure. Static operation under normal load cannot qualify a 2 GB device for rich visuals. Record the trigger, duration and recovery of every forced fallback.

## Timing a cold Home

Start the clock at Android handoff. Separate the system's first displayed frame from the focused, resumed and unlocked driving screen reported by `MainActivity` to Android's fully drawn reporter. Neither timestamp alone proves that the dock accepts input. Record an actual touch and its effect at the earliest usable frame. The end of the welcome animation is a separate event. Do not sum these elapsed times or include the panel's OS boot time.

Keep all ten samples. Record the worst dock latency, each miss of the 2-second target and each launch beyond the 4-second ceiling. Do not discard timeouts. Run both with Android Home selected and, separately, from Apps on builds that support both. Compare warm wake separately. Use a disposable emulator for repeatability and a physical panel for sign-off.

The [ten-launch lab run](../../tools/lab/README.md#repeat-ten-cold-launches) records the explicit activity path on fresh API 35 emulators. Retain the per-attempt records, including failures. A complete summary reports the worst first display and fully drawn times. It cannot establish the earliest responsive frame or qualify a panel.

Run the [first-tap check](../../tools/lab/README.md#interrupt-the-opening-with-the-first-tap) separately on a fresh accelerated guest. It checks that the touch reaches Settings during the sweep and the opening stays dismissed on return. Exclude the calibration launch and animation-relative event time from cold Home samples. Measure touch-to-feedback latency independently on the panel.

Check the earlier Guest transition separately. With one saved driver without a PIN, cold-start offline and tap Settings as soon as the dock appears. Record the touch and first visible response. Check that a single tap opens Settings and that Done returns to Home. If the driver was already selected, record a settled Home tap only. Repeat with a cancelled press, focus loss and lock before release. No action should transfer. [StartupHandoffTest](../../android/app/src/testDebug/java/work/velox/launcher/StartupHandoffTest.kt) delays a real roster read to exercise this timing deterministically on the JVM. The visible sweep starts only after selection.

The [warm return check](../../tools/lab/README.md#return-from-android-settings) verifies that VELOX can return from another app and accept input in the same process. Exclude these untimed trips to Android Settings from the ten measured wake cycles. Verify the 500 ms target from actual resume to the first responsive dashboard, including the protected-profile case.

Record **Settings → Appearance → Startup animation** with every cold sample. For the first-tap test, keep it on and disable Reduce motion. Separately, turn the animation off, apply, and cold-start offline with the same driver. Check that the logo pass, gauge sweep, spinning wheels, smoke and headlight pulses are absent. The selected car and dock must still appear. Verify the greeting follows its own preference. Re-enable the animation with Reduce motion on and confirm the scene stays suppressed. Repeat with a second driver to check isolation.

On a 2 GB panel, compare the animated reference and the first live 3D frame with a saved local emblem and a sample plate. Check that the large emblem clears before the first headlight peak. Check that most of the wheel turn is still visible at that point. Both flashes should reach the same brightness with a dark interval between them. Record any skipped frames during the 84 ms gap. The second view should join the wheel turn and smoke in progress without restarting the sequence. When the welcome image is late, expect the VELOX mark for this opening. Confirm that a later grille badge does not change the welcome or delay a tap. Record the factory camera and guidance response during each flash.

## Proposed reproducible test method

1. Use an optimized release build with baseline profiles. Record hardware, firmware, available memory, storage, power, temperature, light mode, driver side, theme, graphics tier, permissions and dataset editions. Include a 2 GB physical panel and a higher-capability comparison.
2. Measure ten fresh launches and ten wake cycles. Include a disconnected phone, missing artwork, no network and a protected profile. A placeholder cannot count as usable Home. On the first eligible cold Home, check the full-scale sweep and return across all six themes and both speed units. Test missing speed and a stationary fix. Check the center digits and spoken speed, including on a slow panel. Tap at the peak and during the return. The first tap must work and end the animation. Repeat with reduced motion, a call, guidance, detected travel and a warm return to verify suppression. During the return, verify a single wheel revolution, two front headlight pulses and a short smoke trail anchored to the front tire. Compare both 3D tiers with the reference image. Check for drift, back lights flashing by mistake, a second spin when the 3D frame arrives late, or residual light and smoke after cancellation. On an emblem-enabled evaluation build, confirm the make stays on the grille.
3. Exercise each available essential action twenty times across Home and guidance. Separate feedback timing from the verified effect. Recheck with a call, physical controls and interrupted scenes. Switch among all six cached themes with the same dock.
4. Measure at least 100 repetitions per percentile workload. Include all offline command categories, a populated personal profile and urban and intercity deviations within the declared supported region. Record failed attempts, recognition errors and route lengths separately. Use the nearest-rank 95th percentile of sorted timings, reporting both p95 and worst case per workload.
5. Run a 30-minute moving route with playback, prompts, a warm panel and an active car layer where visible. Measure map and vehicle frames in active five-second windows. Exclude intentionally still intervals only. Record dropped frames, audio gaps, peak memory and each visual change.
6. Continue through at least four hours of mixed use, including twenty cycles of garage entry and exit, app switching, wake and factory takeover. Exercise downloads, voice and loss of connectivity. Compare memory after repeated returns to the same resting state to identify retained models or unbounded growth. Force pressure and missing assets separately. Preserve controls, audio and guidance. Check idle traces for unsolicited redraws.
7. Use a safe stationary test rig for interruptions and simulated driving. Store the evidence locally with synthetic data. Compare thermal behavior with the same run under reduced visual load. Record unsupported sensors as unavailable.

For absolute limits retain every sample and investigate each miss. Timeouts and failures cannot count as passes. Repeat thresholds are protocol defaults. A failed core target requires correction and retest or removal of the affected combination from the published compatibility list. Changing the supported list cannot replace testing the 2 GB tier.
