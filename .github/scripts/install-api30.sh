#!/usr/bin/env bash
set -euo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"

adb wait-for-device
timeout 120 bash -c 'until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" == "1" ]]; do sleep 2; done'

EMULATOR_ABI="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
EMULATOR_SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
echo "Emulator ABI: $EMULATOR_ABI"
echo "Android SDK: $EMULATOR_SDK"
test "$EMULATOR_SDK" = "30"
test -n "$EMULATOR_ABI"
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1"

adb logcat -c
set +e
adb install -r "$APK" 2>&1 | tee package-install.txt
INSTALL_STATUS=${PIPESTATUS[0]}
set -e
echo "adb install exit status: $INSTALL_STATUS"

adb logcat -d -b all -t 5000 | tee package-manager-all.log
grep -E "PackageManager|PackageInstaller|INSTALL_|pm:" package-manager-all.log | tee package-manager.log || true
adb shell dumpsys package com.astra.agent > package-dumpsys.txt || true

if [ "$INSTALL_STATUS" -eq 0 ]; then
  adb shell pm path com.astra.agent | tee package-path.txt
  grep -E "versionName=|versionCode=|targetSdk=|minSdk=" package-dumpsys.txt || true
fi

exit "$INSTALL_STATUS"
