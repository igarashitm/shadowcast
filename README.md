# Shadowcast

An Android app for English listening and shadowing practice with podcast audio.

Open an episode, read along as the transcript highlights the word being spoken, and tap any word to jump there and play. Transcripts are generated on-device, so there are no episode limits or API costs.

## Status

Early skeleton. The player, live word highlighting and tap-to-seek work against a built-in sample transcript; real transcription comes next.

## Roadmap

1. **Player**: open local MP3/M4A files, play/pause, -3s rewind, 0.75x / 0.85x / 1.0x speed. *(done, basic)*
2. **Transcription**: generate word-timestamped transcripts with [ML Kit GenAI Speech Recognition](https://developers.google.com/ml-kit/genai/speech-recognition/android) and store them locally (Room).
   - Advanced mode (Gemini Nano) where AICore supports it; Basic mode on other Android 12+ devices.
   - Word timing gives only a start time per word, so a word's end is the next word's start.
3. **Read-along**: highlight the active word, auto-scroll, tap to seek. *(highlight + tap done; auto-scroll to do)*
4. **Lookup**: select a word or idiom and get a meaning/translation in context via the ML Kit GenAI Prompt API.
5. **Shadowing aids**: A-B loop on a sentence, sentence-level navigation.

Later ideas: record-and-compare for pronunciation, pitch/intonation overlay.

## Building

Requirements: JDK 17 and the Android SDK (Android Studio installs both). Minimum Android version is 12 (API 31).

```bash
./gradlew assembleDebug   # APK lands in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest
```

Or open the folder in [Android Studio](https://developer.android.com/studio) and press Run.

Every push to `main` is built by GitHub Actions. The debug APK is attached to each run under **Actions → Build → Artifacts**, so you can sideload it without building locally.

## Project layout

```
app/src/main/java/io/github/igarashitm/shadowcast/
├── MainActivity.kt
├── transcript/
│   ├── Transcript.kt      # TranscriptWord + active-word lookup
│   └── Transcriber.kt     # transcription interface (ML Kit impl to come) + sample data
└── ui/
    └── ShadowingScreen.kt # player controls + read-along transcript
```
