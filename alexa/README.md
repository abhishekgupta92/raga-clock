# Raga Clock for Alexa

The Raga Clock idea, by voice. Ask for nothing and you get the raga that
belongs to this hour; name a raga and you get one of its recordings.

```
"Alexa, open Raga Clock"                        -> the raga for right now
"Alexa, ask Raga Clock to play raag Bhairavi"   -> a random Bhairavi
"Alexa, ask Raga Clock which prahar it is"      -> where you are in the day
```

While something is playing: **next**, **previous**, **pause**, **resume**,
**shuffle**, and *"Alexa, ask Raga Clock what raga is this"*.

---

## Read this first: the audio is not the web app's audio

The web app plays YouTube. **This skill cannot.** Alexa's AudioPlayer will only
play a direct HTTPS stream — MP3, AAC/MP4 or HLS — and getting audio out of
YouTube to feed it breaks YouTube's terms of service. A skill that did it would
be rejected at certification, and rightly.

So the skill keeps the *curation* and re-sources the *audio*:

| | Web app | Alexa skill |
|---|---|---|
| Which ragas exist, and which prahar each belongs to | `data.js` | `data.js` (same file) |
| Recordings | 578 YouTube videos | openly licensed recordings from the Internet Archive |

Every track the skill streams is either in the public domain or released under
a Creative Commons licence, and the performer, the source item and the licence
are printed on the card for each track. That is both the honest thing to do and
what gets the skill through review.

The practical consequence: the skill's catalogue is **smaller** than the web
app's, and some ragas in `data.js` have no streamable recording yet. The skill
says so plainly — *"I know raga Lalit, but I don't have a recording I'm allowed
to stream for it yet"* — rather than pretending the raga doesn't exist.

### Shared recordings

A lot of the Archive's Hindustani material is digitised tape, and a tape often
carries two ragas — *"Bandishes in Raga Bilawal and Raga Alhaiya Bilawal"* —
with nothing in the metadata to say which side is which.

`build_catalog.py` refuses to guess. Such a tape is only used for a raga that
would otherwise have **nothing**, and when it is used the track is marked
`sharedWith`, so the skill says what it actually is:

> *"This recording carries both Alhaiya Bilawal and Bilawal."*

So a raga either has recordings that are certainly it, or it has honestly
labelled shared ones — never a shared tape quietly presented as a clean
recording. `test_shared_recordings_are_only_a_last_resort` enforces that.

## What it costs to run: nothing

| Piece | Where it runs | Cost |
|---|---|---|
| Skill logic | Alexa-hosted Lambda, provisioned by Amazon | free |
| Catalogue | a JSON file inside the function | free |
| Audio | streamed from archive.org | free |
| Privacy policy | GitHub Pages | free |

No AWS account, no credit card, no database and no server. Two design choices
keep it that way, and both are worth preserving if you change the code:

- **No dependencies in the skill itself.** Not the ASK SDK, not boto3. An Alexa
  request is JSON in and JSON out, so `lambda_function.py` handles it directly,
  and the whole skill is one file you can paste into the developer console.
  `requirements.txt` still lists the template's two packages, which nothing
  imports: the Alexa-hosted build pipeline fails outright on a requirements
  file with no packages in it, which cost one failed deployment to discover.
- **No storage.** There is no DynamoDB table. Everything needed to resume, skip
  and shuffle is packed into the AudioPlayer token (`v1|key|seed|position`),
  which Alexa hands back on every request along with the playback offset. The
  queue is *recomputed* from a seed rather than remembered — `playlist_for()`
  in `lambda_function.py` is where that happens.

## Layout

```
alexa/
  lambda/
    lambda_function.py     the whole skill
    catalog.json           generated; raga -> playable tracks
  skill-package/
    skill.json             manifest (name, description, icons, interfaces)
    interactionModels/custom/{en-IN,en-US,en-GB}.json    generated
    assets/                icons
  tools/
    build_catalog.py       finds openly licensed audio for each raga
    build_model.py         generates the interaction model from data.js
  tests/
    test_skill.py          run with python3, no framework needed
```

`catalog.json` and the interaction models are **generated**. Don't hand-edit
them — change `data.js` or the tools and regenerate, or the voice vocabulary
and the curation will quietly drift apart.

---

## Deploying it (free, ~15 minutes)

### 1. Create the skill

1. Sign in at <https://developer.amazon.com/alexa/console/ask> with your normal
   Amazon account.
2. **Create Skill**. Name it `Raga Clock`. Pick **Custom** as the model and
   **Alexa-hosted (Python)** as the backend — this is the part that makes it
   free. Choose **Start from Scratch**.
3. Primary locale: **English (IN)**. Add English (US) and English (GB) under
   *Skill settings → Language* if you want them.

### 2. Put the interaction model in

1. Open **Build → Interaction Model → JSON Editor**.
2. Paste the contents of `skill-package/interactionModels/custom/en-IN.json`,
   replacing what's there. Repeat per locale.
3. **Save Model**, then **Build Model**. The build takes a minute or two.

Check **Build → Invocation Name** reads `raga clock`.

Under **Build → Interfaces**, switch on **Audio Player**. The skill cannot play
anything without it.

### 3. Put the code in

Open the **Code** tab, and:

1. Replace `lambda_function.py` with this repo's `alexa/lambda/lambda_function.py`.
2. Add a new file `catalog.json` beside it and paste in
   `alexa/lambda/catalog.json`.
