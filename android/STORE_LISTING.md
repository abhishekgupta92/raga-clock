# Play Store listing — Raga Clock

Draft copy and the answers to every Play Console form, ready to paste.
Nothing here is submitted until someone with the account reviews it.

---

## App details

| Field | Value |
|---|---|
| App name | `Raga Clock` |
| Package | `org.navgurukul.ragaclock` |
| Default language | English (India) — `en-IN` |
| App or game | App |
| Free or paid | Free |
| Category | Music & Audio |
| Tags | Music, Indian classical, Meditation |
| Contact email | *(a navgurukul.org address — not a personal one)* |
| Website | https://abhishekgupta92.github.io/raga-clock/ |
| Privacy policy | https://abhishekgupta92.github.io/raga-clock/privacy.html |

> **Move the website and privacy policy to navgurukul.org before publishing.**
> Publishing under Navgurukul's name while the policy sits on a personal GitHub
> Pages account is the kind of mismatch a reviewer notices, and it makes the
> policy harder to keep current if the author moves on.

---

## Short description (80 characters max)

```
The Hindustani classical raga for the hour you're actually in.
```
*(62 characters)*

---

## Full description (4000 characters max)

```
Hindustani classical music has always been tied to the clock. A raga belongs to
a prahar — one of the eight three-hour segments of the day — and Bhairav at
dawn is not interchangeable with Malkauns after midnight.

Raga Clock simply plays the right one for the hour you are in.

Open it at six in the morning and you get Bhairav, Ahir Bhairav, Ramkali. Open
it at two in the morning and you get Malkauns, Darbari Kanada, Bageshri. The
colours of the app shift with the hour too — peach and indigo at dawn, burnt
orange at dusk, a crescent on near-black after midnight.

FOUR WAYS IN

• Playing — the raga for right now, with a big Shuffle for the next one
• Browse — by prahar, by raga, by artist, or the Kabir collection
• Library — what you saved, and the last 30 things you played
• More — about the project, and a way to support Navgurukul

WHAT IS IN IT

Over 600 verified recordings: Kishori Amonkar, Bhimsen Joshi, Rajan & Sajan
Mishra, Kumar Gandharva, Ashwini Bhide-Deshpande, Rashid Khan, Hariprasad
Chaurasia, Vilayat Khan and many more, across 89 ragas.

A separate Kabir section gathers the poet's verse across five registers —
Kumar Gandharva's nirguni bhajans, the Malwa and Rajasthan folk lineage, the
bands that put Kabir on a festival stage, the Sufi reading, and the popular
devotional recordings.

Every raga tile is its own small painting, drawn by the app rather than
downloaded: the palette comes from the raga's hour and the composition from its
character, so Malkauns is a heavy monolith on near-black and Marwa is a stark
vertical over an empty plain.

HOW IT PLAYS

Everything streams from YouTube in the official YouTube player. Raga Clock does
not host, download or modify any recording, and nothing plays in the background
— leaving the app stops the music.

NO ACCOUNTS, NO ADS, NO TRACKING

There is no sign-in and no analytics. What you save stays on your device and is
never sent anywhere.

ABOUT NAVGURUKUL

Navgurukul trains young people from underserved backgrounds in India for
careers in technology. This app is free and always will be. If it is useful to
you, there is a donate link inside.
```

---

## Graphics needed

| Asset | Spec | Status |
|---|---|---|
| App icon | 512×512 PNG, 32-bit | `icon-512.png` in the repo root can be reused |
| Feature graphic | 1024×500 PNG/JPG, no alpha | **Not made yet** |
| Phone screenshots | 2–8, min 320px, 16:9 or 9:16 | **Not made yet — capture from a device/emulator once the app runs** |
| Tablet screenshots | optional | — |

Good screenshots to take: the Playing screen mid-raga, the Browse → Raga grid
(the generated artwork is the app's most distinctive thing), Browse → Artists,
and the Library.

---

## Data safety form

These answers describe what the app actually does. They were written against
the source, not guessed.

**Does your app collect or share any of the required user data types?**
→ **No**

The app has no sign-in, no analytics SDK, no advertising SDK and no crash
reporter. Saved items and recently-played live in DataStore on the device and
are never transmitted.

**Is all of the user data collected by your app encrypted in transit?**
→ Not applicable — no data is collected.

**Do you provide a way for users to request that their data is deleted?**
→ Not applicable — nothing is stored off-device. Clearing app data or
uninstalling removes everything.

> Declare separately, in the listing text, that the embedded YouTube player
> handles its own data under Google's privacy policy. The Data safety form
> covers data *your app* collects; YouTube's own collection through the embed
> is Google's, and the app's privacy policy says so plainly.

---

## Content rating questionnaire

| Question | Answer |
|---|---|
| Category | Music & Audio (not a game) |
| Violence, sexuality, profanity, drugs | None |
| User-generated content | No |
| Users can interact / share location | No |
| In-app purchases | No |
| Shares a web browsing experience | Yes — links open in a Custom Tab |
| Expected rating | Everyone / PEGI 3 |

---

## Target audience and content

- **Target age groups:** 18 and over (classical music recordings, not a
  children's app)
- **Appeals to children?** No
- **Ads?** No ads in the app. The embedded YouTube player may show YouTube's
  own ads; this is worth stating honestly rather than claiming an ad-free
  experience the app does not control.

---

## Government apps / financial features

Not applicable: not a government app, no financial features, no loans, no
crypto.

---

## Before the first upload — account-level blocker

The Navgurukul console shows a banner:

> **Declare your trader status by February, 2027 — Action required.**
> Only the account owner can declare the trader status.

This applies to the whole developer account, not just this app, and Google's
notice says undeclared accounts have their profile and apps removed from Google
Play globally. **It needs the account owner**, so it cannot be done from here
and should be dealt with regardless of whether this app ships.
