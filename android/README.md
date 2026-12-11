# Raga Clock for Android

A native Kotlin / Jetpack Compose app, sharing its catalogue with the website.

> **Status: written, not yet compiled.** This project was authored on a machine
> with no Android SDK installed, so it has never been through a compiler or run
> on a device. Treat the first `./gradlew assembleDebug` as the real review.
> Expect to fix a few version-sensitive details (see *Known risks*).

## What it is

Four destinations in a bottom navigation bar:

| Destination | What it does |
|---|---|
| **Playing** | 16:9 YouTube stage, the raga, the performer, a big Shuffle, Save / Share / Watch on YouTube, and the rest of the pool |
| **Browse** | Tabs for Prahar / Raga / Artists / Kabir, with search on the two long lists |
| **Library** | Saved items and the last 30 played |
| **More** | About, donate, attribution and the legal links |

The palette follows the hour: each prahar has its own accent and ambient glow,
animated when the selection changes. Tile artwork is **drawn, not downloaded** —
`ui/RagaArt.kt` ports the website's generator, where the colours come from the
raga's prahar and the composition from the raga's character (dawn, grave,
ascetic, monsoon, romantic, bright, playful, spring, yearning), seeded from the
raga's own name so each one always renders identically.

A docked mini player keeps the current recording one tap away from every screen,
and the system back button returns to Playing before leaving the app.

## The policy constraints — read before changing playback

The app embeds YouTube, so YouTube's [API Services Developer Policies][policies]
apply. Three of them shape the design, and undoing any of them puts a Play
listing at risk:

- **No background playback of YouTube.** III.I.9 prohibits playing content
  from a player that is not on the current screen. `player/YouTubeStage.kt`
  ties the player to the host lifecycle and pauses on `ON_STOP`. **Leaving the
  app stops a YouTube recording. That is deliberate** and not fixable — it is
  the price of streaming YouTube.

  Background playback exists only for openly licensed Internet Archive
  recordings (public domain / Creative Commons), which the app may stream
  through its own player. They are the tracks with an `audio` block in
  `catalog.json` and an `ia:` id; `player/PlaybackService.kt` (a Media3
  `MediaSessionService`, the reason for `FOREGROUND_SERVICE_MEDIA_PLAYBACK`)
  plays them and nothing else. Never hand it a YouTube recording. They come
  from the Alexa skill's catalogue (`alexa/lambda/catalog.json` on `main`), and
  `tools/audit_open_audio.py` scores each one's sound quality so
  `tools/export_catalog.py` can leave out the poor ones.
- **No downloads, no caching, no offline.** III.E.1. There is no offline mode
  and there must not be one.
- **No hand-off to downloaders.** The website used to offer an "Open in NewPipe"
  button. It was removed: III.E.1 bars encouraging or enabling others to
  download YouTube content, and III.I.14 bars reaching YouTube by anything other
  than its own APIs.

Also required and already in place: the YouTube attribution and Terms link, a
privacy policy that references Google's, and no interference with the player's
UI or its ads.

[policies]: https://developers.google.com/youtube/terms/developer-policies

## Building

You need the Android SDK and a JDK. Neither ships with this repo.

```bash
# JDK 17 is what the project targets. Newer JDKs may not work with AGP 8.7.
brew install --cask temurin@17

# Android SDK via the command-line tools
brew install --cask android-commandlinetools
export ANDROID_HOME="$(brew --prefix)/share/android-commandlinetools"
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
yes | sdkmanager --licenses

# then, from this directory
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle wrapper            # first time only, to create ./gradlew
./gradlew assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/`. Install it with
`adb install -r <path>`.

### Regenerating the catalogue

`app/src/main/assets/catalog.json` is generated — never hand-edit it. After any
change to `data.js`, `kabir.js` or `artists.js`:

```bash
python3 ../tools/export_catalog.py
```

It fails loudly on duplicate video ids or tracks missing a title, so a bad
export cannot reach the app silently.

