"""Offline integration tests. The six-node fixture has no real-world coverage."""
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from build import build
from pack import install, rollback
from region import FILES, digest, encode, load_json, route, search, verify

HERE = Path(__file__).parent


class RegionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        root = TemporaryDirectory()
        cls.addClassCleanup(root.cleanup)
        root = Path(root.name)
        cls.first, cls.second = root / "one", root / "two"
        source, recipe = HERE / "pilot.osm", HERE / "pilot.json"
        cls.first_pin = build(source, recipe, cls.first)
        cls.recipe = load_json(recipe)
        updated = root / "updated.osm"
        updated.write_text(source.read_text().replace("Pilot Market", "Pilot Bakery"))
        metadata = load_json(recipe)
        metadata["checks"]["query"] = "Bakery"
        metadata["source"]["sha256"] = digest(updated)
        metadata["edition"] = 2
        (root / "updated.json").write_bytes(encode(metadata))
        cls.second_pin = build(updated, root / "updated.json", cls.second)

    def setUp(self):
        scratch = TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.store = self.root / "store"
        self.staged = self.root / "incoming"
        shutil.copytree(self.second, self.staged)

    def active(self):
        return load_json(self.store / "state.json")["active"]

    def test_offline_search_route_detour_and_coverage(self):
        data = verify(self.first, self.first_pin, 1)
        self.assertTrue(data["pilotOnly"])
        bounds = data["bounds"]
        self.assertEqual(search(self.first, bounds, "Road")[0][:3],
                         ("Pilot Market", "1 Pilot Road", "Test Harbour"))
        self.assertEqual(search(self.first, bounds, "Station")[0][0], "Voyage Station")
        self.assertFalse(search(self.first, [0.11, 0.1, 0.12, 0.11], "Market"))
        a, b = data["checks"]["route"]
        direct = route(self.first, bounds, [a, b])
        missed = route(self.first, bounds, [[0.1001, 0.11], b])
        self.assertGreater(missed["distance"], direct["distance"])
        self.assertGreater(missed["duration"], direct["duration"])
        self.assertEqual(len(route(self.first, bounds, [a, [0.11, 0.11], b])["legs"]), 2)
        with self.assertRaisesRegex(ValueError, "coverage"):
            route(self.first, bounds, [a, [0.13, 0.1]])
        with self.assertRaisesRegex(ValueError, "road coverage"):
            route(self.first, bounds, [a, [0.124, 0.114]])

    def test_untrusted_source_no_publish(self):
        source = self.root / "damaged.osm"
        source.write_bytes(b"damaged input")
        out = self.root / "out"
        with self.assertRaisesRegex(ValueError, "Source SHA"):
            build(source, HERE / "pilot.json", out)
        self.assertFalse(out.exists())

    def test_reject_wrong_pin_and_incompatible_metadata(self):
        with self.assertRaisesRegex(ValueError, "Untrusted"):
            verify(self.first, self.second_pin, 1)
        manifest = self.staged / "manifest.json"
        for field, value in (("region", "../other"), ("schema", 2), ("pilotOnly", False),
                             ("minVersionCode", 2), ("bounds", [0.09, 0.09, 0.115, 0.11])):
            with self.subTest(field=field):
                data = load_json(self.second / "manifest.json")
                data[field] = value
                manifest.write_bytes(encode(data))
                with self.assertRaises(ValueError):
                    verify(self.staged, digest(manifest), 1)

    def test_all_damaged_payloads_leave_the_first_edition_active(self):
        install(self.first, self.first_pin, 1, self.store)
        for name in FILES:
            with self.subTest(name=name):
                path = self.staged / name
                original = path.read_bytes()
                path.write_bytes(bytes([original[0] ^ 1]) + original[1:])
                with self.assertRaisesRegex(ValueError, "Corrupt"):
                    install(self.staged, self.second_pin, 1, self.store)
                path.write_bytes(original[:-1])
                with self.assertRaisesRegex(ValueError, "Incomplete"):
                    install(self.staged, self.second_pin, 1, self.store)
                path.write_bytes(original)
                self.assertEqual(self.active(), self.first_pin)
        verify(self.store / self.active(), self.first_pin, 1)

    def test_extra_files_links_and_insufficient_space(self):
        with patch("pack.shutil.disk_usage") as usage:
            usage.return_value.free = 0
            with self.assertRaisesRegex(ValueError, "Insufficient"):
                install(self.staged, self.second_pin, 1, self.store)
        extra = self.staged / "extra"
        extra.touch()
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            verify(self.staged, self.second_pin, 1)
        extra.unlink()
        path = self.staged / "style.json"
        path.unlink()
        path.symlink_to(self.second / path.name)
        with self.assertRaises((OSError, ValueError)):
            install(self.staged, self.second_pin, 1, self.store)
        self.assertFalse((self.store / "state.json").exists())

    def test_power_loss_before_pointer_swap_retry_and_explicit_rollback(self):
        old = install(self.first, self.first_pin, 1, self.store)
        with patch("pack.os.replace", side_effect=OSError("lost power")):
            with self.assertRaisesRegex(OSError, "lost power"):
                install(self.second, self.second_pin, 1, self.store)
        self.assertEqual(self.active(), self.first_pin)
        current = install(self.second, self.second_pin, 1, self.store)
        self.assertEqual(self.active(), self.second_pin)
        self.assertTrue(search(old, self.recipe["bounds"], "Market"))
        self.assertTrue(search(current, self.recipe["bounds"], "Bakery"))
        with self.assertRaisesRegex(ValueError, "replay"):
            install(self.first, self.first_pin, 1, self.store)
        self.assertEqual(rollback(self.store, 1), old)
        self.assertEqual(self.active(), self.first_pin)
        with self.assertRaisesRegex(ValueError, "replay"):
            install(self.second, self.second_pin, 1, self.store)
        with self.assertRaisesRegex(ValueError, "No previous"):
            rollback(self.store, 1)

    def test_refuse_damaged_rollback(self):
        old = install(self.first, self.first_pin, 1, self.store)
        install(self.second, self.second_pin, 1, self.store)
        (old / "map.pmtiles").unlink()
        with self.assertRaises(ValueError):
            rollback(self.store, 1)
        self.assertEqual(self.active(), self.second_pin)
