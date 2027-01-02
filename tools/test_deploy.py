"""Run the deployment script against local CLI doubles, never real services."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class DeploymentTests(unittest.TestCase):
    def test_only_current_successful_builds_are_promoted(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name, script in {
                "gh": 'if test -e calls; then echo "$AFTER"; else echo "$BEFORE"; fi',
                "vercel": 'echo "$@" >> calls; echo "$RESULT"; exit "$STATUS"',
            }.items():
                path = root / name
                path.write_text("#!/bin/sh\n" + script + "\n")
                path.chmod(0o700)
            sha, stale = "a" * 40, "b" * 40
            deploy = "deploy --prod --skip-domain --yes --json"
            ready = dict(readyState="READY", target="production", url="https://candidate.vercel.app")
            promoted = [deploy, "promote https://candidate.vercel.app --yes"]
            for before, after, status, token, result_json, success, calls in [
                (sha, sha, 0, "", ready, False, []), ("", sha, 0, "test", ready, False, []),
                (stale, sha, 0, "test", ready, True, []), (sha, stale, 0, "test", ready, True, [deploy]),
                (sha, sha, 1, "test", ready, False, [deploy]),
                (sha, sha, 0, "test", dict(ready, readyState="ERROR"), False, [deploy]),
                (sha, sha, 0, "test", dict(ready, target="preview"), False, [deploy]),
                (sha, sha, 0, "test", ready, True, promoted),
                (sha, sha, 0, "test", {"deployment": ready}, True, promoted),
            ]:
                with self.subTest(before=before, after=after, status=status, token=token):
                    log = root / "calls"
                    log.unlink(missing_ok=True)
                    result = subprocess.run(["bash", Path(__file__).resolve().with_name("deploy-site")],
                        cwd=root, capture_output=True, env=dict(PATH=folder + os.pathsep + os.defpath,
                        RESULT=json.dumps(result_json), BEFORE=before, AFTER=after, STATUS=str(status), GITHUB_REPOSITORY="test/repo",
                        GITHUB_SHA=sha, GITHUB_STEP_SUMMARY="summary", VERCEL_TOKEN=token,
                        VERCEL_ORG_ID="team", VERCEL_PROJECT_ID="project"))
                    self.assertEqual(result.returncode == 0, success, result.stderr)
                    self.assertEqual(log.read_text().splitlines() if log.exists() else [], calls)

    def test_api_promotion_requires_the_expected_public_state(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name, script in {
                "gh": 'echo "$GITHUB_SHA"',
                "vercel": 'echo "$1" >> calls; echo "$RESULT"',
                "curl": 'case "$*" in */health) echo "$LIVE";; */ready) echo "$READY";; *) exit 1;; esac',
            }.items():
                path = root / name
                path.write_text("#!/bin/sh\n" + script + "\n")
                path.chmod(0o700)
            for mode, live, ready, success in [
                ("maintenance", "maintenance", "", True),
                ("connected", "ok", "ready", True),
                ("connected", "maintenance", "", False),
                ("maintenance", "ok", "", False),
                ("connected", "ok", "failed", False),
                ("", "maintenance", "", False),
            ]:
                log = root / "calls"
                log.unlink(missing_ok=True)
                response = dict(readyState="READY", target="production", url="https://candidate.vercel.app")
                result = subprocess.run(["bash", Path(__file__).resolve().with_name("deploy-site"), "api"],
                    cwd=root, capture_output=True, env=dict(PATH=folder + os.pathsep + os.defpath,
                    RESULT=json.dumps(response), LIVE=json.dumps(dict(status=live)), READY=json.dumps(dict(status=ready)),
                    API_MODE=mode, API_ORIGIN="https://example.vercel.app", GITHUB_REPOSITORY="test/repo",
                    GITHUB_SHA="a"*40, GITHUB_STEP_SUMMARY="summary", VERCEL_TOKEN="test",
                    VERCEL_ORG_ID="team", VERCEL_PROJECT_ID="project"))
                self.assertEqual(result.returncode == 0, success, result.stderr)
                self.assertEqual(log.read_text().splitlines() if log.exists() else [],
                                 ["deploy", "promote"] if mode else [])

    def test_api_build_rejects_unexpected_mode_before_using_cargo(self):
        hook = Path(__file__).resolve().parents[1] / "backend/build.sh"
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            cargo = root / "cargo"
            cargo.write_text('#!/bin/sh\n[ "$*" = "run --quiet --release --locked --bin main -- check-hosting" ] || exit 2\nexit "$STATUS"\n')
            cargo.chmod(0o700)
            for expected, maintenance, status, ok in [
                ("maintenance", "1", 0, True), ("connected", "", 0, True), ("connected", "0", 0, True),
                ("connected", "1", 0, False), ("maintenance", "", 0, False),
                ("unknown", "", 0, False), ("connected", "", 1, False),
            ]:
                result = subprocess.run([hook], capture_output=True, env=dict(
                    PATH=folder + os.pathsep + os.defpath, HOME=folder, STATUS=str(status),
                    VELOX_EXPECTED_MODE=expected, VELOX_MAINTENANCE=maintenance))
                self.assertEqual(result.returncode == 0, ok, result.stderr)

    def test_only_a_promoted_site_requests_the_anonymous_download_check(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name, script in {
                "gh": 'echo "$GITHUB_SHA"',
                "vercel": 'echo "$1" >> calls; echo "$RESULT"',
                "python3": 'test "$2" = check-site && { test ! -e calls || test "$CURRENT" = yes; }',
            }.items():
                path = root / name
                path.write_text("#!/bin/sh\n" + script + "\n")
                path.chmod(0o700)
            for current in ("no", "yes"):
                (root / "calls").unlink(missing_ok=True)
                result = subprocess.run(["bash", Path(__file__).resolve().with_name("deploy-site"), "site"],
                    cwd=root, capture_output=True, env=dict(PATH=folder + os.pathsep + os.defpath,
                    RESULT=json.dumps(dict(readyState="READY", target="production", url="https://candidate.vercel.app")),
                    GITHUB_REPOSITORY="test/repo", GITHUB_SHA="a"*40, GITHUB_STEP_SUMMARY="summary",
                    GITHUB_OUTPUT="output", CURRENT=current, VERCEL_TOKEN="test", VERCEL_ORG_ID="team", VERCEL_PROJECT_ID="project"))
                promoted = current == "yes"
                self.assertEqual(result.returncode == 0, promoted, result.stderr)
                self.assertEqual((root / "calls").read_text().splitlines(),
                                 ["deploy", "promote"] if promoted else ["deploy"])
                self.assertEqual((root / "output").exists(), promoted)
            self.assertEqual((root / "output").read_text(), "promoted=true\n")
