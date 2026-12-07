#!/usr/bin/env python3
"""Build the Alexa skill's audio catalogue.

Why this file exists
--------------------
`data.js` is the curation: 578 hand-checked recordings, the raga each one is
in, and which prahar that raga belongs to. But every recording in it is a
YouTube `videoId`, and Alexa's AudioPlayer cannot play YouTube. It needs a
direct HTTPS URL to an MP3/AAC/HLS stream, and pulling audio out of YouTube
breaks YouTube's terms and would fail Amazon's certification review.

So the curation is kept and the *audio* is re-sourced. This script takes the
raga vocabulary and the prahar mapping straight out of `data.js` — the same
database the web app reads — and finds, for each raga, openly licensed
recordings on the Internet Archive that Alexa is actually allowed to stream.

The result is `lambda/catalog.json`: raga -> list of playable tracks, plus the
prahar -> raga mapping. Re-run it whenever `data.js` gains new ragas.

Usage:
    python3 alexa/tools/build_catalog.py                 # full build
    python3 alexa/tools/build_catalog.py --limit 5       # quick smoke test
    python3 alexa/tools/build_catalog.py --per-raga 12   # more tracks each
"""

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
DATA_JS = os.path.join(ROOT, "data.js")
OUT = os.path.join(ROOT, "alexa", "lambda", "catalog.json")

UA = "raga-clock-alexa-catalog/1.0 (open-source; builds a catalogue of openly licensed raga recordings)"

# Licences we are willing to stream. Creative Commons in all its flavours is
# fine for this use: the skill streams the file unmodified, for free, with the
# performer and the Archive item credited back in the Alexa card, which is what
# BY / NC / ND / SA all ask for. Anything without an explicit licence is
# skipped — a lot of the Archive is uploaded by people who had no right to
# upload it, and that is exactly what gets a skill rejected.
LICENCE_OK = re.compile(r"creativecommons\.org|publicdomain|/mark/|/zero/", re.I)

# Collections that are public domain as a whole.
PD_COLLECTIONS = {"great78", "78rpm", "georgeblood"}

# Archive.org marks its derived MP3s with these format strings.
MP3_FORMATS = {"vbr mp3", "mp3", "128kbps mp3", "64kbps mp3", "32kbps mp3", "256kbps mp3"}

# Alexa requires 16-384 kbps. Anything under ~2 minutes is almost always an
# announcement, a tuning fragment or a clip rather than a performance.
MIN_SECONDS = 120
MAX_SECONDS = 3 * 60 * 60


def load_prahars():
    """Pull the PRAHARS array out of data.js.

    data.js is JavaScript, but the array literal inside it is strict JSON
    (every key is quoted), so it can be sliced out and parsed directly rather
    than shelling out to a JS runtime.
    """
    src = open(DATA_JS, encoding="utf-8").read()
    start = src.index("[", src.index("const PRAHARS"))
    depth = 0
    for i in range(start, len(src)):
        if src[i] == "[":
            depth += 1
        elif src[i] == "]":
            depth -= 1
            if depth == 0:
                return json.loads(src[start:i + 1])
    raise ValueError("could not find the end of the PRAHARS array in data.js")


def raga_vocabulary(prahars):
    """Every raga name in the catalogue, and which praharas it belongs to.

    A raga can legitimately sit in more than one prahar (Bhairavi is sung at
    dawn and also as a closing raga), so this is a list, not a single id.
    """
    ragas = {}
    for p in prahars:
        # Both pools. The filmy entries name ragas the classical pool does not,
        # and those ragas deserve audio of their own in the catalogue.
        for opt in list(p["options"]) + list(p.get("filmy", [])):
            name = (opt.get("raga") or "").strip()
            if not name:
                continue
            ragas.setdefault(name, set()).add(p["id"])
    # The family raga of each prahar always belongs to it, even if every
    # recording filed under that prahar happens to be a related raga.
    for p in prahars:
        fam = (p.get("familyRaga") or "").strip()
        if fam:
            ragas.setdefault(fam, set()).add(p["id"])
    return {k: sorted(v) for k, v in sorted(ragas.items())}


