# From first setup to every start

A driver should be able to set up a car once, recognize it on the next start and reach the next action without searching Settings. Keep the VELOX speed dial, subtle grid, six themes, voice orb and eight fixed controls. Use the car’s lighting and framing to connect these moments.

This is a visual study of the 2 minute 17 second Ignis reference. Times refer to the edited reel. They tell us the order of interactions, not measured boot latency or hardware capabilities. The [decision register](../product/decisions.md) and [Spec Kit](../product/requirements.md) govern implementation.

## What the driver sees

| Time | In the reel | Implication for VELOX |
|---|---|---|
| 00:00–00:09 | Ignition, a brief light across the headlights, a three-quarter view, a greeting beneath the car and a cut to Home. | Preserve the same paint, plate, camera angle and driver across the reveal and Home. The dock must respond even if the model is still loading. |
| 00:09–00:21 | Car in the center, shortcuts at the side, a map above a player and small trip readings below. Music opens into a dedicated view with a reactive light effect. | Keep the dock in place. Make it clear which song is playing and where Maps leads. A focused view should return to the same trip and track. |
| 00:21–00:51 | A browser on the panel opens the download page and the Android package installer. A security warning appears. | Show package identity, compatibility, release channel and recovery instructions. Leave platform protections enabled. Stop on an unexpected warning. |
| 00:51–01:06 | Setup progresses from driver and vehicle names with a live greeting preview to a visual library, color swatches, wheels and plate. | Let a driver see the result before saving. Offer a direct way back to the next unfinished step. |
| 01:06–01:16 | The personal-photo option presents a QR code. Phone instructions describe a 15-minute code, an external image service and sending a chosen image back. | A studio image can be a useful reference for lighting and proportions. The clip does not demonstrate a rotatable model or prove a successful transfer. |
| 01:16–01:29 | Automatic or selected startup mark, chime, spoken greeting, airline-style welcome or personal audio, with a preview. | Preview the name and local voice before enabling the greeting. Keep the option to start quietly. |
| 01:29–01:34 | Separate status rows for Android Home, music information, location and overlay access. | Explain each capability independently. A skipped permission should affect only the feature that needs it. |
| 01:34–01:48 | Home returns. The driver previews accent colors and opens a larger map from the map card. | Retain one-tap Appearance and Maps. A compact route or destination summary and media together merit a layout test on wide panels. |
| 01:48–02:09 | Device information, an engine dashboard, a plug-in adapter and a two-dial sport view. | Q28 limits VELOX to supplemental GPS speed, distance and duration. Never infer RPM or engine state from speed or animation. |
| 02:09–02:17 | A purchase and trial screen, then the real car, Home and gauges. | Finish the journey back at the active driver’s cockpit. Pricing and platform support remain separate product decisions. |

## How this fits VELOX

**Today.** The [Android preview](../../android/README.md) opens from Apps. It leaves factory Home in place. Setup is optional. The local profile, [garage](vehicle-catalog.md), [greeting](../../android/VOICE.md#set-a-personal-greeting) and appearance are separate controls. Wide Home shows the primary vehicle and speed side by side. The model can settle into place while the controls remain usable. A labeled reference covers unavailable 3D. The music strip and Maps shortcut remain distinct from the full guidance view. The public preview does not establish true ignition detection.

**Proposed next interaction.** Offer a resumable path through those existing controls. Start with the driver, select or skip a primary vehicle, preview the greeting, review only relevant permissions, then show the saved Home. Use the existing profile and garage as the source of truth. Back should preserve a draft within the current driver session. Skip should lead straight to Home. Switching profiles must discard unfinished private edits. Keep setup out of subsequent starts unless the driver reopens it.

**Daily return in the development build.** The [cold start clip](../media/civic-plate.mp4) shows the first responsive Home. A moving reflection lights the dial rim and the selected car’s emblem, then gives way to the vehicle before the first headlight peak. A saved personal emblem takes priority over the make artwork included in that build. Guests see the VELOX mark, as do drivers whose image is unavailable or late. A late image can still appear on the grille without changing the welcome mid-sweep. The 1.68-second sequence leaves the speed reading and touch targets alone. It adds no sound. The spoken greeting follows its own preference.

Home skips the effect if resources are constrained, motion is reduced or loading would delay the start beyond 1.5 seconds. Touch, calls, guidance, voice, detected travel and loss of focus take priority. Returning from Maps or the camera in the same process cannot replay it. Verify the [timing targets](../quality/performance.md) and camera takeover on physical panels.

**Further work.** Test whether a compact destination summary and current song fit together without shrinking the dial, car or touch targets. During active guidance, preserve Q09 and give directions priority.

**Why the Reborn looks convincing.** At 01:05 the grey 2006–2012 Civic Reborn is already a library choice. The same front three-quarter composition carries from the welcome to Home. The five-spoke wheels, rear wing, tinted glass and soft reflection below the tyres give the eye detail and a sense of depth. A brief light sweep adds movement without changing the viewpoint. At 01:10–01:14 a separate personal-photo option directs the driver to Gemini to prepare a studio image. The reel never shows the Reborn rotating, so it leaves open whether the library car is a photograph, a pre-render or a live model.

**Vehicle realism.** Compare each [dedicated model](3d-guidelines.md) at a fixed front three-quarter angle with photographs of the correct generation and trim. Check roofline, wheel diameter and stance first, then headlight shape, grille, trim, glass, contact shadow and floor reflection. Inspect the rear and both sides under the same light. A polished front image alone cannot qualify a model. Keep the same geometry through camera movement. The phone photo flow, custom welcome audio import and third-party logo clearance are separate work. Never upload a driver’s photo as part of ordinary setup.

## Acceptance walkthrough

1. Start offline without granting location or signing in. Skip setup, press Voice or Maps and verify that missing capabilities are explained without blocking Home.
2. Choose the white 2016 Civic X 1.8 Oriel, enter a sample Islamabad plate, preview the greeting and save. Restart, then switch to the silver 2007 Cultus with unspecified trim. Check identity, paint, plate and greeting after each change. Guest must inherit none of them.
3. Start music, open Maps, return and try the same sequence with voice. Check track continuity and that no greeting replays. Repeat without an installed navigator and with no active player.
4. Check a stationary, moving, stale and recovered GPS fix. Wheel movement must cease on stale data while the dial changes to unavailable. Repeat on a 2 GB panel and with reduced motion.
5. Interrupt startup with reverse camera takeover. Verify that the factory view wins immediately. After it closes, verify the correct driver, controls, guidance and audio state without replaying the introduction.

Use [journeys J01, J02, J03 and J05](../product/user-journeys.md) for the wider qualification runs. Record real panel and emulator evidence separately. This walkthrough is a test plan.
