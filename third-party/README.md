# Tool and skill provenance

The repository contains the following third-party developer resources. Their licenses cover the corresponding resources only. Original car meshes are generated in the repository. Logos shown during development and in demonstration media identify their respective makes.

| Source | Revision and contents | Terms |
|---|---|---|
| [Graphify](https://pypi.org/project/graphifyy/0.9.137/) | graphifyy 0.9.137, Codex skill and references | [Apache 2.0](graphify/LICENSE), [prior MIT](graphify/LICENSE-MIT) and [notice](graphify/NOTICE) |
| [Ponytail](https://github.com/DietrichGebert/ponytail/tree/c01848810e995f356b91dfcf5d1d24fa8c5dda67) | c018488 · ponytail and ponytail-review | [MIT](ponytail/LICENSE) |
| [UI/UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/tree/c5bf3c9af7498dd38ffc0cf74b3c244208d42ea6) | ui-ux-pro-max-cli 2.15.0 offline Codex skill and design data | [MIT](../.agents/skills/ui-ux-pro-max/LICENSE) |
| [GitHub Spec Kit](https://github.com/github/spec-kit/tree/v1.5.1) | v1.5.1 · generated Codex skills, workflow, scripts and templates | [MIT](github-spec-kit/LICENSE) |
| [Android](https://github.com/android/skills/tree/c3391a1fd07434c7d4e4b34838cbca26e5f569d0/jetpack-compose) | c3391a1 · adaptive and jetpack-compose-performance | [Apache 2.0](android-skills/LICENSE.txt) |
| [Anthropic](https://github.com/anthropics/skills/tree/719bc4d770751e89b8937629f83a2f87bcdef070/skills/frontend-design) | 719bc4d · frontend-design | [Apache 2.0](../.agents/skills/frontend-design/LICENSE.txt) |
| [SceneView](https://github.com/sceneview/sceneview/tree/ff311a774721c47f23cf4c794319611340e423a0/agents/sceneview) | ff311a7 · sceneview for v4.88.0 | [Apache 2.0](sceneview-sceneview/LICENSE) and [notice](sceneview-sceneview/NOTICE) |
| [shadcn/ui](https://github.com/shadcn-ui/ui/tree/00d00f6a6c64c5854dcfa5be1351d9f00c57383c/skills/shadcn) | 00d00f6 · shadcn with supporting examples | [MIT](shadcn-ui-ui/LICENSE.md) |
| [Matt Pocock](https://github.com/mattpocock/skills/tree/558baad362af1352fb24c7998d758ba15ed8d581/skills/productivity) | 558baad · grill-me and grilling | [MIT](mattpocock-skills/LICENSE) |

The selected upstream skill directories are copied from the linked revisions. Check the source and license of any update before replacing them. Review any project-modifying command a skill suggests against the current task. The local velox-design-system skill points to the VELOX documents. Superpowers is supplied by the Codex session and is independent of this checkout.


## Website and artwork

The [web manifest](../web/site/package.json) and lockfile pin dependencies. Three.js and its GLTFLoader, OrbitControls and PMREMGenerator modules drive the studio. Fontsource packages provide Manrope and Space Grotesk under the SIL Open Font License and Syncopate under Apache 2.0. The original mountain-road and concept car illustrations were generated for VELOX. The [Blender source](../assets/vehicle-art/generate.py) produces vehicle studies and seven generic body previews. No manufacturer CAD is included.

[Simple Icons 16.42.0](https://www.npmjs.com/package/simple-icons/v/16.42.0) provides 17 symbol outlines used in the chrome studies. See the [CC0 collection license](simple-icons/LICENSE.md), [disclaimer](simple-icons/DISCLAIMER.md) and [per-mark sources](simple-icons/sources.json). Other profiles use local vector drawings with the [car-brand-logos reference collection](https://www.npmjs.com/package/car-brand-logos/v/1.0.0) as a visual reference. Its [trademark notice](car-brand-logos/LICENSE) excludes image rights. See the [emblem notes](../assets/vehicles/README.md) for variants and additional references. All marks identify their respective brands. No manufacturer endorsement or permission is implied. Authorize each mark by territory before enabling it in a public build.