# The same raga, spelled the way different cataloguers transliterated it.
# Darbari Kanada and Darbari Kanhra are one raga; an archive that spells it the
# second way is invisible to a matcher that only knows the first. Only genuine
# variants of the same name belong here -- never two ragas that merely look
# alike, which is why the Todi family and the Puriya family are absent.
WORD_VARIANTS = {
    "kanada": ["kanada", "kanhra", "kanara", "kanhada", "kanada"],
    "bhairav": ["bhairav", "bhairao"],
    "bhairavi": ["bhairavi", "bhairavee"],
    "bageshri": ["bageshri", "bageshree"],
    "rageshri": ["rageshri", "rageshree"],
    "malkauns": ["malkauns", "malkosh", "malkaush"],
    "chhayanat": ["chhayanat", "chayanat"],
    "marwa": ["marwa", "marva"],
    "bilawal": ["bilawal", "bilaval"],
    "jaijaiwanti": ["jaijaiwanti", "jaijaivanti", "jayjaywanti"],
    "hansadhwani": ["hansadhwani", "hamsadhwani"],
    "jogiya": ["jogiya", "jogia"],
    "piloo": ["piloo", "pilu"],
    "sohni": ["sohni", "sohoni"],
    "bhupali": ["bhupali", "bhoopali", "bhoop"],
    "shri": ["shri", "shree"],
    "desh": ["desh", "des"],
    "puriya": ["puriya", "pooriya", "puria"],
    "dhanashri": ["dhanashri", "dhanashree", "dhanasri"],
    "bhimpalasi": ["bhimpalasi", "bhimplasi", "bhimpalashri"],
    "todi": ["todi", "thodi"],
}


# Raga names that are also ordinary words, in Hindi or in English. Desh is
# "country", Durga and Basant are names, Dhani is "lord", Desi means "local",
# and Vigyan Bhairav is a Sanskrit text with nothing to do with the raga. A
# bare name match on any of these pulls in patriotic songs, bhajans, mantras,
# lectures and a radio comedy show, so for these the word "raga" has to appear
# alongside the name before the recording is believed.
# Only single words that really do collide. A multi-word name like "Ahir
# Bhairav" or "Miyan ki Todi" is specific enough to stand on its own and is
# never treated as ambiguous, even though one of its words appears here.
AMBIGUOUS_NAMES = {
    "desh", "desi", "durga", "dhani", "basant", "bahar", "megh", "sohni",
    "gara", "jog", "shri", "lalit", "kafi", "sarang", "malhar", "bhairav",
    "pahadi", "tilak", "kalyan", "shankara", "hem", "nat", "maru", "sindhura",
}

RAGA_WORD = re.compile(r"(?i)\b(raga|raag|raaga|rag|ragas|raags|ragam)\b")

# Evidence that an item is Indian classical music at all, drawn from whatever
# the cataloguer wrote: subject tags, collection names, the description.
CLASSICAL_HINTS = re.compile(
    r"(?i)\b(hindustani|indian classical|classical music of india|carnatic|"
    r"khayal|khyal|dhrupad|dhamar|thumri|tappa|bandish|bandishes|tarana|"
    r"sitar|sarod|sarangi|santoor|bansuri|shehnai|surbahar|rudra veena|"
    r"tabla|pakhawaj|gharana|alap|raga|raag)\b")


def raga_word_near(text, start, end, window=30):
    """Does the word 'raga' appear beside this match?

    "Raga Durga" is a raga. "Durga Ghimire - Unko Samjhana" is a person with a
    guitar. The difference is whether a cataloguer wrote the word down, and a
    window either side of the match is where they would have written it --
    covering "Raga Durga", "Durga raag" and "in Ragas Sughrai and Dhani".
    """
    window_text = text[max(0, start - window):end + window]
    return bool(RAGA_WORD.search(window_text))


def is_classical(*texts):
    """Whether anything the cataloguer wrote marks this as classical music."""
    return any(CLASSICAL_HINTS.search(str(t or "")) for t in texts)


def attribution_is_credible(raga, text, classical):
    """Whether a raga name in this text is really a raga attribution.

    An ordinary-word raga name is only believed when "raga" is written beside
    it. Any other name is believed when either the word is there or the item
    is marked as classical music somewhere in its metadata.
    """
    rx = matcher(raga)
    m = rx.search(text or "")
    if not m:
        return False
    near = raga_word_near(text, m.start(), m.end())
    if raga.lower() in AMBIGUOUS_NAMES:
        return near
    return near or classical


