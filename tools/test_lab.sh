#!/usr/bin/env bash
# Real-phone check before production: Firebase Test Lab installs the release build on a real phone in Google's lab
# and its Robo crawler taps through the app for a few minutes. A crash blocks the production release.
# Free plan (Spark): about 5 real-phone runs a day, shared by all our apps. If that is used up, the run says so and the
# release goes ahead: the build was already checked on internal testing and by the emulator/Robolectric tests.
# Usage: tools/test_lab.sh <app.aab or app.apk>   Needs the FIREBASE_TEST_LAB secret in TEST_LAB_KEY.
# Org rule (navgurukul app-playbook): every Play app runs this before production. Don't remove it.
set -uo pipefail
app="$1"
if [ -z "${TEST_LAB_KEY:-}" ]; then
  echo "::error::The FIREBASE_TEST_LAB secret is missing, so the real-phone check can't run. See store/play-ci.md."
  exit 1
fi
key="${RUNNER_TEMP:-/tmp}/testlab.json"
printf '%s' "$TEST_LAB_KEY" > "$key"
trap 'rm -f "$key"' EXIT
gcloud auth activate-service-account --key-file "$key" -q >/dev/null
project="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["project_id"])' "$key")"

# Pick a real phone like our learners': an Android, Samsung or Xiaomi mid-range phone on Android 11-14.
device="$(gcloud firebase test android models list --project "$project" --filter=form=PHYSICAL --format=json 2>/dev/null | python3 -c '
import json, sys
models = json.load(sys.stdin)
pref = ["samsung", "xiaomi", "redmi", "motorola", "oneplus", "google"]
best = None
for m in models:
    vers = [int(v) for v in m.get("supportedVersionIds", []) if str(v).isdigit()]
    vers = [v for v in vers if 30 <= v <= 34]
    if not vers:
        continue
    maker = (m.get("manufacturer") or m.get("brand") or "").lower()
    rank = next((i for i, p in enumerate(pref) if p in maker), len(pref))
    cand = (rank, -max(vers), m["id"], max(vers))
    if best is None or cand < best:
        best = cand
print(f"model={best[2]},version={best[3]},locale=en_IN,orientation=portrait" if best else "")
')"
if [ -z "$device" ]; then
  echo "::warning::Test Lab lists no suitable real phone right now; skipping the real-phone check."
  exit 0
fi
echo "Real-phone check on $device"

out="${RUNNER_TEMP:-/tmp}/testlab.txt"
gcloud firebase test android run --project "$project" --type robo --app "$app" --device "$device" \
  --timeout 180s --num-flaky-test-attempts 0 --format=json 2>&1 | tee "$out"
rc=${PIPESTATUS[0]}
{
  echo "### Real-phone check (Firebase Test Lab)"
  echo "Device: \`$device\`"
  grep -oE "https://console.firebase.google.com/[^ ]*" "$out" | head -1 | sed 's/^/Results: /'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

case "$rc" in
  0) echo "Real-phone check passed."; exit 0 ;;
  10) echo "::error::The app crashed or failed on a real phone in Test Lab. Production is blocked. Open the results link above."; exit 1 ;;
  15|18|19) echo "::warning::Test Lab couldn't finish the run (code $rc: inconclusive, no matching device or cancelled). Going ahead."; exit 0 ;;
esac
if grep -qiE "quota|RESOURCE_EXHAUSTED|limit (has been )?(reached|exceeded)" "$out"; then
  echo "::warning::Today's free Test Lab runs are used up (shared by all our apps). Going ahead without the real-phone check."
  echo "Free daily quota used up; skipped." >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
  exit 0
fi
echo "::error::Test Lab run failed to start (exit $rc). See the log above."
exit 1
