# Optional OpenAI voice commands

Online interpretation is off by default. VELOX uses the panel's on-device English speech recognizer on supported Android 12+ panels. Tap Voice, speak one short command and wait for feedback. Tap Voice again to cancel. “Volume down”, “mute”, “next track”, “show dashboard”, saved scene and preset names, and other recognized local commands run locally. Without microphone access, a compatible recognizer or internet, touch controls remain available.

## Enable a personal provider

1. Park safely, unlock Android and open **Settings → OpenAI voice settings**. Use a trusted panel and keyboard. This is a personal, billable OpenAI API key. It is separate from any VELOX account.
2. Enter an OpenAI model ID that supports structured output from the Responses API and your own key. The example model is `gpt-4.1-mini`. Check that your account has access. Read the disclosure and select the consent box.
3. Tap **Test API**. The panel checks protected storage before making one neutral request to `https://api.openai.com/v1/responses`. A successful test must return the expected neutral command from the selected model. A failed or cancelled test leaves the stored configuration untouched.
4. Tap **Enable OpenAI** to store the tested setup for this driver. **Remove key and settings** deletes the protected local copy. Revoke a lost or exposed key with OpenAI as well.
5. On Home, tap Voice and say “Ask OpenAI, could you make the music a little quieter?” Check the suggested action, then tap its button to accept. Dismiss it with Cancel or Voice. Suggestions expire in 15 seconds. No response automatically controls the panel.

## Privacy and safety

- A typed **Test API** request sends the chosen model, a fixed classification schema and a synthetic test. It uses no speech, music, location or driver data. The key is only the HTTPS authorization credential. Redirections are rejected. There is no secondary provider or VELOX relay.
- During normal use, explicit “Ask OpenAI” activation and saved consent are both required. A limited English vocabulary restricts outbound text to one supported command. Known local commands run first. The app sends no audio, wake listening, stored context, personal names, routes, contacts, track IDs or profile IDs. Requests specify `store: false`. OpenAI's processing, retention and charges follow its own policies.
- The provider can propose one allowlisted media volume, mute, local playback, dashboard or map-app action. No free-form tools, vehicle control, outgoing call, route edit, sharing, credential change or scene execution is available to the provider. Proposals must match the allowed input category. Malformed, incomplete and multiple responses fail closed.
- Confirmation checks the exact pending request, current owner, permissions, audio mode, visible unlocked activity, clock and current playback or navigation target. Leaving Home, interruption, cancellation or target changes discard pending work. An expired response cannot replay an action.
- The app stores the selected model, key and successful test time together under a per-owner hardware-backed Android Keystore key in app-private no-backup storage. The protected file is authenticated against that owner and the OpenAI destination. No plaintext fallback is available. Storage requires recent Android device authentication, currently five minutes. If access expires, use local voice and unlock again when parked.
- Draft input is masked, held only in memory and excluded from saved instance state. The settings window uses Android screenshot protection. An untrusted keyboard, compromised OS or malicious firmware may still observe typed input.

## Integration and verification

The assistant belongs to the active personal driver. Guest, locked and temporary journal sessions cannot send online requests. Switching drivers cancels pending work and discards draft values. Removing a driver clears their protected OpenAI settings as part of local deletion. A driver PIN by itself cannot unlock the Android Keystore.

Run `./gradlew --offline --max-workers=1 :app:testReleaseUnitTest` with the Android build cache available. The unit suite uses synthetic requests and responses and no real provider keys. Before release, verify the hardware-backed lock, protected screen, cancellation during slow networking, process restart, lock removal, driver switching, deletion, physical microphone availability and a user-authorized provider test on a stationary test rig.

This slice covers OpenAI, on-device push-to-talk and bounded single commands. Other providers, offline recognition on older Android versions, wake detection, wheel activation, multi-step dialogue, calls and itinerary changes remain separate work.
