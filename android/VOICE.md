# Optional voice providers

Tap **Voice** on a supported Android 12 or newer panel and speak one short command. Tap again to cancel. “Volume down”, “mute”, “next track”, “show dashboard”, scene names and other supported local commands work with the on-device recognizer. Touch controls remain available without microphone access, a compatible recognizer or internet. Online interpretation starts disabled.

“Find a petrol station on my route” uses the current offline map and local speech. A [fuel stop review](MAPS.md#ask-for-a-fuel-stop) requires active offline guidance and explicit approval after the spoken proposal. Each follow-up needs another tap on **Voice**. The search works independently of provider configuration or key validity.

## Choose one provider

Park, unlock the panel and select a personal driver. Open **Settings → Voice providers**. Choose one provider and enter a model ID available to you. No VELOX account is required. The panel sends requests directly to the selected service, which may charge you and retain your requests.

| Choice | Destination | Authentication | Spoken prefix |
|---|---|---|---|
| OpenAI | https://api.openai.com/v1/responses | Personal API key | Ask OpenAI |
| Gemini | https://generativelanguage.googleapis.com/v1beta/models/ followed by the chosen model and its generateContent method | Google AI API key | Ask Gemini |
| Claude | https://api.anthropic.com/v1/messages | Anthropic API key | Ask Claude |
| Ollama | Your server’s /api/chat endpoint | Optional bearer key over HTTPS | Ask Ollama |
| OpenAI compatible | Your server’s /v1/chat/completions endpoint | Bearer key, optional on the panel’s IPv4 loopback | Ask Custom |

For Ollama and compatible services, enter the server origin with any required port and optional path prefix. For example, `https://models.example.org:9443/gateway` becomes `https://models.example.org:9443/gateway/v1/chat/completions` for a compatible service. You can also enter the complete endpoint. Avoid usernames, passwords, query strings and fragments. Review the full destination before entering a key. Changing the server or provider discards the draft credential and the previous test.

A different computer on your own network still requires trusted HTTPS. Only a keyless server running on the panel itself may use HTTP. Use the exact IPv4 address `127.0.0.1`, for example `http://127.0.0.1:11434`. Check which local app runs that port. A different local service could receive requests if it later takes over the port. VELOX does not install or start the model server.

1. Use a trusted panel and keyboard. Supply your own key if needed. The provider’s example model is a starting point. Account access and model availability vary.
2. Read the destination and disclosure. Tick the consent box and tap **Test API**. This sends a neutral classification prompt, the chosen model and protocol settings. It includes no speech, recorded audio, location, contacts, trip data, media details or driver identity. The model must return the expected neutral result. A connection alone cannot pass.
3. Choose **Enable** after a successful test. This replaces the active setup for this driver. A failed or cancelled test leaves the active configuration intact. **Remove key and settings** deletes the panel copy after confirmation. Revoke a lost key with the provider too.
4. Return Home, tap Voice and say the matching prefix followed by one supported command, such as “Ask Gemini, could you make the music a little quieter?” No request goes to another provider if the prefix differs. Confirm the displayed action within 15 seconds or dismiss it with **Cancel** or **Voice**.

## Privacy and safety

- Local commands take priority. Only recognized words for one supported command may leave the panel after explicit activation. Names, addresses, routes, contact lists, stored context, playback IDs, profile IDs and audio stay off the request. Keys are sent only in the authentication header for the selected destination. The panel rejects redirects and uses no VELOX relay. OpenAI requests set `store` to false. Provider retention policies still apply.
- One completed response from the requested model can propose a media volume, mute, local playback, dashboard or map-app action. Multiple responses, tool calls, malformed replies and commands outside the requested category fail closed. No provider can place calls, issue vehicle commands, edit routes, share data or change credentials.
- Confirmation rechecks the request, active driver, foreground and lock state, microphone permission, call state, elapsed time and current playback or navigation target. Cancellation, interruption, profile changes and stale targets discard pending actions. Nothing retries against a different destination.
- Private no-backup storage encrypts the provider, destination, model, optional key and successful test time together under a driver-specific Android Keystore key. Stored API keys require hardware-backed protection and recent Android screen-lock authentication, currently five minutes. A driver PIN alone cannot authorize this key. Keyless configurations use a separate encryption key and remain usable without a secure device credential on an unlocked personal profile. Existing OpenAI records retain their original destination.
- Draft keys are masked, held only in memory and excluded from saved instance state. Android screenshot protection covers the settings page. An untrusted keyboard or compromised firmware may still observe typed input. Guest and temporary journal sessions cannot use personal providers. Driver deletion removes both storage keys and the settings file.

## Verification

The release unit suite uses synthetic responses for all five protocols. Run `./gradlew --offline --max-workers=1 :app:testReleaseUnitTest` with the Android build cache available. Before release, verify model compatibility with an authorized test account, on-panel loopback behavior, TLS failures, cancellation, screen locking, microphone interruptions, hardware-backed key access, restart and driver removal on stationary hardware. Wake detection, wheel activation, open-ended dialogue and general-purpose dictation remain separate work.
