# Drive scenes

Open **Settings → Drive scenes and pins** while parked. Try **Night drive** or **Day trip**, or duplicate an example and give it a unique name. Choose a few actions, check **Preview**, then **Save**. Preview lists intended changes and missing capabilities without starting music or changing the panel. A saved scene applies only after an explicit tap or recognized command.

## What a scene can do

| Action | Behavior |
|---|---|
| Theme and light mode | Apply saved cockpit preferences while preserving driver side, units and dock order. |
| Window brightness | Request 50%, 70%, 85% or 100% on the VELOX window. Restore automatic brightness under **Settings → Appearance**. Hardware policies can override a window request. |
| Sound | Recall an existing [local preset](SOUND.md) for a compatible VELOX playback session. If local playback is inactive, sound is skipped even when a playlist is requested. |
| Favorite | Add an installed app to the parked Apps favorites if there is space. A scene never launches it or removes an existing favorite. |
| Playlist | Request playback of a saved local playlist from the parked scenes page. Missing tracks are skipped. A request is separate from confirmed playback, which depends on the player, storage and audio focus. |
| Trip | Request a new trip only from the parked scenes page and only when the trip journal permits it. Manage or finish it from trip settings. |

Pin one scene and one [sound preset](SOUND.md#pin-a-preset-on-home) for one-touch access. The EQ shortcut is shared with **Sound presets**. A single row appears on Home where there is space for the gauge and essential controls. Pins survive theme changes and restarts. Deleting a scene removes its pin and suggestion without deleting a playlist or equalizer preset. Reset clears a draft’s selected actions and suggestion. Cancel discards the draft.

On panels with on-device English recognition, tap Voice and say “scene Night drive”, “apply scene Day trip”, “preset” followed by the saved name, or “undo scene”. A name must match completely. Negations, compound requests and unrecognized phrases cause no scene change. If several names match, choose a distinct name while parked.

## Undo and suggestions

**Undo** applies to the last activation in the current process. It restores eligible appearance, favorite and local sound settings. Manual edits, a replaced sound session or a newer preset choice take precedence. Playback requests and started trips have their own controls. The app never automatically resumes playback or finishes a trip as part of Undo.

Each custom scene has two independent choices. Edit a scene while parked and save your changes.

- **Offer during a trip** selects one local clock hour. The offer appears on the parked Scenes page during an active personal trip.
- **Suggest for regional rain** uses a fresh [departure brief](MAPS.md#check-conditions-before-departure) observation only after you choose **Share region for weather**. Choose a scene with appearance, sound or favorite changes. If the region reports rain, the brief offers **Apply scene** and **Dismiss for trip**. Playlist and trip actions stay on the Scenes page. An observation describes a region and does not predict conditions on a particular road.

Both choices start off. The rain choice stays on this driver’s panel, outside portable backups. A duplicate starts with rain off. The scene neither requests conditions nor stores the observation, map edition, route or GPS position. A time or rain offer needs an unlocked personal driver, parked access and a quiet panel. Active guidance, calls, voice interaction and warnings suppress offers. No prompt changes anything on its own.

A continuous rain event prompts once. Repeated reports and missing or expired observations cannot restart it. A fresh non-rain report can end the event. Dismissing a scene silences both of its triggers for the rest of this trip. A dismissal before departure carries through the next recorded trip. This quieting state lasts in memory in the current driver session.

## Implementation limits and verification

Live weather depends on a linked account and licensed regional coverage. The feed catalog ships empty. Verify a permitted region with test observations before claiming availability. Phone, location, saved place, active route and traffic triggers remain separate work. Scenes cannot replace an active route or place a call.

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest`. Tests cover DataStore persistence, built-in protection, unique names, pin cleanup, missing or full favorites, motion and call gates, voice ambiguity, manual changes preserved through Undo and suggestion suppression. Check the panel's actual brightness, EQ readback, media focus, parked playback, trip journal, voice recognition, tiny screen layout and call or camera takeover on a stationary test rig before release.
