# VELOX project rules

## Resume and update the checkpoint

Read [handoff.md](handoff.md) before implementing changes. Compare its latest checkpoint with `git status -sb` and `git log -5 --oneline`. Follow the linked feature specification and the [constitution](.specify/memory/constitution.md).

Update and stage `handoff.md` **with every implementation**, before running Graphify. Record what changed and where, relevant requirement IDs and status changes, tests actually run and results, gaps, decisions, blockers and the exact next action. Replace obsolete instructions. Use Git history for older checkpoints. Keep secrets, personal data and machine-specific paths out of the file.

Run `python3 tools/check_specs.py` to check requirement coverage. The local review hook checks that implementation changes include a staged checkpoint. Reviewers must still verify its accuracy and distinguish simulations from live and hardware evidence.

## Required before every commit

Use the repository skills [Graphify](.agents/skills/graphify/SKILL.md), [Ponytail](.agents/skills/ponytail/SKILL.md) and [Ponytail Review](.agents/skills/ponytail-review/SKILL.md) for every change, including specs, assets and configuration. Follow the [constitution](.specify/memory/constitution.md). Keep changes small and complete. Preserve safety, accessibility, privacy and tests.

1. On a new checkout, run `tools/setup-review` to install the pinned Graphify CLI and enable the versioned Git hooks locally. Use the existing local graph to look up affected callers, data paths and tests as you work.
2. Stage only the intended files. Run `python3 tools/review.py` to build the local Graphify map of the staged snapshot. Inspect the report and relevant relationships using `.venv/bin/graphify query "subject"` or `.venv/bin/graphify callers NAME`. Read the staged diff, its callers and relevant specs directly. Structural analysis can miss documentation, assets, dynamic calls and runtime behavior.
3. Apply Ponytail and Ponytail Review to the change. Check correctness, safety, edge cases, performance, missing tests and unnecessary complexity. Run the relevant tests. Resolve blocking issues. Repeat from step 2 after any restaging.
4. Only after completing both reviews, run `python3 tools/review.py --approve TREE` with the printed tree ID. Commit normally. Report the checks and any remaining limits. Never approve unseen changes or skip the hook.

The pre-commit hook requires the current staged tree and parent to match the local review receipt. It checks that a review was acknowledged. A person or agent performs the judgment. Graphs and receipts stay local. No cloud uploads or AI credentials are needed.

## Commit slices and independent review

Write detailed Conventional Commits, one coherent change per commit. Use a subject such as `feat(garage): add year-specific previews`, a blank line, and a substantive body. Explain why, changes, verification and unresolved limits. Describe breaking changes explicitly.

Before pushing **every** outgoing commit, assign a separate agent who did not author the change. Have the agent review the exact commit in two passes. First trace behavior and check for regressions, scope and safety. Then independently recheck edge cases and test evidence, including fixes. Include documentation, binary assets, licensing and configuration when relevant. Rework any commit with unresolved findings locally and repeat both passes on its replacement. Follow the pre-commit process when amending. Do not rewrite published history.

The independent agent records each clean pass with `python3 tools/review.py --pass COMMIT 1` and later `python3 tools/review.py --pass COMMIT 2`. Only record a clean pass after doing the review. Receipts are local attestations for an exact commit. They cannot establish reviewer identity or prove the absence of defects. The pre-push hook requires both receipts, including on the first push. Do not override the review hooks.