def matcher(name):
    r"""A word-boundary regex for one raga name.

    \b matters more than it looks. "Bhairav" must not match "Bhairavi", and
    "Todi" must not match inside another word -- a plain substring search
    scatters recordings into the wrong raga, which is the one thing a raga app
    must not do. Spaces are made flexible so "Ahir Bhairav" also matches
    "Ahir-Bhairav" and "AhirBhairav", and each word is widened to its known
    spellings so "Darbari Kanhra" finds the Darbari Kanada shelf.
    """
    parts = []
    for word in name.split():
        variants = WORD_VARIANTS.get(word.lower(), [word])
        # Longest first, so the regex prefers the fullest spelling it can match.
        alternation = "|".join(re.escape(v) for v in
                               sorted(set(variants), key=len, reverse=True))
        parts.append("(?:%s)" % alternation)
    return re.compile(r"\b" + r"[\s\-_]*".join(parts) + r"\b", re.I)


def build_matchers(ragas):
    return {name: matcher(name) for name in ragas}


def ragas_named(text, matchers):
    """Every distinct raga named in a piece of text.

    Overlapping matches are collapsed to the longest one, so "Ahir Bhairav"
    counts as one raga rather than two. Used to spot an Archive item that
    holds several ragas at once, where a file that does not name its own raga
    cannot safely be assigned to any of them.
    """
    spans = []
    for name, rx in matchers.items():
        for m in rx.finditer(text):
            spans.append((m.start(), m.end(), name))
    keep = []
    for s, e, name in spans:
        if any(s2 <= s and e <= e2 and (e2 - s2) > (e - s) for s2, e2, _ in spans):
            continue
        keep.append(name)
    return set(keep)


def best_raga(text, matchers):
    """Which raga is this recording actually in?

    An item titled "Ahir Bhairav" matches both "Ahir Bhairav" and "Bhairav".
    The longest match wins, so the recording is filed under the specific raga
    rather than the family it borrows a name from.
    """
    hits = [name for name, rx in matchers.items() if rx.search(text)]
    if not hits:
        return None
    return max(hits, key=lambda n: (len(n.split()), len(n)))


def fetch_json(url, tries=3):
    for attempt in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=45) as r:
                return json.load(r)
        except (urllib.error.URLError, json.JSONDecodeError, TimeoutError) as e:
            if attempt == tries - 1:
                print("    ! giving up on %s (%s)" % (url[:80], e), file=sys.stderr)
                return None
            time.sleep(1.5 * (attempt + 1))
    return None


def search_items(raga, rows):
    """Candidate Archive items for one raga, most-listened first.

    Two query shapes, merged. The first is precise ("raga Bhairavi") and
    catches properly titled items. The second drops the prefix and leans on
    the subject field, which picks up items catalogued as the bare raga name.
    Rejecting multi-raga tapes costs real coverage, so the net has to be wide
    enough to make it up.
    """
    queries = [
        'mediatype:audio AND ("raga %s" OR "rag %s" OR "raag %s")' % (raga, raga, raga),
        'mediatype:audio AND (title:("%s") OR subject:("%s"))' % (raga, raga),
    ]
    seen, docs = set(), []
    for q in queries:
        url = "https://archive.org/advancedsearch.php?" + urllib.parse.urlencode({
            "q": q,
            "rows": rows,
            "page": 1,
            "output": "json",
            "sort[]": "downloads desc",
        }) + "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl&fl[]=collection"
        data = fetch_json(url)
        if not data:
            continue
        for d in data.get("response", {}).get("docs", []):
            ident = d.get("identifier")
            if ident and ident not in seen:
                seen.add(ident)
                docs.append(d)
    return docs


def licence_of(doc, meta):
    lic = doc.get("licenseurl") or meta.get("licenseurl") or ""
    if lic and LICENCE_OK.search(lic):
        return lic
    collections = doc.get("collection") or meta.get("collection") or []
    if isinstance(collections, str):
        collections = [collections]
    if PD_COLLECTIONS & {c.lower() for c in collections}:
        return "https://archive.org/details/great78 (public domain, Great 78 Project)"
    return None