3. Leave `requirements.txt` as it is — the skill needs nothing from it.
4. **Save**, then **Deploy**.

### 4. Try it

The **Test** tab, with testing set to *Development*. Type or say
`open raga clock`. You should get a spoken line naming the prahar and the
performer, and an `AudioPlayer.Play` directive in the JSON on the right.

Audio does not play in the browser simulator. To actually hear it, use an Echo
or the Alexa phone app signed in with the same Amazon account — a skill in
development is already live on your own devices, which is enough for personal
use and needs no certification at all.

### 5. Submit for certification (only if you want it public)

**Distribution** — most of it is already filled in from `skill.json`:

- Public name, one-line summary, description, example phrases
- Category: **Music & Audio**
- Icons: upload `skill-package/assets/icon-108.png` and `icon-512.png`
- Privacy policy URL: `https://abhishekgupta92.github.io/raga-clock/privacy.html`
  (served free from this repo's `privacy.html` via GitHub Pages)
- Testing instructions: copy the `testingInstructions` text out of `skill.json`.
  **Don't skip this.** It tells the reviewer the audio is openly licensed and
  where it comes from, which is the question this skill will otherwise be held
  up on.

Then **Certification → Submit for review**. Amazon says to allow at least five
business days.

### Alternative: the ASK CLI

If you'd rather not click. Note that **`ask deploy` does not work for an
Alexa-hosted skill** — Amazon's own words are that it "has no effect" for
them. A hosted skill is deployed by pushing to the git remote the CLI clones
for you, which trips up anyone expecting `deploy` to mean deploy.

```bash
npm install -g ask-cli
```

```bash
ask configure
```

`ask configure` opens a browser so you can sign in to your Amazon developer
account. Then create the skill — this is interactive, and the two prompts that
matter are the language and the hosting:

```bash
ask new
```

Choose **Custom** for the model, **Python** for the language, and
**Alexa-hosted skills** for the hosting. That creates the skill in your account
and clones it to a new folder. Copy this repo's files over the generated ones:

```bash
cp -R alexa/skill-package/. <new-folder>/skill-package/ && cp alexa/lambda/lambda_function.py alexa/lambda/catalog.json <new-folder>/lambda/
```

Then deploy by pushing. One push sends the code, the interaction model and the
manifest together:

```bash
cd <new-folder> && git add -A && git commit -m "Raga Clock" && git push origin master
```

`master` is the development endpoint — live on your own Echo, enough for
personal use. Promoting to live is a second push:

```bash
git checkout prod && git merge master && git push
```

To submit for certification without the console:

```bash
ask smapi submit-skill-for-certification --skill-id <skill-id>
```

To pull an existing hosted skill down to another machine later:

```bash
ask init --hosted-skill-id <skill-id>
```

The console route is described first because it needs nothing installed.

---

## Rebuilding the catalogue

Archive items occasionally disappear, and `data.js` gains ragas. Both tools are
dependency-free Python 3:

```bash
python3 alexa/tools/build_catalog.py
```

```bash
python3 alexa/tools/build_model.py
```

`build_catalog.py` takes 15–25 minutes for the full run, because it is polite
to the Archive's API. Useful flags: `--limit N` for a quick pass over the first
N ragas, `--per-raga N` for how many tracks to collect each.

Then re-run the tests and re-paste `catalog.json` into the console.

## Tests

```bash
python3 alexa/tests/test_skill.py
```

No framework, no network. They cover the things a listener would notice: that
every hour of the day belongs to exactly one prahar (midnight is stored as hour
25 and *has* caught a bug here), that the queue survives a round trip through a
token, that a dead stream skips instead of stopping, and — the one that matters
most — that asking for a raga never returns a recording of a different one.

---

## Known limits, stated plainly

**"Alexa, play raag" on its own will not reach this skill.** A bare `play`
command goes to whatever music provider is set as default on the device.
Reaching a custom skill needs its name:

- `"Alexa, open Raga Clock"` ✅
- `"Alexa, ask Raga Clock to play raag Bhairavi"` ✅
- `"Alexa, play raag Bhairavi on Raga Clock"` ✅
- `"Alexa, play raag Bhairavi"` ❌ — goes to Amazon Music

Two things soften this, neither a cure:

1. The skill implements `CanFulfillIntentRequest`, which lets Alexa *consider*
   it for a request that didn't name a skill. Amazon decides whether to route
   there; you can't force it.
2. You can shorten the spoken name with an Alexa routine: in the Alexa app,
   make the phrase *"play raag"* run the skill. That is per-household, set up
   once, and gets you genuinely close to the original idea.

The only way to own `"Alexa, play X"` properly is the Music Skill API, which
requires Amazon to approve you as a music content provider. It is not open to
general developers.

**The invocation name cannot be one word.** Amazon rejects single-word
invocation names unless you own the trademark, so `"raag"` alone isn't
available; `"raga clock"` is two words and matches the project.

**Invocation names are permanent.** You cannot change one after the skill is
certified.

**Ragas without audio.** Some of the 89 ragas in `data.js` have no openly
licensed recording. Re-running `build_catalog.py` picks up new material as the
Archive grows.

## Licence and credit

The skill's code follows the repository's licence. The recordings do not belong
to this project: each one is streamed from the Internet Archive under its own
public-domain dedication or Creative Commons licence, and is credited —
performer, source item and licence — on the card shown with every track. If you
hold rights to a recording in the catalogue and want it removed, open an issue
and it will be taken out.
