#!/usr/bin/env bash
# Smoke test on a running emulator or phone: install the APK, open the app, let Android's monkey tap around,
# and fail if the app crashed or froze (ANR). Needs no test code, so every app can use it as is.
# Usage: tools/device_smoke.sh <apk> <package> [events]
# Used by .github/workflows/device-tests.yml, and works the same against the laptop emulator or a USB phone.
set -euo pipefail
apk="$1"; pkg="$2"; events="${3:-400}"
out="${SMOKE_OUT:-smoke}"; mkdir -p "$out"

adb wait-for-device
adb install -r -g "$apk"
adb logcat -c
adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 10
adb shell screencap -p /sdcard/first.png && adb pull /sdcard/first.png "$out/first-screen.png" >/dev/null || true

# Random taps, swipes and back presses; no home/power keys so the app stays in front.
set +e
adb shell monkey -p "$pkg" -s 42 --throttle 150 --pct-syskeys 0 --pct-appswitch 0 \
  --ignore-security-exceptions -v "$events" > "$out/monkey.txt" 2>&1
set -e
adb logcat -d > "$out/logcat.txt" || true

failed=0
if grep -qE "^// (CRASH|NOT RESPONDING): $pkg" "$out/monkey.txt"; then failed=1; fi
if grep -A3 "FATAL EXCEPTION" "$out/logcat.txt" | grep -q "Process: $pkg"; then failed=1; fi
if grep -qE "ANR in $pkg( |$)" "$out/logcat.txt"; then failed=1; fi

if [ "$failed" = 1 ]; then
  echo "::error::$pkg crashed or froze during the smoke test. First lines of the crash:"
  grep -A25 -E "FATAL EXCEPTION|ANR in $pkg|^// (CRASH|NOT RESPONDING)" "$out/logcat.txt" "$out/monkey.txt" | head -60
  exit 1
fi
echo "Smoke test passed: $pkg opened and survived $events monkey events."
