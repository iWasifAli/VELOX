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

Pin one scene and one sound preset for one-touch access. A single row appears on Home where there is space for the gauge and essential controls. Pins survive theme changes and restarts. Deleting a scene removes its pin and suggestion without deleting a playlist or equalizer preset. Reset clears a draft’s selected actions and suggestion. Cancel discards the draft.

On panels with on-device English recognition, tap Voice and say “scene Night drive”, “apply scene Day trip”, “preset” followed by the saved name, or “undo scene”. A name must match completely. Negations, compound requests and unrecognized phrases cause no scene change. If several names match, choose a distinct name while parked.

## Undo and suggestions

**Undo** applies to the last activation in the current process. It restores eligible appearance, favorite and local sound settings. Manual edits, a replaced sound session or a newer preset choice take precedence. Playback requests and started trips have their own controls. The app never automatically resumes playback or finishes a trip as part of Undo.

A custom scene can opt into **Offer during a trip** for one local clock hour. The suggestion appears on the parked scenes page during an active personal trip. A guest journal cannot trigger an offer. The driver can apply or dismiss it. One continuous hour produces at most one offer, and a dismissal silences that scene for the rest of the trip. Without an opt-in, the clock does nothing.

## Implementation limits and verification

This development slice uses local panel settings and the current clock. Per-profile isolation, guest identification, route and stop changes, phone recognition, location triggers, weather and traffic suggestions still need their respective capabilities and privacy checks. No service lookup, live route modification, call or disclosure is initiated by a scene.

Run `./gradlew --max-workers=1 :app:testReleaseUnitTest`. Tests cover DataStore persistence, built-in protection, unique names, pin cleanup, missing or full favorites, motion and call gates, voice ambiguity, manual changes preserved through Undo and suggestion suppression. Check the panel's actual brightness, EQ readback, media focus, parked playback, trip journal, voice recognition, tiny screen layout and call or camera takeover on a stationary test rig before release.
