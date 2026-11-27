#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TEST_ROOT="$(mktemp -d)"
trap 'rm -rf "$TEST_ROOT"' EXIT

mkdir -p "$TEST_ROOT/.github/scripts" "$TEST_ROOT/bin" \
  "$TEST_ROOT/app/build/outputs/apk/debug"
cp "$REPO_ROOT/.github/scripts/api30-instrumentation.sh" \
  "$REPO_ROOT/.github/scripts/install-api30.sh" \
  "$TEST_ROOT/.github/scripts/"
: > "$TEST_ROOT/app/build/outputs/apk/debug/app-debug.apk"

cat > "$TEST_ROOT/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail

case "$*" in
  "wait-for-device")
    ;;
  "get-state")
    echo device
    ;;
  "shell getprop sys.boot_completed")
    echo 1
    ;;
  "shell getprop ro.product.cpu.abi")
    echo x86_64
    ;;
  "shell getprop ro.build.version.sdk")
    echo 30
    ;;
  "logcat -c")
    ;;
  "install -r app/build/outputs/apk/debug/app-debug.apk")
    touch "$API30_ADB_STATE"
    echo Success
    ;;
  "logcat -d -b all -t 5000")
    echo "PackageManager: mock diagnostics"
    ;;
  "shell dumpsys package com.astra.agent")
    echo "versionName=0.2.0"
    ;;
  "uninstall com.astra.agent")
    if [[ "${API30_ADB_KEEP_INSTALLED:-0}" != 1 ]]; then
      rm -f "$API30_ADB_STATE"
    fi
    echo Success
    ;;
  "shell pm path com.astra.agent")
    if [[ -f "$API30_ADB_STATE" ]]; then
      echo package:/data/app/com.astra.agent/base.apk
    else
      echo "Error: package com.astra.agent was not found" >&2
      exit 1
    fi
    ;;
  "shell pm list packages --user 0 com.astra.agent")
    if [[ -f "$API30_ADB_STATE" ]]; then
      echo package:com.astra.agent
    fi
    ;;
  *)
    echo "Unexpected adb invocation: $*" >&2
    exit 64
    ;;
esac
ADB
chmod +x "$TEST_ROOT/bin/adb"

cat > "$TEST_ROOT/gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -euo pipefail
case "$*" in
  assembleDebug|connectedDebugAndroidTest)
    printf '%s\n' "$*" >> "$API30_GRADLE_MARKER"
    ;;
  *)
    echo "Unexpected Gradle invocation: $*" >&2
    exit 64
    ;;
esac
echo "BUILD SUCCESSFUL"
GRADLE
chmod +x "$TEST_ROOT/gradlew"

export PATH="$TEST_ROOT/bin:$PATH"
export API30_ADB_STATE="$TEST_ROOT/app-installed"
export API30_GRADLE_MARKER="$TEST_ROOT/gradle-ran"

if (
  cd "$TEST_ROOT"
  set -euo pipefail
  PACKAGE_PATH="$(adb shell pm path com.astra.agent 2>&1 | tr -d '\r')"
); then
  echo "The original pm path probe unexpectedly succeeded for an absent app" >&2
  exit 1
fi

(
  cd "$TEST_ROOT"
  bash .github/scripts/api30-instrumentation.sh
) > "$TEST_ROOT/success.log" 2>&1

grep -F "adb install exit status: 0" "$TEST_ROOT/success.log"
grep -F "Confirmed Ad Astra is uninstalled" "$TEST_ROOT/success.log"
grep -Fx "assembleDebug" "$TEST_ROOT/gradle-ran"
grep -Fx "connectedDebugAndroidTest" "$TEST_ROOT/gradle-ran"
test ! -f "$TEST_ROOT/app-installed"
test -s "$TEST_ROOT/instrumentation-logcat.log"
test -s "$TEST_ROOT/instrumentation-build.log"
test -s "$TEST_ROOT/connected-debug-android-test.log"

rm -f "$TEST_ROOT/gradle-ran"
if (
  cd "$TEST_ROOT"
  API30_ADB_KEEP_INSTALLED=1 bash .github/scripts/api30-instrumentation.sh
) > "$TEST_ROOT/installed.log" 2>&1; then
  echo "Instrumentation unexpectedly continued with the app installed" >&2
  exit 1
fi

grep -F "Ad Astra remained installed after uninstall" "$TEST_ROOT/installed.log"
test ! -f "$TEST_ROOT/gradle-ran"

echo "API 30 instrumentation shell-flow tests passed"
