"""UI Automator fixtures for the isolated lab's synthetic profile journey."""
import unittest
from unittest.mock import Mock, patch
from xml.etree import ElementTree

import retention


def screen(*labels, package="preview", edit=None, password=False, right=None):
    ui = ElementTree.Element("hierarchy")
    for label in labels:
        ElementTree.SubElement(ui, "node", package=package, text=label, enabled="true", bounds="[20,40][60,80]")
    if edit is not None:
        ElementTree.SubElement(ui, "node", {"class": "android.widget.EditText", "package": package, "text": "",
                               "enabled": "true", "bounds": "[30,50][80,120]",
                               "password": str(password).lower(), "focused": str(edit).lower()})
    if right is not None:
        dock = ["Voice command", "Home", "Maps", "Lower media volume", "Raise media volume",
                "Mute media", "Play media", "Next track"]
        for i, label in enumerate(dock[::-1] if right else dock):
            ElementTree.SubElement(ui, "node", {"package": package, "content-desc": label, "enabled": "true",
                                   "clickable": "true", "bounds": f"[{100*i},520][{100*i+90},590]"})
    return ElementTree.tostring(ui, encoding="unicode") + "UI hierarchy dumped to /dev/tty"


def settings(*sides, scrollable="true", clickable="true", package="preview"):
    ui = ElementTree.Element("hierarchy")
    ElementTree.SubElement(ui, "node", package="preview", text="Done", enabled="true", bounds="[20,40][60,80]")
    panel = ElementTree.SubElement(ui, "node", package=package, enabled="true", scrollable=scrollable,
                                   bounds="[0,80][1024,520]")
    for text in ("Drivers", "LabPilot", "Elegant · Day"):
        ElementTree.SubElement(panel, "node", package="preview", text=text, enabled="true", bounds="[20,95][70,135]")
    for side in sides:
        button = ElementTree.SubElement(panel, "node", package="preview", enabled="true", clickable=clickable,
                                        bounds="[10,350][1014,402]")
        ElementTree.SubElement(button, "node", package="preview", text=side, enabled="true", bounds="[452,362][572,390]")
    return ElementTree.tostring(ui, encoding="unicode")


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
        home = screen("Modern", "My garage", "Settings", right=False)
        saved = screen("Elegant", "My garage", "Settings", right=True)
        initial = screen("Elegant", "My garage", "Settings", right=False)
        self.pages = [
            home, screen("Drivers", "Driver", "Modern · Night"), screen("Add a driver", "Active · Driver"),
            screen("Driver name", "Active · Driver", "Create and switch", edit=False),
            screen("Active · Driver", edit=True), screen("Create and switch", "LabPilot", "Driver name"),
            home, screen("Appearance", "LabPilot", "Modern · Night"), screen("Elegant", "Cockpit design"),
            screen("Day", "Preview · Elegant"), screen("Apply", "Preview · Elegant"), initial, settings(),
            settings("Driver on left"), settings("Driver on right"), saved,
            home, screen("Drivers", "Guest", "Modern · Night"),
            screen("Switch to LabPilot", "Active · Guest", "Switch to Driver"), saved, settings(), saved,
        ]
        self.ui.prepare()
        self.ui.restore()
        self.assertFalse(self.pages)
        tap = ("tap", "40", "60")
        self.assertEqual(self.actions, [tap] * 3 + [("tap", "55", "85"), ("text", "LabPilot"),
                                                   ("keyevent", "KEYCODE_BACK")] + [tap] * 7 +
                         [("swipe", "512", "410", "512", "190", "500"), ("tap", "512", "376")] + [tap] * 6)

    def test_lost_setting_cannot_pass_when_profile_still_exists(self):
        self.pages = [screen("Settings", "Elegant", "My garage", right=True)] + [
            screen("Drivers", "Done", "LabPilot", "Elegant · Night")] * 3
        with self.assertRaisesRegex(RuntimeError, "Elegant · Day"):
            self.ui.verify()
        self.assertEqual(len(self.actions), 1)

    def test_missing_driver_side_stops_after_three_scoped_swipes(self):
        self.pages = [settings()] * 3
        with self.assertRaisesRegex(RuntimeError, "Driver on left"):
            self.ui.change_side(retention.controls(settings(), "preview"))
        self.assertEqual(self.actions, [("swipe", "512", "410", "512", "190", "500")] * 3)

    def test_ambiguous_or_unsafe_setting_is_never_tapped(self):
        left = "Driver on left"
        for page in (settings(left, left), settings(left, "Driver on right"), settings("Driver on right"),
                     settings(left, scrollable="false"), settings(left, package="other"),
                     settings(left, clickable="false"), settings(left).replace("362][572,390", "80][572,100"),
                     settings(left).replace("1014,402", "1014,360")):
            with self.subTest(page=page[:60]), self.assertRaises(RuntimeError):
                self.ui.change_side(retention.controls(page, "preview"))
        self.assertFalse(self.actions)

    def test_interrupted_save_never_retries_the_toggle(self):
        old = settings("Driver on left")
        self.pages = [old] * 3
        with self.assertRaisesRegex(RuntimeError, "Driver on right"):
            self.ui.change_side(retention.controls(old, "preview"))
        self.assertEqual(self.actions, [("tap", "512", "376")])

    def test_swipe_requires_the_preview_to_remain_focused(self):
        self.focused.return_value = False
        with self.assertRaisesRegex(RuntimeError, "lost focus"):
            self.ui.change_side(retention.controls(settings(), "preview"))
        self.assertFalse(self.actions)

    def test_guest_cannot_inherit_a_mirrored_driver_dock(self):
        self.pages = [screen("Settings", "Modern", "My garage", right=True)]
        with self.assertRaisesRegex(RuntimeError, "dock"):
            self.ui.restore()
        self.assertFalse(self.actions)

    def test_a_later_neutral_cockpit_cannot_hide_an_early_driver_screen(self):
        neutral = screen("Modern", "My garage", "Settings", right=False)
        for leak in [screen("Elegant", "My garage", "Settings", right=True), screen("Active · LabPilot"),
                     neutral.replace('text="Modern"', 'text="Modern" content-desc="LabPilot"')]:
            self.pages = [leak, neutral]
            with self.subTest(leak=leak[:60]), self.assertRaisesRegex(RuntimeError, "Guest"):
                self.ui.restore()
            self.assertEqual(self.pages, [neutral])
            self.assertFalse(self.actions)

    def test_guest_checks_allow_incomplete_frames_but_no_personal_settings(self):
        self.pages = [screen("Loading"), screen("Modern", "My garage", "Settings", right=False),
                      screen("Drivers", "LabPilot", "Elegant · Day"), screen("Drivers", "Guest", "Modern · Night")]
        with self.assertRaisesRegex(RuntimeError, "Guest"):
            self.ui.restore()
        self.assertEqual(self.actions, [("tap", "40", "60")])
        self.assertEqual(len(self.pages), 1)

    def test_driver_must_be_available_and_guest_still_active_before_selection(self):
        for roster in [screen("Active · Guest", "Switch to Driver"),
                       screen("Active · LabPilot", "Switch to Driver", "Switch to LabPilot"),
                       screen("Active · Guest", "Active · Driver", "Switch to Driver", "Switch to LabPilot"),
                       screen("Active · Guest", "Active · LabPilot", "Switch to Driver", "Switch to LabPilot")]:
            self.actions.clear()
            self.pages = [screen("Modern", "My garage", "Settings", right=False),
                          screen("Drivers", "Guest", "Modern · Night")] + [roster] * 3
            with self.subTest(roster=roster[:66]), self.assertRaises(RuntimeError):
                self.ui.restore()
            self.assertEqual(self.actions, [("tap", "40", "60")] * 2)

    def test_correct_appearance_with_default_controls_cannot_pass_restore(self):
        self.pages = [screen("Settings", "Elegant", "My garage", right=False)]
        with self.assertRaisesRegex(RuntimeError, "dock"):
            self.ui.verify()
        self.assertFalse(self.actions)

    def test_swapping_two_buttons_does_not_mirror_the_whole_dock(self):
        home = screen("Settings", "Modern", "My garage", right=False)
        for right in [False, True]:
            first, second = ("Voice command", "Home") if right else ("Maps", "Play media")
            self.pages = [home.replace(first, "Swap").replace(second, first).replace("Swap", second)]
            with self.assertRaisesRegex(RuntimeError, "dock"):
                self.ui.home("Modern", right)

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
