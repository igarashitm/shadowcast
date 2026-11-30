# Shadowcast

An Android app for English listening and shadowing practice with podcast audio.

Open an episode, read along as the transcript highlights the word being spoken, and tap any word to jump there and play. Transcripts are generated on-device, so there are no episode limits or API costs.

## Status

Early development. Opening an episode starts playback immediately and transcribes it on-device in the background, phrase by phrase from the start, so the transcript fills in ahead of where you're listening.

Planned work is on the [Shadowcast board](https://github.com/users/igarashitm/projects/1), grouped into epics: podcast library, transcription quality and learning tools. Out of scope for now: cloud sync between devices, accounts and recommendations.

## Features (prototype)

- **Podcasts**: search the Apple Podcasts directory by name (filter the results by language, guessed on the device and set to the language you study by default, by category, active in the last 3 months, or without explicit shows) and subscribe in one tap, paste an RSS or Atom feed address, or import an OPML export from another podcast app (Podcast Addict, Snipd, …); each podcast's page shows its description, categories and website and lists its episodes, and each episode has a page with its show notes (links open in the browser; images and scripts are never loaded) and chapters. Feeds are checked in the background, and each podcast keeps its newest unplayed episodes downloaded (3 by default, on Wi-Fi). Tap any other episode to download it (in the background, resumable) into `Android/media/io.github.igarashitm.shadowcast/<podcast>/`; downloaded episodes play and transcribe like local files. Episodes are marked played near the end, or by hand. The Podcasts tab filters your subscriptions the same way, by the feed's language, its categories, or *Has transcripts*, and remembers the choice.
- **Settings**: export subscriptions as OPML, refresh interval, Wi-Fi only, a storage limit for automatic downloads, removing played downloads after a day or a week, the transcription *Engine* (Automatic, Parakeet or ML Kit Basic) and its Parakeet model, *Use Gemini Nano for lookups if available* (off behaves like a device without it), and *About › Model credits*.
- **Sync between devices (experimental)**: subscriptions, played marks, positions and Up Next through one file in Google Drive (or another storage app) that every device picks in *Settings › Sync*; see Privacy below.
- **Up Next**: new downloads join a queue (at the end, at the front, or not at all, per podcast) that plays through in order when an episode ends; a phrase loop keeps you where you are. Drag to reorder, or use *Play next* on any episode; played episodes leave it. The player has Details, Transcript and Up Next pages (swipe or tap the tabs). A mini player keeps the current episode at hand while browsing, and on app start offers the one play would resume (paused where you left it).
- **Recent**: recently opened episodes and audio files with playback position and transcript progress; reopening resumes where you left off.
- **Background transcription**, on the device: [ML Kit GenAI Speech Recognition](https://developers.google.com/ml-kit/genai/speech-recognition/android) with Gemini Nano ("Advanced") where AICore supports it; elsewhere NVIDIA's [Parakeet TDT](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) through [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), once you download a model (the first transcription offers *High accuracy*, 0.6B, 661 MB, or *Standard*, 110M, 137 MB, recommending one for the device); ML Kit's classic model ("Basic") until then or when chosen in Settings. In the benchmark on a MediaTek tablet ([#40](https://github.com/igarashitm/shadowcast/issues/40)) Parakeet had a word error rate of about 10% against Basic's 18%, and ran 2.5 to 10 times faster. Saved as it goes, and resumed if interrupted. While the app is open and idle, the next two downloaded Up Next episodes are transcribed ahead, so their transcripts are usually ready when they start. To redo several transcripts, e.g. after switching engines, use *Re-transcribe downloaded episodes* on a podcast's page or *Re-transcribe* in Settings (by the engine that made them); they are queued the same way, the episode you're playing goes first, and Cancel stops the ones still waiting.
- **Languages**: each episode has a spoken language: the one chosen on the podcast's page (⋮ › Language), else the feed's `<language>`, else the study language set in Settings (English or 日本語; opened files choose theirs in the player menu). It decides the recognizer locale, lookups and translation. Japanese episodes are transcribed by ML Kit with ja-JP (Advanced where available, otherwise Basic, which Google marks beta for Japanese); the English-only parts switch off with a note: Parakeet, and Gemini Nano explanations, which are marked as possibly unreliable outside English. Name correction works for Japanese by reading (below).
- **Publisher transcripts**: when a feed links a timed transcript ([`podcast:transcript`](https://podcasting2.org/docs/podcast-namespace/tags/transcript) as WebVTT, SRT or JSON), it is used instead of on-device transcription: names spelled right and real timings, with no waiting. Untimed transcripts (HTML or plain text, like The Changelog's) are timed by the on-device transcription of the same audio: the publisher's words, with speaker names, take the recognized words' times, and words recognition missed still appear in place (*Publisher (timed on device)*). The publisher's and the on-device transcript are kept side by side; the player menu switches between them instantly and remembers the choice per episode. A podcast whose feed links transcripts shows *Has transcripts* on its page. Hosts often insert ads when an episode is downloaded, which the publisher's transcript doesn't have, so Shadowcast syncs the transcript with the downloaded audio: it recognizes a few short samples on the device (a few percent of the episode), matches them to the transcript, and marks the inserted ads (*Ad · tap to skip*).
- **Read-along**: the word being spoken is highlighted and the transcript follows playback. Tap any word to jump there.
- **Speaker labels**: turn on *Speaker labels* in Settings and on-device transcripts mark who is speaking (Speaker 1, Speaker 2…; tap a name to rename it), from a voice model that runs on the device ([sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)). The default model is downloaded once; you can also pick a model file you downloaded yourself, for example one licensed for personal use only. Publisher transcripts use the names they contain. Once an episode is transcribed, all its phrases are grouped by voice again, which fixes labels the first pass merged or split while it was streaming. A name you give stays with that voice: later phrases, a restart, and the podcast's next episodes, where remembered voices are named automatically (tap the name and choose *Not …* if one is wrong). An untimed publisher transcript that names its speakers (The Changelog) names the voices too. While transcription falls behind, voice embeddings wait and are computed after it finishes.
- **Transcript translation**: *Translate…* in the player menu puts an on-device translation (ML Kit Translation) under every phrase, starting from where you are listening and keeping up with a transcription in progress. Saved per episode and language; works offline once the language model is downloaded, and without Gemini Nano.
- **Shadowing controls**: a seek bar, previous/next phrase, loop the current phrase, -3s, 0.75x / 0.85x / 1.0x.
- **Background playback**: keeps playing with the screen off, with the media notification, lock screen and headset controls; previous/next there also move phrase by phrase. Pauses when headphones disconnect. After a reboot, or once the app has stopped, play on a headset or the system's media controls resumes the last episode where you left it; if that one was finished, the first episode in Up Next starts from its saved position instead (a finished episode is never started over).
- **Lookup**: long-press a word and drag across an idiom or short clause (up to 20 words, across phrases; tap a word to move the nearer end), then *Explain* for a meaning, nuance and example from Gemini Nano via the ML Kit Prompt API, with the episode's title and show notes as background. Choose the lookup language in the sheet: English by default; in Japanese (or Korean, Chinese, Spanish, …) every part is translated on-device with ML Kit Translation, and devices without Gemini Nano get a translation of the expression and its sentence. Long-press and drag inside an answer to look up a word from it (in any language, e.g. Japanese, split into words by ICU); lookups stack in the sheet, with Back and a trail of earlier lookups to jump to.
- **Offline dictionaries**: download English, Japanese or Japanese → English packs in *Settings › Dictionaries*. A lookup shows the dictionary entry at once, idioms first ("got the hang of it" finds *get the hang of*) and in dictionary form ("getting" → *get*, 食べました → 食べる), with Gemini Nano's explanation above it where available; without Gemini Nano the entry is the answer. Answers stay in your lookup language: a same-language dictionary, a bilingual one, or a translation of the definitions.
- **Hands-free shadowing**: playback pauses after each phrase so you can say it out loud, then goes on, also with the screen off (the logic is in the playback service). The gap is 0.75×, 1× or 1.5× the phrase's length (at least a second) or a fixed 3 or 5 s; optionally each phrase plays twice first, and a short quiet tone marks the pause (off by default). The phrase loop takes precedence, ads (#56) play through without a pause, and Up Next continues with the mode on. Toggle it in the player's ⋮ menu, Settings, or the media notification, which sends a session command, so it works without opening the app.
- **Android Auto and Wear OS (listen only)**: the playback service is a Media3 library service, so Android Auto lists Up Next, Downloads, Podcasts (with their downloaded episodes) and Recent, plays from them like the app (from where you left off, Up Next continuing), takes voice requests ("play … on Shadowcast"), and shows *Repeat phrase* and *Hands-free shadowing* buttons, as do the notification and the watch's media controls. No transcripts on car screens. Hands-free shadowing works there too: the service reads the playing episode's phrases itself. Only the app, Android Auto, Assistant, the Wear OS app, System UI and controllers Android vouches for may connect (`playback/ControllerPolicy`), the named apps only with their known signing certificates; others are rejected and logged. Android Auto apps on Google Play go through Google's car app quality review; a personal build needs Android Auto's developer mode with *Unknown sources* turned on.
- **Pronunciation**: lookups show the pack's IPA (UK and US where Wiktionary has them) or the Japanese reading and pitch-accent type, and offer *▶ As said here* (the selected words from the episode, then back to where you were) and, for one or two words, *▶ Standard* (Android's text-to-speech voice for the word's language, on the device). The first lookup offers the dictionary download on every device.
- **On-device explanations without Gemini Nano (beta, off by default)**: with *Settings › Explain with an on-device model (beta)*, lookups on a device without Gemini Nano are explained by a downloaded open model (Gemma 4 E2B, or Qwen3.5 0.8B on devices with less memory; Apache-2.0, run with LiteRT-LM), asked with the same dictionary-based prompt. The first lookup offers the model with its size; a model better for a language would only be suggested when that language comes up. While it answers, Parakeet's memory is freed and transcription waits.

Nothing is tested on a real device yet.

Later ideas: an exact-timing transcriber (ML Kit streaming mode) to compare against the estimates, record-and-compare for pronunciation, pitch/intonation overlay.

## How transcription works

Parakeet gives every recognized token its time in the audio, so its word times are measured: the audio is cut into phrases as below (steps 1 and 2), each phrase is recognized by the loaded model (`asr/ParakeetPhrases`), and the tokens become words with their times (`asr/TokenWords`, which also joins domain names the smaller model splits, "fly. IO" → "fly.io"). The estimate in step 4 is used only for a phrase that comes back without timestamps, and the debug log says so. The model stays loaded while transcribing and is released after a few idle minutes or when the app leaves the screen. If recognition stays slower than the audio, the player offers the smaller model; if the app stops twice while the 0.6B model is loaded (usually out of memory), it switches to 110M and says why.

ML Kit only gives per-word timestamps in streaming mode, which has to be fed at real-time speed (a 1-hour episode would take an hour). Shadowcast uses the fast one-shot mode instead:

1. Decode the file to 16 kHz mono PCM (`audio/AudioDecoder`).
2. Cut it into phrases at pauses with an energy-based voice detector (`audio/PhraseSegmenter`). Each phrase's start time is measured from the audio, so it is exact.
3. Recognize each phrase in one-shot mode (`transcript/MlKitTranscriber`).
4. Estimate word start times within the phrase by word length (`transcript/WordTimingEstimator`). Errors stay within the phrase, typically a few hundred ms at most.
5. Catch music the voice detector counts as speech (an intro, a jingle, an intermission bed): ML Kit's partial results show roughly when each word was heard. A word that shows up well after where the length-based estimate puts it (corrected for ML Kit's learned latency, `transcript/OnsetCalibrator`) starts there instead, and the words before it keep only the time a slow speaker would need, so the highlight waits through the music instead of running ahead.

Names are the most common recognition errors, and ML Kit takes no vocabulary hints, so recognized phrases are checked afterwards against the names written in the podcast's title, author, episode title and show notes: a run of words that sounds and is spelled like one of them is replaced ("Baldone Hardware" becomes "Baldwin Hardware"; `transcript/NameCorrector`), and the debug log lists each change. Japanese names are matched by reading instead of spelling (`transcript/JapaneseNameCorrector`): proper nouns from the same metadata, read with Kuromoji, replace a run of nouns that reads the same (宮側 or ミヤガワ becomes 宮川), or kana right before an honorific (みやがわさん); voicing differences (がわ, かわ) count as the same reading. An untimed Japanese publisher transcript corrects homophones one character for one between character anchors (`transcript/JapaneseTranscriptCorrector`).

When ML Kit reports "no speech" for a phrase, Shadowcast keeps any partial text it had already produced, then retries with silence padding, then as two halves; anything still unrecognized shows as a "no speech recognized" row. When a long phrase comes back with far fewer words than its speech could hold (the recognizer sometimes keeps only the last sentence), it is recognized again in halves, down to quarters, and the halves are used if they recover more words.

## Privacy and network access

Listening practice should not mean being tracked, so everything about *you* stays on the device:
transcription, word lookups, your library, playback history and subscriptions. There is no
account, no analytics, no crash reporting, no ads and no Shadowcast server.

**Sync between devices (experimental, off by default, [#70](https://github.com/igarashitm/shadowcast/issues/70)).**
If you choose a sync file in *Settings › Sync*, Shadowcast copies part of your library into that
one file: the feed addresses you subscribe to (and ones you unsubscribed from) with each podcast's
episode order, automatic downloads and language; for every episode you played or started, the
feed's episode identifier (GUID or audio address), whether it is played and its position; the Up
Next order; and, per device, its model name, a random device id, a write counter and when it last
wrote. Opened local files, downloads, transcripts, lookups and app settings stay on the device.
The app reads and writes only that file, through Android's document picker, and makes no network
request for sync: the storage app you picked it in (usually Google Drive) moves the file between
devices, and the file is visible there like any other. Stop syncing in Settings to forget it; the
file stays where it is until you delete it. Whether sync keeps this design or moves to Drive's hidden
app data folder depends on a hand-off test that is still to be done.

Playing podcasts does need the network, though. These are the only connections the app makes;
each is a direct request to the podcast publisher's or directory's own servers:

| What | Where it goes | What is sent | Status |
|---|---|---|---|
| Feed refresh ([#11](https://github.com/igarashitm/shadowcast/issues/11), [#12](https://github.com/igarashitm/shadowcast/issues/12)) | The feed URL you subscribed to or previewed | A plain HTTP GET for the feed, with its ETag / Last-Modified when refreshing | In use: previewing a search result in *Add podcast* (fetched and parsed, not saved; subscribing right after reuses it), subscribing, pull-to-refresh, background refresh (every 6 hours by default) |
| Episode download ([#13](https://github.com/igarashitm/shadowcast/issues/13)) | The audio URL in the feed (often a hosting or analytics redirect chosen by the publisher) | A plain HTTP GET for the file (a Range request when resuming) | In use: manual and automatic downloads (Wi-Fi only by default) |
| Publisher transcript ([#21](https://github.com/igarashitm/shadowcast/issues/21)) | The `podcast:transcript` URL in the feed | A plain HTTP GET for the file | In use: the first time an episode whose feed links a timed (WebVTT, SRT or JSON) transcript is opened |
| Chapters ([#26](https://github.com/igarashitm/shadowcast/issues/26)) | The `podcast:chapters` URL in the feed | A plain HTTP GET for the JSON file | In use: when an episode page whose feed lists chapters is opened |
| Artwork ([#20](https://github.com/igarashitm/shadowcast/issues/20)) | The image URLs in the feed | A plain HTTP GET for the image (cached on disk) | In use |
| Translation models ([#32](https://github.com/igarashitm/shadowcast/issues/32), [#33](https://github.com/igarashitm/shadowcast/issues/33)) | Google's ML Kit model servers, through ML Kit Translation | A download request for the language's model (about 30 MB); the text you translate never leaves the device | In use: the first lookup or translation in a language other than English |
| Speaker model ([#36](https://github.com/igarashitm/shadowcast/issues/36)) | The [sherpa-onnx release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-recongition-models) on GitHub | A plain HTTP GET for the model file (about 27 MB), checked against a pinned SHA-256 | In use: once, when speaker labels are turned on with the default model. A model file you pick yourself is copied from your device and never sent anywhere |
| Speech recognition models ([#40](https://github.com/igarashitm/shadowcast/issues/40)) | Hugging Face (`huggingface.co`, sherpa-onnx conversions; its file CDN on redirect) | A plain HTTP GET for each model file, pinned to a repository commit and checked against its SHA-256; the audio is never sent | In use: once, when you choose a Parakeet model for on-device transcription (Settings or the first-use prompt); debug builds also download the benchmark's other candidates, including the Japanese ones from [#60](https://github.com/igarashitm/shadowcast/issues/60) (ReazonSpeech, Parakeet-ja) |
| FLEURS ja test set ([#60](https://github.com/igarashitm/shadowcast/issues/60)) | Hugging Face (`huggingface.co`, `google/fleurs`, CC BY 4.0; its file CDN on redirect) | A plain HTTP GET for the transcript list and the test audio archive (449 MB), pinned to a dataset revision and checked against their SHA-256 | Debug builds only, when the ASR benchmark runs on FLEURS; the archive is deleted after the clips are extracted |
| Small language models ([#43](https://github.com/igarashitm/shadowcast/issues/43)) | Hugging Face (`huggingface.co`, `litert-community` LiteRT-LM conversions of Apache-2.0 models; its file CDN on redirect) | A plain HTTP GET for one model file, pinned to a repository commit and checked against its SHA-256; prompts and answers never leave the device | Only when you turn on *Explain with an on-device model (beta)* (off by default) and download a model from the lookup card or Settings; debug builds also download the benchmark's candidates in the Debug screen's *LLM lookup benchmark* |
| Dictionary packs ([#50](https://github.com/igarashitm/shadowcast/issues/50)) | GitHub (`github.com/igarashitm/dictpack` release assets; its file CDN on redirect) | A plain HTTP GET for the pack file, pinned to a release and checked against its SHA-256; lookups never leave the device | Once per pack, when you download it in Settings › Dictionaries |
| Dictionary updates ([#50](https://github.com/igarashitm/shadowcast/issues/50)) | GitHub API (`api.github.com/repos/igarashitm/dictpack/releases/latest`), then the release's `manifest.json` and its signature | Asks for the newest dictpack release; a signed manifest (ECDSA P-256) says which pack files changed, and only installed packs that changed are downloaded and checked | About once a month on Wi-Fi when *Update dictionaries automatically* is on (default), or *Check now*; a first download also asks for the newest release |
| Car artwork ([#48](https://github.com/igarashitm/shadowcast/issues/48)) | The podcast's or episode's artwork URL (https only) | A plain HTTP GET for the image, cached on the device, so Android Auto (which reads only local images) can show it | When Android Auto browses the library |
| Podcast search ([#24](https://github.com/igarashitm/shadowcast/issues/24)) | [Apple Podcasts Search API](https://performance-partners.apple.com/search-api) (`itunes.apple.com`) | Only the text you type in the search box (no country, language or device details) | In use: when you search in *Add podcast*, which searches as you type (half a second after typing stops), unless turned off in *Settings › Podcast search* |
| Podcast search, fyyd ([#71](https://github.com/igarashitm/shadowcast/issues/71)) | [fyyd](https://fyyd.de/dev/) (`api.fyyd.de`) | Only the text you type in the search box | In use: searched together with Apple in *Add podcast*, unless turned off in *Settings › Podcast search* |
| Podcast search, Podcast Index ([#71](https://github.com/igarashitm/shadowcast/issues/71)) | [Podcast Index](https://podcastindex-org.github.io/docs-api/) (`api.podcastindex.org`) | The text you type in the search box; when you pick a category with nothing typed, that category and the study language (never a country). Requests carry the app's API key and a signature, which identify the app, not you | In use, in builds that have the app's Podcast Index key: searched together with the others, and for trending shows by category, unless turned off in *Settings › Podcast search* |

Episode audio is requested from the enclosure URL exactly as the feed publishes it, following any
redirects. Every request uses HTTPS: `http://` addresses in feeds and redirects are upgraded, since
Android blocks unencrypted connections and Shadowcast keeps it that way. Publishers often route downloads through an analytics or hosting service to count
listeners, which is how many shows get paid, so Shadowcast deliberately doesn't bypass it.

Requests carry no identifier, cookie or account information. As with any podcast app, the
servers you fetch from see your IP address and the app's User-Agent. Search terms go to the
podcast directories turned on in *Settings › Podcast search* (Apple Podcasts, fyyd and, in builds
with its key, Podcast Index) only when you search or browse a category.

On-device AI models (Gemini Nano, the speech recognition model) are downloaded and updated by
Android's AICore and Google Play services, not by Shadowcast. Translation models are the exception:
ML Kit Translation downloads them on Shadowcast's request, once per language, and then translates
offline. The language guess behind the search filters uses ML Kit Language Identification's
bundled model, which ships inside the app and makes no network request.

Adding any other network connection requires updating this section first (see [AGENTS.md](AGENTS.md)).

## Building

Requirements: JDK 17 and the Android SDK (Android Studio installs both). Minimum Android version is 12 (API 31).

```bash
./gradlew assembleDebug   # APK lands in app/build/outputs/apk/debug/
./gradlew spotlessApply   # format code (ktlint)
./gradlew verify          # formatting, Android Lint, unit tests
```

Or open the folder in [Android Studio](https://developer.android.com/studio) and press Run.

Every push to `main` is built by GitHub Actions and published as the `latest-debug` pre-release, so the newest debug APK is always at the same link: [shadowcast-debug.apk](https://github.com/igarashitm/shadowcast/releases/download/latest-debug/shadowcast-debug.apk). It's signed with a stable debug key, so it installs as an update over the previous build. Each run (including pull requests) also attaches its own `shadowcast-0.1.<run>-debug.apk` under **Actions → Build → Artifacts** for 14 days. While the repository is private, both need a GitHub login.

The build downloads the [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) Android library (Apache-2.0) from its GitHub release once, checks its SHA-256, and keeps it in Gradle's cache, since it isn't published to a Maven repository. The APK includes arm64-v8a and x86_64 native libraries (phones, Intel Chromebooks and the usual emulator).

Third-party models, downloaded on first use and never bundled (credits in *Settings › About › Model credits*): the default speaker model is WeSpeaker ResNet34-LM, trained on VoxCeleb (CC BY 4.0), as converted by sherpa-onnx; the speech models are NVIDIA's Parakeet TDT 0.6B v2 and Parakeet TDT 110M (CC BY 4.0), as int8 ONNX conversions by sherpa-onnx.

Bundled data: `app/src/main/assets/common-words.txt`, the common English words that keep name correction away from ordinary words, comes from [SCOWL](http://wordlist.aspell.net/) 2020.12.07 (sizes 10 to 35, English and American) by Kevin Atkinson, under its permissive licence, whose notice ships beside it as `common-words-LICENSE.txt`. Japanese words are found with [Kuromoji](https://github.com/atilika/kuromoji) (Apache-2.0) and its bundled mecab-ipadic dictionary (NAIST; its licence asks that the no-warranty notice travel with it, so it ships as `kuromoji-ipadic-NOTICE.md` in the app's assets). Offline dictionaries (downloaded, not bundled): English and Japanese from Wiktionary (CC BY-SA 4.0 and GFDL, by its contributors, via wiktextract), and Japanese → English from JMdict, which this app uses in conformance with the licence of the Electronic Dictionary Research and Development Group (CC BY-SA 4.0); credits in *Settings › About › Model credits*.

Unit test coverage (JaCoCo) is tracked on [Codecov](https://app.codecov.io/gh/igarashitm/shadowcast); the HTML report of each run is under its **coverage** artifact.

## Measuring accuracy

`scripts/test-podcast/` generates a synthetic two-person podcast (piper TTS plus procedurally
generated music) with known sentence timings. CI checks the phrase segmenter against it, and in
debug builds *Debug → Open test podcast* followed by *Timing report* measures, per sentence, how
far the first highlighted word is from where speech really starts.

## Contributing

Development rules (commit convention, code style, architecture) are in [AGENTS.md](AGENTS.md).
Commits follow [Conventional Commits](https://www.conventionalcommits.org); enable the local check with
`git config core.hooksPath .githooks`.

## Project layout

```
app/src/main/java/io/github/igarashitm/shadowcast/
├── MainActivity.kt
├── AppContainer.kt              # app-wide singletons (database, repositories)
├── feed/                        # RSS/Atom parsing, feed fetching (OkHttp), URL and date handling
├── download/                    # resumable episode downloads (WorkManager)
├── net/                         # shared HTTP client: User-Agent, https-only redirects
├── playback/                    # Media3 playback service, phrase-by-phrase media buttons
├── settings/                    # app preferences
├── data/                        # Room database, episode store, podcast subscriptions, transcript files
├── lookup/                      # Gemini Nano explanations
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
    ├── ShadowcastViewModel.kt   # library, player, transcription, lookup
    ├── PodcastsViewModel.kt     # subscriptions and podcast pages
    ├── LibraryScreen.kt         # Podcasts and Recent tabs
    ├── PodcastScreens.kt        # subscriptions list, add dialog, podcast page
    ├── PlayerScreen.kt
    └── LookupSheet.kt
```
