# Responsiveness and endurance protocol

**Status** Targets only. No application measurements exist yet.

| Measure | Start and end | Required result |
|---|---|---|
| Cold Home | Android hands off a fresh process through the first visible, responsive dock | At most 2 seconds |
| Warm resume | Android resumes VELOX through a responsive current dashboard | At most 500 ms |
| Touch feedback | Received touch through the first visible acknowledgement | At most 100 ms |
| Animated guidance | Sustained moving map with active local playback and the selected visual tier | At least 30 frames per second |
| High-capability motion | Same moving workload on capable hardware | Aim for 60 frames per second where sustainable |
| Frequent task | From a VELOX driving view to triggering an available default essential | One touch, zero scrolls |

Exclude panel boot, a mandatory factory takeover and a remote provider's completion time from the corresponding app metric. Report them separately if they affect perceived usability. A press acknowledgement cannot imply the requested external action succeeded.

## Proposed repeatable test method

1. Use an optimized release build with representative local data. Record hardware, Android build, available memory, free storage, power state, temperature, visual tier, theme and permissions. Use the lowest proposed supported configuration and a higher-capability comparison.
2. Measure ten fresh launches and ten sleep/resume cycles. Include a disconnected phone, no internet, missing artwork and a protected profile. Record every sample and the worst result. A decorative placeholder does not count as usable Home.
3. Exercise each essential action twenty times across Home and guidance. Confirm feedback timing separately from final response. Recheck with volume buttons, an incoming call and an interrupted scene.
4. Simulate a 30-minute trip with animated guidance, playback, turn prompts, scene changes and a warm panel. Record frames per second in active five-second windows, frame-time spikes, audio interruptions, memory and thermal behavior. Exclude intentionally still content. Identify each miss and visual quality change.
5. Repeat scene entry and exit, app switching and camera takeover twenty times. Inspect for retained models, rising memory, black frames and stalled controls. Run camera and hardware checks on a safe stationary test rig.
6. Repeat with the model unavailable. Keep the dock, navigation and audio usable. If needed shed reflections, shadows, render resolution and ornamental animation before using a still image. Never degrade text or touch reach.

The timing thresholds apply to each measured required sample under supported conditions. Preserve individual results alongside distributions. A failed core target requires corrective work and retest or an explicit change to the supported-device list. Test repetitions are protocol defaults and can be revised with recorded rationale.
