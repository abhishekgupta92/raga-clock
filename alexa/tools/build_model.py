#!/usr/bin/env python3
"""Generate the Alexa interaction model from the curation.

The list of ragas a listener can ask for has to be exactly the list of ragas
the catalogue knows. Hand-maintaining a slot type with 89 entries guarantees
the two drift apart, so the model is generated from `data.js` (the ragas and
the praharas) and `catalog.js` (the spelling variants the web app already
normalises). Re-run after changing either.

Usage:
    python3 alexa/tools/build_model.py
"""

import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
OUT_DIR = os.path.join(ROOT, "alexa", "skill-package", "interactionModels", "custom")

INVOCATION = "raga clock"

# Locales to emit. en-IN first: this is an Indian classical music skill, and
# Alexa's Indian English recognises these names far better than en-US does.
LOCALES = ["en-IN", "en-US", "en-GB"]


def load_prahars():
    src = open(os.path.join(ROOT, "data.js"), encoding="utf-8").read()
    start = src.index("[", src.index("const PRAHARS"))
    depth = 0
    for i in range(start, len(src)):
        if src[i] == "[":
            depth += 1
        elif src[i] == "]":
            depth -= 1
            if depth == 0:
                return json.loads(src[start:i + 1])
    raise ValueError("could not parse PRAHARS out of data.js")


def load_aliases():
    """The spelling variants catalog.js already folds together.

    The web app normalises "Pooriya" to "Puriya" so the two don't become two
    tiles. Voice has the same problem but worse: a listener says a name, and
    whichever spelling Alexa's recogniser lands on has to resolve to one raga.
    """
    src = open(os.path.join(ROOT, "catalog.js"), encoding="utf-8").read()
    block = re.search(r"const RAGA_ALIAS = \{(.*?)\n  \};", src, re.S)
    out = {}
    if block:
        for variant, canonical in re.findall(r'"([^"]+)"\s*:\s*"([^"]+)"', block.group(1)):
            out.setdefault(canonical, set()).add(variant)
    return out


def spelling_variants(name):
    """Plausible ways a speech recogniser will spell a raga name.

    Transliteration from Devanagari has no single convention, so the same raga
    reaches us as Bageshri / Bageshree, Puriya / Pooriya, Desh / Des. Each of
    these is a real transcription Alexa produces, and without them the slot
    simply fails to resolve and the listener is told the raga is unknown.
    """
    v = {name.lower()}
    subs = [
        ("i", "ee"), ("ee", "i"),
        ("u", "oo"), ("oo", "u"),
        ("a ", " "), ("sh", "s"),
        ("v", "w"), ("w", "v"),
        ("k", "c"),
    ]
    low = name.lower()
    for a, b in subs:
        if low.endswith(a) and a in ("i", "ee"):
            v.add(low[: -len(a)] + b)
    # Whole-word swaps that show up constantly in raga names.
    for a, b in [("bhairav", "bhairao"), ("kanada", "kanhada"), ("kauns", "kouns"),
                 ("todi", "thodi"), ("malkauns", "malkosh"), ("yaman", "eman"),
                 ("bhupali", "bhoopali"), ("desh", "des"), ("shri", "shree"),
                 ("puriya", "pooriya"), ("bilawal", "bilaval"),
                 ("chhayanat", "chayanat"), ("marwa", "marva")]:
        if a in low:
            v.add(low.replace(a, b))
        if b in low:
            v.add(low.replace(b, a))
    v.discard("")
    return sorted(x for x in v if x != low) [:12]


def build_slot_values(prahars, aliases):
    ragas = {}
    for p in prahars:
        # Both pools: a listener may well ask for a raga that only the filmy
        # side of the catalogue names, and being told it is unknown would be
        # wrong -- the curation does know it.
        for opt in list(p["options"]) + list(p.get("filmy", [])):
            n = (opt.get("raga") or "").strip()
            if n:
                ragas.setdefault(n, None)
        fam = (p.get("familyRaga") or "").strip()
        if fam:
            ragas.setdefault(fam, None)

    values = []
    for name in sorted(ragas):
        syn = set(spelling_variants(name))
        syn |= {s.lower() for s in aliases.get(name, set())}
        # "Raga X" said in full still has to resolve to X.
        syn.add("raga " + name.lower())
        syn.add("raag " + name.lower())
        syn.discard(name.lower())
        values.append({
            "name": {"value": name, "synonyms": sorted(syn)}
        })
    return values


def build_prahar_values(prahars):
    """So a listener can also ask for a time of day by name."""
    extra = {
        "Early Morning": ["dawn", "sunrise", "first light", "early morning", "brahma muhurta"],
        "Morning": ["morning", "mid morning"],
        "Late Morning": ["late morning", "before noon", "forenoon"],
        "Afternoon": ["afternoon", "midday", "noon"],
        "Dusk": ["dusk", "sunset", "evening twilight", "sandhi prakash", "twilight"],
        "Evening": ["evening", "early evening"],
        "Night": ["night", "late evening", "bedtime"],
        "Late Night": ["late night", "midnight", "after midnight", "small hours"],
    }
    return [
        {"name": {"value": p["label"], "synonyms": sorted(set(extra.get(p["label"], [])))}}
        for p in prahars
    ]


