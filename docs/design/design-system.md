# VELOX design system

**Design objective** · A driver can use a familiar control in a new theme without searching for it. Personal expression comes from the instruments, vehicle, lighting and materials.

## Cockpit anatomy

A landscape example for a driver on the left, with a route and an active call. The sketch shows importance and grouping. Actual sizing follows available space.

```text
┌─────────────────────────────────────┬──────────────────┐
│  Turn left in 350 m                 │  54 km/h         │
│  Station Road                       │  GPS             │
│                                     ├──────────────────┤
│         Active route map            │  Call   02:16    │
│                                     │  Mute mic   End  │
│  16 min      12 km      ETA 18:20   │  Audio paused    │
├─────────────────────────────────────┴──────────────────┤
│  Voice    Home    Map    −    +    Mute    Play   Next │
└────────────────────────────────────────────────────────┘
```

- **Primary area.** Place a legible speed readout on the driver’s side. On a wide screen, show the primary vehicle alongside it. The Modern theme uses the website’s alpine scene when there is no selected car. Directions occupy the largest area during guidance. Keep the next turn visible above secondary information. Arrival restores the vehicle without discarding the trip.
- **Driver controls.** Put voice and frequent actions near the driver. Preserve the selected order and physical position within a layout. A compact call strip must differentiate microphone mute from entertainment mute. Emergency and factory surfaces always take priority.
- **Supporting information.** Show time, phone and source status, relevant pins and available supplemental instruments. Remove nonessential artwork before shrinking action targets. A speed reading always carries its unit.
- **Other shapes.** Stack the primary and secondary areas on a tall display. Use a side region for extra context on ultrawide panels. Choose a near-edge dock or two fixed rows at constrained widths. Any supported layout must keep default essentials visible without a swipe. Mirror driver reach, never the writing or map geography.

## Reusable visual roles

| Role | Responsibility | Invariant |
|---|---|---|
| Instrument | Speed, duration, distance and clock | Stable numeral widths, visible units, explicit unavailable state |
| Primary action | Dock, answer, dismiss or confirm | Distinct icon and accessible name, clear pressed state |
| Status | Source, call, GPS, voice and connectivity | Text or shape in addition to color |
| Material | Dashboard layers, bezels and vehicle stage | Keep content readable over the brightest frame |
| Accent | Selected item, route or active preset | Never repurpose a warning treatment as decoration |
| Interruption | Incoming call, warning or confirmation | Clear subject, consequence, cancel and return path |

Use the same names for controls across touch, voice help and accessibility labels. Separate button feedback from confirmed outcomes. A factory shortcut should say “Open radio” when direct tuning is unavailable.

## Three surfaces

**Cockpit.** Glanceable instruments, large touch areas and a stable dock. Use a responsive grid for Settings, with an icon and text on each tile. Keep optional setup dismissible. Give editors room for preview, reset and cancel without disrupting the running trip.

**Passenger phone.** Open directly to the approved music selection after host approval. Use compact artwork, a prominent search field and request feedback. Provide distinct waiting, accepted, unavailable and closed states. Do not expose the surrounding cockpit.

**Admin console.** Organize by service and account. Keep value, unit, reset, effective override, expiry and impact visible together. Compare changes before applying them. Show an audit trail with private content excluded. Include a narrow-screen view and keyboard navigation.

All three share brand typography, semantic colors, spacing rhythm and familiar icon meanings. The [themes](themes.md), [motion guidance](motion.md) and [accessibility checks](accessibility.md) define their limits.
