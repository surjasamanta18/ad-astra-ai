#!/usr/bin/env python3
"""Capture and smoke-review all ten Ad Astra UI destinations on the API 30 emulator."""
import os
import subprocess
import time
import xml.etree.ElementTree as ET

OUT = "ui-review"
os.makedirs(OUT, exist_ok=True)

def run(args, binary=False):
    result = subprocess.run(args, check=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    return result.stdout if binary else result.stdout.decode("utf-8", "replace")

def adb(*args):
    return run(["adb", *args])

def dump():
    last_output = ""
    for attempt in range(8):
        last_output = adb("shell", "uiautomator", "dump", "/sdcard/astra-window.xml")
        local_xml = os.path.join("/tmp", "astra-window.xml")
        pulled = subprocess.run(
            ["adb", "pull", "/sdcard/astra-window.xml", local_xml],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True
        )
        if pulled.returncode == 0 and os.path.exists(local_xml):
            with open(local_xml, "rb") as xml_file:
                raw = xml_file.read()
            xml_start = raw.find(b"<?xml")
            if xml_start >= 0:
                try:
                    return ET.fromstring(raw[xml_start:])
                except ET.ParseError:
                    pass
        else:
            raw = pulled.stdout.encode("utf-8", "replace")
        time.sleep(0.5)
    raise RuntimeError(
        "Could not read a valid UI hierarchy after retries. "
        f"uiautomator={last_output.strip()!r}; cat={raw[:240]!r}"
    )

def node_bounds(node):
    bounds = node.attrib.get("bounds", "")
    if not bounds:
        return None
    left_top, right_bottom = bounds[1:-1].split("][")
    x1, y1 = map(int, left_top.split(","))
    x2, y2 = map(int, right_bottom.split(","))
    return x1, y1, x2, y2

def scrollable_bounds(root):
    scrollables = []
    for node in root.iter("node"):
        bounds = node_bounds(node)
        if node.attrib.get("scrollable") == "true" and bounds:
            x1, y1, x2, y2 = bounds
            scrollables.append(((x2 - x1) * (y2 - y1), bounds))
    return max(scrollables, default=(0, None))[1]

def swipe_scroll(bounds, toward_top):
    x1, y1, x2, y2 = bounds
    center_x = (x1 + x2) // 2
    height = y2 - y1
    if toward_top:
        start_y, end_y = y1 + height // 4, y1 + 3 * height // 4
    else:
        start_y, end_y = y1 + 3 * height // 4, y1 + height // 4
    adb("shell", "input", "swipe", str(center_x), str(start_y), str(center_x), str(end_y), "250")

def tap_text(target, exact=False, timeout=45):
    deadline = time.time() + timeout
    reset_scroll = False
    scanned = 0
    while time.time() < deadline:
        root = dump()
        for node in root.iter("node"):
            text = node.attrib.get("text", "")
            desc = node.attrib.get("content-desc", "")
            match = (text == target or desc == target) if exact else (target in text or target in desc)
            bounds = node_bounds(node)
            if match and bounds:
                x1, y1, x2, y2 = bounds
                adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                return
        bounds = scrollable_bounds(root)
        if bounds is None:
            break
        if not reset_scroll:
            for _ in range(6):
                swipe_scroll(bounds, toward_top=True)
            reset_scroll = True
        elif scanned < 8:
            swipe_scroll(bounds, toward_top=False)
            scanned += 1
        else:
            break
    raise RuntimeError("Could not find UI text after scrolling: " + target)

def wait_for_text(expected, timeout=12):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump()
        joined = " ".join(n.attrib.get("text", "") + " " + n.attrib.get("content-desc", "") for n in root.iter("node"))
        if expected in joined:
            return
        time.sleep(.25)
    raise RuntimeError("Timed out waiting for UI text: " + expected)

def capture(name, expected=None, screenshot_first=False):
    if expected:
        wait_for_text(expected, timeout=30)
    # Splash screens are transient: capture pixels before the comparatively
    # slow uiautomator hierarchy dump can outlast the splash animation.
    screenshot = run(["adb", "exec-out", "screencap", "-p"], True) if screenshot_first else None
    root = dump()
    if expected:
        texts = [n.attrib.get("text", "") + " " + n.attrib.get("content-desc", "") for n in root.iter("node")]
        joined = " ".join(texts)
        if expected not in joined:
            raise RuntimeError(f"{name}: expected UI label not found: {expected}")
    with open(os.path.join(OUT, name + ".xml"), "wb") as f:
        f.write(ET.tostring(root, encoding="utf-8"))
    if screenshot is None:
        screenshot = run(["adb", "exec-out", "screencap", "-p"], True)
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(screenshot)
    print(f"Captured screenshot: {name}")
    print(f"UI_REVIEW_PASS {name}: {expected or 'transient launch screen captured immediately'}")

adb("shell", "am", "force-stop", "com.astra.agent")
adb("shell", "am", "start", "-n", "com.astra.agent/.MainActivity")
# Capture the transient branded launch screen without invoking UIAutomator.
# A hierarchy dump can take tens of seconds on a cold API 30 emulator and would
# miss the short splash window as well as consume the Home-screen wait budget.
splash = run(["adb", "exec-out", "screencap", "-p"], True)
with open(os.path.join(OUT, "01-splash.png"), "wb") as f:
    f.write(splash)
print("Captured screenshot: 01-splash")
print("UI_REVIEW_PASS 01-splash: transient launch screen captured immediately")

# Cold emulator startup and first Compose composition can be slow. Give the
# stable Home destination a generous deadline; each hierarchy read is itself
# a blocking adb operation and may take several seconds on a loaded emulator.
wait_for_text("Hi, I'm Ad Astra", timeout=90)
capture("02-home", "Hi, I'm Ad Astra")
tap_text("Chat", exact=True); capture("03-chat", "Hello! How can I help you today?")
tap_text("Tasks", exact=True); capture("04-tasks", "My Tasks")
tap_text("Settings", exact=True); capture("05-settings", "Personalize your Ad Astra experience.")
tap_text("Activity & History"); capture("06-activity", "Activity & History")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
wait_for_text("Personalize your Ad Astra experience.")
tap_text("Memory"); capture("07-memory", "Memory")
tap_text("Back", exact=True)
tap_text("Tools & Permissions"); capture("08-tools", "Tools & Permissions")
tap_text("Back", exact=True)
tap_text("AI Provider & API Key"); capture("09-provider", "AI Provider & API Key")
tap_text("Back", exact=True)
tap_text("Home", exact=True)
tap_text("Settings", exact=True)
wait_for_text("Personalize your Ad Astra experience.")
tap_text("Voice console", exact=True)
# Keep the voice console in its safe, microphone-off state.
capture("10-listening", "Background voice is off")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
wait_for_text("Personalize your Ad Astra experience.")
print("UI_REVIEW_COMPLETE screens=10")
