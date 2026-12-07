#!/usr/bin/env python3
"""Check that every track in the Alexa catalogue still plays.

The web app's `audit.py` does this for YouTube videoIds. This is the same idea
for the Alexa catalogue, and it matters more: a dead YouTube embed is skipped
silently in a browser, but a dead stream on an Echo is a few seconds of nothing
followed by Alexa giving up. Archive items do get taken down, renamed or moved.

A track is considered healthy if a HEAD (falling back to a one-byte range GET)
returns 200 or 206 with an audio content type. Nothing is downloaded.

Exit codes, matching audit.py's convention:
    0  everything plays
    1  at least one dead stream
    2  too many failures to trust the result (looks like throttling)

Usage:
    python3 alexa/tools/audit_streams.py
    python3 alexa/tools/audit_streams.py --json
"""

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
CATALOG = os.path.join(os.path.dirname(HERE), "lambda", "catalog.json")
REPORT = os.path.join(os.path.dirname(os.path.dirname(HERE)), "alexa-audit-report.json")

UA = "raga-clock-alexa-audit/1.0 (checks that catalogued streams still resolve)"
TIMEOUT = 25

# Above this share of failures, assume we are being throttled rather than that
# the Archive lost half its collection overnight.
THROTTLE_RATIO = 0.4


def check(track):
    url = track["url"]
    try:
        req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            ctype = (r.headers.get("Content-Type") or "").lower()
            if r.status in (200, 206) and ("audio" in ctype or "octet-stream" in ctype):
                return track, True, "%s %s" % (r.status, ctype.split(";")[0])
            return track, False, "%s %s" % (r.status, ctype or "no content type")
    except urllib.error.HTTPError as e:
        # Some Archive nodes refuse HEAD but serve a ranged GET perfectly well.
        if e.code in (405, 501):
            try:
                req = urllib.request.Request(
                    url, headers={"User-Agent": UA, "Range": "bytes=0-1"})
                with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                    if r.status in (200, 206):
                        return track, True, "%s (range)" % r.status
            except Exception as inner:
                return track, False, "range fallback: %s" % inner
        return track, False, "HTTP %s" % e.code
    except Exception as e:
        return track, False, str(e)[:120]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", action="store_true", help="write a JSON report")
    ap.add_argument("--workers", type=int, default=8)
    args = ap.parse_args()

    catalogue = json.load(open(CATALOG, encoding="utf-8"))
    tracks = [t for ts in catalogue["ragas"].values() for t in ts]
    if not tracks:
        print("catalogue is empty")
        return 1

    print("checking %d streams\n" % len(tracks))
    started = time.time()
    dead = []

    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for i, (track, ok, note) in enumerate(pool.map(check, tracks), 1):
            if not ok:
                dead.append({"raga": track["raga"], "title": track["title"],
                             "url": track["url"], "source": track["source"],
                             "reason": note})
                print("  DEAD  %-22s %s  (%s)" % (track["raga"], track["title"][:48], note))
            if i % 50 == 0:
                print("  ... %d/%d" % (i, len(tracks)))

    ratio = len(dead) / float(len(tracks))
    print("\n%d/%d dead in %.0fs" % (len(dead), len(tracks), time.time() - started))

    if args.json:
        with open(REPORT, "w", encoding="utf-8") as f:
            json.dump({"checked": len(tracks), "dead": dead,
                       "generated": time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime())},
                      f, indent=1, ensure_ascii=False)
        print("report -> %s" % REPORT)

    if ratio > THROTTLE_RATIO:
        print("refusing to trust this run: %.0f%% failed, which looks like "
              "throttling rather than rot" % (ratio * 100))
        return 2
    if dead:
        ragas_lost = [r for r, ts in catalogue["ragas"].items()
                      if all(any(d["url"] == t["url"] for d in dead) for t in ts)]
        if ragas_lost:
            print("ragas with nothing left to play: %s" % ", ".join(ragas_lost))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
