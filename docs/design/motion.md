# Motion and interruption rules

Movement must answer a driver action, convey a verified change or belong to a parked experience. Every animation has an exit.

| Context | Allowed | Trigger to stop or simplify |
|---|---|---|
| Launch and wake | Optional short parked introduction after Home is usable | Touch, reduced motion, movement, uncertain state or factory takeover |
| Driving | Immediate press feedback, restrained instrument updates, local focus change | Lost data, performance pressure or a higher-priority event |
| Route change | Brief transition into guidance while controls remain fixed | Call or warning, cancelled route or superseding instruction |
| Voice | Visible listening, processing and confirmation states, concise result | Tap cancel, call, profile change, permission loss or expired request |
| Garage | Direct orbit, zoom, material changes and lighting preview while parked | Leave editor, loss of eligibility or factory takeover |
| Passenger | Pending request becomes accepted or unavailable | Expiry, denial or network failure |
| Admin | Focus moves to changed setting and affected scope | Validation failure or reduced motion |

## Motion budget

The first visible touch response belongs within the 100 ms target. Show it before any remote result. If an action is still pending, give feedback without claiming success. Keep repeated gauges stable when data is stale. Decorative movement cannot run beneath a camera or cover a maneuver.

Reduced motion uses direct state changes or a short opacity transition. Disable camera sweeps, parallax, looping glows, spring travel and animated introductions. Keep state information, direct manipulation while parked and confirmation behavior equivalent.

### Voice turns

During an active command, cyan follows microphone energy. During processing, violet moves slowly. During a reply, violet follows spoken timing where available and uses a separate motion pattern for visible suggestions. Keep the label, action and cancel control legible with color removed. Never feed passive wake audio into the effect. A large view belongs on the stationary dashboard. Reduce it to a compact indicator in motion and omit it when the route review needs the space.

Verify on each supported tier with a quiet pause, a loud command, a provider delay, a proposal, a spoken route review and cancellation. Repeat with reduced motion, an incoming call and a locked screen. Check that the last microphone peak cannot drive a reply and that no animation continues behind an interruption.

## Interruption order

1. Factory safety functions preempt every VELOX view. Do not replay interrupted actions or introductions when the factory returns control.
2. Maintain current guidance and compact call handling together where the panel permits. Suspend voice assistance. Use visual directions by default during calls.
3. Resume the appropriate view with the latest state. Respect manual playback changes and invalidate old confirmations.
4. Drop stale suggestions. Defer fresh optional suggestions until the driver has no competing maneuver or interruption.

Test rapid reversals, repeated screen exits, motion changes during previews and a call arriving mid-request in the [cross-feature journeys](../product/user-journeys.md).
