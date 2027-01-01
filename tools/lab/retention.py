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
    for label in ("Home", "Maps", "Voice command", "Raise media volume", "Lower media volume",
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


class Cockpit:
    def __init__(self, query, package, focused):
        self.query = query
        self.package = package
        self.focused = focused

    def read(self, *labels):
        for attempt in range(3):
            if attempt:
                time.sleep(2)
            dump = self.query("shell", "-tt", "uiautomator", "dump", "/dev/tty", timeout=210)
            nodes = controls(dump, self.package)
            if all(any(n.get("text") == label for n in nodes) for label in labels):
                return nodes
        raise RuntimeError("Expected preview controls missing: " + ", ".join(labels))

    def send(self, *args):
        require(self.focused(self.query("shell", "dumpsys", "window", timeout=90)), "Preview lost focus")
        self.query("shell", "input", *args, timeout=120)

    def tap(self, label, *markers):
        nodes = self.read(label, *markers)
        targets = [n for n in nodes if n.get("text") == label]
        require(len(targets) == 1 and targets[0].get("enabled") == "true", "Unavailable control: " + label)
        self.send("tap", *center(targets[0]))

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
        self.verify()

    def verify(self):
        self.tap("Settings", "Elegant", "My garage")
        self.tap("Done", "Drivers", "LabPilot", "Elegant · Day")
        self.read("Elegant", "My garage")

    def restore(self):
        self.tap("Settings", "Modern", "My garage")
        self.tap("Drivers", "Guest", "Modern · Night")
        self.tap("Switch to LabPilot", "Active · Guest", "Switch to Driver")
        self.verify()
