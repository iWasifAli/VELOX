# Frontend decisions

These choices cover the three interfaces and vehicle art pipeline. They are decisions for implementation. The repository currently contains product specifications and design tooling. Backend architecture, routing and data vendors, authentication design and hardware adapters remain separate planning work.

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

## Web surfaces

Use React and TypeScript with Vite, Tailwind CSS, shadcn/ui components built on Radix primitives, Lucide symbols and Motion. Use TanStack Table for admin policy and usage grids. The passenger page prioritizes prompt loading on a phone and accurate queue feedback. The admin console prioritizes explicit change scope, keyboard operation and audit history. Neither needs a live 3D runtime.

Share semantic color, typography, shape and motion roles across platforms. Retain platform-native implementation of input, focus and navigation. Source and license the actual component versions when the applications are scaffolded. Review generated components and lock dependencies before shipping.
