#!/usr/bin/env python3
"""Generate android/app/src/main/assets/catalog.json from the web app's data.

The website is the source of truth. Running this after any change to data.js,
kabir.js or artists.js keeps the Android app reading exactly the same
catalogue, so the two clients cannot drift apart.

    python3 tools/export_catalog.py

A recording is identified by its videoId and may belong to several collections
(Kumar Gandharva's "Nirbhay Nirgun Gun Re" is both a Late Night nirguni bhajan
and part of the Kabir Nirgun pool), so tracks are unique and membership is a
list rather than the same recording appearing twice.
"""
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "android/app/src/main/assets/catalog.json")

# The Alexa skill's catalogue of openly licensed Internet Archive recordings.
# These are the only tracks the Android app may play in the background: unlike
# YouTube, their licences allow streaming them through our own player.
OPEN_AUDIO = os.path.join(ROOT, "alexa/lambda/catalog.json")
OPEN_AUDIO_REF = "origin/main:alexa/lambda/catalog.json"
# Per-recording sound-quality verdicts from tools/audit_open_audio.py. Anything
# judged "poor" (muffled, buried in hiss or crackle, or dead) is left out.
QUALITY = os.path.join(ROOT, "tools/open_audio_quality.json")

RAGA_ALIAS = {
    "pooriya": "Puriya", "des": "Desh", "puriya dhanashree": "Puriya Dhanashri",
    "shuddha kalyan": "Shuddh Kalyan", "sohoni": "Sohni", "pilu": "Piloo",
    "miyan ki todi": "Miyan ki Todi", "miyan ki malhar": "Miyan ki Malhar",
    "hamsadhwani": "Hansadhwani", "shree": "Shri", "bageshree": "Bageshri",
    "rageshree": "Rageshri", "jaijaivanti": "Jaijaiwanti", "chayanat": "Chhayanat",
    "bhimplasi": "Bhimpalasi", "marva": "Marwa", "bhoop": "Bhupali",
}


def js_array(path, const):
    """Pull a top-level `const NAME = [...]` array out of a JS file."""
    src = open(os.path.join(ROOT, path), encoding="utf-8").read()
    start = src.index("[", src.index("const " + const))
    depth = 0
    for i in range(start, len(src)):
        depth += (src[i] == "[") - (src[i] == "]")
        if depth == 0:
            return json.loads(src[start:i + 1])
    raise ValueError(f"unterminated array for {const} in {path}")


def norm_raga(raga):
    if not raga:
        return None
    return RAGA_ALIAS.get(re.sub(r"\s+", " ", raga.lower()).strip(), raga)


def split_artists(credit):
    # Commas only: "&" is part of a duo name like "Rajan & Sajan Mishra".
    return [a.strip() for a in (credit or "").split(",") if a.strip()]


def load_open_audio():
    """The skill's catalogue: from the working tree, else from main via git."""
    if os.path.exists(OPEN_AUDIO):
        with open(OPEN_AUDIO, encoding="utf-8") as fh:
            return json.load(fh)
    try:
        raw = subprocess.run(["git", "show", OPEN_AUDIO_REF], cwd=ROOT, check=True,
                             capture_output=True).stdout
    except (OSError, subprocess.CalledProcessError):
        print(f"WARNING: no {os.path.relpath(OPEN_AUDIO, ROOT)} and no {OPEN_AUDIO_REF}; "
              "exporting without background-playable audio", file=sys.stderr)
        return None
    return json.loads(raw.decode("utf-8"))


def open_audio_artists(credit):
    # "Roshan Ara Begum, Ustad Bade Ghulam Ali Khan and others"
    names = []
    for part in split_artists(credit):
        part = re.sub(r"\s+and others$", "", part).strip()
        if part and part.lower() != "unknown artist":
            names.append(part)
    return names


