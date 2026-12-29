# Accessible driving and companion experiences

Use the following design review defaults in addition to the [safety specification](../../specs/014-safety-privacy/spec.md). Use these checks for evaluation. Road safety requires separate validation.

| Check | Pass condition |
|---|---|
| Touch | Start with at least 48 dp targets on Android and enlarge high-frequency controls for actual reach. Validate physical size on the panel. No overlap or required precision gestures while driving. |
| Contrast | Target at least 4.5 to 1 for normal text and 3 to 1 for large text, essential icons and meaningful boundaries. Measure against the worst background frame. |
| Identification | Labels, shapes or icons convey availability and selection beyond color. Voice, media mute and microphone mute remain distinguishable. |
| Focus | Every actionable item has an accessible name, current state and predictable focus order. Return focus to the invoking control after a dialog. |
| Readability | Units and primary actions remain visible with larger system text. Long names truncate away from route instructions, never over them. |
| Alternative input | Essential actions stay available by touch with the microphone disabled. Honor supported wheel buttons. Keyboard-only operation works on the admin console. |
| Movement | Reduced motion preserves every task and status. Eliminate flashing effects, forced sweeps and moving backgrounds behind directions. |
| Driver side | Controls are within reach from either side. Text, symbols and geographic orientation retain their meaning. |

### Review in context

Check daytime glare and a dark cabin on a physical panel. Review all themes, calls during guidance, error text and no-fix states. Use screen reader navigation on Home, passenger requests and admin forms. Announce a state change once. Never repeatedly announce changing speed, countdowns or loading animation frames.

Keep permission recovery and cancellation understandable. A driver must always be able to stop the assistant, dismiss a suggestion or return to safe controls even when an external service fails.
