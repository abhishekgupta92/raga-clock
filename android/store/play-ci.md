# Releasing Raga Clock (Android)

Every push to `main` that changes the Android app (`android/**`) builds a signed bundle and releases it to **internal
testing** only (`.github/workflows/play-internal.yml`). The bundle is also kept as a run artifact. Testers get it
within the hour.

Production (everyone) is released on purpose, a few times a month at most, by the user or by a coding session once
the change has been checked on internal testing: GitHub → Actions → "Build and release Android to Play" → Run
workflow on `main` → tick **production** (or `gh workflow run play-internal.yml --ref main -f production=true`).
That goes through Google's review first. Until Raga Clock's first production review has passed, Play only accepts
draft releases; the job then saves a draft on internal testing, which someone rolls out once in Play Console
(Testing → Internal testing → Edit release → Roll out).

Version names move slowly: bump only the last number of `versionName` (`1.1.0` → `1.1.1`) per production release.
The version code is set by the job: one more than the highest Play has seen.

The job publishes as `raga-clock-publisher@word-power-6d802.iam.gserviceaccount.com` (Google Cloud project
word-power-6d802). In Play Console → Users and permissions it has release permissions for Raga Clock only. Its JSON
key is the `PLAY_SERVICE_ACCOUNT` repository secret; a local copy is at
`C:/Users/lenovo/keys/raga-clock-play-publisher.json` (never commit it). If the key leaks, delete it in Google Cloud →
IAM → Service accounts → raga-clock-publisher → Keys, create a new one and update the secret.

Release notes ("What's new") come ONLY from `android/store/release-notes.txt`, which whoever pushes to `main` (a
person or a coding agent, see `AGENTS.md`) rewrites for listeners in the same push. The job checks them first
(`tools/release_notes.py`): if the app changed since the last release but the notes file did not, or the notes
mention anything technical (code, tools, builds, commits, AI), the job fails before building. If nothing a listener
can see changed, the build goes out with no notes. Commit messages are never published. Releases are named
`<code> (<version>) <commit>` so the next check knows where the last release was.

Signing: the upload key is `C:/Users/lenovo/keys/raga-clock-upload.jks`, read through the git-ignored
`android/keystore.properties`. The same key is in the secrets `UPLOAD_KEYSTORE_BASE64`, `UPLOAD_KEYSTORE_PASSWORD`,
`UPLOAD_KEY_ALIAS` and `UPLOAD_KEY_PASSWORD`. If it leaks, ask Play Console support for an upload key reset.

## Latest production release

- 1.1.1 (code 13) sent to Google for production review 23 Dec 2026, by hand in Play Console, after a real-phone pass; listing and Data safety went with it.
