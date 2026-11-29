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
    adb("shell", "uiautomator", "dump", "/sdcard/astra-window.xml")
    return ET.fromstring(run(["adb", "exec-out", "cat", "/sdcard/astra-window.xml"], True))

def tap_text(target, exact=False, timeout=12):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump()
        for node in root.iter("node"):
            text = node.attrib.get("text", "")
            desc = node.attrib.get("content-desc", "")
            clickable = node.attrib.get("clickable") == "true"
            match = (text == target or desc == target) if exact else (target in text or target in desc)
            if clickable and match and node.attrib.get("bounds"):
                bounds = node.attrib["bounds"]
                left_top, right_bottom = bounds[1:-1].split("][")
                x1, y1 = map(int, left_top.split(","))
                x2, y2 = map(int, right_bottom.split(","))
                adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                time.sleep(1.1)
                return
        time.sleep(.35)
    raise RuntimeError("Could not find clickable UI text: " + target)

def capture(name, expected):
    root = dump()
    texts = [n.attrib.get("text", "") + " " + n.attrib.get("content-desc", "") for n in root.iter("node")]
    joined = " ".join(texts)
    if expected not in joined:
        raise RuntimeError(f"{name}: expected UI label not found: {expected}")
    with open(os.path.join(OUT, name + ".xml"), "wb") as f:
        f.write(ET.tostring(root, encoding="utf-8"))
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(run(["adb", "exec-out", "screencap", "-p"], True))
    print(f"UI_REVIEW_PASS {name}: {expected}")

adb("shell", "am", "force-stop", "com.astra.agent")
adb("shell", "am", "start", "-n", "com.astra.agent/.MainActivity")
time.sleep(.25)
with open(os.path.join(OUT, "01-splash.png"), "wb") as f:
    f.write(run(["adb", "exec-out", "screencap", "-p"], True))
time.sleep(1.4)
capture("02-home", "Good Morning!")
tap_text("Chat", exact=True); capture("03-chat", "Ad Astra")
tap_text("Tasks", exact=True); capture("04-tasks", "Tasks")
tap_text("Settings", exact=True); capture("05-settings", "Settings")
tap_text("Activity & History"); capture("06-activity", "Activity & History")
tap_text("Back", exact=True); capture("05-settings-return", "Settings")
tap_text("Memory"); capture("07-memory", "Memory")
tap_text("Back", exact=True); capture("05-settings-return-2", "Settings")
tap_text("Tools & Permissions"); capture("08-tools", "Tools & Permissions")
tap_text("Back", exact=True); capture("05-settings-return-3", "Settings")
tap_text("AI Provider & API Key"); capture("09-provider", "AI Provider & API Key")
tap_text("Back", exact=True); capture("05-settings-return-4", "Settings")
tap_text("Home", exact=True); time.sleep(.5)
tap_text("Ready to help you"); capture("10-listening", "Voice session")
print("UI_REVIEW_COMPLETE screens=10")
