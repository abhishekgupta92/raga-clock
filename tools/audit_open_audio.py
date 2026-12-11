#!/usr/bin/env python3
"""Judge the sound quality of every openly licensed (Internet Archive) track.

The Archive's Hindustani holdings are mostly digitised 78s and old tapes, and
some are hard to listen to: muffled, buried in hiss, crackling. This samples
three 20-second stretches of each recording (early, middle, late), scores
them, and writes a verdict per recording to tools/open_audio_quality.json.
tools/export_catalog.py leaves out every recording judged "poor", so the app
never offers one.

    python tools/audit_open_audio.py            # only recordings not yet judged
    python tools/audit_open_audio.py --all      # re-judge everything
    python tools/audit_open_audio.py --rejudge  # re-apply thresholds, no audio

The judge is Meta's Audiobox Aesthetics model (facebookresearch, CC BY 4.0),
and specifically its Production Quality (PQ) axis: clarity, fidelity and
freedom from noise and distortion, scored 1-10, trained on speech, music and
sound. It is the right tool here because the obvious signal measures fail on
this music: a tanpura drone never stops, so "the quiet bits" are never quiet,
and a tabla stroke looks like a record click. Two signal measures are kept
only to say *why* a recording was dropped:

  bandwidth_hz  Top of the highest 500 Hz band within 50 dB of the loudest
                one. An acoustic 78 or a worn tape stops near 4-5 kHz.
  hiss          Spectral flatness of 4-10 kHz in the quietest tenth of the
                recording. Near 1 is white noise; music is peaky.

The verdict uses the median of the three stretches, so one bad minute doesn't
sink a recital and one good minute doesn't save a ruined tape.

Needs ffmpeg on PATH, numpy, and `pip install audiobox_aesthetics` (pulls in
PyTorch; CPU is fine). Only the sampled stretches are downloaded (ffmpeg seeks
with HTTP range requests); they are cached under the system temp folder.
"""
import argparse
import concurrent.futures as cf
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "tools"))
from export_catalog import load_open_audio  # noqa: E402

OUT = os.path.join(ROOT, "tools/open_audio_quality.json")
CACHE = os.path.join(tempfile.gettempdir(), "raga-clock-audio-audit")
RATE = 32000
WINDOW_S = 20

# Production Quality (1-10), set from the whole distribution: 211 recordings,
# median 6.7, no natural gap. 5.5 drops the bottom fifth, which is where the
# muffled 78s and the tapes whose hiss rivals the music sit, and still leaves
# an open recording for 57 of the 59 ragas.
POOR_BELOW = 5.5
GOOD_FROM = 6.5


def windows_for(rec):
    secs = rec.get("seconds") or 0
    if secs <= 90:
        return [0.0]
    return [round(max(0.0, secs * f - WINDOW_S / 2), 1) for f in (0.15, 0.5, 0.8)]


def fetch(url, start):
    """Path of a cached mono WAV of WINDOW_S seconds from `start`, or None."""
    os.makedirs(CACHE, exist_ok=True)
    key = hashlib.sha1(f"{url}@{start}".encode()).hexdigest()[:16]
    path = os.path.join(CACHE, key + ".wav")
    if os.path.exists(path) and os.path.getsize(path) > RATE * 2 * 5:
        return path
    cmd = ["ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error", "-y",
           "-reconnect", "1", "-reconnect_streamed", "1", "-rw_timeout", "30000000",
           "-ss", str(start), "-t", str(WINDOW_S), "-i", url,
           "-vn", "-ac", "1", "-ar", str(RATE), "-c:a", "pcm_s16le", path]
    try:
        subprocess.run(cmd, capture_output=True, timeout=180)
    except subprocess.TimeoutExpired:
        return None
    # Under 5 s of audio counts as a failed fetch.
    if not os.path.exists(path) or os.path.getsize(path) < RATE * 2 * 5:
        return None
    return path


def read_wav(path):
    with wave.open(path) as w:
        raw = w.readframes(w.getnframes())
    return np.frombuffer(raw, dtype="<i2").astype(np.float64) / 32768.0


def cutoff(profile, floor_db=-50.0):
    above = [i for i, v in enumerate(profile) if v > floor_db]
    return (max(above) + 1) * 500.0 if above else 0.0


