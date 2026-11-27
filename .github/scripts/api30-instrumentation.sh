#!/usr/bin/env bash
set -euo pipefail

# Verify the exact APK downloaded from the build job can install.
bash .github/scripts/install-api30.sh

# Gradle rebuilds the app for connected tests with this job's debug signing key.
# Remove the artifact-signed install so Android can install the locally rebuilt APK.
adb uninstall com.astra.agent
PACKAGE_PATH="$(adb shell pm path com.astra.agent | tr -d '\r')"
if [[ -n "$PACKAGE_PATH" ]]; then
  echo "Ad Astra remained installed after uninstall: $PACKAGE_PATH" >&2
  exit 1
fi

./gradlew connectedDebugAndroidTest
