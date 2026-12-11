"""Publish Raga Clock to a Google Play track with the Play Developer API (used by .github/workflows/play-internal.yml).

  python -I tools/play_release.py next-version-code
      Prints one more than the highest version code Play has seen on any track, so every build can be uploaded.
  python -I tools/play_release.py upload app-release.aab --track internal --track production --notes-file notes.txt
      Uploads the bundle once and makes it the live release on each track (production goes through Google's review).
      The notes file is written by tools/release_notes.py: user-facing text about what changed, never raw commit text.
  python -I tools/play_release.py last-sha --track internal
      Prints the commit of the track's live release (from its name), so release notes cover everything since then.

The service account key (JSON) comes from the PLAY_SERVICE_ACCOUNT environment variable. The account needs
"Release to production" and "Release apps to testing tracks" for Raga Clock in Play Console (Users and permissions). Setup: android/store/play-ci.md.
"""
import argparse
import json
import os
import re
import sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

PACKAGE = "org.navgurukul.raga"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}"
UPLOAD = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PACKAGE}"
MAX_NOTES = 500  # Play's limit per language


def session():
    raw = os.environ.get("PLAY_SERVICE_ACCOUNT", "").strip()
    if not raw:
        sys.exit("PLAY_SERVICE_ACCOUNT is not set (see android/store/play-ci.md).")
    creds = service_account.Credentials.from_service_account_info(
        json.loads(raw), scopes=["https://www.googleapis.com/auth/androidpublisher"])
    return AuthorizedSession(creds)


def ok(r):
    if r.status_code >= 300:
        sys.exit(f"Play API {r.request.method} {r.url.split('?')[0]} failed: {r.status_code} {r.text[:800]}")
    return r.json() if r.content else {}


def next_version_code(s):
    edit = ok(s.post(f"{API}/edits"))["id"]
    try:
        tracks = ok(s.get(f"{API}/edits/{edit}/tracks")).get("tracks", [])
        bundles = ok(s.get(f"{API}/edits/{edit}/bundles")).get("bundles", [])
    finally:
        s.delete(f"{API}/edits/{edit}")
    codes = [int(c) for t in tracks for r in t.get("releases", []) for c in r.get("versionCodes", [])]
    codes += [int(b["versionCode"]) for b in bundles]
    return max(codes, default=0) + 1


def read_notes(path):
    """Release notes come only from the file a person wrote; never from commit messages or anything generated."""
    try:
        with open(path, encoding="utf-8") as f:
            text = "\n".join(l for l in f.read().splitlines() if not l.lstrip().startswith("#")).strip()
    except FileNotFoundError:
        sys.exit(f"{path} is missing. Create it with the release notes testers should see.")
    if len(text) > MAX_NOTES:
        sys.exit(f"{path} has {len(text)} characters; Play allows {MAX_NOTES}. Shorten it and push again.")
    return text


def last_sha(s, track):
    """The commit of the track's live release; CI names releases "<code> (<version>) <commit>"."""
    edit = ok(s.post(f"{API}/edits"))["id"]
    try:
        releases = ok(s.get(f"{API}/edits/{edit}/tracks/{track}")).get("releases", [])
    finally:
        s.delete(f"{API}/edits/{edit}")
    for r in releases:
        m = re.search(r"\b([0-9a-f]{7,40})$", r.get("name", ""))
        if m:
            return m.group(1)
    return ""

def upload(s, aab, tracks, notes_file, name):
    """Uploads the bundle once and makes it the live release on every track given (internal, then production)."""
    notes = read_notes(notes_file)

    def attempt(status, tracks):
        edit = ok(s.post(f"{API}/edits"))["id"]
        with open(aab, "rb") as f:
            bundle = ok(s.post(f"{UPLOAD}/edits/{edit}/bundles?uploadType=media", data=f,
                               headers={"Content-Type": "application/octet-stream"}, timeout=600))
        code = str(bundle["versionCode"])
        for track in tracks:
            release = {"versionCodes": [code], "status": status, "name": name or code}
            if notes:
                release["releaseNotes"] = [{"language": "en-US", "text": notes[:MAX_NOTES]}]
            ok(s.put(f"{API}/edits/{edit}/tracks/{track}", json={"track": track, "releases": [release]}))
        # Production changes go to Google's review first; Play publishes them once approved.
        r = s.post(f"{API}/edits/{edit}:commit")
        if r.status_code >= 300:
            s.delete(f"{API}/edits/{edit}")
        return r, code

    r, code = attempt("completed", tracks)
    if r.status_code >= 300 and "draft app" in r.text:
        # Until the app's first review passes, Play takes only draft releases. Leave production alone (the first
        # production release is already with Google) and save a draft on the testing tracks; roll it out once in
        # Play Console (Testing > Internal testing > Edit release > Roll out).
        tracks = [t for t in tracks if t != "production"]
        r, code = attempt("draft", tracks)
        ok(r)
        print(f"Version code {code}: drafted on {', '.join(tracks)} (production untouched until the first review passes).")
        return
    ok(r)
    print(f"Version code {code}: released to {', '.join(tracks)}.")


def main():
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("next-version-code")
    l = sub.add_parser("last-sha")
    l.add_argument("--track", default="internal")
    u = sub.add_parser("upload")
    u.add_argument("aab")
    u.add_argument("--track", action="append", dest="tracks", help="Repeat for several tracks (default: internal)")
    u.add_argument("--notes-file", required=True, help="User-facing notes from tools/release_notes.py; never raw commit text")
    u.add_argument("--name", default="")
    a = p.parse_args()
    s = session()
    if a.cmd == "next-version-code":
        print(next_version_code(s))
    elif a.cmd == "last-sha":
        print(last_sha(s, a.track))
    else:
        upload(s, a.aab, a.tracks or ["internal"], a.notes_file, a.name)


if __name__ == "__main__":
    main()