def model(prahars, aliases, locale):
    raga_values = build_slot_values(prahars, aliases)

    return {
        "interactionModel": {
            "languageModel": {
                "invocationName": INVOCATION,
                "modelConfiguration": {"fallbackIntentSensitivity": {"level": "LOW"}},
                "types": [
                    {"name": "RagaName", "values": raga_values},
                    {"name": "PraharName", "values": build_prahar_values(prahars)},
                ],
                "intents": [
                    # ---- the two things the skill is for -------------------
                    {
                        "name": "PlayPraharIntent",
                        "slots": [
                            {"name": "Prahar", "type": "PraharName"}
                        ],
                        "samples": [
                            "play",
                            "play a raga",
                            "play a raag",
                            "play raag",
                            "play raga",
                            "play something",
                            "play some music",
                            "play the raga for right now",
                            "play the raga for this time",
                            "play the right raga",
                            "play what suits now",
                            "play a raga for now",
                            "play the current raga",
                            "play the prahar raga",
                            "start playing",
                            "begin",
                            "what should i listen to",
                            "play music for this time of day",
                            "play a {Prahar} raga",
                            "play a raga for {Prahar}",
                            "play something for {Prahar}",
                            "play {Prahar} music",
                            "play the {Prahar} raga",
                            "{Prahar} raga",
                        ],
                    },
                    {
                        "name": "PlayRagaIntent",
                        "slots": [
                            {"name": "Raga", "type": "RagaName"}
                        ],
                        "samples": [
                            "play {Raga}",
                            "play raga {Raga}",
                            "play raag {Raga}",
                            "play rag {Raga}",
                            "play some {Raga}",
                            "play the raga {Raga}",
                            "play me {Raga}",
                            "play me some {Raga}",
                            "put on {Raga}",
                            "put on some {Raga}",
                            "i want to hear {Raga}",
                            "i want to listen to {Raga}",
                            "let me hear {Raga}",
                            "something in {Raga}",
                            "a raga in {Raga}",
                            "raga {Raga}",
                            "raag {Raga}",
                            "{Raga}",
                        ],
                    },
                    # ---- context ------------------------------------------
                    {
                        "name": "WhatsPlayingIntent",
                        "slots": [],
                        "samples": [
                            "what is playing",
                            "what's playing",
                            "what is this",
                            "what raga is this",
                            "which raga is this",
                            "what raag is this",
                            "who is singing",
                            "who is this",
                            "what is this song",
                            "tell me about this",
                        ],
                    },
                    {
                        "name": "WhichPraharIntent",
                        "slots": [],
                        "samples": [
                            "which prahar is it",
                            # The "ask Raga Clock ..." form inverts the verb,
                            # and the skill's own example phrase uses it, which
                            # certification checks against these samples.
                            "which prahar it is",
                            "what prahar it is",
                            "what prahar is it",
                            "what prahar is this",
                            "which prahar",
                            "what time of day is it",
                            "what should be playing now",
                            "which raga suits now",
                            "which ragas are for now",
                        ],
                    },
                    # ---- built-ins ----------------------------------------
                    {"name": "AMAZON.HelpIntent", "samples": []},
                    {"name": "AMAZON.StopIntent", "samples": []},
                    {"name": "AMAZON.CancelIntent", "samples": []},
                    {"name": "AMAZON.PauseIntent", "samples": []},
                    {"name": "AMAZON.ResumeIntent", "samples": []},
                    {"name": "AMAZON.NextIntent", "samples": []},
                    {"name": "AMAZON.PreviousIntent", "samples": []},
                    {"name": "AMAZON.StartOverIntent", "samples": []},
                    {"name": "AMAZON.RepeatIntent", "samples": []},
                    {"name": "AMAZON.LoopOnIntent", "samples": []},
                    {"name": "AMAZON.LoopOffIntent", "samples": []},
                    {"name": "AMAZON.ShuffleOnIntent", "samples": []},
                    {"name": "AMAZON.ShuffleOffIntent", "samples": []},
                    {"name": "AMAZON.FallbackIntent", "samples": []},
                    {"name": "AMAZON.NavigateHomeIntent", "samples": []},
                ],
            }
        }
    }


def main():
    prahars = load_prahars()
    aliases = load_aliases()
    os.makedirs(OUT_DIR, exist_ok=True)

    for locale in LOCALES:
        m = model(prahars, aliases, locale)
        path = os.path.join(OUT_DIR, locale + ".json")
        with open(path, "w", encoding="utf-8") as f:
            json.dump(m, f, indent=2, ensure_ascii=False)
        types = m["interactionModel"]["languageModel"]["types"]
        n_ragas = len(types[0]["values"])
        n_syn = sum(len(v["name"]["synonyms"]) for v in types[0]["values"])
        print("%s: %d ragas, %d synonyms -> %s" % (locale, n_ragas, n_syn, path))


if __name__ == "__main__":
    main()
