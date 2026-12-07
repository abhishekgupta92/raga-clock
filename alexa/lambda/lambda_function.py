"""Raga Clock for Alexa.

Plays Hindustani classical music chosen by the clock, the way the Raga Clock
web app does: the day is divided into eight praharas of three hours, each with
a raga family traditionally sung at that time. Ask for nothing and you get the
raga that belongs to this moment. Ask for a raga by name and you get one of
its recordings at random.

Two deliberate constraints shape this file:

1. No dependencies. Not the ASK SDK, not boto3, nothing. An Alexa request is
   JSON in and JSON out, and handling it directly means the whole skill is one
   file that can be pasted into the Alexa developer console and deployed. No
   build step, no packaging, no version drift.

2. No storage. There is no DynamoDB table and no S3 bucket behind this, which
   is what keeps it free to run. Everything needed to resume, skip and shuffle
   is encoded in the AudioPlayer token, and Alexa hands that token back on
   every request along with the playback offset. The queue is therefore
   reconstructed rather than remembered -- see `playlist_for`.
"""

import json
import os
import random
import re
import time
import unicodedata
from difflib import get_close_matches

CATALOG_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "catalog.json")

with open(CATALOG_PATH, encoding="utf-8") as _f:
    CATALOG = json.load(_f)

RAGAS = CATALOG["ragas"]              # raga name -> [track, ...]
PRAHARS = CATALOG["prahars"]          # 8 entries, in clock order
KNOWN_RAGAS = CATALOG.get("knownRagas", {})   # every raga the curation names

SKILL_NAME = "Raga Clock"

# The web app is the natural home for anything the voice cannot show.
HOME_URL = "https://abhishekgupta92.github.io/raga-clock/"

# Indian Standard Time, as a fixed offset in minutes. The skill asks the
# device for its real timezone first; this is the fallback, and it is the
# right fallback for a Hindustani classical skill.
IST_OFFSET_MIN = 5 * 60 + 30


# --------------------------------------------------------------------------
# time of day -> prahar
# --------------------------------------------------------------------------

