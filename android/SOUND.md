# Local sound presets

Park safely and confirm parking when prompted. Start a song in **Settings → Music library**, then open **Settings → Sound presets**. A supported panel reports the equalizer bands and gain limits for this playback session. Without a local session, you can still rename or delete an existing preset. **Panel sound settings** opens Android’s sound screen when available. Use the panel’s own controls for speaker balance, fader and factory audio.

## Tune and listen

1. Choose **New preset**, give it a unique name, then adjust the available bands. Start at a low listening level. Positive gain can cause distortion.
2. Tap **Preview** to hear the draft on VELOX music. **Cancel preview** returns to the last confirmed setting. Moving another slider ends the preview. **Reset bands** puts the compatible sliders at 0 dB.
3. **Save preset** stores the draft privately on this panel. Tap **Apply** on the saved preset to enable it. **Turn off local EQ** releases the effect.
4. Open **Edit** to rename a preset, adjust its bands or confirm deletion. Editing the gains of an active preset or deleting it releases its effect. Applying a changed preset takes a separate tap.

The editor closes if parking evidence expires, the panel reports a call or the activity loses focus. An unconfirmed preview ends when you leave the editor. A confirmed preset can continue with the same local session in the background.

## Pin a preset on Home

While parked and unlocked, open **Settings → Sound presets** and tap **Pin to Home** beside a saved preset. **Replace Home pin** selects a different preset. **Unpin from Home** removes the shortcut and leaves the preset intact. **Drive scenes and pins** manages the same single sound pin. Pinning does not start playback or apply an effect.

Tap **EQ** beside the preset name on Home to apply it once to the current VELOX music session. Check the status for unavailable output or skipped bands. If the player or output changes, check the source and tap again. Nothing is applied to the factory radio. Volume and mute stay unchanged.

The shortcut shares a row with scene actions. The eight dock controls stay in place. Active guidance and screens too short to fit the row above the instruments keep priority. During calls or voice interactions, wait until the dashboard is free. The pin follows a rename, stays private to the driver on this panel and disappears from Home when the preset is deleted. Remove an unavailable pin in **Drive scenes and pins** or replace it with another preset.

## Integration boundaries

- The local Media3 service supplies a positive Android audio session ID with a prepared media item. Session zero, the global mix, is always rejected. The player stops supplying its session when the item is cleared, playback goes idle or the service is destroyed.
- The effect reads each center frequency in millihertz and gain in millibels. VELOX verifies the new state after writing it. A compatible band must match the saved center and fit the panel’s reported gain range. Unsupported bands stay in storage and are skipped on recall. With no compatible bands, the sound stays unchanged.
- A change in the set of available output devices, loss of effect control or replacement of a local session releases the equalizer. There is no automatic reapplication on reconnect. Some head units change physical routes without reporting device changes. These need hardware checks.
- A preset changes neither media stream volume nor mute. Calls, guidance, factory radio, warnings and balance or fader are outside this effect’s scope. The system controls any mixing or ducking. Effects reported as enabled before VELOX acquires the session are left alone.
- To recall an existing preset, resolve its stable ID from `cockpit.tuning.state.value.presets` and call `cockpit.recallPreset(id)` on the main thread. Display the returned feedback including skipped bands. Unknown IDs and unavailable sessions fail closed. Voice commands should match one exact preset name.
- The app stores preset IDs, names and band values in private preferences for each driver. Guest has no saved presets. Switching drivers or locking a protected profile releases the effect and clears the current preset list. Deleting a driver removes that driver’s saved presets. It does not sync presets, store audio samples or request new permissions. Unreadable data blocks writes to protect the previous file.

## Verification

Run `./gradlew --offline --max-workers=1 :app:testReleaseUnitTest :app:lintRelease` with a populated Android build cache. The unit suite covers session selection, storage serialization, pin replacement, stale taps, compact sizing, naming, cancellation, readback mismatch, control loss, incompatible bands and the parking gate.

Before shipping, test on an actual panel with local playback, a second device with a different equalizer and an unsupported output. Check the displayed target and gain readback, verify factory and call audio stay unchanged, and exercise physical route changes, loss of GPS, a call during preview, storage failure, cold restart and switching back to the factory player. The JVM tests simulate hardware and cannot verify acoustic output or vendor routing.
