---
name: velox-design-system
description: Use when designing or reviewing VELOX cockpit controls, vehicle scenes, themes, motion, passenger pages or admin interactions.
---

# VELOX design review

Start at the repository root. Read docs/design/design-system.md and docs/design/accessibility.md, then the relevant feature in docs/product/requirements.md. Apply .specify/memory/constitution.md across the interaction.

1. Identify the surface, driver state, current task and verified capabilities. Sketch the same task on the lowest supported display and the largest.
2. For cockpit work compare idle Home, guidance, a call during a turn, camera takeover and lost data. Keep essential control placement, units and one-touch reach. Never invent a reading or substitute a decorative model for a trustworthy indicator.
3. For themes follow docs/design/themes.md and docs/design/motion.md. Compare day and night, reduced motion, left and right driver positions. Preserve context on every interruption.
4. For vehicle art use docs/design/3d-guidelines.md. Verify provenance, part identity, loading failure and still fallback. Test controls while loading.
5. For passenger and admin views enforce their role boundaries, labeled status, keyboard or touch access and empty, blocked, pending and recovery states. Use the actual shared visual roles.
6. Report what was verified against docs/quality/performance.md and the applicable journey. Distinguish a proposed design from measured results. Call out missing hardware or coverage evidence.
