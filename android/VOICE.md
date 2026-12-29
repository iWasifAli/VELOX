# Offline English and optional voice providers

Tap the two-color **Voice** orb in the dock and speak one short command after the listening indicator appears. Tap again to cancel. Touch controls remain available without microphone access, a compatible recognizer or internet. Online interpretation starts disabled.

## Set a personal greeting

On Android 10 and newer, open **Settings → Welcome greeting** in your personal profile. Enter a spoken name such as **Mr. Wasif** and tap **Preview**. Switch on **Greet me at startup** and tap **Save**. Switch it off and clear the name to remove it. The name and last line stay local to this driver. The installed Android speech engine handles the name. Use an engine you trust with an installed offline English voice. Quality and pronunciation vary.

> Good morning, Mr. Wasif. I’m ready to assist you on a calm drive. Please fasten your seat belt.

Morning runs from midnight to noon, afternoon until 5 pm, then evening. The panel clock controls the greeting. One of eight reminders is picked at random, excluding the last line that started playing. A quiet original ascending chime accompanies the first 2.45 seconds. No microphone access or AI account is needed.

The welcome is off by default. It can play once at a cold launcher start or when the panel wakes after at least one minute of screen sleep. These events are proxies for a car startup. VELOX cannot read ignition on an unidentified panel. Select VELOX as Android Home only after qualifying the panel. A profile must be available within 30 seconds. Guest, a locked panel, a busy audio system, active guidance, a trip or a call can prevent playback. The automatic welcome can start before GPS is ready and stops if VELOX detects movement. The manual **Preview** works regardless of speed and GPS reception. Dock controls, loss of focus and audio interruptions stop the welcome.

## Ask for a track or a destination

On Home, tap the orb or use an active wake session. Try **“Play music Blue River on Spotify”**, **“Play jazz on YouTube Music”**, **“Play Morning Light on YouTube”**, **“Open map and set navigation to Islamabad”** or **“Take me home”**. To keep a title beginning with Music, say “Play the song Music Box on Spotify”. Save exactly one place named **Home** in Trips before using that shortcut.

VELOX parses these requests locally without asking an AI provider. An unlocked personal driver can review the exact request and tap **Send** within 15 seconds. Check what was heard, especially proper names, or tap **Skip**. Leaving the cockpit, cancelling or starting a call discards the review. End built-in guidance first.

The named installed app receives the title or destination and may use its own network, account and retention settings. Google Maps receives coordinates for Home only after confirmation. A supported player receives a playback request, otherwise **Search only** opens results in the same app where available. The app decides whether playback or guidance begins. There is no browser fallback. English speech accuracy varies by device, accent and cabin noise. Short requests such as “Take me home” can be easier for the local English model.

## Read the voice indicator

The cyan liquid-metal orb follows the level of an active voice command. It uses Android recognition callbacks or the existing offline sample buffer. Waiting for a wake phrase keeps the microphone notice visible without animating ambient sound. The indicator stores no recordings and requests no extra permission.

Violet marks the assistant’s turn. A slow pulse accompanies processing. A visible suggestion has a separate response animation. Spoken fuel-stop reviews can also follow word timing from the panel’s speech engine. Text suggestions do not turn on audio playback. Use the action label and cancel button to review a proposal. The orb never confirms it.

A wide dashboard can show a larger orb beside the speedometer. The compact indicator leaves room for speed, guidance and the dock. A tight route header prioritizes the review and cancel controls. **Reduce motion** keeps the signal static. The renderer targets up to 15 frames per second on the compact tier and 24 on other panels. Verify sustained performance on the intended hardware.

## Use a steering-wheel voice button

This shortcut starts off for every driver. On the unlocked panel, select your personal profile, grant microphone access in Settings and make sure Android on-device recognition or the offline English fallback is available. Choose **Enable wheel voice button** under **Steering-wheel voice button**. You can disable it in the same place. This setting stays with the driver on this panel and is excluded from layout backup.

On the dashboard, briefly press and release the dedicated voice button. Wait for the listening indicator, speak once and press again to cancel. A button press never approves a suggestion. Holding the button, a cancelled press, an interrupted call state, leaving the cockpit or selecting a different driver cannot trigger a delayed command. The same local recognition and optional provider rules as **Voice** apply. The button does not grant microphone permission or enable continuous listening.

