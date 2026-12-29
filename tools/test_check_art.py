"""Exercise the release gate against the offline catalog and isolated asset changes."""

import json
import shutil
import struct
import tempfile
import unittest
from contextlib import redirect_stdout
from hashlib import sha256
from io import StringIO
from pathlib import Path

from check_art import ROOT, BODIES, check, check_pair, mappings

CATALOG = json.loads((ROOT / "assets/vehicles/pakistan.json").read_text())
ART = json.loads((ROOT / "assets/vehicles/artwork.json").read_text())


class ArtworkTests(unittest.TestCase):
    def test_every_selection_has_a_body_and_dedicated_trims_are_explicit(self):
        expected, covered, models = mappings(CATALOG, ART)
        self.assertEqual(set(expected.values()), BODIES)
        self.assertTrue({"civic-x", "cultus-2007"} <= models.keys())
        xli = ("Toyota", "Corolla", "X (E140) facelift", "local", 2011)
        self.assertEqual(covered[(*xli, "XLi 1.3 VVT-i")], "corolla-2011")
        self.assertNotIn((*xli, ""), covered)
        self.assertNotIn((*xli, "GLi 1.3 VVT-i"), covered)
        self.assertNotIn((*xli[:2], "X (E140)", "local", 2011, "XLi 1.3 VVT-i"), covered)
        civic = ("Honda", "Civic", "X (FC)", "local", 2016)
        self.assertEqual(covered[(*civic, "1.8 Oriel i-VTEC CVT")], "civic-x")
        self.assertEqual(covered[(*civic, "")], "civic-x")
        for generation in ("I EFI", "I carburetor"):
            cultus = ("Suzuki", "Cultus", generation, "local", 2007)
            self.assertEqual(covered[(*cultus, "")], "cultus-2007")
            named = [k for k in expected if k[:-1] == cultus and k[-1]]
            self.assertTrue(named)
            for key in named:
                self.assertEqual(covered.get(key, expected[key]), "hatchback")

    def test_fail_on_conflicts_and_unrecognized_scopes(self):
        for patch in (
            {"asset": "sedan"},
            {"variants": ["unknown"]},
            {"variants": ""},
            {"variants": ["", ""]},
            {"from": 1800},
            {"market": "other"},
        ):
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                mappings(CATALOG, [dict(ART[0], **patch)])
        with self.assertRaises(ValueError):
            mappings(CATALOG, [ART[0], ART[0]])
        for row in (CATALOG[0], dict(CATALOG[0], body="missing")):
            with self.assertRaises(ValueError):
                mappings([row, CATALOG[0]], [])

    def test_study_and_changed_scope_cannot_pass_release(self):
        with tempfile.TemporaryDirectory() as folder, redirect_stdout(StringIO()):
            root = Path(folder)
            records = root / "assets/vehicles"
            reviews = records / "reviews"
            reviews.mkdir(parents=True)
            assets = root / "web/site/public/models"
            shutil.copytree(ROOT / "web/site/public/models", assets)
            shutil.copyfile(ROOT / "assets/vehicles/pakistan.json", records / "pakistan.json")
            register = records / "artwork.json"
            register.write_text(json.dumps([dict(row, status="study") for row in ART]))
            check(root)
            with self.assertRaisesRegex(ValueError, "Unapproved"):
                check(root, release=True)
            verified = [dict(row, status="verified") for row in ART]
            register.write_text(json.dumps(verified))
            for name in {r["asset"] for r in verified}:
                scope = json.dumps([r for r in verified if r["asset"] == name], sort_keys=True)
                (reviews / (name + ".md")).write_text(
                    "\n".join((*check_pair(assets, name), sha256(scope.encode()).hexdigest()))
                )
            check(root, release=True)
            verified[0]["to"] -= 1
            register.write_text(json.dumps(verified))
            with self.assertRaisesRegex(ValueError, "stale"):
                check(root, release=True)
            (assets / "van.webp").write_bytes(b"truncated")
            with self.assertRaisesRegex(ValueError, "Invalid poster"):
                check(root)
            (assets / "van.glb").unlink()
            with self.assertRaisesRegex(ValueError, "Missing"):
                check(root)

    def test_reject_links_and_invalid_binary_chunk_boundaries(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            source = ROOT / "web/site/public/models"
            poster = root / "van.webp"
            model = root / "van.glb"
            original = (source / model.name).read_bytes()
            poster.symlink_to(source / poster.name)
            model.write_bytes(original)
            with self.assertRaisesRegex(ValueError, "regular"):
                check_pair(root, "van")
            poster.unlink()
            shutil.copyfile(source / poster.name, poster)
            model.unlink()
            model.symlink_to(source / model.name)
            with self.assertRaisesRegex(ValueError, "regular"):
                check_pair(root, "van")
            model.unlink()
            end = 20 + struct.unpack_from("<I", original, 12)[0]
            for offset, value in ((12, 5), (end, 8), (end, 7), (end + 4, 0)):
                broken = bytearray(original)
                struct.pack_into("<I", broken, offset, value)
                model.write_bytes(broken)
                with self.assertRaises(ValueError):
                    check_pair(root, "van")
