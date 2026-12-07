# Lensenai — Point your camera at anything and learn everything about it

Lensenai is a Kotlin Multiplatform app for **Android** and **Desktop (JVM)**,
built for the KotlinConf Kotlin Multiplatform Contest. Photograph anything —
a plant, a machine, a monument, a gadget — and Lensenai identifies it, looks
up live facts from the web, and quizzes you on it.

## Download

Try it — no building needed. Get the app from the public download page:

**[gitabdul0001.github.io/Lensenai](https://gitabdul0001.github.io/Lensenai/)**

- **Android** — `androidApp-debug.apk`: install on your phone (allow install
  from unknown sources), then add your API keys in Settings.
- **Desktop** — `Lensenai-1.0.0.jar`: run with
  `java -jar Lensenai-1.0.0.jar` (needs JDK 17).

Or build from source — see [How to run](#how-to-run) below.

## Screenshots

Real runs on Android — photograph, identify, learn:

| | |
|---|---|
| <img src="screenshots/1-discover-cat.jpg" width="220" alt="Photograph a cat and tap Identify this"> | <img src="screenshots/2-card-cat.jpg" width="220" alt="Orange Tabby Cat knowledge card with wow fact and key facts"> |
| <img src="screenshots/3-card-transformer.jpg" width="220" alt="Power Transformer knowledge card"> | <img src="screenshots/4-from-the-web.jpg" width="220" alt="Live facts from the web with sources and the quiz button"> |

## Features

- **Identify from a photo** — take a photo with the camera (Android) or pick
  an image file (Android gallery / Desktop file picker). The photo is
  downscaled on-device and sent to SubQ Savant, a vision-capable chat model,
  which returns structured data: name, category, description, key facts, how
  it works, history, fun facts, a "wow fact", and tappable hotspots.
- **Tappable hotspots on the photo** — the photo is the centre of the card,
  not a static result page. Numbered dots mark the interesting parts the AI
  found; tap one and a detail card opens about exactly that spot, with a
  **live fact from the web** (context.dev search + scrape) and its source.
- **Knowledge card** — everything about the subject on one clean screen:
  what it is, key facts, how it works, history, fun facts, a highlighted
  "Wow!" fact, plus fresh facts from the web with their sources.
- **Live web enrichment** — context.dev web search adds up-to-date facts
  about the identified subject. Works without it too: if no context.dev key
  is set, the card simply shows the model's knowledge.
- **Quiz mode** — 5 multiple-choice questions generated from the card, with
  instant feedback, explanations, a final score, and a daily streak.
  Your best score, total quizzes, and streak are shown on Discover and in
  Settings.
- **Shareable results** — copy a card summary or your quiz score to the
  clipboard and paste it anywhere.
- **History** — every discovery is saved on-device with its photo, so you can
  reopen any card offline. Delete anything you don't want to keep.
- **Settings** — your two API keys, stored on-device only (see below).

## How it works (the AI part)

Two providers, both called with the keys **you** enter in the app's Settings
screen — no keys are in the code or in this repo:

1. **SubQ Savant** (`https://api.subq.ai/v1`, OpenAI-compatible chat
   completions, model `subq-savant-1.4`) — vision identification and quiz
   generation. The photo is sent as a base64 JPEG (max 1024 px, quality 80).
   Get a key at [subq.ai](https://subq.ai).
2. **context.dev** (`https://api.context.dev/v1/web/search` and
   `/v1/web/scrape`, Bearer key) — live web search that enriches the card
   with fresh facts and source URLs, and powers the per-hotspot live facts
   (search the subject + hotspot label, then scrape the top result).
   Get a key at [context.dev](https://context.dev). This one is optional.

All AI work is a thin client over these APIs; the scheduling, storage, quiz
scoring, and streak logic are local Kotlin code shared between Android and
Desktop.

## Privacy

- API keys live only in the app's private storage
  (Android: the app's internal files dir; Desktop: `~/.lensenai/`).
  They are never written into the repo, never logged, and are sent only to
  the provider they belong to.
- Photos you identify are stored on-device only, inside the same folder.
- No account, no analytics, no tracking.

## How to run

Requirements: **JDK 17** and, for Android, the **Android SDK** (API 34).

### Desktop (JVM)

```bash
./gradlew :desktopApp:run
```

Or build the runnable jar and launch it:

```bash
./gradlew :desktopApp:packageUberJarForCurrentOS
java -jar desktopApp/build/compose/jars/KotlinMultiplatformComposeDesktopApplication-linux-x64-1.0.0.jar
```

(A Linux build produces a `-linux-x64` jar; macOS/Windows produce their own
suffix. See `desktopApp/build/compose/jars/` for the exact file name.)

### Android

Connect a device or start an emulator, then:

```bash
./gradlew :androidApp:installDebug
```

Or build the APK:

```bash
./gradlew :androidApp:assembleDebug
# APK: androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

## How to try it

1. Launch the app and open **Settings**.
2. Paste your **SubQ API key** (required) and your **context.dev API key**
   (optional) and tap **Save keys**.
3. Go to **Discover**, take or pick a photo — try a houseplant, a bicycle,
   a power tool, or a landmark.
4. Tap **Identify this**. The knowledge card appears in a few seconds.
5. Tap a **numbered dot on the photo** — a detail card opens about that
   part, with a live fact from the web (needs the context.dev key).
6. Tap **Quiz me — 5 questions** and answer. Your score and streak update
   automatically. Tap **Share my score** to copy the result.
7. Open **History** to reopen any earlier discovery offline, or delete it.

## Project structure

```
settings.gradle.kts          # includes :shared, :androidApp, :desktopApp
shared/                      # all shared Kotlin + Compose Multiplatform UI
  src/commonMain/kotlin/
    App.kt                   # UI + controller: Discover / Card (hotspots) /
                             # Quiz / History / Settings
    api.kt                   # SubQ + context.dev clients (incl. hotspot facts)
    model.kt                 # Discovery, Hotspot, QuizQuestion, AppSettings
    store.kt                 # on-device history + settings storage
    images.kt                # photo decode / downscale / Base64 (expect)
    platform.kt              # copyToClipboard (expect)
  src/androidMain/kotlin/    # file storage, camera + gallery pickers, clipboard
  src/desktopMain/kotlin/    # file storage, Swing file picker, clipboard
androidApp/                  # Android app (package com.lensenai)
desktopApp/                  # Desktop app (JVM, Compose for Desktop)
```

## Built with

- Kotlin 1.9.21, Compose Multiplatform 1.5.11, Gradle 8.2.1
- Ktor (CIO) + kotlinx.serialization for the API clients
- No other third-party libraries

## License

Apache License 2.0 — see [LICENSE](LICENSE).