def device_offset_minutes(handler_input):
    """The listener's UTC offset, in minutes.

    Alexa will tell a skill the device's timezone, but only over an HTTPS call
    that needs the request's access token, and that call can fail or time out.
    A raga for the wrong time of day is the one thing this skill must not do
    casually, so it is worth the call -- but never worth a crash, so every
    failure falls back to IST.
    """
    try:
        ctx = handler_input.get("context", {})
        sys_ctx = ctx.get("System", {})
        token = sys_ctx.get("apiAccessToken")
        device_id = sys_ctx.get("device", {}).get("deviceId")
        api_endpoint = sys_ctx.get("apiEndpoint")
        if not (token and device_id and api_endpoint):
            return IST_OFFSET_MIN

        import urllib.request
        url = "%s/v2/devices/%s/settings/System.timeZone" % (api_endpoint, device_id)
        req = urllib.request.Request(url, headers={"Authorization": "Bearer " + token})
        with urllib.request.urlopen(req, timeout=1.5) as r:
            tz_name = json.load(r)

        if not isinstance(tz_name, str) or "/" not in tz_name:
            return IST_OFFSET_MIN

        # zoneinfo needs the system tz database, which is present on the Lambda
        # runtimes but is not something to bet the request on.
        from zoneinfo import ZoneInfo
        from datetime import datetime, timezone
        now = datetime.now(timezone.utc).astimezone(ZoneInfo(tz_name))
        return int(now.utcoffset().total_seconds() // 60)
    except Exception:
        return IST_OFFSET_MIN


def prahar_contains(prahar, hour):
    """Whether an hour falls inside a prahar.

    This is a direct port of `getCurrentPrahar` in data.js, and it has to stay
    one. The Night prahar is stored as 22:00-25:00 rather than 22:00-01:00, so
    its end hour is 25, not a number smaller than its start. Reading that as a
    plain wrap leaves midnight belonging to no prahar at all -- which is the
    one hour a late-night raga skill is most likely to be asked.
    """
    start, end = prahar["start"], prahar["end"]
    if end <= 24:
        return start <= hour < end
    return hour >= start or hour < end - 24


def current_prahar(handler_input):
    offset = device_offset_minutes(handler_input)
    local = time.gmtime(time.time() + offset * 60)
    hour = local.tm_hour + local.tm_min / 60.0
    for p in PRAHARS:
        if prahar_contains(p, hour):
            return p
    return PRAHARS[0]


def prahar_by_label(label):
    if not label:
        return None
    want = label.strip().lower()
    for p in PRAHARS:
        if p["label"].strip().lower() == want:
            return p
    return None


# --------------------------------------------------------------------------
# the queue, reconstructed rather than stored
# --------------------------------------------------------------------------

def slug(s):
    s = unicodedata.normalize("NFKD", str(s))
    s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")


SLUG_TO_RAGA = {slug(r): r for r in RAGAS}


def tracks_for(key):
    """Every track behind a queue key.

    A key is either a raga name, or "@prahar<n>" meaning the whole of a time
    of day -- all the ragas that belong to that prahar, pooled. The pooled
    form is what makes "play raag" keep going for an hour without repeating
    one raga over and over.
    """
    if key.startswith("@prahar"):
        try:
            pid = int(key[len("@prahar"):])
        except ValueError:
            return []
        p = next((x for x in PRAHARS if x["id"] == pid), None)
        if not p:
            return []
        out = []
        for raga in p["ragas"]:
            out.extend(RAGAS.get(raga, []))
        return out
    return RAGAS.get(key, [])


def playlist_for(key, seed):
    """A stable shuffled ordering of a key's tracks.

    The same (key, seed) always yields the same order, on every invocation and
    every device. That is the whole trick that lets the skill have a queue,
    with next and previous, while storing nothing: the token carries the key,
    the seed and the position, and the order is recomputed from them.
    """
    items = tracks_for(key)
    order = list(range(len(items)))
    if seed == 0:
        # Seed 0 is reserved for "not shuffled". Every shuffled seed is drawn
        # from 1 upwards, so this is the one ordering that means catalogue
        # order -- which is what "Alexa, shuffle off" is asking for.
        return items, order
    random.Random(seed).shuffle(order)
    return items, order


# token: v1|<key>|<seed>|<position>
def make_token(key, seed, position):
    return "v1|%s|%d|%d" % (key, seed, position)


def parse_token(token):
    try:
        version, key, seed, position = str(token).split("|", 3)
        if version != "v1":
            return None
        return key, int(seed), int(position)
    except (ValueError, AttributeError):
        return None


def track_at(key, seed, position):
    items, order = playlist_for(key, seed)
    if not items:
        return None, 0
    position %= len(order)
    return items[order[position]], position


# --------------------------------------------------------------------------
# response building
# --------------------------------------------------------------------------

def response(speech=None, card=None, end=True, directives=None, reprompt=None):
    body = {"version": "1.0", "response": {"shouldEndSession": end}}
    r = body["response"]
    if speech:
        r["outputSpeech"] = {"type": "PlainText", "text": speech}
    if reprompt:
        r["reprompt"] = {"outputSpeech": {"type": "PlainText", "text": reprompt}}
        r["shouldEndSession"] = False
    if card:
        r["card"] = card
    if directives:
        r["directives"] = directives
    return body


def track_card(track, prahar=None):
    """The card carries the credit the licences ask for.

    Every recording here is streamed under a Creative Commons licence or is in
    the public domain, and those licences expect the performer and the source
    to be named. The card is where that happens, so it is not decoration.
    """
    lines = [track["artist"]]
    if track.get("sharedWith"):
        lines.append("Shared recording: also contains %s"
                     % ", ".join(track["sharedWith"]))
    if prahar:
        lines.append("%s - %s" % (prahar["label"], prahar["time"]))
    lines.append("")
    lines.append("Source: " + track["source"])
    lines.append("Licence: " + track["licence"])
    return {
        "type": "Simple",
        "title": track["title"],
        "content": "\n".join(lines),
    }


def play_directive(key, seed, position, offset_ms=0, behavior="REPLACE_ALL",
                   previous_token=None):
    track, position = track_at(key, seed, position)
    if track is None:
        return None, None
    stream = {
        "url": track["url"],
        "token": make_token(key, seed, position),
        "offsetInMilliseconds": offset_ms,
    }
    if behavior == "ENQUEUE" and previous_token:
        stream["expectedPreviousToken"] = previous_token
    directive = {
        "type": "AudioPlayer.Play",
        "playBehavior": behavior,
        "audioItem": {
            "stream": stream,
            "metadata": {
                "title": track["title"],
                "subtitle": "%s - Raga %s" % (track["artist"], track["raga"]),
            },
        },
    }
    return directive, track


def stop_directive():
    return {"type": "AudioPlayer.Stop"}


# --------------------------------------------------------------------------
# starting playback
# --------------------------------------------------------------------------

def speak_duration(seconds):
    mins = max(1, int(round(seconds / 60.0)))
    if mins < 60:
        return "about %d minutes" % mins
    hours, rem = divmod(mins, 60)
    if rem == 0:
        return "about %d hour%s" % (hours, "" if hours == 1 else "s")
    return "about %d hour%s %d minutes" % (hours, "" if hours == 1 else "s", rem)


def start_prahar(handler_input, prahar=None, lead=None):
    p = prahar or current_prahar(handler_input)
    key = "@prahar%d" % p["id"]
    if not tracks_for(key):
        return response(
            "I don't have anything to play for %s yet. Try asking for a raga by "
            "name, like, play raag Bhairavi." % p["label"],
            end=True)

    seed = random.randrange(1, 10 ** 9)
    directive, track = play_directive(key, seed, 0)
    if directive is None:
        return response("Something went wrong finding a recording. Please try again.")

    mood = (p.get("mood") or "").rstrip(".")
    opening = lead or "It's %s, the %s prahar." % (p["time"], p["label"].lower())
    speech = " ".join(part for part in (
        opening,
        (mood + ".") if mood else "",
        "Here's %s, by %s.%s" % (track["title"], track["artist"], shared_note(track)),
    ) if part)
    return response(speech, card=track_card(track, p), directives=[directive], end=True)


def start_raga(handler_input, raga):
    tracks = RAGAS.get(raga, [])
    if not tracks:
        return no_audio_for(handler_input, raga)

    seed = random.randrange(1, 10 ** 9)
    directive, track = play_directive(raga, seed, 0)
    if directive is None:
        return no_audio_for(handler_input, raga)

    when = praharas_naming(raga)
    speech = "Raga %s%s. %s, by %s.%s" % (
        raga,
        (", " + when) if when else "",
        track["title"],
        track["artist"],
        shared_note(track),
    )
    return response(speech, card=track_card(track), directives=[directive], end=True)


def shared_note(track):
    """How to describe a recording that holds more than one raga.

    Some ragas survive in the catalogue only on tapes that carry two ragas,
    with nothing to say which side is which. Those are kept, because the
    alternative is having nothing for that raga at all -- but they are never
    announced as a clean recording of one raga. The listener is told what the
    recording actually is.
    """
    others = track.get("sharedWith") or []
    if not others:
        return ""
    if len(others) == 1:
        return " This recording carries both %s and %s." % (
            track["raga"], others[0])
    return " This recording carries %s along with %s." % (
        track["raga"], human_list(others))


def praharas_naming(raga):
    ids = KNOWN_RAGAS.get(raga) or []
    labels = [p["label"].lower() for p in PRAHARS if p["id"] in ids]
    if not labels:
        return ""
    if len(labels) == 1:
        return "traditionally sung in the %s" % labels[0]
    return "traditionally sung in the %s and the %s" % (labels[0], labels[-1])


def no_audio_for(handler_input, raga):
    """Said when the curation knows a raga but has no streamable recording.

    Worth distinguishing from 'never heard of it'. The web app has 578
    recordings behind it; this skill can only stream the openly licensed
    subset, and telling a listener their raga is unknown when it plainly is
    not would be the wrong answer.
    """
    p = current_prahar(handler_input)
    known = raga in KNOWN_RAGAS
    if known:
        lead = ("I know raga %s, but I don't have a recording I'm allowed to "
                "stream for it yet." % raga)
    else:
        lead = "I don't know raga %s." % raga
    suggestion = next((r for r in p["ragas"] if RAGAS.get(r)), None)
    if suggestion:
        return response(
            "%s Shall I play raga %s instead? It suits the %s." % (
                lead, suggestion, p["label"].lower()),
            end=False,
            reprompt="Shall I play raga %s?" % suggestion)
    return response(lead + " Try another raga.", end=False,
                    reprompt="Which raga would you like?")


# --------------------------------------------------------------------------
# resolving what the listener said
# --------------------------------------------------------------------------

def slot_value(intent, name):
    return ((intent.get("slots") or {}).get(name) or {}).get("value")


def resolved_slot(intent, name):
    """The canonical value Alexa matched, if it matched one.

    Alexa resolves a spoken word against the slot type's synonyms and reports
    the canonical name. That is far more reliable than the raw transcription,
    which is where "Bageshree" and "Bageshri" would otherwise diverge.
    """
    slot = (intent.get("slots") or {}).get(name) or {}
    for authority in (slot.get("resolutions") or {}).get("resolutionsPerAuthority", []):
        if (authority.get("status") or {}).get("code") == "ER_SUCCESS_MATCH":
            values = authority.get("values") or []
            if values:
                return values[0]["value"]["name"]
    return None


# Transliteration swaps, for the times Alexa's own slot resolution misses.
# A raga name has no single spelling -- Malkauns is written Malkosh, Bhupali
# as Bhoop, Desh as Des -- and fuzzy matching alone does not get from
# "malkosh" to "malkauns". Applying these before the fuzzy pass does.
SPELLING_SWAPS = {
    "malkosh": "malkauns", "malkaush": "malkauns",
    "bhoop": "bhupali", "bhoopali": "bhupali",
    "kanhra": "kanada", "kanara": "kanada", "kanhada": "kanada",
    "thodi": "todi", "bhairao": "bhairav",
    "pooriya": "puriya", "puria": "puriya",
    "shree": "shri", "bilaval": "bilawal", "marva": "marwa",
    "chayanat": "chhayanat", "hamsadhwani": "hansadhwani",
    "bageshree": "bageshri", "rageshree": "rageshri",
    "sohoni": "sohni", "pilu": "piloo", "jogia": "jogiya",
    "dhanashree": "dhanashri", "bhimplasi": "bhimpalasi",
    "jaijaivanti": "jaijaiwanti", "eman": "yaman",
    "des": "desh",
}


def normalise_spelling(text):
    """Swap whole words, never substrings.

    Substring replacement cannot be trusted here: turning "des" into "desh"
    inside a word would also turn Desi into Deshi and Deshkar into Deshhkar,
    quietly renaming three real ragas to fix one. Only a complete word is
    swapped, so Des becomes Desh and Desi is left alone.
    """
    return re.sub(
        r"[a-z]+",
        lambda m: SPELLING_SWAPS.get(m.group(0), m.group(0)),
        text.lower())


def resolve_raga(intent):
    """Canonical match first, then a spoken-word guess.

    If the slot resolved, trust it. If it did not, the listener still said
    something -- fall back to the closest known raga name, so a transliteration
    the model has never seen still lands somewhere sensible instead of being
    thrown away.
    """
    canonical = resolved_slot(intent, "Raga")
    if canonical:
        return canonical

    spoken = slot_value(intent, "Raga")
    if not spoken:
        return None

    cleaned = re.sub(r"(?i)^(raga|raag|rag)\s+", "", spoken).strip()
    pool = list(KNOWN_RAGAS) or list(RAGAS)
    by_slug = {slug(r): r for r in pool}
    if slug(cleaned) in by_slug:
        return by_slug[slug(cleaned)]

    # Try again with the common transliteration swaps applied, which turns
    # "malkosh" into "malkauns" and "raag des" into "desh".
    swapped = normalise_spelling(cleaned)
    if slug(swapped) in by_slug:
        return by_slug[slug(swapped)]

    lowered = [r.lower() for r in pool]
    for candidate in (swapped, cleaned.lower()):
        close = get_close_matches(candidate, lowered, n=1, cutoff=0.78)
        if close:
            return next(r for r in pool if r.lower() == close[0])
    return None


# --------------------------------------------------------------------------
# intent handlers
# --------------------------------------------------------------------------

def current_playback(handler_input):
    """What Alexa says is playing, and where it has got to.

    This is the reason the skill needs no database. Alexa reports the token and
    the offset on every request while audio is live or paused, so pause, resume,
    next and 'what's this?' all work from what arrives in the request.
    """
    ap = (handler_input.get("context") or {}).get("AudioPlayer") or {}
    parsed = parse_token(ap.get("token"))
    return parsed, int(ap.get("offsetInMilliseconds") or 0)


def handle_launch(handler_input):
    return start_prahar(handler_input)


def handle_play_prahar(handler_input, intent):
    label = resolved_slot(intent, "Prahar") or slot_value(intent, "Prahar")
    p = prahar_by_label(label) if label else None
    if label and not p:
        return start_prahar(handler_input)
    if p:
        return start_prahar(
            handler_input, p,
            lead="The %s prahar runs %s." % (p["label"].lower(), p["time"]))
    return start_prahar(handler_input)


def handle_play_raga(handler_input, intent):
    raga = resolve_raga(intent)
    if not raga:
        return start_prahar(
            handler_input,
            lead="I didn't catch which raga you meant, so here's the one for right now.")
    return start_raga(handler_input, raga)


def handle_whats_playing(handler_input):
    parsed, _ = current_playback(handler_input)
    if not parsed:
        return response("Nothing is playing right now. Say, play raag, to start.",
                        end=False, reprompt="Say, play raag, to start.")
    key, seed, position = parsed
    track, _ = track_at(key, seed, position)
    if not track:
        return response("I'm not sure what that was.")
    when = praharas_naming(track["raga"])
    return response(
        "This is raga %s%s. %s, performed by %s.%s" % (
            track["raga"], (", " + when) if when else "",
            track["title"], track["artist"], shared_note(track)),
        card=track_card(track))


def handle_which_prahar(handler_input):
    p = current_prahar(handler_input)
    playable = [r for r in p["ragas"] if RAGAS.get(r)]
    mood = (p.get("mood") or "").rstrip(".")
    speech = "It's the %s prahar, %s. The raga family is %s." % (
        p["label"].lower(), p["time"], p["familyRaga"])
    if mood:
        speech += " " + mood + "."
    if playable:
        speech += " I can play %s." % human_list(playable[:5])
    return response(speech, end=False, reprompt="Shall I play one?")


def human_list(items):
    items = list(items)
    if len(items) == 1:
        return items[0]
    return ", ".join(items[:-1]) + " and " + items[-1]


def handle_skip(handler_input, step):
    parsed, _ = current_playback(handler_input)
    if not parsed:
        return start_prahar(handler_input)
    key, seed, position = parsed
    directive, track = play_directive(key, seed, position + step)
    if directive is None:
        return start_prahar(handler_input)
    return response(card=track_card(track), directives=[directive])


def handle_start_over(handler_input):
    parsed, _ = current_playback(handler_input)
    if not parsed:
        return start_prahar(handler_input)
    key, seed, position = parsed
    directive, track = play_directive(key, seed, position, offset_ms=0)
    if directive is None:
        return start_prahar(handler_input)
    return response(card=track_card(track), directives=[directive])


def handle_pause(handler_input):
    return response(directives=[stop_directive()])


def handle_resume(handler_input):
    parsed, offset = current_playback(handler_input)
    if not parsed:
        return start_prahar(handler_input)
    key, seed, position = parsed
    directive, track = play_directive(key, seed, position, offset_ms=offset)
    if directive is None:
        return start_prahar(handler_input)
    return response(card=track_card(track), directives=[directive])


def handle_shuffle(handler_input, on):
    """Shuffle is the default, so this re-deals rather than toggling a mode.

    The queue is always a shuffled ordering, so there is no mode to toggle.
    Asking to shuffle deals a new seed, which is a genuinely different running
    order. Asking to turn shuffle off uses seed 0, the one value `playlist_for`
    reserves for catalogue order.
    """
    parsed, _ = current_playback(handler_input)
    key = parsed[0] if parsed else "@prahar%d" % current_prahar(handler_input)["id"]
    seed = random.randrange(1, 10 ** 9) if on else 0
    directive, track = play_directive(key, seed, 0)
    if directive is None:
        return start_prahar(handler_input)
    speech = "Shuffling." if on else "Playing in order."
    return response(speech, card=track_card(track), directives=[directive])


def handle_help(handler_input):
    p = current_prahar(handler_input)
    example = next((r for r in p["ragas"] if RAGAS.get(r)), "Bhairavi")
    return response(
        "Say, play raag, and I'll play the raga that belongs to this time of day. "
        "Right now that's the %s prahar. Or name one: play raag %s. "
        "You can also say next, pause, resume, or, what raga is this." % (
            p["label"].lower(), example),
        end=False,
        reprompt="Say, play raag, or name a raga.")


def handle_stop(handler_input):
    return response(directives=[stop_directive()])


def handle_fallback(handler_input):
    return response(
        "I can play a raga for the time of day, or one you name. "
        "Try, play raag, or, play raag Bhairavi.",
        end=False,
        reprompt="Try, play raag, or name a raga.")


# --------------------------------------------------------------------------
# AudioPlayer lifecycle
# --------------------------------------------------------------------------

def handle_playback_nearly_finished(handler_input):
    """Queue the next recording so playback never stops between tracks.

    Alexa sends this near the end of a stream and accepts exactly one ENQUEUE.
    `expectedPreviousToken` is what stops a stale enqueue from a previous
    track jumping the queue.
    """
    request = handler_input.get("request", {})
    parsed = parse_token(request.get("token"))
    if not parsed:
        return response()
    key, seed, position = parsed
    directive, _ = play_directive(
        key, seed, position + 1, behavior="ENQUEUE",
        previous_token=make_token(key, seed, position))
    if directive is None:
        return response()
    return response(directives=[directive])


def handle_playback_failed(handler_input):
    """A dead link should cost one track, not the session.

    Archive items do occasionally go away. The web app has the same rule: if a
    recording won't play, move to another one rather than leaving silence.
    """
    request = handler_input.get("request", {})
    parsed = parse_token(request.get("token")) or parse_token(
        ((request.get("currentPlaybackState") or {}).get("token")))
    if not parsed:
        return response()
    key, seed, position = parsed
    directive, _ = play_directive(key, seed, position + 1)
    if directive is None:
        return response()
    return response(directives=[directive])


# --------------------------------------------------------------------------
# name-free interaction
# --------------------------------------------------------------------------

def handle_can_fulfill(handler_input):
    """Tell Alexa whether this skill could serve a request that didn't name it.

    This is what gives "Alexa, play raag Bhairavi" a chance of reaching the
    skill without the listener saying "on Raga Clock". Alexa decides; the most
    a skill can do is answer honestly about what it can handle.
    """
    request = handler_input.get("request", {})
    intent = request.get("intent", {}) or {}
    name = intent.get("name")

    if name == "PlayPraharIntent":
        return {"version": "1.0", "response": {"canFulfillIntent": {"canFulfill": "YES"}}}

    if name == "PlayRagaIntent":
        raga = resolve_raga(intent)
        can = "YES" if (raga and RAGAS.get(raga)) else "NO"
        slots = {
            "Raga": {
                "canUnderstand": "YES" if raga else "NO",
                "canFulfill": can,
            }
        }
        return {"version": "1.0", "response": {
            "canFulfillIntent": {"canFulfill": can, "slots": slots}}}

    return {"version": "1.0", "response": {"canFulfillIntent": {"canFulfill": "NO"}}}


# --------------------------------------------------------------------------
# entry point
# --------------------------------------------------------------------------

INTENTS = {
    "PlayPraharIntent": lambda hi, it: handle_play_prahar(hi, it),
    "PlayRagaIntent": lambda hi, it: handle_play_raga(hi, it),
    "WhatsPlayingIntent": lambda hi, it: handle_whats_playing(hi),
    "WhichPraharIntent": lambda hi, it: handle_which_prahar(hi),
    "AMAZON.NextIntent": lambda hi, it: handle_skip(hi, 1),
    "AMAZON.PreviousIntent": lambda hi, it: handle_skip(hi, -1),
    "AMAZON.StartOverIntent": lambda hi, it: handle_start_over(hi),
    "AMAZON.RepeatIntent": lambda hi, it: handle_start_over(hi),
    "AMAZON.PauseIntent": lambda hi, it: handle_pause(hi),
    "AMAZON.ResumeIntent": lambda hi, it: handle_resume(hi),
    "AMAZON.LoopOnIntent": lambda hi, it: response("I'll keep playing ragas for this time of day."),
    "AMAZON.LoopOffIntent": lambda hi, it: response("Alright."),
    "AMAZON.ShuffleOnIntent": lambda hi, it: handle_shuffle(hi, True),
    "AMAZON.ShuffleOffIntent": lambda hi, it: handle_shuffle(hi, False),
    "AMAZON.HelpIntent": lambda hi, it: handle_help(hi),
    "AMAZON.StopIntent": lambda hi, it: handle_stop(hi),
    "AMAZON.CancelIntent": lambda hi, it: handle_stop(hi),
    "AMAZON.NavigateHomeIntent": lambda hi, it: response(),
    "AMAZON.FallbackIntent": lambda hi, it: handle_fallback(hi),
}

PLAYBACK_CONTROLLER = {
    "PlaybackController.NextCommandIssued": lambda hi: handle_skip(hi, 1),
    "PlaybackController.PreviousCommandIssued": lambda hi: handle_skip(hi, -1),
    "PlaybackController.PlayCommandIssued": lambda hi: handle_resume(hi),
    "PlaybackController.PauseCommandIssued": lambda hi: handle_pause(hi),
}

AUDIO_EVENTS = {
    "AudioPlayer.PlaybackNearlyFinished": handle_playback_nearly_finished,
    "AudioPlayer.PlaybackFailed": handle_playback_failed,
    "AudioPlayer.PlaybackStarted": lambda hi: response(),
    "AudioPlayer.PlaybackFinished": lambda hi: response(),
    "AudioPlayer.PlaybackStopped": lambda hi: response(),
}


def lambda_handler(event, context=None):
    try:
        request = event.get("request", {}) or {}
        rtype = request.get("type")

        if rtype == "LaunchRequest":
            return handle_launch(event)

        if rtype == "CanFulfillIntentRequest":
            return handle_can_fulfill(event)

        if rtype == "IntentRequest":
            intent = request.get("intent", {}) or {}
            handler = INTENTS.get(intent.get("name"))
            if handler:
                return handler(event, intent)
            return handle_fallback(event)

        if rtype in AUDIO_EVENTS:
            return AUDIO_EVENTS[rtype](event)

        if rtype in PLAYBACK_CONTROLLER:
            return PLAYBACK_CONTROLLER[rtype](event)

        if rtype == "SessionEndedRequest":
            return response()

        return response()
    except Exception:
        # Never return a malformed response: Alexa answers with its own error
        # tone, and the listener has no idea what happened.
        import traceback
        traceback.print_exc()
        return response("Sorry, something went wrong playing that. Please try again.")
