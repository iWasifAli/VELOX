"""Local Git and review gates. No commits or network access."""
from io import StringIO
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import review


ROOT = Path(__file__).resolve().parents[1]


class ReviewTests(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
        subprocess.run(["git", "init", "-q"], cwd=self.repo, check=True, env=self.env)

    def test_subject_and_verbose_diff_cannot_replace_body(self):
        path = self.repo / "message"
        for prefix in ("#", ";"):
            subprocess.run(["git", "config", "core.commentChar", prefix], cwd=self.repo, check=True, env=self.env)
            suffix = f"\n{prefix} note\n{prefix} ------------------------ >8 ------------------------\ndiff --git a/x b/x\n"
            for message, valid in (("fix(ci): check inputs\n", False), ("ordinary title\n\nBody\n", False),
                                   ("fix: no blank\nwhy\n", False), ("fix(ci): check inputs\n\nTested on α.\n", True)):
                path.write_text(message + suffix, encoding="utf-8")
                run = subprocess.run([ROOT / ".githooks/commit-msg", path], cwd=self.repo, env=self.env, capture_output=True)
                self.assertEqual(valid, run.returncode == 0, message)

    def test_pre_push_checks_matching_receipts_and_resolves_direct_urls(self):
        destination = "https://example.invalid/owner/project"
        sha = "a" * 40
        passes = self.repo / "passes"
        passes.mkdir()
        second = passes / (sha + ".2")
        first = passes / (sha + ".1")
        first.write_text(sha)

        def push(base="0" * 40):
            with patch.object(review, "OUT", self.repo), patch.object(review, "git") as git, \
                    patch.object(sys, "argv", ["pre-push", destination, destination]), \
                    patch.object(sys, "stdin", StringIO(f"main {sha} remote {base}\n")), \
                    patch("subprocess.call", return_value=1):
                git.side_effect = ["origin", destination, sha]
                runpy.run_path(str(ROOT / ".githooks/pre-push"))
                git.assert_called_with("rev-list", sha, "--not", "--remotes=origin")

        for value in ("", "b" * 40, sha + "\n"):
            second.write_text(value)
            with self.assertRaisesRegex(SystemExit, "Independent review"):
                push()
        second.unlink()
        second.symlink_to(first)
        with self.assertRaisesRegex(SystemExit, "Independent review"):
            push()
        second.unlink()
        second.write_text(sha)
        push()
        with self.assertRaisesRegex(SystemExit, "Fetch"):
            push("f" * 40)

    def test_snapshot_uses_exact_index_and_no_receipt_on_racing_restage(self):
        (self.repo / "tools").mkdir()
        tool = self.repo / "tools/review.py"
        shutil.copyfile(ROOT / "tools/review.py", tool)
        fake = self.repo / ".venv/bin/graphify"
        fake.parent.mkdir(parents=True)
        fake.write_text("""#!/bin/sh
set -eu
mkdir graphify-out
cp input graphify-out/GRAPH_REPORT.md
echo '{}' > graphify-out/graph.json
if test -n "${REINDEX:-}"; then git -C "$REINDEX" add input; fi
""")
        fake.chmod(0o700)
        source = self.repo / "input"
        source.write_text("staged")
        subprocess.run(["git", "add", "input"], cwd=self.repo, env=self.env, check=True)
        source.write_text("unstaged")
        subprocess.run([sys.executable, tool], cwd=self.repo, env=self.env, check=True, capture_output=True)
        out = self.repo / "graphify-out"
        self.assertEqual((out / "GRAPH_REPORT.md").read_text(), "staged")
        run = subprocess.run([sys.executable, tool], cwd=self.repo, env=dict(self.env, REINDEX=str(self.repo)),
                             capture_output=True)
        self.assertNotEqual(run.returncode, 0)
        self.assertFalse((out / "mapped").exists())
        fake.write_text("#!/bin/sh\nexit 8\n")
        run = subprocess.run([sys.executable, tool], cwd=self.repo, env=self.env, capture_output=True)
        self.assertIn(b"status 8", run.stderr)
        self.assertNotIn(b"Traceback", run.stderr)

    def test_implementation_needs_a_staged_checkpoint_even_when_only_deleting_code(self):
        def git(*args):
            return subprocess.check_output(["git", *args], cwd=self.repo, env=self.env, text=True).strip()

        (self.repo / "android").mkdir()
        source = self.repo / "android/Panel.kt"
        source.write_text("original")
        checkpoint = self.repo / "handoff.md"
        checkpoint.write_text("baseline")
        git("add", ".")
        base = git("write-tree")
        with patch.object(review, "ROOT", self.repo), patch.dict(os.environ, self.env, clear=True):
            (self.repo / "android/README.md").write_text("docs only")
            git("add", ".")
            review.check_handoff(base, git("write-tree"))
            source.unlink()
            git("add", "-u")
            checkpoint.write_text("new test result")
            with self.assertRaisesRegex(SystemExit, "handoff.md"):
                review.check_handoff(base, git("write-tree"))
            git("update-index", "--cacheinfo", "100755", git("rev-parse", base + ":handoff.md"), "handoff.md")
            with self.assertRaisesRegex(SystemExit, "handoff.md"):
                review.check_handoff(base, git("write-tree"))
            git("add", "handoff.md")
            review.check_handoff(base, git("write-tree"))
            checkpoint.unlink()
            git("add", "-u")
            with self.assertRaisesRegex(SystemExit, "handoff.md"):
                review.check_handoff(base, git("write-tree"))

    def test_copy_failure_keeps_previous_file_and_removes_staging_file(self):
        source = self.repo / "new"
        target = self.repo / "old"
        source.write_bytes(b"next graph")
        target.write_bytes(b"original graph")
        before = set(self.repo.iterdir())
        with patch("shutil.copyfileobj", side_effect=OSError), self.assertRaises(OSError):
            review.replace(target, source=source)
        self.assertEqual(set(self.repo.iterdir()), before)
        self.assertEqual(target.read_bytes(), b"original graph")
