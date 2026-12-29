# VELOX

An open-source Android cockpit for aftermarket car panels, designed around one-touch driving controls, personalized 3D vehicles and offline navigation.

**Project status** · Product specifications ready for review. Application development and physical panel qualification have not started.

## Read the product

| Start here | What you will find |
|---|---|
| [Vision](docs/product/vision.md) | Drivers, scope and the experience VELOX aims to deliver |
| [All 15 specifications](docs/product/requirements.md) | Linked feature index, access rules and fallback behavior |
| [Decision register](docs/product/decisions.md) | All 53 interview answers and three subsequent product decisions |
| [Ten complete journeys](docs/product/user-journeys.md) | Cross-feature behavior from cold start to parking |
| [Constitution](.specify/memory/constitution.md) | Safety, offline access, privacy and release principles |

### Design and release

- [Design system](docs/design/design-system.md) · [Six themes](docs/design/themes.md) · [Motion](docs/design/motion.md) · [Vehicle art](docs/design/3d-guidelines.md) · [Accessibility](docs/design/accessibility.md)
- [Frontend choices](docs/design/frontend.md) · [Skill sources and licenses](third-party/README.md)
- [Compatibility](docs/quality/compatibility.md) · [Performance protocol](docs/quality/performance.md) · [Release criteria](docs/quality/release-criteria.md)

## Work with Spec Kit

GitHub Spec Kit 1.5.1 is initialized for Codex in skills mode. The versioned templates, workflow, shell scripts and [project skills](.agents/skills/) travel with the checkout. In another environment install the CLI with `uv tool install specify-cli==1.5.1` if needed. Open Codex at the repository root to discover the skills. Preserve this project's existing configuration during upgrades.

Each numbered feature owns its specification and a separate requirements checklist. For example, open [Home](specs/001-launcher-dashboard/spec.md) and its [review](specs/001-launcher-dashboard/checklists/requirements.md). Select one feature for downstream Spec Kit work in the shell used by the agent.

```bash
export SPECIFY_FEATURE_DIRECTORY=specs/001-launcher-dashboard
.specify/scripts/bash/check-prerequisites.sh --paths-only --json
python3 tools/check_specs.py
```

The path check is read-only. For a persistent selection in this checkout, store the chosen relative directory in the local, ignored `.specify/feature.json` file under `feature_directory`. Check the selected path before invoking a skill. Revisit one feature with `$speckit-clarify` or add a new feature with `$speckit-specify` after clearing any directory override. Reserve `$speckit-plan` and `$speckit-tasks` for implementation planning. No application plan or code has been generated.

## Build the reading edition

Run `python3 tools/check_specs.py` for feature resolution, structure, link and decision checks. To regenerate the self-contained searchable HTML book, run `python3 tools/build_reader.py` with Pandoc 3 and Python lxml installed. Open `build/VELOX-Specifications.html` locally. Markdown is the source of truth.

The first public release requires evidence across all feature groups. The open-source license for VELOX itself, asset distribution rights and regional data agreements must be finalized before publication.
