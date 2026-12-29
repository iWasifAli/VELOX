"""Reader checks run in an isolated minimal documentation tree."""
from importlib.util import find_spec
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest


@unittest.skipUnless(shutil.which("pandoc") and find_spec("lxml"), "Reader needs Pandoc and lxml")
class ReaderTests(unittest.TestCase):
    def test_catalog_study_is_linked_inside_the_offline_reader(self):
        with TemporaryDirectory() as folder:
            root = Path(folder)
            tool = root / "tools/build_reader.py"
            tool.parent.mkdir()
            for name in (tool.name, "reader_filter.lua"):
                shutil.copyfile(Path(__file__).with_name(name), tool.parent / name)
            for name, body in {
                "docs/product/vision.md": "# Product",
                ".specify/memory/constitution.md": "# Principles",
                "docs/design/vehicle-catalog.md": "# Cars\n\n[Study](../../assets/vehicle-art/example.md)",
                "assets/vehicle-art/example.md": "# Exterior study\n\nReview the trim.",
            }.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(body)
            subprocess.run([sys.executable, tool], check=True, capture_output=True)
            book = (root / "build/VELOX-Specifications.html").read_text()
            self.assertIn('href="#vehicle-art-example"', book)
            self.assertIn('id="vehicle-art-example"', book)
            self.assertIn('Review the trim.', book)

    def test_markdown_cannot_emit_raw_html_or_unescaped_attributes(self):
        with TemporaryDirectory() as folder:
            root = Path(folder)
            tool = root / "tools/build_reader.py"
            tool.parent.mkdir()
            for name in (tool.name, "reader_filter.lua"):
                shutil.copyfile(Path(__file__).with_name(name), tool.parent / name)
            for name in ("docs/product/vision.md", ".specify/memory/constitution.md", 'docs/extra/a"test.md'):
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text('# Book\n\n<script>unexpected()</script>\n')
            subprocess.run([sys.executable, "-O", tool], check=True, capture_output=True)
            book = (root / "build/VELOX-Specifications.html").read_text()
            self.assertNotIn("<script>unexpected()", book)
            self.assertIn("a&quot;test", book)
            (root / 'docs/product/vision.md').write_text("# Book\n\n[Bad](missing.md)")
            run = subprocess.run([sys.executable, "-O", tool], capture_output=True)
            self.assertNotEqual(run.returncode, 0)
            self.assertIn(b"unresolved links", run.stderr)