def main():
    prahars = js_array("data.js", "PRAHARS")
    kabir = js_array("kabir.js", "KABIR_STYLES")
    artists = js_array("artists.js", "ARTIST_INFO")

    by_id = {}

    def add(video_id, **fields):
        track = by_id.setdefault(
            video_id, {"videoId": video_id, "prahars": [], "pools": [], "kabirStyles": []}
        )
        for key, value in fields.items():
            if key in ("prahars", "pools", "kabirStyles"):
                for item in value:
                    if item not in track[key]:
                        track[key].append(item)
            elif value and not track.get(key):
                track[key] = value

    for prahar in prahars:
        for entry in prahar["options"]:
            raga = norm_raga(entry["raga"])
            add(entry["videoId"], title="Raga " + raga, raga=raga, credit=entry["artist"],
                artists=split_artists(entry["artist"]), mood=entry["mood"],
                prahars=[prahar["id"]], pools=["classical"])
        for entry in prahar["filmy"]:
            credit = entry["artist"]
            if entry.get("film"):
                credit += f" · {entry['film']} ({entry.get('year', '')})".replace(" ()", "")
            add(entry["videoId"], title=entry["song"], raga=norm_raga(entry.get("raga")),
                credit=credit, artists=split_artists(entry["artist"]), mood=entry["mood"],
                prahars=[prahar["id"]], pools=["filmy"])

    for style in kabir:
        for track in style["tracks"]:
            add(track["videoId"], title=track["title"], credit=track["artist"],
                artists=[track["artist"]], mood=track["note"],
                pools=["kabir"], kabirStyles=[style["key"]])

    # ---- openly licensed audio (Internet Archive) ---------------------------
    # Joins the same raga and prahar pools as the YouTube recordings, but is
    # keyed "ia:<item>/<file>" and carries an `audio` block, which is what tells
    # the app it can stream it itself and keep playing with the screen off.
    open_audio = load_open_audio()
    yt_prahars = {}
    for t in by_id.values():
        if t.get("raga"):
            yt_prahars.setdefault(t["raga"], set()).update(t["prahars"])
    open_count = 0
    dropped = []
    verdicts = {}
    if os.path.exists(QUALITY):
        with open(QUALITY, encoding="utf-8") as fh:
            verdicts = {r["url"]: r["verdict"] for r in json.load(fh)["recordings"]}
    elif open_audio:
        print(f"WARNING: no {os.path.relpath(QUALITY, ROOT)}; run tools/audit_open_audio.py "
              "first or unheard-of recordings ship unchecked", file=sys.stderr)
    if open_audio:
        known = open_audio.get("knownRagas", {})
        for raga_name, recordings in open_audio["ragas"].items():
            raga = norm_raga(raga_name)
            prahar_ids = known.get(raga_name) or sorted(yt_prahars.get(raga, ()))
            for rec in recordings:
                if verdicts.get(rec["url"]) == "poor":
                    dropped.append(rec["url"])
                    continue
                key = "ia:" + rec["url"].split("/download/", 1)[1]
                credit = re.sub(r"\s+", " ", rec["artist"].replace("\u200e", "")).strip()
                add(key, title=re.sub(r"\s+", " ", rec["title"].replace("\u200e", "")).strip(),
                    raga=raga, credit=credit, artists=open_audio_artists(credit),
                    prahars=prahar_ids, pools=["classical"],
                    audio={"url": rec["url"], "seconds": rec.get("seconds", 0),
                           "source": rec["source"], "licence": rec["licence"]})
                open_count += 1

    tracks = list(by_id.values())

    payload = {
        "version": 1,
        "source": "generated by tools/export_catalog.py — do not hand-edit",
        "prahars": [{k: p[k] for k in ("id", "start", "end", "time", "label", "familyRaga", "mood")}
                    for p in prahars],
        "kabirStyles": [{k: s[k] for k in ("id", "key", "label", "accent", "blurb")} for s in kabir],
        "artists": [{"key": a["key"], "name": a["name"], "img": a.get("img"),
                     "discipline": a.get("discipline"), "era": a.get("era")} for a in artists],
        "tracks": tracks,
    }

    ids = [t["videoId"] for t in tracks]
    if len(ids) != len(set(ids)):
        print("ERROR: duplicate videoIds after merge", file=sys.stderr)
        return 1
    missing = [t["videoId"] for t in tracks if not t.get("title") or not t.get("credit")]
    if missing:
        print(f"ERROR: {len(missing)} tracks missing title/credit: {missing[:5]}", file=sys.stderr)
        return 1

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, ensure_ascii=False, separators=(",", ":"))

    multi = sum(1 for t in tracks if len(t["pools"]) > 1)
    print(f"wrote {os.path.relpath(OUT, ROOT)} ({os.path.getsize(OUT) / 1024:.0f} KB)")
    print(f"  {len(tracks)} recordings, {multi} in more than one collection, "
          f"{open_count} openly licensed (background-playable), "
          f"{len(dropped)} left out for poor sound")
    print(f"  {len(payload['prahars'])} prahars, {len(payload['kabirStyles'])} Kabir styles, "
          f"{len(payload['artists'])} artist records")
    return 0


if __name__ == "__main__":
    sys.exit(main())
