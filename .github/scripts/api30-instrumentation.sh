#!/usr/bin/env bash
set -euo pipefail

capture_instrumentation_diagnostics() {
  local status=$?
  trap - EXIT

  if adb get-state >/dev/null 2>&1; then
    adb logcat -d -b all -t 5000 > instrumentation-logcat.log 2>&1 ||
      echo "Unable to capture emulator logcat diagnostics" >&2
  fi

  exit "$status"
}
trap capture_instrumentation_diagnostics EXIT

# Verify the exact APK downloaded from the build job can install.
bash .github/scripts/install-api30.sh

# Gradle rebuilds the app for connected tests with this job's debug
# signing key. Remove the artifact-signed install first.
adb uninstall com.astra.agent

# Listing packages succeeds when the package is absent; `pm path` returns a
# failure status for that expected case on some Android releases.
PACKAGE_LIST="$(adb shell pm list packages --user 0 com.astra.agent | tr -d '\r')"
if printf '%s\n' "$PACKAGE_LIST" | grep -Fxq 'package:com.astra.agent'; then
  echo "Ad Astra remained installed after uninstall: $PACKAGE_LIST" >&2
  exit 1
fi
echo "Confirmed Ad Astra is uninstalled: ${PACKAGE_LIST:-no package entry returned}"

./gradlew assembleDebug 2>&1 | tee instrumentation-build.log
./gradlew connectedDebugAndroidTest 2>&1 | tee connected-debug-android-test.log
