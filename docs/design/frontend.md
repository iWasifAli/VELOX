# Frontend decisions

VELOX has four interfaces. The public website is implemented in `web/site`. The cockpit, passenger music experience and admin console are specified separately. See the [system overview](../architecture/overview.md) for service and hardware boundaries.

## Android cockpit

| Selected component | Job | Design constraint |
|---|---|---|
| Kotlin and Jetpack Compose | Native Android Home, settings, gestures and layout | Keep touch targets stable while the model loads or a route appears |
| Material 3 and Material Symbols | Interaction foundations, controls and recognizable icons | Apply VELOX styles and accessible labels throughout |
| Compose Canvas and Animation | Custom dials, progress, indicators and meaningful transitions | Use fresh data, preserve units and honor reduced motion |
| [SceneView 4.88.0](https://github.com/sceneview/sceneview/tree/v4.88.0) | Vehicle scene, parts, camera and interaction | Use the 3D-only Android module, render on demand and release hidden scenes |
| [Filament 1.77.3](https://github.com/google/filament/tree/v1.77.3) | Physical materials, glTF loading and light | Keep the supported runtime and compiled materials aligned |

The [published SceneView package](https://repo.maven.apache.org/maven2/io/github/sceneview/sceneview/4.88.0/sceneview-4.88.0.pom) pairs these releases. Its [maintainer notes](https://github.com/sceneview/sceneview/blob/v4.88.0/gradle/libs.versions.toml) flag screen-exit problems with newer Filament builds. Upgrade them together after lifecycle and performance regression tests. SceneView's [declared minimum](https://github.com/sceneview/sceneview/blob/v4.88.0/sceneview/build.gradle) is Android API 24. That library floor alone cannot establish supported hardware.

Use a native launcher and a dedicated model surface. Direct Filament would require additional ownership of scene interaction and lifecycle. An embedded game engine would introduce a second application runtime for a single model. The selected approach lets controls, playback and guidance stay functional while model work is deferred or disabled.

## Art production

Use [Blender](https://www.blender.org/) and its glTF exporter, [glTF Transform](https://github.com/donmccurdy/glTF-Transform), [Khronos validation](https://github.com/KhronosGroup/glTF-Validator) and [KTX2](https://github.com/KhronosGroup/KTX-Software) where tested. Follow the [vehicle pipeline](3d-guidelines.md). The source artwork and processing rights belong in an asset register before shipment.

## Public website

The [public website](website.md) uses React, TypeScript, React Router and Vite with the Tailwind CSS plugin and custom responsive CSS. The lockfile in `web/site` pins installed packages. Keep the initial page light and load task-specific modules when needed.

| Component | Responsibility |
|---|---|
| Radix Dialog, Lucide React, Motion | Accessible menu and feature dialogs, recognizable icons and brief transitions respecting reduced motion |
| Fontsource | Local Space Grotesk, Manrope and Syncopate font files |
| Supabase JS and Zod | Email code verification and session management, input and invitation response validation |
| jsQR | On-device QR decoding from a camera frame or selected image |
| Three.js, GLTFLoader and OrbitControls | Optional, user-requested GLB preview. Keep the WebP poster and selected paint swatch usable without it |
| [Emblem studies](vehicle-catalog.md#art-badges-and-publication) | Pre-rendered transparent chrome marks for local previews. Production filters approved makes before bundling. An unavailable mark leaves the model unbadged. |
| Vitest and Playwright | Unit and browser checks. The QR test generator and mocked provider responses stay in test code |

Use UI/UX Pro Max to review hierarchy, typography, responsive composition, accessibility and interaction states against the [design system](design-system.md). Keep [vehicle identity and art rights](vehicle-catalog.md) separate from presentation choices. See `web/site/README.md` for the deployment settings and [service contracts](../architecture/contracts.md) for the scanner.

## Passenger and administrator interfaces

Plan React, TypeScript, Vite, Tailwind CSS, shadcn/ui components based on Radix primitives, Lucide and Motion for these surfaces. Use TanStack Table for admin policy and usage grids. The passenger phone prioritizes prompt loading, restricted music selection and accurate queue feedback. The admin console prioritizes explicit change scope, keyboard operation and audit history. Neither needs a live 3D runtime.

Share semantic colors, typography, shape and motion roles across platforms. Retain native input, focus and navigation behavior. Review generated components, licenses and locked dependencies before shipping.
