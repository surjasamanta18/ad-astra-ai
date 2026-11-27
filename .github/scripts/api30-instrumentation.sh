#!/usr/bin/env bash
set -euo pipefail

# Verify the exact APK downloaded from the build job can install.
bash .github/scripts/install-api30.sh

# Gradle rebuilds the app for connected tests with this job's debug
# signing key. Remove the artifact-signed install first.
adb uninstall com.astra.agent

# `pm path` may exit successfully while printing an error for a missing
# package. Only a real `package:` result means the app is still installed.
PACKAGE_PATH="$(adb shell pm path com.astra.agent 2>&1 | tr -d '\r')"
if printf '%s\n' "$PACKAGE_PATH" | grep -q '^package:'; then
  echo "Ad Astra remained installed after uninstall: $PACKAGE_PATH" >&2
  exit 1
fi
echo "Confirmed Ad Astra is uninstalled: ${PACKAGE_PATH:-no package path returned}"

./gradlew connectedDebugAndroidTest
