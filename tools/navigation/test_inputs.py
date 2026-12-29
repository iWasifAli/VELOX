"""Small offline checks for pilot state, source boundaries and prompt generation."""
from copy import deepcopy
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from build import add_road, coordinates
from pack import store_lock
from region import bounded_file, digest, encode, FILES, inventory, load_json, validate_recipe
from voices import prompts, render

HERE = Path(__file__).parent


class InputTests(unittest.TestCase):
    def setUp(self):
        root = TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.root = Path(root.name)

    def test_damaged_state_never_becomes_a_new_store(self):
        state = self.root / "state.json"
        valid = dict(region="pilot", active="a" * 64, previous=None, highWater=2)
        for value in (None, [], False, {}, dict(valid, highWater=True), dict(valid, highWater=-1),
                      dict(valid, active=".."), dict(valid, previous=""), dict(valid, region=12)):
            state.write_text(json.dumps(value))
            with self.assertRaises(ValueError), store_lock(self.root):
                self.fail("unexpected access")
        state.write_bytes(encode(valid))
        with store_lock(self.root) as current:
            self.assertEqual(valid, current)
        state.unlink()
        state.symlink_to(self.root / "missing")
        with self.assertRaises(OSError), store_lock(self.root):
            self.fail("followed a dangling state pointer")
        state.unlink()
        lock = self.root / ".lock"
        lock.unlink()
        lock.symlink_to(self.root / "missing")
        with self.assertRaises(OSError), store_lock(self.root):
            self.fail("followed a lock symlink")
        self.assertFalse((self.root / "missing").exists())

    def test_bounded_source_and_all_way_coordinates(self):
        source = self.root / "pilot.osm"
        source.symlink_to(HERE / "pilot.osm")
        with self.assertRaises(OSError):
            bounded_file(source, 16 << 20)
        source.unlink()
        source.write_bytes(b"1234")
        self.assertEqual(b"1234", bounded_file(source, 4))
        with self.assertRaises(ValueError):
            bounded_file(source, 3)
        for valid, lon in ((False, 0.5), (True, 2)):
            node = SimpleNamespace(location=SimpleNamespace(valid=lambda: valid, lat=0.5, lon=lon))
            with self.assertRaises(ValueError):
                coordinates([node], [0, 0, 1, 1])
            with self.assertRaises(ValueError):
                add_road({}, SimpleNamespace(nodes=[node, node]), [0, 0, 1, 1])

    def test_reject_malformed_recipe_types(self):
        recipe = load_json(HERE / "pilot.json")
        for field, bad in (("checks", []), ("source", ["name"]), ("region", 2), ("bounds", None),
                           ("bounds", [0, 1]), ("bounds", "abcd"), ("edition", True)):
            with self.subTest(field=field), self.assertRaises(ValueError):
                validate_recipe(dict(recipe, **{field: bad}))
        for key, value in (("query", 1), ("route", None), ("route", [3, 4]), ("route", [[], []])):
            data = deepcopy(recipe)
            data["checks"][key] = value
            with self.assertRaises(ValueError):
                validate_recipe(data)

    def test_missing_manifest_fields_and_invalid_file_records(self):
        from region import COMPONENTS, SERVICES
        for name in FILES:
            (self.root / name).touch()
        path = self.root / "manifest.json"
        base = dict(load_json(HERE / "pilot.json"), schema=1, pilotOnly=True,
                    components=COMPONENTS, services=SERVICES)
        for item in (None, [], {}, base, dict(base, files=[]),
                     *[dict(base, files=dict.fromkeys(FILES, value))
                       for value in (None, {}, [1], {"bytes": 5, "sha256": 3})]):
            path.write_bytes(encode(item))
            with self.assertRaises(ValueError):
                inventory(self.root, digest(path), 1)

    def test_prompt_parser_is_complete_and_render_errors_preserve_existing_audio(self):
        text = 'enum class Prompt(val phrase: String) { Quiet(""), Exit2("Turn in 2, then: left."), Right("Right!") }'
        self.assertEqual({"exit2": "Turn in 2, then: left.", "right": "Right!"}, prompts(text))
        for bad in ("Left", "Right()", 'Other("")', 'Exit2("Again.")', "Unexpected(action)"):
            with self.assertRaises(ValueError):
                prompts(text.replace('Right("Right!")', bad))
        source = self.root / "Guidance.kt"
        source.write_text(text)
        old = self.root / "guide_exit2.ogg"
        old.write_bytes(b"previous")
        with patch("voices.subprocess.run", side_effect=[None, OSError("stopped")]) as run:
            with self.assertRaises(OSError):
                render(source, self.root)
        self.assertIn("flite=textfile=prompt.txt:voice=slt", run.call_args.args[0])
        self.assertEqual(old.read_bytes(), b"previous")