def playable_files(ident, meta, raga, matchers):
    """The MP3s in an Archive item that Alexa can actually stream.

    An Archive item is often a whole concert or a tape with several ragas on
    it, so matching the *item* is not enough: an album titled for Bhairav can
    contain a track of Raga Dhani, and filing that under Bhairav is the one
    mistake this catalogue must never make. So every file is checked on its
    own name. If the file names a raga, that raga has to be the one we are
    collecting for. Only a file that names no raga at all inherits the item's.
    """
    out = []
    for f in meta.get("files", []):
        if (f.get("format") or "").lower() not in MP3_FORMATS:
            continue
        try:
            secs = float(f.get("length") or 0)
        except (TypeError, ValueError):
            # Some items store length as "mm:ss" rather than seconds.
            raw = str(f.get("length") or "")
            if ":" in raw:
                bits = [float(b) for b in raw.split(":")]
                secs = 0.0
                for b in bits:
                    secs = secs * 60 + b
            else:
                secs = 0.0
        if not (MIN_SECONDS <= secs <= MAX_SECONDS):
            continue
        name = f.get("name") or ""

        named = best_raga(re.sub(r"\.(mp3|flac|wav|ogg)$", "", name, flags=re.I), matchers)
        if named is not None and named != raga:
            continue

        out.append({
            "url": "https://archive.org/download/%s/%s" % (
                urllib.parse.quote(ident), urllib.parse.quote(name)),
            "seconds": int(secs),
            "file": name,
            "selfNamed": named == raga,
        })
    return out


def clean_title(s, raga):
    """Tidy a title enough for Alexa to read it aloud.

    These are spoken, not just displayed, so the things people put in upload
    titles matter more than they would on a page. A handle like
    "@HERESCENES" is read out character by character, a bitrate tag like
    "64kb" is noise, and a word in capitals can be spelled rather than said.
    """
    s = re.sub(r"\.(mp3|flac|wav|ogg)$", "", str(s or ""), flags=re.I)
    s = re.sub(r"[_]+", " ", s)
    s = re.sub(r"^\s*\d{1,3}\s*[\.\-–]\s*", "", s)   # leading track numbers
    s = re.sub(r"\S*@\S+", "", s)                    # @handles
    s = re.sub(r"(?i)\b\d{2,3}\s?kb(ps)?\b", "", s)  # bitrate tags
    s = re.sub(r"\s*[&]\s*", " and ", s)

    # A word shouted in capitals is read as letters by some voices; title-case
    # it, while leaving short initialisms alone -- and Roman numerals, which
    # are how these collections number their volumes, so "Vol. III" must not
    # become "Vol. Iii".
    def soften(word):
        letters = re.sub(r"[^A-Za-z]", "", word)
        if not letters or not letters.isupper() or len(letters) <= 3:
            return word
        if re.fullmatch(r"[IVXLCDM]+", letters):
            return word
        return re.sub(r"[A-Za-z]+", lambda m: m.group(0).title(), word)

    s = " ".join(soften(w) for w in s.split())
    # Leading track numbers, and the date-and-time stamps that broadcast
    # archives prefix their uploads with ("20080205 2100 IMC presents...").
    # Alexa would read all eight digits out one by one.
    s = re.sub(r"^\s*(?:\d+\s+)+(?=[A-Za-z])", "", s)

    s = re.sub(r"\s+", " ", s).strip(" -–—|,")
    return s or ("Raga " + raga)


def display_title(item_title, file_name, raga, matchers):
    """A title worth saying out loud.

    Archive titles swing between genuinely descriptive ("Raag Bhairav by
    Pandit Narayanrao Vyas") and shelf marks from a digitised tape collection
    ("SKSS-L124-AC SIDE B"). A shelf mark tells a listener nothing, so a title
    is only used when it actually names the raga; otherwise the raga's own
    name is the honest title, and the performer is carried separately.
    """
    for candidate in (file_name, item_title):
        cleaned = clean_title(candidate, raga)
        if matchers[raga].search(cleaned):
            # Tidy "raag"/"rag" to "Raga" so Alexa reads it consistently.
            cleaned = re.sub(r"\b(raag|rag)\b", "Raga", cleaned, flags=re.I)
            return cleaned[:140]
    return "Raga " + raga


