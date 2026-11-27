# Shadowcast

An Android app for English listening and shadowing practice with podcast audio.

Open an episode, read along as the transcript highlights the word being spoken, and tap any word to jump there and play. Transcripts are generated on-device, so there are no episode limits or API costs.

## Status

Early development. Opening an episode starts playback immediately and transcribes it on-device in the background, phrase by phrase from the start, so the transcript fills in ahead of where you're listening.

## Roadmap

1. **Player**: open local MP3/M4A files, play/pause, -3s rewind, 0.75x / 0.85x / 1.0x speed. *(done, basic)*
2. **Transcription** with [ML Kit GenAI Speech Recognition](https://developers.google.com/ml-kit/genai/speech-recognition/android). *(done, untested on device)*
   - Advanced mode (Gemini Nano) where AICore supports it; Basic mode on other Android 12+ devices.
   - Next: cache transcripts locally so an episode is only transcribed once.
3. **Read-along**: highlight the active word, auto-scroll, tap to seek. *(done)*
4. **Lookup**: select a word or idiom and get a meaning/translation in context via the ML Kit GenAI Prompt API.
5. **Shadowing aids**: A-B loop on a sentence, sentence-level navigation.

Later ideas: an exact-timing transcriber (ML Kit streaming mode) to compare against the estimates, record-and-compare for pronunciation, pitch/intonation overlay.

## How transcription works

ML Kit only gives per-word timestamps in streaming mode, which has to be fed at real-time speed (a 1-hour episode would take an hour). Shadowcast uses the fast one-shot mode instead:

1. Decode the file to 16 kHz mono PCM (`audio/AudioDecoder`).
2. Cut it into phrases at pauses with an energy-based voice detector (`audio/PhraseSegmenter`). Each phrase's start time is measured from the audio, so it is exact.
3. Recognize each phrase in one-shot mode (`transcript/MlKitTranscriber`).
4. Estimate word start times within the phrase by word length (`transcript/WordTimingEstimator`). Errors stay within the phrase, typically a few hundred ms at most.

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
├── audio/
│   ├── AudioDecoder.kt          # MediaCodec decode -> 16 kHz mono PCM
│   ├── LinearResampler.kt
│   └── PhraseSegmenter.kt       # split at pauses
├── transcript/
│   ├── Transcript.kt            # TranscriptWord/Segment + active-word lookup
│   ├── Transcriber.kt           # progressive transcription interface
│   ├── MlKitTranscriber.kt
│   └── WordTimingEstimator.kt
└── ui/
    ├── ShadowingViewModel.kt    # player + background transcription
    └── ShadowingScreen.kt       # controls + read-along transcript
```
