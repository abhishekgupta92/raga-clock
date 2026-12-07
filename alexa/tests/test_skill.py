#!/usr/bin/env python3
"""Tests for the Raga Clock Alexa skill.

Run with:  python3 alexa/tests/test_skill.py

No test framework, for the same reason the skill has no dependencies: this
should run anywhere, including on a machine with nothing installed.

The cases that matter are the ones a listener would notice: the late-night
prahar that wraps past midnight, the queue surviving a round trip through a
token, a dead stream skipping instead of stopping, and a raga never being
answered with a recording of a different raga.
"""

import json
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "lambda"))

import lambda_function as skill  # noqa: E402


def envelope(request, audio_token=None, offset=0):
    """A request shaped the way Alexa sends one."""
    env = {
        "version": "1.0",
        "context": {
            "System": {
                "application": {"applicationId": "amzn1.ask.skill.test"},
                "user": {"userId": "amzn1.ask.account.test"},
                "device": {"deviceId": "test-device"},
            }
        },
        "request": request,
    }
    if audio_token is not None:
        env["context"]["AudioPlayer"] = {
            "token": audio_token,
            "offsetInMilliseconds": offset,
            "playerActivity": "PLAYING",
        }
    return env


def intent_request(name, slots=None):
    return {"type": "IntentRequest", "requestId": "r1", "intent": {
        "name": name, "slots": slots or {}}}


def raga_slot(spoken, resolved=None):
    slot = {"name": "Raga", "value": spoken}
    if resolved:
        slot["resolutions"] = {"resolutionsPerAuthority": [{
            "authority": "RagaName",
            "status": {"code": "ER_SUCCESS_MATCH"},
            "values": [{"value": {"name": resolved, "id": "x"}}],
        }]}
    return {"Raga": slot}


def directives(resp):
    return resp.get("response", {}).get("directives", []) or []


def play_of(resp):
    for d in directives(resp):
        if d.get("type") == "AudioPlayer.Play":
            return d
    return None


class PraharClock(unittest.TestCase):
    def test_every_hour_lands_in_exactly_one_prahar(self):
        """No hour may fall through a gap or into two praharas.

        Checked on the half hour too, because the boundaries are compared
        against a fractional hour.
        """
        for half in range(48):
            hour = half / 2.0
            matches = [p["label"] for p in skill.PRAHARS
                       if skill.prahar_contains(p, hour)]
            self.assertEqual(len(matches), 1,
                             "hour %.1f matched %r" % (hour, matches))

    def test_midnight_belongs_to_the_night_prahar(self):
        """The hour most likely to be asked for, and the one that broke."""
        night = next(p for p in skill.PRAHARS if p["end"] > 24)
        for hour in (22, 23, 23.5, 0, 0.5):
            self.assertTrue(skill.prahar_contains(night, hour),
                            "hour %s should be %s" % (hour, night["label"]))
        self.assertFalse(skill.prahar_contains(night, 1))
        self.assertFalse(skill.prahar_contains(night, 21))

    def test_matches_the_web_app_boundaries(self):
        """Skill and web app must agree hour by hour, or they are two apps."""
        for p in skill.PRAHARS:
            start, end = p["start"], p["end"]
            self.assertTrue(skill.prahar_contains(p, start), p["label"])
            last = (end - 1) % 24
            self.assertTrue(skill.prahar_contains(p, last), p["label"])
            self.assertFalse(skill.prahar_contains(p, (start - 1) % 24), p["label"])

    def test_current_prahar_falls_back_without_crashing(self):
        """A request with no device context must still pick a prahar."""
        p = skill.current_prahar({})
        self.assertIn(p, skill.PRAHARS)


class Tokens(unittest.TestCase):
    def test_round_trip(self):
        t = skill.make_token("@prahar3", 12345, 7)
        self.assertEqual(skill.parse_token(t), ("@prahar3", 12345, 7))

    def test_raga_name_with_spaces_round_trips(self):
        """'Ahir Bhairav' contains a space; the token must survive it."""
        t = skill.make_token("Ahir Bhairav", 99, 2)
        self.assertEqual(skill.parse_token(t), ("Ahir Bhairav", 99, 2))

    def test_garbage_tokens_are_rejected_not_raised(self):
        for bad in (None, "", "nonsense", "v2|x|1|1", "v1|x|notanint|0", 42):
            self.assertIsNone(skill.parse_token(bad), repr(bad))


