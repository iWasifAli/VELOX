"""UI Automator fixtures for the isolated lab's synthetic profile journey."""
import unittest
from unittest.mock import Mock, patch
from xml.etree import ElementTree

import retention


def screen(*labels, package="preview", edit=None, password=False):
    ui = ElementTree.Element("hierarchy")
    for label in labels:
        ElementTree.SubElement(ui, "node", package=package, text=label, enabled="true", bounds="[20,40][60,80]")
    if edit is not None:
        ElementTree.SubElement(ui, "node", {"class": "android.widget.EditText", "package": package, "text": "",
                               "enabled": "true", "bounds": "[30,50][80,120]",
                               "password": str(password).lower(), "focused": str(edit).lower()})
    return ElementTree.tostring(ui, encoding="unicode") + "UI hierarchy dumped to /dev/tty"


class RetentionTests(unittest.TestCase):
    def setUp(self):
        self.pages = []
        self.actions = []
        self.ime = ["mInputShown=true", "mInputShown=false"]
        self.focused = Mock(return_value=True)
        self.ui = retention.Cockpit(self.query, "preview", self.focused)
        self.enterContext(patch.object(retention.time, "sleep"))

    def query(self, *args, timeout):
        self.assertGreater(timeout, 0)
        if args == ("shell", "-tt", "uiautomator", "dump", "/dev/tty"):
            return self.pages.pop(0)
        if args == ("shell", "dumpsys", "input_method"):
            return self.ime.pop(0)
        if args == ("shell", "dumpsys", "window"):
            return "focused"
        self.assertEqual(args[:2], ("shell", "input"))
        self.actions.append(args[2:])

    def test_synthetic_driver_returns_only_after_explicit_selection(self):
        home = screen("Modern", "My garage", "Settings")
        saved = [screen("Elegant", "My garage", "Settings"), screen("Done", "Drivers", "LabPilot", "Elegant · Day"),
                 screen("Elegant", "My garage")]
        self.pages = [
            home, screen("Drivers", "Driver", "Modern · Night"), screen("Add a driver", "Active · Driver"),
            screen("Driver name", "Active · Driver", "Create and switch", edit=False),
            screen("Active · Driver", edit=True), screen("Create and switch", "LabPilot", "Driver name"),
            home, screen("Appearance", "LabPilot", "Modern · Night"), screen("Elegant", "Cockpit design"),
            screen("Day", "Preview · Elegant"), screen("Apply", "Preview · Elegant"), *saved,
            home, screen("Drivers", "Guest", "Modern · Night"),
            screen("Switch to LabPilot", "Active · Guest", "Switch to Driver"), *saved,
        ]
        self.ui.prepare()
        self.ui.restore()
        self.assertFalse(self.pages)
        tap = ("tap", "40", "60")
        self.assertEqual(self.actions, [tap] * 3 + [("tap", "55", "85"), ("text", "LabPilot"),
                                                   ("keyevent", "KEYCODE_BACK")] + [tap] * 13)

    def test_lost_setting_cannot_pass_when_profile_still_exists(self):
        self.pages = [screen("Settings", "Elegant", "My garage")] + [
            screen("Drivers", "Done", "LabPilot", "Elegant · Night")] * 3
        with self.assertRaisesRegex(RuntimeError, "Elegant · Day"):
            self.ui.verify()
        self.assertEqual(len(self.actions), 1)

    def test_other_apps_ambiguous_targets_and_invalid_bounds_are_never_tapped(self):
        for page in [screen("Settings", package="other"), screen("Settings", "Settings"),
                     screen("Settings").replace("60,80", "1025,80"), "no XML", "<hierarchy><node></hierarchy>"]:
            self.pages = [page] * 3
            with self.assertRaises(RuntimeError):
                self.ui.tap("Settings")
        self.pages = [screen("Settings")]
        self.focused.return_value = False
        with self.assertRaisesRegex(RuntimeError, "lost focus"):
            self.ui.tap("Settings")
        self.assertFalse(self.actions)

    def test_password_focus_prevents_typing_and_covered_buttons_are_never_tapped(self):
        form = screen("Driver name", "Active · Driver", "Create and switch", edit=False)
        self.pages = [form, screen("Active · Driver", edit=True, password=True)]
        with self.assertRaisesRegex(RuntimeError, "not focused"):
            self.ui.enter_driver()
        self.assertEqual(self.actions, [("tap", "55", "85")])
        self.pages = [form, screen("Active · Driver", edit=True)]
        self.ime = ["mInputShown=true", "mInputShown=true"]
        with self.assertRaisesRegex(RuntimeError, "keyboard"):
            self.ui.enter_driver()
        self.assertEqual(self.actions[-1], ("keyevent", "KEYCODE_BACK"))
