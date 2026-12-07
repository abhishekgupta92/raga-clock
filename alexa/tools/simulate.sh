#!/usr/bin/env bash
# Speak to the deployed skill and print what Alexa says back.
#
# The unit tests exercise the handler in isolation; this exercises the real
# thing -- the built interaction model resolving an utterance to an intent, and
# the deployed Lambda answering it. The two catch different failures, and only
# this one would notice that a slot never resolved or that the model did not
# build.
#
# Usage:
#   alexa/tools/simulate.sh <skill-id> [locale] "utterance" ["utterance" ...]

set -uo pipefail

SKILL="${1:?usage: simulate.sh <skill-id> [locale] \"utterance\" ...}"
shift
LOCALE="en-IN"
case "${1:-}" in
  [a-z][a-z]-[A-Z][A-Z]) LOCALE="$1"; shift ;;
esac

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

for utterance in "$@"; do
  printf '\n>>> "%s"  [%s]\n' "$utterance" "$LOCALE"

  ask smapi simulate-skill --skill-id "$SKILL" --stage development \
      --device-locale "$LOCALE" --session-mode FORCE_NEW_SESSION \
      --input-content "$utterance" > "$TMP/start.json" 2>&1

  id="$(python3 -c "import json;print(json.load(open('$TMP/start.json')).get('id',''))" 2>/dev/null)"
  if [ -z "$id" ]; then
    echo "    could not start simulation:"; head -c 300 "$TMP/start.json"; continue
  fi

  # The simulation is asynchronous; poll until it settles.
  for _ in $(seq 1 10); do
    ask smapi get-skill-simulation --skill-id "$SKILL" --stage development \
        --simulation-id "$id" > "$TMP/result.json" 2>&1
    status="$(python3 -c "import json;print(json.load(open('$TMP/result.json')).get('status',''))" 2>/dev/null)"
    [ "$status" = "SUCCESSFUL" ] || [ "$status" = "FAILED" ] && break
    sleep 5
  done

  python3 - "$TMP/result.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
if d.get("status") != "SUCCESSFUL":
    print("    status:", d.get("status"))
    print("    error:", json.dumps(d.get("result", {}).get("error", d.get("error")))[:400])
    raise SystemExit

exe = d["result"].get("skillExecutionInfo", {})
invocations = exe.get("invocations") or []
if not invocations:
    print("    the skill was not invoked -- the utterance did not reach it")
    raise SystemExit

resp = invocations[0].get("invocationResponse", {}).get("body", {}).get("response", {})
req = (invocations[0].get("invocationRequest", {}).get("body", {}).get("request", {}))
intent = (req.get("intent") or {}).get("name") or req.get("type")
slots = (req.get("intent") or {}).get("slots") or {}
resolved = []
for name, s in slots.items():
    for a in (s.get("resolutions") or {}).get("resolutionsPerAuthority", []):
        if a.get("status", {}).get("code") == "ER_SUCCESS_MATCH":
            resolved.append("%s=%s" % (name, a["values"][0]["value"]["name"]))
print("    intent: %s%s" % (intent, "  (%s)" % ", ".join(resolved) if resolved else ""))

speech = resp.get("outputSpeech") or {}
text = speech.get("text") or speech.get("ssml") or "(silent)"
print("    says:  ", text)

for directive in resp.get("directives", []) or []:
    if directive.get("type", "").startswith("AudioPlayer"):
        stream = directive.get("audioItem", {}).get("stream", {})
        print("    plays:  %s" % stream.get("url", "")[:92])
        print("    token:  %s" % stream.get("token"))
PY
done