class Queue(unittest.TestCase):
    def setUp(self):
        self.raga = next((r for r, t in skill.RAGAS.items() if len(t) >= 2), None)
        if not self.raga:
            self.skipTest("catalogue has no raga with 2+ tracks")

    def test_playlist_is_deterministic(self):
        """The whole no-database design rests on this."""
        a = skill.playlist_for(self.raga, 777)[1]
        b = skill.playlist_for(self.raga, 777)[1]
        self.assertEqual(a, b)

    def test_different_seeds_give_different_orders(self):
        orders = {tuple(skill.playlist_for(self.raga, s)[1]) for s in range(40)}
        self.assertGreater(len(orders), 1)

    def test_seed_zero_means_catalogue_order_not_a_shuffle(self):
        """'Alexa, shuffle off' has to actually stop shuffling."""
        items, order = skill.playlist_for(self.raga, 0)
        self.assertEqual(order, list(range(len(items))))

    def test_shuffle_off_plays_the_first_track_in_order(self):
        resp = skill.lambda_handler(envelope(
            intent_request("AMAZON.ShuffleOffIntent"),
            audio_token=skill.make_token(self.raga, 555, 3)))
        d = play_of(resp)
        self.assertIsNotNone(d)
        key, seed, pos = skill.parse_token(d["audioItem"]["stream"]["token"])
        self.assertEqual(seed, 0)
        self.assertEqual(d["audioItem"]["stream"]["url"],
                         skill.RAGAS[self.raga][0]["url"])

    def test_shuffle_on_never_deals_the_reserved_seed(self):
        """A shuffled queue must not accidentally mean 'not shuffled'."""
        for _ in range(200):
            resp = skill.lambda_handler(envelope(
                intent_request("AMAZON.ShuffleOnIntent"),
                audio_token=skill.make_token(self.raga, 9, 0)))
            _, seed, _ = skill.parse_token(
                play_of(resp)["audioItem"]["stream"]["token"])
            self.assertNotEqual(seed, 0)

    def test_playlist_is_a_permutation(self):
        items, order = skill.playlist_for(self.raga, 5)
        self.assertEqual(sorted(order), list(range(len(items))))

    def test_position_wraps_both_ways(self):
        n = len(skill.RAGAS[self.raga])
        first, pos = skill.track_at(self.raga, 3, 0)
        self.assertEqual(pos, 0)
        wrapped, pos2 = skill.track_at(self.raga, 3, n)
        self.assertEqual(wrapped["url"], first["url"])
        back, pos3 = skill.track_at(self.raga, 3, -1)
        self.assertEqual(pos3, n - 1)

    def test_prahar_key_pools_every_raga_of_that_prahar(self):
        p = next((p for p in skill.PRAHARS if len(p["ragas"]) >= 2), None)
        if not p:
            self.skipTest("no prahar with 2+ playable ragas")
        pooled = skill.tracks_for("@prahar%d" % p["id"])
        expected = sum(len(skill.RAGAS.get(r, [])) for r in p["ragas"])
        self.assertEqual(len(pooled), expected)


