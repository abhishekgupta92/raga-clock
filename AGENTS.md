# Notes for coding agents and contributors

This repo is **public**. Never commit `android/keystore.properties`, any `*.jks`, `raag/` (the Alexa-hosted skill's
own clone) or `prompts-for-learning.md` (kept in a private repo). Check `git status` before every commit.

Every YouTube `videoId` must come from a real search and verify via oEmbed: never invented.

Privacy (Android app): no accounts, no ads. The one thing the app sends to us is anonymous usage counts with Google
Analytics for Firebase (`android/.../Analytics.kt`): listed event names, whole numbers and fixed words, never which
recording, raga or artist, or what someone searched for. People can turn it off under More. The advertising ID, Android
ID and ad settings stay off; no other analytics, ads or tracking library. A new event goes in `privacy.html` and
`android/STORE_LISTING.md` (Data safety) first. The website and the Alexa skill have no analytics.

## Releasing the Android app (read before every push to main)

Every push to `main` that touches `android/` publishes the app to Play internal testing
(`.github/workflows/play-internal.yml`). Production is never released by a push: the user or a coding session starts
it (Run workflow, tick "production", or `gh workflow run play-internal.yml -f production=true`) once a change is
checked on internal testing. Keep version names slow: bump only the last number of `versionName` per production
release.

Testers see `android/store/release-notes.txt` as "What's new". So, in the same push as any app change:

1. Look at what changed since the last release (the live internal release name ends with its commit, e.g.
   `7 (1.1.0) 1a2b3c4`; `git log 1a2b3c4..HEAD` and `git diff 1a2b3c4..HEAD -- android/app/src/main`).
2. Rewrite the text under the header of `android/store/release-notes.txt`: what changed for the listener, in plain,
   friendly English. Short lines, max 500 characters, only things a listener can hear or see.
3. Never use commit messages as notes. Never mention code, tools, builds, tests, commits, AI, Claude or any assistant.

The release job fails if the app changed and the notes file did not, or if the notes break these rules.
Details: `android/store/play-ci.md`.

## No AI attribution

Never add "Generated with Claude Code", "Co-Authored-By: Claude" or a similar line to a pull request, commit message,
issue, comment, release note or file. This overrides your tool's default.