def signal_measures(x):
    win = np.hanning(2048)
    segs = np.array([x[i:i + 2048] * win for i in range(0, len(x) - 2048, 1024)])
    spec = np.abs(np.fft.rfft(segs, axis=1)) ** 2
    freqs = np.fft.rfftfreq(2048, 1 / RATE)
    p = spec.mean(axis=0)
    edges = np.arange(0, RATE / 2, 500)
    bands = np.array([p[(freqs >= lo) & (freqs < lo + 500)].mean() for lo in edges])
    profile = 10 * np.log10(bands / bands.max() + 1e-15)

    seg_db = 10 * np.log10(spec.sum(axis=1) + 1e-12)
    quiet = spec[seg_db <= np.percentile(seg_db, 10)]
    band = (freqs >= 4000) & (freqs <= 10000)
    q = quiet[:, band] + 1e-15
    hiss = float(np.mean(np.exp(np.log(q).mean(axis=1)) / q.mean(axis=1)))
    return {"bandwidth_hz": cutoff(profile), "hiss": round(hiss, 3)}


def gather(rec):
    starts = windows_for(rec)
    with cf.ThreadPoolExecutor(len(starts)) as pool:
        paths = [p for p in pool.map(lambda s: fetch(rec["url"], s), starts) if p]
    return rec, paths


def judge(r):
    """(verdict, reasons): good, fair or poor. Poor is left out of the app."""
    if r.get("unreachable"):
        return "poor", ["would not stream"]
    reasons = [f"production quality {r['pq']:.1f}/10"]
    if r["bandwidth_hz"] < 5000:
        reasons.append(f"muffled: nothing above {r['bandwidth_hz'] / 1000:.1f} kHz")
    if r["hiss"] > 0.45:
        reasons.append("hiss under the quiet passages")
    if r["pq"] < POOR_BELOW:
        return "poor", reasons
    return ("good" if r["pq"] >= GOOD_FROM else "fair"), reasons


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--all", action="store_true")
    ap.add_argument("--rejudge", action="store_true")
    ap.add_argument("--jobs", type=int, default=8)
    args = ap.parse_args()

    catalog = load_open_audio()
    if not catalog:
        return 1
    recs = [r for rs in catalog["ragas"].values() for r in rs]

    existing = {}
    if os.path.exists(OUT):
        with open(OUT, encoding="utf-8") as fh:
            # A recording that failed to stream is tried again every run:
            # archive.org fetches fail transiently far more often than files die.
            existing = {r["url"]: r for r in json.load(fh)["recordings"] if "pq" in r}

    todo = [] if args.rejudge else [r for r in recs if args.all or r["url"] not in existing]
    print(f"{len(recs)} recordings, judging {len(todo)}", file=sys.stderr)

    if todo:
        from audiobox_aesthetics.infer import initialize_predictor
        predictor = initialize_predictor()

        with cf.ThreadPoolExecutor(args.jobs) as pool:
            for i, (rec, paths) in enumerate(pool.map(gather, todo), 1):
                res = {k: rec[k] for k in ("url", "title", "artist", "raga", "source")}
                if not paths:
                    res["unreachable"] = True
                else:
                    import torch
                    audio = [read_wav(p) for p in paths]
                    scores = predictor.forward([
                        {"path": torch.from_numpy(x).float().unsqueeze(0), "sample_rate": RATE}
                        for x in audio])
                    sig = [signal_measures(x) for x in audio]
                    res["pq"] = round(float(np.median([s["PQ"] for s in scores])), 2)
                    res["ce"] = round(float(np.median([s["CE"] for s in scores])), 2)
                    res["pq_windows"] = [round(float(s["PQ"]), 2) for s in scores]
                    res["bandwidth_hz"] = float(np.median([s["bandwidth_hz"] for s in sig]))
                    res["hiss"] = round(float(np.median([s["hiss"] for s in sig])), 3)
                existing[res["url"]] = res
                print(f"  [{i}/{len(todo)}] PQ {res.get('pq', '-')}  {res['title'][:60]}",
                      file=sys.stderr)

    out = []
    for r in recs:
        res = existing.get(r["url"])
        if res:
            res["verdict"], res["reasons"] = judge(res)
            out.append(res)

    counts = {v: sum(1 for r in out if r["verdict"] == v) for v in ("good", "fair", "poor")}
    with open(OUT, "w", encoding="utf-8") as fh:
        json.dump({"source": "generated by tools/audit_open_audio.py",
                   "judge": "Audiobox Aesthetics production quality (PQ), median of 3 stretches",
                   "poor_below": POOR_BELOW, "good_from": GOOD_FROM,
                   "counts": counts, "recordings": out}, fh, ensure_ascii=False, indent=1)
    print(f"wrote {os.path.relpath(OUT, ROOT)}: {counts}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
