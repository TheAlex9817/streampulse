#!/usr/bin/env bash
# Builds and runs the app's instrumentation suite against one connected device.
#
# Usage:
#   tools/run-device-tests.sh [gradle args...]
#
# The default device is the OnePlus 6 attached to this workspace (0307ecbd);
# override it with ANDROID_SERIAL=<serial> if needed.
set -euo pipefail

SERIAL="${ANDROID_SERIAL:-0307ecbd}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"

if [[ "$("$ADB" -s "$SERIAL" get-state 2>/dev/null || true)" != "device" ]]; then
    echo "error: device $SERIAL is not attached or ready" >&2
    "$ADB" devices -l >&2 || true
    exit 1
fi

restore_display() {
    "$ADB" -s "$SERIAL" shell wm density reset >/dev/null 2>&1 || true
    "$ADB" -s "$SERIAL" shell svc power stayon false >/dev/null 2>&1 || true
}
trap restore_display EXIT

# Keep the screen awake during the connected run; a dozing device pauses the
# activity under test and the Compose assertions cannot see it.
"$ADB" -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1 || true
"$ADB" -s "$SERIAL" shell svc power stayon true >/dev/null 2>&1 || true

# Instrumented tests launch the real app against its on-device database. Old
# debug installs may carry a legacy schema the current build cannot open, so
# start every run from a clean app state (never touching another package).
"$ADB" -s "$SERIAL" shell pm clear com.iptvplayer.debug >/dev/null 2>&1 || true

cd "$ROOT"
ANDROID_SERIAL="$SERIAL" ./gradlew :app:connectedDebugAndroidTest "$@"
