# VELOX system architecture

**Decision baseline · 2026-12-29**\
The cockpit is the authority for a drive. A driver starting offline can launch Home, listen to local audio, issue basic voice commands and navigate inside a downloaded area. An account adds recovery and online services. The public website will deliver the first signed installer when published and lets a driver review a panel sign-in from a phone when services are connected.

This is the implementation design. Service contracts describe intended behavior. Hardware qualification, hosted deployment and regional coverage require separate evidence. The [constitution](../../.specify/memory/constitution.md) governs all surfaces.

## Deployment and trust boundaries

```text
                    AFTERMARKET ANDROID PANEL
 ┌────────────────────────────────────────────────────────────────┐
 │ Compose Home  ·  buttons  ·  voice  ·  scenes  ·  guest requests│
 │             ↓ typed commands checked on the panel               │
 │      profile + permission + capability + safety + consent       │
 │             ↓ approved actions          ↑ verified outcomes     │
 │ media   navigation   graphics   device adapters   update manager│
 │   Room · DataStore · Keystore · regional assets · local models  │
 └─────┬───────────────────┬───────────────────────┬──────────────┘
       │                   │                       │
       ▼                   ▼                       ▼
 Android and factory   Driver-selected       Optional HTTPS services
 interfaces            AI endpoint           and approved downloads
                                                   │
 Public site  ·  passenger browser  ·  admin UI     │
             │                                     │
             ├── Supabase Auth                     │
             ├── Authorized Realtime channels      │
             ▼                                     ▼
   Vercel Hobby · Rust API ────────────── Cloudflare R2
             │                           public maps and assets
             ▼                           separate private backups
   Supabase PostgreSQL
   accounts, sync revisions, quotas, sessions and managed rollouts
```

- The **Android app** owns driver identity in the current session, media, routing, local storage, confirmation and final execution. The factory retains cameras, warnings and physical vehicle controls.
- The **public site** enables distribution, sign-in and a local-only vehicle preview at `/garage`. The **passenger app** can request a permitted song. The **admin console** manages entitlements and publication. No browser can issue a general cockpit command.
- The **Rust API** is a stateless modular monolith on Vercel with typed interfaces and durable transactions. PostgreSQL stores shared state. Realtime carries scoped change notifications. Large objects travel directly to or from object storage after authorization.
- **GitHub Releases** serves the public stable update feed and signed APK directly to compatible panels. A separate [managed channel](contracts.md) can restrict test access or stage deployments.
- The **build environment** prepares signed APKs, optimized assets and coherent region editions. Production signing material stays outside application, browser and repository content.

## Reading and implementation map

| Topic | Design reference | Feature ownership |
|---|---|---|
| Home, graphics, media and panel safety | [Android and hardware](android.md) | 001–003, 005–007, 014–016 |
| Map data, routing and trip state | [Navigation](navigation.md) | 004, 010, 015 |
| Local recognition, AI and scene actions | [Voice and automation](voice.md) | 008, 009, 014 |
| Website, authentication and Rust services | [Cloud and web](cloud.md) | 011–013, 016, 017 |
| Local ownership, backup, conflict and deletion | [Data and synchronization](data.md) | 005, 008–014 |
| HTTP and realtime boundaries | [Service contracts](contracts.md) | 004, 010–013, 016, 017 |
| Decision records and evidence limits | [Architecture decisions](decisions.md) | All surfaces |
| Repository, delivery order and verification | [Delivery](delivery.md) | All surfaces |

## Failure isolation

| Failure | Containment | Recovery condition |
|---|---|---|
| Slow model, heat or graphics fault | Keep the dock and directions responsive. Scale the car independently. | Resume richer rendering after sustained headroom or a successful reload. |
| Factory takeover | Yield immediately, invalidate pending sensitive prompts and release competing audio. | Refresh real device state and current eligibility before restoring the view. |
| Network, provider, quota or Vercel pause | Preserve local operation. Mark affected services unavailable and retain permitted pending edits. | Revalidate device access, consent, quota and freshness before retrying. |
| Repeated passenger message | Deduplicate by session and request on the panel. | Return the stored outcome or current session status. |
| Interrupted map or application download | Keep the working edition or installed package. | Resume against unchanged metadata, reverify and activate only in an eligible state. |

The [non-functional requirements](../quality/non-functional-requirements.md) set the budgets for each boundary. The [product journeys](../product/user-journeys.md) test how the boundaries behave together.
