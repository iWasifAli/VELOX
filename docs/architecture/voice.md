# Voice, AI and automation

## The panel executes each action

```text
Push to talk · supported wheel button · optional local wake phrase
         ↓
On-panel speech recognition
         ├─ recognized local intent ────────────────────┐
         └─ authorized AI request → structured proposal │
                                  ↓                     ↓
             Local command validation and safety controller
                                  ↓
        Driver confirms when required → execute → report outcome
```

Every action uses the [same local dispatcher](android.md) as touch. The online model has no privileged path to Android APIs, credentials, physical controls or account actions. Explicit action types, valid arguments and authorized targets bound what the assistant can request.

## Offline first

- Use Vosk Android with a compact English model. Validate the candidate model's distribution rights, vocabulary, memory, wake accuracy and performance under cabin noise before packaging. Warm it after Home accepts input.
- Support local volume adjustment, mute, play/pause, next, Home and cancellation without a provider or network. Use a constrained grammar with an unrecognized outcome. Preserve touch commands and explain unavailable recognition.
- Keep the wake phrase opt-in, visible only within a foreground VELOX experience and processed on the panel. Show microphone, listening, processing and cancellation states. Release capture on incoming calls, loss of permission, app background or protected lock. Never upload ambient listening.
- Use an installed offline voice and short original fallback cues for navigation. Respect interruption priority and visual-only directions during calls.

## Personal providers

Each profile can configure one active provider and model from OpenAI, Gemini, Claude, Ollama or an OpenAI-compatible custom endpoint. Configure, test or remove access on an unlocked panel. Show the destination, potential provider charges and authorized context categories. The driver may decline AI and still navigate or speak local commands.

Use a dedicated client per provider. Verify HTTPS and the chosen destination, disable cross-host credential forwarding and permit keyless HTTP only for loopback. A local-network Ollama server on a different machine still requires trusted HTTPS. The protected on-panel credential travels only as needed to authenticate that destination. No VELOX relay, prompt embedding, admin view, cloud copy or diagnostic export may receive it.

One tap tests the selected endpoint and model using synthetic, minimal input. Return a specific result for reachable and valid, connectivity or timeout, rejected credentials, unavailable model, exhausted allowance and inconclusive provider response. Cancellation stops the request and ignores a late reply. Never silently switch to another provider.

## Requests and scenes

1. Activate deliberately. Classify known local actions before sending an authorized request. Limit remote context to what this interaction requires within existing consent. Keep follow-up context temporary and scoped to the same driver.
2. Parse a typed proposal. Reject malformed, unsupported or out-of-scope actions, and ask about ambiguity. Validate every sub-action independently. Never accept free-form executable content.
3. Apply ordinary reversible commands where authorized. Describe the proposed call target or route change and wait for specific approval. A changed target, interrupted session or 15-second timeout cancels approval. Personal sharing and private changes also require an unlocked driver’s approval.
4. Report what actually happened. If the volume changed but a station search failed, say so. Never replay unconfirmed or stale requests after reconnect, wake or a profile switch.
5. Apply the same checks to Drive Scenes. The scene preview must not call, disclose or change the trip. One-tap Undo reverses only eligible changes untouched since activation. Preserve manual changes and report skipped settings.

Contextual suggestions use permitted time, phone connection, location, saved places, route, weather and traffic. Present one relevant suggestion with its reason outside critical maneuvers or interruptions. Require an explicit choice. Suppress duplicate cues during a continuous event and dismissed suggestions for that trip. Guest mode exposes no saved personal routines.

Qualification includes the [assistant tests](../../specs/008-ai-assistant/spec.md), [scene tests](../../specs/009-drive-scenes/spec.md) and mixed-outcome journey J04. Measure local response from completed recognition separately from speech decoding and provider delay.