Only a physical Android `KEYCODE_VOICE_ASSIST` delivered to this focused activity is eligible. Android or the vehicle firmware may keep the event, use another code or launch a factory assistant. In that case use **Voice** on the dock. VELOX does not request a default assistant role, remap volume, media, phone or camera keys, or monitor input in other apps.

## Install optional offline English

VELOX uses Android’s on-device recognizer first on supported Android 12 and newer panels. It needs no imported model. If it is unavailable, including on Android 9 to 11, a local driver can install an English fallback without linking an account.

1. Unlock the panel, select a personal driver and open **Settings → Offline English**. Open the [pinned Alpha Cephei ZIP](https://github.com/alphacep/vosk-android-demo/archive/a5e58ec399135f78325bd3e289849fc3fb57ce96.zip) in a browser, or download it separately and copy it to the panel. Keep it zipped. The download is about 40 MiB. Allow at least 85 MiB free after download.
2. Choose **Choose local ZIP**. After the file picker closes, return to Settings. Choose **Verify and install for all drivers**. The 14 English files occupy 70,898,965 bytes in private, no-backup storage. The selection grants no permanent storage access. You may delete the downloaded archive. **Remove English fallback** and confirm to remove the shared model.
3. Grant microphone access in Settings. Tap **Voice**, wait through **Loading English** and speak after **Listening** appears. Try “volume down”, “volume up”, “silence music”, “sound back on”, “play music”, “stop music” (pause), “next track”, “dashboard” or “never mind”. Use touch if the panel is busy or the phrase is unclear. The verified English pack can also transcribe named AI requests, scene names, phone tools and map commands. The same permissions, confirmation rules and target checks apply to both recognition engines.

Use the dock or a supported, enabled voice button for push-to-talk. The fallback requests transient exclusive audio focus, accepts one final high-confidence phrase and takes at most seven seconds of 16 kHz mono input within a ten-second interaction. Recognized audio stays on the panel. Only explicitly authorized text for a named provider can enter the AI path. Cancelling, leaving the cockpit, losing focus, a call or a locked panel stops the session. Active playback behavior depends on the panel’s audio focus implementation.

### Software and resource checks

- The [US English mobile model](https://github.com/alphacep/vosk-android-demo/tree/a5e58ec399135f78325bd3e289849fc3fb57ce96/models/src/main/assets/model-en-us) is copyright 2020 Alpha Cephei Inc under [Apache 2.0](https://github.com/alphacep/vosk-android-demo/blob/a5e58ec399135f78325bd3e289849fc3fb57ce96/COPYING). Only the listed files and their pinned lengths and SHA-256 digests are accepted. The installer streams at most 42 MiB, limits extra expanded data to 2 MiB and never runs code from the archive. Model integrity is checked again on each use.
- [Vosk Android 0.3.75](https://repo.maven.apache.org/maven2/com/alphacephei/vosk-android/0.3.75/) and [JNA 5.18.1](https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.18.1/) use Apache 2.0. See **Speech software licenses** for [notices](app/src/main/assets/voice/NOTICE.txt). Reviewed AAR SHA-256 values are `ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad` and `7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0` respectively. ARM64 native libraries add about 9.75 MiB before packaging. All ARM64 load segments in both AARs have 16 KiB alignment. Verify the final APK separately.
- For low-memory panels the recognizer loads only on demand. The start check requires at least 384 MiB of available memory above Android’s low-memory threshold. Only one model can run at once, and it closes after each request. This safety margin is an estimate. Measure cold start, native peak memory, command accuracy, call interruption, audio focus and 16 KiB page operation on stationary hardware before claiming panel support.

## Listen for a local wake phrase

Wake listening is disabled by default. Each session requires Android 10 or newer, an unlocked personal driver, the optional English pack, microphone permission, the Phone call indicator and a working Android Telecom service. End offline guidance first so wake listening cannot interfere with turn announcements.

1. In **Settings → Offline English**, open **Local wake phrase**. Use a preset or enter **Hey Cultus**, **Hey XYZ** or another English phrase starting with Hey or Hello. Use one to three words after the introduction. Tap **Save phrase**. The phrase stays with this driver and is excluded from layout backup. Saving it never turns on the microphone.
2. Choose **Listen for** beside the phrase. Wait for **Mic on**. Say the phrase alone, pause, then wait for **Listening** before the command. VELOX discards the wake audio and opens a separate capture. No action or provider request can originate from the wake phrase alone.
3. Local commands are the default. To allow a named AI request, select the optional checkbox for that session before starting. Configure the provider separately in Settings. Never use this option when other people or recordings could speak unwanted requests. Only an explicitly named, supported command can reach the enabled provider. The driver reviews its proposed action separately.
4. If the wake phrase is missed, tap the dock orb once and wait for **Listening**. Tap **Stop** beside **Mic on** to switch off wake listening, or **Stop** on the dock during a command. The session ends after one command, five minutes, a call, lock, focus loss or leaving the cockpit. Returning does not restart it. If the English model misses a name, try another spelling or a preset.

Android 10 and 11 use the verified local English pack for push-to-talk, supported wheel events and wake activation. During wake, the panel observes phone and screen events, recording silencing and audio mode. Android 12 and later can also report mode changes directly. A panel without reliable call detection must use push-to-talk.

The wake detector uses the verified local model, holds no playback focus while waiting, and resets acoustic decoding at least every 30 seconds of audio. Only a separate final utterance with every word at or above 0.90 confidence can wake it. The command window uses transient focus and the same seven seconds of audio as push-to-talk. Wake audio and its transcript are never saved or sent. A separately spoken command can send approved words to the named provider only with the session option and provider consent. Android's call indicators and audio modes vary by firmware. Verify actual microphone release on locking, a system dialog, leaving Home, Bluetooth calls and factory takeover. Run false-wake and missed-command checks with cabin noise and music on each panel. Synthetic voices do not establish on-road accuracy.

## On-device recognition

Both recognition paths can handle scene names and other supported local commands.

“Find a petrol station on my route” uses the current offline map and local speech. A [fuel stop review](MAPS.md#ask-for-a-fuel-stop) requires active offline guidance and explicit approval after the spoken proposal. Use **Voice** or the enabled voice button again for each follow-up. The search works independently of provider configuration or key validity.

## Choose one provider

Unlock the panel and select a personal driver. Open **Settings → Voice providers**. Choose one provider and enter a model ID available to you. No VELOX account is required. The panel sends requests directly to the selected service, which may charge you and retain your requests.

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

- Local commands take priority. For AI requests, only recognized words for one supported command may leave the panel after explicit activation. Names, addresses, routes, contact lists, stored context, playback IDs, profile IDs and audio stay off the request. Keys are sent only in the authentication header for the selected destination. The panel rejects redirects and uses no VELOX relay. OpenAI requests set `store` to false. Provider retention policies still apply.
- One completed response from the requested model can propose a media volume, mute, local playback, dashboard or map-app action. Multiple responses, tool calls, malformed replies and commands outside the requested category fail closed. No provider can place calls, issue vehicle commands, edit routes, share data or change credentials.
- Confirmation rechecks the request, active driver, foreground and lock state, microphone permission, call state, elapsed time and current playback or navigation target. Cancellation, interruption, profile changes and stale targets discard pending actions. Nothing retries against a different destination.
- Private no-backup storage encrypts the provider, destination, model, optional key and successful test time together under a driver-specific Android Keystore key. Stored API keys require hardware-backed protection and recent Android screen-lock authentication, currently five minutes. A driver PIN alone cannot authorize this key. Keyless configurations use a separate encryption key and remain usable without a secure device credential on an unlocked personal profile. Existing OpenAI records retain their original destination.
- Draft keys are masked, held only in memory and excluded from saved instance state. Android screenshot protection covers the settings page. An untrusted keyboard or compromised firmware may still observe typed input. Guest and temporary journal sessions cannot use personal providers. Driver deletion removes both storage keys and the settings file.

## Verification

The release unit suite uses synthetic responses for all five protocols. Run `./gradlew --offline --max-workers=1 :app:testReleaseUnitTest` with the Android build cache available. Before release, verify model compatibility with an authorized test account, on-panel loopback behavior, TLS failures, cancellation, screen locking, microphone interruptions, hardware-backed key access, restart and driver removal on stationary hardware. On a parked test panel, confirm that the wheel button actually delivers the dedicated event. Check hold, repeated key events, disabled input, profile changes, microphone revocation, factory camera priority and an incoming call. Open-ended dialogue and general-purpose dictation remain separate work.
