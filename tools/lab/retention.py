"""Exercise a synthetic driver through the signed preview's visible controls."""

import re
import time
from xml.etree import ElementTree

from device import require


def controls(dump, package):
    # ADB's forced terminal sends the hierarchy to stdout without a guest file.
    start = dump.find("<hierarchy")
    end = dump.find("</hierarchy>")
    if start < 0 or end < start:
        raise RuntimeError("Android UI hierarchy unavailable")
    try:
        root = ElementTree.fromstring(dump[start:end + len("</hierarchy>")])
    except ElementTree.ParseError:
        raise RuntimeError("Invalid Android UI hierarchy") from None
    return [n for n in root.iter("node") if n.get("package") == package]


def bounds(node):
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    require(match, "Invalid control bounds")
    left, top, right, bottom = map(int, match.groups())
    require(0 <= left < right <= 1024 and 0 <= top < bottom <= 600, "Control outside the lab display")
    return left, top, right, bottom


def center(node):
    left, top, right, bottom = bounds(node)
    return str((left + right) // 2), str((top + bottom) // 2)


def dock_centers(nodes):
    # Compose can put the description on a child that covers the whole button.
    parents = {child: node for node in nodes for child in node}
    mute = "Unmute media" if any(n.get("content-desc") == "Unmute media" for n in nodes) else "Mute media"
    positions = {}
    # Preserve Layout.displayedDock order for a fresh left-hand driver.
    for label in ("Voice command", "Home", "Maps", "Lower media volume", "Raise media volume",
                  mute, "Play media", "Next track"):
        matches = [n for n in nodes if n.get("content-desc") == label]
        error = "Missing or unavailable dock action: " + label
        require(len(matches) == 1 and matches[0].get("enabled") == "true", error)
        node = matches[0]
        if node.get("clickable") != "true":
            button = parents.get(node)
            require(button is not None and button.get("enabled") == button.get("clickable") == "true"
                    and bounds(button) == bounds(node), error)
        positions[label] = center(node)
    require(len(set(positions.values())) == len(positions), "Shared dock action position")
    return positions


def target(nodes, label):
    matches = [n for n in nodes if n.get("text") == label]
    require(len(matches) == 1 and matches[0].get("enabled") == "true", "Unavailable control: " + label)
    return matches[0]


class Cockpit:
    def __init__(self, query, package, focused, typing_focus=None):
        self.query = query
        self.package = package
        self.focused = focused
        self.typing_focus = typing_focus or focused

    def read(self, *labels, guest=False):
        for attempt in range(3):
            if attempt:
                time.sleep(2)
            dump = self.query("shell", "-tt", "uiautomator", "dump", "/dev/tty", timeout=210)
            nodes = controls(dump, self.package)
            if guest:
                # Check every sample, even an incomplete frame before a retry.
                # The explicit driver picker may offer, but never select, LabPilot.
                for node in nodes:
                    for value in (node.get("text", ""), node.get("content-desc", "")):
                        if "Switch to LabPilot" in labels and value == "Switch to LabPilot":
                            continue
                        require("LabPilot" not in value and "Elegant" not in value and
                                (not value.startswith("Active · ") or value == "Active · Guest"),
                                "Unexpected personal controls in Guest")
            if all(any(n.get("text") == label for n in nodes) for label in labels):
                return nodes
        raise RuntimeError("Expected preview controls missing: " + ", ".join(labels))

    def send(self, *args):
        check = self.typing_focus if args[0] in ("text", "keyevent") else self.focused
        require(check(self.query("shell", "dumpsys", "window", timeout=90)), "Preview lost focus")
        self.query("shell", "input", *args, timeout=120)

    def tap(self, label, *markers, guest=False):
        nodes = self.read(label, *markers, guest=guest)
        self.send("tap", *center(target(nodes, label)))

    def home(self, theme, right, *, guest=False):
        nodes = self.read("Settings", theme, "My garage", guest=guest)
        dock = dock_centers(nodes).values()
        xs = [int(x) for x, _ in dock]
        require(len({y for _, y in dock}) == 1 and xs == sorted(xs, reverse=right),
                "Unexpected driver side in the cockpit dock")
        return nodes

    def change_side(self, nodes):
        # The driver side is below the fold in Settings on the lab display.
        # Scroll only inside the app's list. Never retry a toggle after a tap.
        for attempt in range(4):
            target(nodes, "Done")
            panels = [n for n in nodes if n.get("scrollable") == "true" and n.get("enabled") == "true"]
            require(len(panels) == 1, "Expected one Settings list")
            panel = panels[0]
            left, top, right, bottom = bounds(panel)
            require(bottom - top >= 200, "Settings list too short")
            require(not any(n.get("text") == "Driver on right" for n in nodes), "Unexpected driver side")
            if any(n.get("text") == "Driver on left" for n in nodes):
                label = target(nodes, "Driver on left")
                parents = [p for p in nodes if label in p and p.get("clickable") == "true"]
                require(len(parents) == 1 and parents[0].get("enabled") == "true" and
                        parents[0] in panel.iter(), "Unavailable driver side button")
                x1, y1, x2, y2 = bounds(parents[0])
                x, y = center(label)
                require(left <= x1 <= int(x) < x2 <= right and top <= y1 <= int(y) < y2 <= bottom,
                        "Driver side outside Settings")
                self.send("tap", x, y)
                saved = self.read("Done", "Driver on right")
                target(saved, "Driver on right")
                require(not any(n.get("text") == "Driver on left" for n in saved), "Ambiguous driver side")
                self.send("tap", *center(target(saved, "Done")))
                return
            require(attempt < 3, "Missing Driver on left in Settings")
            x = str((left + right) // 2)
            margin = (bottom - top) // 4
            self.send("swipe", x, str(bottom - margin), x, str(top + margin), "500")
            nodes = self.read("Done")

    def enter_driver(self):
        nodes = self.read("Driver name", "Active · Driver", "Create and switch")
        fields = [n for n in nodes if n.get("class") == "android.widget.EditText"
                  and n.get("password") == "false" and n.get("enabled") == "true"]
        require(len(fields) == 1 and not fields[0].get("text"), "Expected one empty driver name field")
        self.send("tap", *center(fields[0]))
        current = self.read("Active · Driver")
        require(any(n.get("class") == "android.widget.EditText" and n.get("password") == "false"
                    and n.get("focused") == "true" and not n.get("text") for n in current),
                "Driver name field not focused")
        self.send("text", "LabPilot")
        # A floating or fullscreen IME can obscure controls still listed by UI Automator.
        state = self.query("shell", "dumpsys", "input_method", timeout=90)
        if re.search(r"\bmInputShown=true\b", state):
            self.send("keyevent", "KEYCODE_BACK")
            state = self.query("shell", "dumpsys", "input_method", timeout=90)
        require(re.search(r"\bmInputShown=false\b", state), "Cannot confirm the keyboard closed")

    def prepare(self):
        self.tap("Settings", "Modern", "My garage")
        self.tap("Drivers", "Driver", "Modern · Night")
        self.tap("Add a driver", "Active · Driver")
        self.enter_driver()
        self.tap("Create and switch", "LabPilot", "Driver name")
        self.tap("Settings", "Modern", "My garage")
        self.tap("Appearance", "LabPilot", "Modern · Night")
        self.tap("Elegant", "Cockpit design")
        self.tap("Day", "Preview · Elegant")
        self.tap("Apply", "Preview · Elegant")
        self.verify(configure=True)

    def verify(self, configure=False):
        home = self.home("Elegant", right=not configure)
        self.send("tap", *center(target(home, "Settings")))
        settings = self.read("Done", "Drivers", "LabPilot", "Elegant · Day")
        if configure:
            self.change_side(settings)
        else:
            self.send("tap", *center(target(settings, "Done")))
        self.home("Elegant", right=True)

    def restore(self):
        guest = self.home("Modern", right=False, guest=True)
        self.send("tap", *center(target(guest, "Settings")))
        self.tap("Drivers", "Guest", "Modern · Night", guest=True)
        self.tap("Switch to LabPilot", "Active · Guest", "Switch to Driver", guest=True)
        self.verify()
