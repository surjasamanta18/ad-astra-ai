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

def tap_text(target, exact=False, timeout=12):
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump()
        for node in root.iter("node"):
            text = node.attrib.get("text", "")
            desc = node.attrib.get("content-desc", "")
            match = (text == target or desc == target) if exact else (target in text or target in desc)
            if match and node.attrib.get("bounds"):
                bounds = node.attrib["bounds"]
                left_top, right_bottom = bounds[1:-1].split("][")
                x1, y1 = map(int, left_top.split(","))
                x2, y2 = map(int, right_bottom.split(","))
                adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                time.sleep(1.1)
                return
        time.sleep(.35)
    raise RuntimeError("Could not find clickable UI text: " + target)

def wait_for_text(expected, timeout=12):
    deadline = time.time() + timeout
    last_seen = ""
    launcher_anr_waits = 0
    while time.time() < deadline:
        root = dump()
        joined = " ".join(n.attrib.get("text", "") + " " + n.attrib.get("content-desc", "") for n in root.iter("node"))
        if expected in joined:
            return
        last_seen = joined
        if "Pixel Launcher isn't responding" in joined and launcher_anr_waits < 2:
            print("Waiting for Pixel Launcher to recover from its startup ANR.")
            tap_text("Wait", exact=True, timeout=3)
            launcher_anr_waits += 1
            continue
        time.sleep(.25)
    raise RuntimeError(f"Timed out waiting for UI text: {expected}; visible UI text: {last_seen}")

def capture(name, expected=None, screenshot_first=False):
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
# Capture the transient branded launch screen immediately. UI hierarchy dumps
# can take longer than the splash's 2.2-second display window, so validate the
# stable Home destination separately rather than racing the splash animation.
capture("01-splash", screenshot_first=True)
wait_for_text("Hi, I'm Ad Astra", timeout=20)
capture("02-home", "Hi, I'm Ad Astra")
tap_text("Chat", exact=True); capture("03-chat", "Hello! How can I help you today?")
tap_text("Tasks", exact=True); capture("04-tasks", "Tasks")
tap_text("Settings", exact=True); capture("05-settings", "Settings")
tap_text("Activity & History"); capture("06-activity", "Activity & History")
tap_text("Back", exact=True)
tap_text("Memory"); capture("07-memory", "Memory")
tap_text("Back", exact=True)
tap_text("Tools & Permissions"); capture("08-tools", "Tools & Permissions")
tap_text("Back", exact=True)
tap_text("AI Provider & API Key"); capture("09-provider", "AI Provider & API Key")
tap_text("Back", exact=True)
tap_text("Home", exact=True); time.sleep(.5)
adb("shell", "pm", "grant", "com.astra.agent", "android.permission.RECORD_AUDIO")
tap_text("Start voice assistant", exact=True)
# Capture the Listening destination in its safe, microphone-off state.
# The test must never start a live microphone session automatically.
capture("10-listening", "Voice session is off")
print("UI_REVIEW_COMPLETE screens=10")