class Playback(unittest.TestCase):
    def test_launch_starts_audio(self):
        resp = skill.lambda_handler(envelope({"type": "LaunchRequest", "requestId": "r"}))
        d = play_of(resp)
        self.assertIsNotNone(d, "launch should start playing")
        self.assertEqual(d["playBehavior"], "REPLACE_ALL")
        self.assertTrue(d["audioItem"]["stream"]["url"].startswith("https://"))

    def test_named_raga_plays_that_raga_and_no_other(self):
        """The one mistake a raga app must never make."""
        for raga, tracks in list(skill.RAGAS.items())[:25]:
            resp = skill.lambda_handler(envelope(
                intent_request("PlayRagaIntent", raga_slot(raga.lower(), raga))))
            d = play_of(resp)
            self.assertIsNotNone(d, "no audio for %s" % raga)
            url = d["audioItem"]["stream"]["url"]
            self.assertIn(url, {t["url"] for t in tracks},
                          "%s played a track from another raga" % raga)

    def test_a_misheard_raga_is_disclosed_not_silently_substituted(self):
        """Falling back to the prahar raga is fine. Pretending is not.

        If Alexa mishears the raga, playing the one for this hour is better
        than a dead end -- but the listener asked for something specific, so
        the response has to say it didn't catch which raga they meant.
        """
        resp = skill.lambda_handler(envelope(
            intent_request("PlayRagaIntent", raga_slot("zzzz not a raga"))))
        if play_of(resp) is None:
            return  # declining to play is also an honest answer
        said = resp["response"]["outputSpeech"]["text"].lower()
        self.assertIn("didn't catch", said,
                      "played a different raga without saying so: %r" % said)

    def test_artist_credits_are_readable_aloud(self):
        """A festival tape lists its whole cast; Alexa has to read this out."""
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertLessEqual(
                    len(t["artist"]), 90,
                    "%s has an artist credit too long to speak: %r"
                    % (raga, t["artist"]))
                names = [n for n in t["artist"].split(",")]
                self.assertLessEqual(len(names), 3, t["artist"])

    def test_no_artist_credit_repeats_a_name(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                parts = [p.strip().lower() for p in t["artist"].split(",")]
                parts = [p for p in parts if p and p != "and others"]
                self.assertEqual(len(parts), len(set(parts)),
                                 "%s: %r" % (raga, t["artist"]))

    def test_nearly_finished_enqueues_the_next_track(self):
        raga = next((r for r, t in skill.RAGAS.items() if len(t) >= 2), None)
        if not raga:
            self.skipTest("need a raga with 2+ tracks")
        token = skill.make_token(raga, 42, 0)
        resp = skill.lambda_handler(envelope({
            "type": "AudioPlayer.PlaybackNearlyFinished",
            "requestId": "r", "token": token}))
        d = play_of(resp)
        self.assertIsNotNone(d, "should enqueue a follow-on track")
        self.assertEqual(d["playBehavior"], "ENQUEUE")
        self.assertEqual(d["audioItem"]["stream"]["expectedPreviousToken"], token)
        self.assertNotEqual(d["audioItem"]["stream"]["token"], token)

    def test_failed_playback_skips_rather_than_stopping(self):
        raga = next((r for r, t in skill.RAGAS.items() if len(t) >= 2), None)
        if not raga:
            self.skipTest("need a raga with 2+ tracks")
        resp = skill.lambda_handler(envelope({
            "type": "AudioPlayer.PlaybackFailed", "requestId": "r",
            "token": skill.make_token(raga, 1, 0)}))
        self.assertIsNotNone(play_of(resp), "a dead link should advance, not stop")

    def test_resume_picks_up_at_the_reported_offset(self):
        raga = next(iter(skill.RAGAS))
        token = skill.make_token(raga, 7, 0)
        resp = skill.lambda_handler(envelope(
            intent_request("AMAZON.ResumeIntent"), audio_token=token, offset=93000))
        d = play_of(resp)
        self.assertIsNotNone(d)
        self.assertEqual(d["audioItem"]["stream"]["offsetInMilliseconds"], 93000)

    def test_next_moves_forward_in_the_same_queue(self):
        raga = next((r for r, t in skill.RAGAS.items() if len(t) >= 2), None)
        if not raga:
            self.skipTest("need a raga with 2+ tracks")
        token = skill.make_token(raga, 11, 0)
        resp = skill.lambda_handler(envelope(
            intent_request("AMAZON.NextIntent"), audio_token=token))
        d = play_of(resp)
        key, seed, pos = skill.parse_token(d["audioItem"]["stream"]["token"])
        self.assertEqual((key, seed), (raga, 11))
        self.assertEqual(pos, 1)

    def test_pause_stops_audio(self):
        resp = skill.lambda_handler(envelope(
            intent_request("AMAZON.PauseIntent"),
            audio_token=skill.make_token(next(iter(skill.RAGAS)), 1, 0)))
        self.assertTrue(any(d["type"] == "AudioPlayer.Stop" for d in directives(resp)))

    def test_next_with_nothing_playing_starts_something(self):
        resp = skill.lambda_handler(envelope(intent_request("AMAZON.NextIntent")))
        self.assertIsNotNone(play_of(resp))


class Speech(unittest.TestCase):
    def test_whats_playing_names_the_right_raga(self):
        raga = next(iter(skill.RAGAS))
        resp = skill.lambda_handler(envelope(
            intent_request("WhatsPlayingIntent"),
            audio_token=skill.make_token(raga, 4, 0)))
        text = resp["response"]["outputSpeech"]["text"]
        self.assertIn(raga.lower(), text.lower())

    def test_whats_playing_with_silence_is_not_an_error(self):
        resp = skill.lambda_handler(envelope(intent_request("WhatsPlayingIntent")))
        self.assertIn("outputSpeech", resp["response"])
        self.assertFalse(resp["response"]["shouldEndSession"])

    def test_help_mentions_how_to_start(self):
        resp = skill.lambda_handler(envelope(intent_request("AMAZON.HelpIntent")))
        self.assertIn("raag", resp["response"]["outputSpeech"]["text"].lower())

    def test_known_raga_without_audio_says_so_honestly(self):
        """'I know it but can't stream it' must not become 'never heard of it'."""
        missing = next((r for r in skill.KNOWN_RAGAS if r not in skill.RAGAS), None)
        if not missing:
            self.skipTest("every known raga has audio")
        resp = skill.lambda_handler(envelope(
            intent_request("PlayRagaIntent", raga_slot(missing.lower(), missing))))
        text = resp["response"]["outputSpeech"]["text"]
        self.assertIn("i know raga", text.lower())
        self.assertIsNone(play_of(resp))

    def test_shared_recordings_are_announced_as_shared(self):
        """A two-raga tape must never be passed off as one raga."""
        found = None
        for raga, tracks in skill.RAGAS.items():
            for i, t in enumerate(tracks):
                if t.get("sharedWith"):
                    found = (raga, i, t)
                    break
            if found:
                break
        if not found:
            self.skipTest("catalogue has no shared recordings")
        raga, index, track = found

        note = skill.shared_note(track)
        self.assertIn(raga.lower(), note.lower())
        for other in track["sharedWith"]:
            self.assertIn(other.lower(), note.lower())

        # And it has to reach the listener, not just exist as a helper.
        items, order = skill.playlist_for(raga, 0)
        position = order.index(index)
        resp = skill.lambda_handler(envelope(
            intent_request("WhatsPlayingIntent"),
            audio_token=skill.make_token(raga, 0, position)))
        said = resp["response"]["outputSpeech"]["text"].lower()
        self.assertIn("carries both", said)
        self.assertIn(track["sharedWith"][0].lower(), said)

    def test_clean_recordings_are_not_called_shared(self):
        clean = None
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                if not t.get("sharedWith"):
                    clean = t
                    break
            if clean:
                break
        if not clean:
            self.skipTest("catalogue has no unambiguous recordings")
        self.assertEqual(skill.shared_note(clean), "")

    def test_card_credits_performer_and_licence(self):
        """The Creative Commons licences require attribution."""
        resp = skill.lambda_handler(envelope({"type": "LaunchRequest", "requestId": "r"}))
        card = resp["response"]["card"]
        self.assertIn("Licence:", card["content"])
        self.assertIn("Source:", card["content"])


class Resolution(unittest.TestCase):
    def test_canonical_slot_value_wins(self):
        intent = {"name": "PlayRagaIntent", "slots": raga_slot("bageshree", "Bageshri")}
        self.assertEqual(skill.resolve_raga(intent), "Bageshri")

    def test_spoken_prefix_is_stripped(self):
        intent = {"name": "PlayRagaIntent", "slots": raga_slot("raag bhairavi")}
        self.assertEqual(skill.resolve_raga(intent), "Bhairavi")

    def test_near_miss_still_resolves(self):
        intent = {"name": "PlayRagaIntent", "slots": raga_slot("malkouns")}
        self.assertEqual(skill.resolve_raga(intent), "Malkauns")

    def test_transliteration_variants_resolve(self):
        """The spellings Alexa actually produces, with no slot resolution.

        These all reach the skill when the slot fails to resolve, and a raga
        is far too easy to mis-transliterate for them to be rejected.
        """
        for spoken, expected in [
            ("malkosh", "Malkauns"),
            ("raag malkosh", "Malkauns"),
            ("bhoop", "Bhupali"),
            ("bhoopali", "Bhupali"),
            ("raag des", "Desh"),
            ("bageshree", "Bageshri"),
            ("pooriya", "Puriya"),
            ("darbari kanhra", "Darbari Kanada"),
            ("chayanat", "Chhayanat"),
            ("marva", "Marwa"),
            # The near-neighbours the swaps must not trample.
            ("desi", "Desi"),
            ("deshkar", "Deshkar"),
            ("bhupali", "Bhupali"),
        ]:
            intent = {"name": "PlayRagaIntent", "slots": raga_slot(spoken)}
            self.assertEqual(skill.resolve_raga(intent), expected,
                             "%r should resolve to %s" % (spoken, expected))

    def test_nonsense_resolves_to_nothing(self):
        intent = {"name": "PlayRagaIntent", "slots": raga_slot("qwertyuiop")}
        self.assertIsNone(skill.resolve_raga(intent))


class NameFree(unittest.TestCase):
    def test_can_fulfill_a_raga_it_has(self):
        raga = next(iter(skill.RAGAS))
        resp = skill.lambda_handler(envelope({
            "type": "CanFulfillIntentRequest", "requestId": "r",
            "intent": {"name": "PlayRagaIntent", "slots": raga_slot(raga.lower(), raga)}}))
        self.assertEqual(resp["response"]["canFulfillIntent"]["canFulfill"], "YES")

    def test_cannot_fulfill_something_unknown(self):
        resp = skill.lambda_handler(envelope({
            "type": "CanFulfillIntentRequest", "requestId": "r",
            "intent": {"name": "PlayRagaIntent", "slots": raga_slot("not a raga at all")}}))
        self.assertEqual(resp["response"]["canFulfillIntent"]["canFulfill"], "NO")


class Robustness(unittest.TestCase):
    def test_unknown_request_type_returns_valid_response(self):
        resp = skill.lambda_handler(envelope({"type": "Something.Unheard", "requestId": "r"}))
        self.assertEqual(resp["version"], "1.0")

    def test_empty_event_does_not_raise(self):
        self.assertEqual(skill.lambda_handler({})["version"], "1.0")

    def test_every_response_is_json_serialisable(self):
        for req in ({"type": "LaunchRequest", "requestId": "r"},
                    intent_request("AMAZON.HelpIntent"),
                    intent_request("WhichPraharIntent"),
                    intent_request("AMAZON.FallbackIntent"),
                    intent_request("AMAZON.StopIntent")):
            json.dumps(skill.lambda_handler(envelope(req)))


class CatalogueIntegrity(unittest.TestCase):
    def test_every_track_is_https(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertTrue(t["url"].startswith("https://"),
                                "%s: %s" % (raga, t["url"]))

    def test_every_track_carries_a_licence_and_source(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertTrue(t.get("licence"), "%s has a track with no licence" % raga)
                self.assertTrue(t.get("source"), "%s has a track with no source" % raga)

    def test_no_track_is_filed_under_the_wrong_raga(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertEqual(t["raga"], raga)

    def test_no_duplicate_urls_across_the_catalogue(self):
        seen = {}
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertNotIn(t["url"], seen,
                                 "%s duplicates %s" % (raga, seen.get(t["url"])))
                seen[t["url"]] = raga

    def test_every_prahar_can_play_something(self):
        empty = [p["label"] for p in skill.PRAHARS if not skill.tracks_for("@prahar%d" % p["id"])]
        self.assertEqual(empty, [], "praharas with nothing to play: %r" % empty)

    def test_shared_recordings_never_list_their_own_raga(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertNotIn(raga, t.get("sharedWith") or [],
                                 "%s lists itself as a shared raga" % raga)

    def test_shared_recordings_are_only_a_last_resort(self):
        """A raga with clean recordings must not be served ambiguous ones."""
        for raga, tracks in skill.RAGAS.items():
            clean = [t for t in tracks if not t.get("sharedWith")]
            shared = [t for t in tracks if t.get("sharedWith")]
            if clean and shared:
                self.fail("%s mixes %d clean and %d shared recordings; shared "
                          "ones are meant to be a fallback only"
                          % (raga, len(clean), len(shared)))

    def test_titles_are_fit_to_be_spoken(self):
        """Alexa reads these out, so upload-title debris has to be gone."""
        import re as _re
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                title = t["title"]
                self.assertNotIn("@", title, "%s: %r" % (raga, title))
                self.assertNotIn("_", title, "%s: %r" % (raga, title))
                self.assertFalse(title.endswith(".mp3"), title)
                self.assertIsNone(_re.search(r"(?i)\b\d{2,3}\s?kb(ps)?\b", title),
                                  "bitrate tag left in %r" % title)
                self.assertFalse(_re.match(r"^\d+\s", title),
                                 "leading track number in %r" % title)
                self.assertTrue(title.strip(), "%s has an empty title" % raga)
                # A volume number must stay a Roman numeral, not become "Iii".
                self.assertIsNone(_re.search(r"\bI[iv]+\b", title),
                                  "mangled Roman numeral in %r" % title)

    def test_durations_are_plausible(self):
        for raga, tracks in skill.RAGAS.items():
            for t in tracks:
                self.assertGreaterEqual(t["seconds"], 120)
                self.assertLessEqual(t["seconds"], 3 * 60 * 60)


if __name__ == "__main__":
    print("catalogue: %d ragas, %d tracks\n" % (
        len(skill.RAGAS), sum(len(v) for v in skill.RAGAS.values())))
    unittest.main(verbosity=2)
