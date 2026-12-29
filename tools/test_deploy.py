"""Run the deployment script against local CLI doubles, never real services."""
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
                "vercel": 'echo "$@" >> calls; echo \'{"deployment":{"readyState":"READY","url":"https://candidate.vercel.app"}}\'; exit "$STATUS"',
            }.items():
                path = root / name
                path.write_text("#!/bin/sh\n" + script + "\n")
                path.chmod(0o700)
            sha, stale = "a" * 40, "b" * 40
            deploy = "deploy --prod --skip-domain --yes --json"
            for before, after, status, token, success, calls in [
                (sha, sha, 0, "", False, []), ("", sha, 0, "test", False, []),
                (stale, sha, 0, "test", True, []), (sha, stale, 0, "test", True, [deploy]),
                (sha, sha, 1, "test", False, [deploy]),
                (sha, sha, 0, "test", True, [deploy, "promote https://candidate.vercel.app --yes"]),
            ]:
                with self.subTest(before=before, after=after, status=status, token=token):
                    log = root / "calls"
                    log.unlink(missing_ok=True)
                    result = subprocess.run(["bash", Path(__file__).resolve().with_name("deploy-site")],
                        cwd=root, capture_output=True, env=dict(PATH=folder + os.pathsep + os.defpath,
                        BEFORE=before, AFTER=after, STATUS=str(status), GITHUB_REPOSITORY="test/repo",
                        GITHUB_SHA=sha, GITHUB_STEP_SUMMARY="summary", VERCEL_TOKEN=token,
                        VERCEL_ORG_ID="team", VERCEL_PROJECT_ID="project"))
                    self.assertEqual(result.returncode == 0, success, result.stderr)
                    self.assertEqual(log.read_text().splitlines() if log.exists() else [], calls)
