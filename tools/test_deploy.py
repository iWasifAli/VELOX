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