def clean_artist(c):
    """One readable credit, not the whole cast of a compilation.

    An Archive item for a festival tape lists every performer on it, sometimes
    the same name twice. Alexa reads this aloud and shows it on the card, so a
    ten-name run-on is worse than useless. Duplicates go, and a long list is
    cut to the first two names.
    """
    if isinstance(c, list):
        c = ", ".join(str(x) for x in c if x)
    c = re.sub(r"\s+", " ", str(c or "")).strip()
    if not c:
        return ""

    seen, names = set(), []
    for part in c.split(","):
        part = part.strip()
        key = part.lower()
        if part and key not in seen:
            seen.add(key)
            names.append(part)

    if len(names) <= 2:
        return ", ".join(names)
    return "%s, %s and others" % (names[0], names[1])


def build(limit, per_raga, pause):
    prahars = load_prahars()
    ragas = raga_vocabulary(prahars)
    matchers = build_matchers(ragas)

    names = list(ragas)
    if limit:
        names = names[:limit]

    print("Building catalogue for %d ragas (up to %d tracks each)\n" % (len(names), per_raga))

    tracks_by_raga = {}
    seen_urls = set()
    skipped_unlicensed = 0
    skipped_uncredible = 0

    for i, raga in enumerate(names, 1):
        print("[%3d/%d] %-24s" % (i, len(names), raga), end=" ", flush=True)
        picked = []

        # Two cheap filters before any metadata request, because the metadata
        # call is the expensive part and most candidates fail on one of these.
        candidates = []
        for doc in search_items(raga, rows=75):
            ident = doc.get("identifier")
            if not ident:
                continue

            # Two ways an item can qualify, and the title is only the first.
            #
            # A concert tape is cataloged as "Sarod Recital by Ustad Ali Akbar
            # Khan" and names its ragas on the individual tracks, not in the
            # title. Judging on the title alone throws away most of the
            # Archive's best Hindustani material. So a title match is a fast
            # accept, and anything else gets looked inside -- where the per-file
            # check in `playable_files` is stricter evidence than a title
            # anyway, because it is the file itself saying which raga it is.
            haystack = "%s %s" % (doc.get("title") or "", ident)
            named = best_raga(haystack, matchers)
            if named is not None and named != raga:
                # The title names a different raga. Believe it.
                continue

            # The search index already reports the licence, so an item with no
            # usable one can be dropped without fetching anything at all. This
            # is most of them.
            if not licence_of(doc, {}):
                skipped_unlicensed += 1
                continue

            candidates.append((doc, ident, named == raga))

        # Fetch the survivors' metadata together rather than one at a time.
        metas = {}
        if candidates:
            with ThreadPoolExecutor(max_workers=6) as pool:
                futures = {
                    pool.submit(fetch_json,
                                "https://archive.org/metadata/%s" % urllib.parse.quote(c[1])): c[1]
                    for c in candidates[:40]
                }
                for fut in as_completed(futures):
                    metas[futures[fut]] = fut.result()

        # Two passes. The first takes only recordings whose raga is certain.
        # The second runs solely if that left the raga with nothing, and
        # accepts a tape that holds this raga alongside another -- labelled as
        # such, never passed off as a clean recording. A fair number of ragas
        # survive only on these shared tapes, and the Archive gives no way to
        # tell which side is which, so the choice is between saying so and
        # having nothing at all.
        for allow_shared in (False, True):
            if picked and allow_shared:
                break
            for doc, ident, title_matches in candidates:
                if len(picked) >= per_raga:
                    break
                meta = metas.get(ident)
                if not meta or "files" not in meta:
                    continue
                md = meta.get("metadata", {})

                lic = licence_of(doc, md)
                if not lic:
                    skipped_unlicensed += 1
                    continue

                # Is this Indian classical music at all? Everything the
                # cataloguer wrote gets a say, because the title alone is
                # often just a shelf mark.
                classical = is_classical(
                    doc.get("title"), md.get("title"), md.get("subject"),
                    md.get("collection"), doc.get("collection"),
                    md.get("description"), md.get("creator"))

                files = playable_files(ident, meta, raga, matchers)
                if not files:
                    continue

                # The raga attribution has to be credible somewhere: in the
                # item's own title, or in the name of the file being taken.
                # Without this a lecture called "Vigyan Bhairav" is filed as
                # raga Bhairav, and a song with "desh" in it as raga Desh.
                item_text = "%s %s" % (doc.get("title") or "", md.get("title") or "")
                if not attribution_is_credible(raga, item_text, classical):
                    files = [f for f in files if attribution_is_credible(
                        raga, f["file"], classical)]
                    if not files:
                        skipped_uncredible += 1
                        continue

                # An untitled item only counts through files that name the raga
                # themselves -- never by inheriting a title that never
                # mentioned it.
                if not title_matches:
                    files = [f for f in files if f["selfNamed"]]
                    if not files:
                        continue

                artist = clean_artist(doc.get("creator") or md.get("creator"))
                item_title = doc.get("title") or md.get("title") or ""

                # A tape holding two ragas ("Bandishes in Raga Bageshri and
                # Raga Ahir Bhairav") cannot lend its name to a file that does
                # not say which of the two it is.
                others = sorted(ragas_named(item_title, matchers) - {raga})
                shared = False
                if others:
                    named_files = [f for f in files if f["selfNamed"]]
                    if named_files:
                        files = named_files
                    elif allow_shared:
                        shared = True
                    else:
                        continue

                # Prefer a file that names the raga itself, then the longest:
                # in a multi-file item that is the main alap-to-gat performance
                # rather than an intro or a short piece.
                files.sort(key=lambda f: (not f["selfNamed"], -f["seconds"]))
                chosen = files[:2]
                for n, f in enumerate(chosen, 1):
                    if f["url"] in seen_urls or len(picked) >= per_raga:
                        continue
                    seen_urls.add(f["url"])
                    title = display_title(item_title, f["file"], raga, matchers)
                    # Two sides of the same tape would otherwise be announced
                    # with the identical title, which sounds like a repeat.
                    if len(chosen) > 1 and not f["selfNamed"]:
                        title = "%s (part %d)" % (title, n)
                    track = {
                        "url": f["url"],
                        "title": title,
                        "artist": artist or "Unknown artist",
                        "seconds": f["seconds"],
                        "raga": raga,
                        "source": "https://archive.org/details/%s" % ident,
                        "licence": lic,
                    }
                    if shared:
                        # The skill reads this and says so out loud rather than
                        # announcing the recording as this raga alone.
                        track["sharedWith"] = others
                    picked.append(track)

        if picked:
            tracks_by_raga[raga] = picked
        print("%2d track%s" % (len(picked), "" if len(picked) == 1 else "s"))
        time.sleep(pause)

    # Prahar -> the ragas that have playable audio, family raga first so the
    # default pick for a time of day leans on the raga that defines it.
    prahar_out = []
    for p in prahars:
        fam = (p.get("familyRaga") or "").strip()
        in_prahar = [r for r, ids in ragas.items() if p["id"] in ids and r in tracks_by_raga]
        in_prahar.sort(key=lambda r: (r != fam, r))
        prahar_out.append({
            "id": p["id"],
            "start": p["start"],
            "end": p["end"],
            "label": p["label"],
            "time": p["time"],
            "familyRaga": fam,
            "mood": p.get("mood", ""),
            "ragas": in_prahar,
        })

    total = sum(len(v) for v in tracks_by_raga.values())
    catalogue = {
        "generated": time.strftime("%Y-%m-%d"),
        "source": "Internet Archive (openly licensed items only)",
        "curation": "raga and prahar mapping from data.js",
        "totalTracks": total,
        "prahars": prahar_out,
        "ragas": tracks_by_raga,
        # Every raga the curation knows, even ones with no audio yet, so the
        # skill can say "I know Lalit but have nothing to play" rather than
        # pretending never to have heard of it.
        "knownRagas": ragas,
    }

    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(catalogue, f, indent=1, ensure_ascii=False, sort_keys=False)

    empty = [r for r in names if r not in tracks_by_raga]
    print("\n%d tracks across %d ragas -> %s" % (total, len(tracks_by_raga), OUT))
    print("skipped %d items with no clear licence, %d with no credible raga\n          attribution" % (skipped_unlicensed, skipped_uncredible))
    if empty:
        print("no audio found for %d raga(s): %s" % (len(empty), ", ".join(empty)))
    covered = [p for p in prahar_out if not p["ragas"]]
    if covered:
        print("WARNING: praharas with no playable raga: %s" %
              ", ".join(p["label"] for p in covered))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=0, help="only the first N ragas")
    ap.add_argument("--per-raga", type=int, default=8, help="max tracks per raga")
    ap.add_argument("--pause", type=float, default=0.2, help="seconds between API calls")
    a = ap.parse_args()
    build(a.limit, a.per_raga, a.pause)