## Releasing

### 1. Create a keystore (once, and keep it safe forever)

Losing it means never being able to update the app again.

```bash
keytool -genkey -v -keystore raga-clock-release.jks \
  -keyalg RSA -keysize 2048 -validity 10000 -alias raga-clock
```

Then create `android/keystore.properties` — gitignored, never committed:

```properties
storeFile=/absolute/path/to/raga-clock-release.jks
storePassword=...
keyAlias=raga-clock
keyPassword=...
```

Without this file the release build is simply unsigned, rather than failing in
a confusing way.

### 2. Build the bundle

```bash
./gradlew bundleRelease     # app/build/outputs/bundle/release/app-release.aab
```

### 3. Upload — this part is yours

Publishing needs the Navgurukul Google Play Console account, so it cannot be
automated from here. The account owner must:

1. Sign in to the Play Console under Navgurukul's organisation. A new developer
   account costs US$25 once and needs identity verification; an organisation
   account also needs a D-U-N-S number, which can take days.
2. Create the app and complete the listing: title, short and full description,
   a 512×512 icon, a 1024×500 feature graphic and at least two phone
   screenshots.
3. Fill in the **Data safety** form. The honest answers are: no data collected,
   no data shared, data is not encrypted in transit *by this app* because it
   collects none, and users cannot request deletion because there is nothing
   stored off-device. Note separately that YouTube's embedded player handles its
   own data under Google's policy.
4. Provide the privacy policy URL:
   `https://abhishekgupta92.github.io/raga-clock/privacy.html` — move this to a
   navgurukul.org address if the app is published under Navgurukul's name, so
   the policy and the publisher match.
5. Complete the content rating questionnaire and declare the target audience
   (this is not a children's app).
6. Upload the AAB to internal testing first, install it from the test track on a
   real device, then promote to production.

### Expect questions about the YouTube content

A reviewer may ask what rights you have to the music. The answer is that the app
streams publicly available YouTube videos in YouTube's own embedded player, hosts
nothing, and modifies nothing — the same position as any website with an embed.
Having the attribution, the Terms link and the privacy policy already visible in
the app (they are, under **More**) is what makes that answer credible.

## Known risks

Because this has not been compiled, these are the things most likely to need a
touch:

- **Dependency versions** in `gradle/libs.versions.toml` were current when the
  project was written and may have moved. Android Studio will flag newer ones.
- **`Card(onClick = …)`** is used in Browse and More. In some Material 3
  versions it needs `@OptIn(ExperimentalMaterial3Api::class)`.
- **`quadraticBezierTo`** in `RagaArt.kt` is deprecated in newer Compose in
  favour of `quadraticTo`.
- **`LocalLifecycleOwner`** moved from `androidx.compose.ui.platform` to
  `androidx.lifecycle.compose` in recent versions; `YouTubeStage.kt` uses the
  older import.
- The **youtube-player** library resolves through JitPack, which is declared in
  `settings.gradle.kts`. If JitPack is unreachable the build fails there.

## Layout

```
app/src/main/
  assets/catalog.json          generated; 629 recordings
  java/org/navgurukul/ragaclock/
    MainActivity.kt            edge-to-edge shell, bottom nav, back handling
    MainViewModel.kt           selection, shuffle, saved/recent, palette
    data/Catalog.kt            the serialised model
    data/CatalogRepository.kt  loads the asset, groups by prahar/raga/artist
    data/Prefs.kt              DataStore for saved + recently played
    player/YouTubeStage.kt     the only place video plays; read the policy note
    ui/NowPlayingScreen.kt     the main screen, pool list, mini player
    ui/BrowseScreen.kt         tabs, search, tiles, artist avatars
    ui/LibraryScreen.kt        saved and recent
    ui/MoreScreen.kt           about, donate, attribution, legal
    ui/RagaArt.kt              the generated tile artwork
    ui/theme/Theme.kt          prahar palettes and typography
```
