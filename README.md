# Shadowcast

Shadowcast is an Android podcast player for language learners. It turns any podcast into
listening and shadowing practice: open an episode, read along as the transcript highlights each
word as it's spoken, tap a word to jump there, repeat a phrase until you can say it, and look up
words and idioms in context. Transcription, lookups and translation run on the device, so there
are no episode limits, no API costs and no account. It's built for English and Japanese learners.

## Status

Shadowcast is **pre-1.0 and under active development**. It is built for its author's own
practice first, so features change quickly and breaking changes (settings, saved data, the sync
file) are to be expected until 1.0. Debug builds of every push to `main` are published on the
[`latest-debug` pre-release](https://github.com/igarashitm/shadowcast/releases/tag/latest-debug)
([shadowcast-debug.apk](https://github.com/igarashitm/shadowcast/releases/download/latest-debug/shadowcast-debug.apk));
they are signed with a stable debug key, so each one installs as an update over the previous one.
There is no store release yet.

Shadowcast is also a playground for **on-device AI**: how far local models (Gemini Nano,
Parakeet, small open LLMs such as Gemma and Qwen) can go for transcription and lookups. Because of
that, and because it serves its author's own practice first, the app is engineer-oriented for now:
engine choices, model downloads, a debug menu with benchmarks, and some rough edges. A polished,
beginner-friendly experience is possible, just not the focus yet.

Most of the code is written with AI coding agents (Claude Code) under the author's direction and
review; [AGENTS.md](AGENTS.md) is the brief they work from.

## Screenshots

<p align="center">
  <img src="docs/media/demo.webp" width="270" alt="Opening an episode: Parakeet transcribes it on the device, the highlight follows playback with Pause to repeat, a tap on a word jumps there, and long-pressing &quot;piece of cake&quot; opens its dictionary card">
</p>

<p align="center">
  <img src="docs/media/library.png" width="250" alt="A podcast page with its episode downloaded">
  <img src="docs/media/player.png" width="250" alt="The player transcribing on the device with Parakeet 110M, the spoken word highlighted">
  <img src="docs/media/lookup.png" width="250" alt="The lookup sheet for &quot;piece of cake&quot; with its dictionary card">
</p>

Recorded on an Android emulator with a synthetic podcast made for this project, transcribed on the
device by Parakeet TDT 110M; the transcript is the model's own output, slips included. How it's
recorded: [scripts/demo](scripts/demo/README.md). Credits: the voices are piper's
`en_US-ljspeech-high` and `en_US-norman-medium`, trained on public-domain LibriVox recordings; the
dictionary text is from [Wiktionary](https://en.wiktionary.org) contributors under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), through the
[dictpack](https://github.com/igarashitm/dictpack) English pack; Parakeet TDT 110M is NVIDIA's,
under CC BY 4.0.

## Features

**Podcasts**
- Search Apple Podcasts and fyyd together, filter by language, category and recent activity, or
  browse category charts; subscribe by feed address or import an OPML file from another app.
- Podcast and episode pages with show notes and chapters; background feed refresh and automatic
  downloads of the newest episodes (Wi-Fi only by default).
- Up Next queue with drag to reorder, Recent, a mini player, and played marks and positions that
  resume where you left off.

**Transcripts**
- On-device transcription in the background, phrase by phrase, so the transcript fills in ahead
  of where you're listening: for English, NVIDIA's Parakeet through sherpa-onnx once you download
  a model; until then, and for other languages, ML Kit GenAI Speech Recognition (with Gemini Nano
  where available).
- Publisher transcripts (`podcast:transcript`) are used when a feed has them; untimed ones are
  timed against the audio on the device, and ads inserted into the download are marked so you can
  skip them.
- Names from the show notes correct misrecognized names, in English and Japanese.
- Optional speaker labels, and an on-device translation under every phrase.

**Practice**
- Read-along highlighting that follows playback; tap any word to jump there.
- Exact seeking in downloaded MP3s, including variable-bitrate (VBR) ones: the app indexes every
  frame, so jumps land on the right word and the highlight stays in sync.
- Phrase-by-phrase navigation, a phrase loop, -3 s, and 0.75× / 0.85× / 1.0× speed.
- **Pause to repeat**: playback pauses after each phrase so you can say it back, also with the
  screen off and from the media notification.

**Lookups**
- Long-press a word and drag across an idiom or short clause, then lift your finger.
- The sheet shows the offline dictionary entry (English and Japanese Wiktionary, JMdict) and,
  in its own card, an explanation in context from Gemini Nano or, on devices without it, an
  optional on-device open model (beta). For English looked up in Japanese on such a device, that
  is LFM2.5 1.2B JP, which writes the explanation in Japanese itself (arm64 only).
- Answers are in your lookup language: Gemini Nano writes Japanese itself, and answers written in
  English are translated on the device.
- Pronunciation comes from the dictionary, the words as said in the episode, and a text-to-speech
  voice. Where the transcript's word times are estimated and a Parakeet model is downloaded, it
  recognizes that phrase again to find the words (English); otherwise about 4 s around the
  estimate plays.
- Look up words inside an answer; lookups stack with Back and a trail.

**Listening anywhere**
- Background playback with notification, lock screen and headset controls (previous/next move by
  phrase).
- Android Auto and Wear OS media controls (listen only).
- Sync between devices (experimental, off by default): subscriptions, played marks, positions,
  Recent and Up Next through one file in a storage app you choose. See [Privacy](#privacy-and-network-access).

Shadowcast needs Android 12 or newer. Gemini Nano features need a device whose AICore supports
them; everything else works without it.

## How transcription works

*Settings › Transcription › Engine* chooses what transcribes. For English, *Automatic* uses Parakeet when a model is downloaded, otherwise Gemini Nano's recognizer where the device has it, otherwise ML Kit Basic; without a model, the player offers one once. It recommends the smaller Parakeet model (110M, *Standard*) on every device: in our tests it was about as accurate as 0.6B (*High accuracy*), with a much smaller download, less memory and more speed, while 0.6B is better with names and numbers (`asr/ModelAdvisor`). Choosing *Parakeet* does the same until a model is downloaded. Other languages use ML Kit, with Gemini Nano where it supports them (`asr/EngineChoice`). In a 20-minute benchmark on a Pixel 11 Pro XL, Parakeet and Gemini Nano agreed on 94-96% of the words, Parakeet was three times faster or more, and it measures word times instead of estimating them ([#92](https://github.com/igarashitm/shadowcast/issues/92)).

Parakeet gives every recognized token its time in the audio, so its word times are measured: the audio is cut into phrases as below (steps 1 and 2), each phrase is recognized by the loaded model (`asr/ParakeetPhrases`), and the tokens become words with their times (`asr/TokenWords`, which also joins domain names the smaller model splits, "fly. IO" → "fly.io"). The estimate in step 4 is used only for a phrase that comes back without timestamps, and the debug log says so. The model stays loaded while transcribing and is released after a few idle minutes or when the app leaves the screen. If recognition stays slower than the audio, the player offers the smaller model; if the app stops twice while the 0.6B model is loaded (usually out of memory), it switches to 110M and says why.

ML Kit only gives per-word timestamps in streaming mode, which has to be fed at real-time speed (a 1-hour episode would take an hour). Shadowcast uses the fast one-shot mode instead:

1. Decode the file to 16 kHz mono PCM (`audio/AudioDecoder`).
2. Cut it into phrases at pauses with an energy-based voice detector (`audio/PhraseSegmenter`). Each phrase's start time is measured from the audio, so it is exact.
3. Recognize each phrase in one-shot mode (`transcript/MlKitTranscriber`).
4. Estimate word start times within the phrase by word length (`transcript/WordTimingEstimator`). Errors stay within the phrase: usually a few hundred ms, but more when the phrase also has music or a long pause.
5. Catch music the voice detector counts as speech (an intro, a jingle, an intermission bed). Words never get more time than a slow speaker would need, so a few words in a long stretch are placed at its start instead of being spread over the music. ML Kit Basic also sends partial results while it works through a phrase, which show roughly when each word was heard: a word that shows up well after where the length-based estimate puts it (corrected for the learned latency, `transcript/OnsetCalibrator`) starts there instead, unless that leaves too little time to say the rest, and the highlight waits through the music. Gemini Nano sends only finished text, whose arrival says nothing about when it was spoken, so its word times come from word length alone and can run ahead through music at the start or in the middle of a phrase.

Names are the most common recognition errors, and ML Kit takes no vocabulary hints, so recognized phrases are checked afterwards against the names written in the podcast's title, author, episode title and show notes: a run of words that sounds and is spelled like one of them is replaced ("Baldone Hardware" becomes "Baldwin Hardware"; `transcript/NameCorrector`), and the debug log lists each change. Japanese names are matched by reading instead of spelling (`transcript/JapaneseNameCorrector`): proper nouns from the same metadata, read with Kuromoji, replace a run of nouns that reads the same (宮側 or ミヤガワ becomes 宮川), or kana right before an honorific (みやがわさん); voicing differences (がわ, かわ) count as the same reading. An untimed Japanese publisher transcript corrects homophones one character for one between character anchors (`transcript/JapaneseTranscriptCorrector`).

When ML Kit reports "no speech" for a phrase, Shadowcast keeps any partial text it had already produced, then retries with silence padding, then as two halves; anything still unrecognized shows as a "no speech recognized" row. When ML Kit rejects a phrase's audio (INVALID_REQUEST), it is tried again with a new recognizer and once with other audio around it, then left as such a row; transcription goes on as long as ML Kit answers later phrases, and *Re-transcribe on device* tries the rows again. When a long phrase comes back with far fewer words than its speech could hold (the recognizer sometimes keeps only the last sentence), it is recognized again in halves, down to quarters, and the halves are used if they recover more words.

## Privacy and network access

Listening practice should not mean being tracked, so everything about *you* stays on the device:
transcription, word lookups, your library, playback history and subscriptions. There is no
account, no analytics, no crash reporting, no ads and no Shadowcast server.

**Sync between devices (experimental, off by default, [#70](https://github.com/igarashitm/shadowcast/issues/70)).**
If you choose a sync file in *Settings › Sync*, Shadowcast copies part of your library into that
one file: the feed addresses you subscribe to (and ones you unsubscribed from) with each podcast's
episode order, automatic downloads and language; for every episode you played, started or opened, the
feed's episode identifier (GUID or audio address), whether it is played, its position and when it
was last opened (for Recent), or that it was removed from Recent; the Up Next order; and, per device, its model name, a random device id, a write counter and when it last
wrote. Opened local files, downloads, transcripts, lookups and app settings stay on the device.
The app reads and writes only that file, through Android's document picker, and makes no network
request for sync: the storage app you picked it in (usually Google Drive) moves the file between
devices, and the file is visible there like any other. It syncs when playback pauses or an episode
ends, when the app or the player opens, every 6 hours in the background, and, while the app is
open, every minute if the storage app says the file changed. Stop syncing in Settings to forget it; the
file stays where it is until you delete it. Whether sync keeps this design or moves to Drive's hidden
app data folder depends on a hand-off test that is still to be done.

**Debug log.** The app's own diagnostic log (Settings › Debug), which can name episodes and podcasts,
is saved in the app's private storage so a problem report survives the app being closed: at most
512 KB, the oldest part replaced as it grows. It stays on the device, isn't included in backups,
and leaves only if you copy or share it yourself. *Clear* in the Debug screen deletes it.

Playing podcasts does need the network, though. These are the only connections the app makes;
each is a direct request to the podcast publisher's or directory's own servers:

| What | Where it goes | What is sent | Status |
|---|---|---|---|
| Feed refresh ([#11](https://github.com/igarashitm/shadowcast/issues/11), [#12](https://github.com/igarashitm/shadowcast/issues/12)) | The feed URL you subscribed to or previewed | A plain HTTP GET for the feed, with its ETag / Last-Modified when refreshing | In use: previewing a search result in *Add podcast* (fetched and parsed, not saved; subscribing right after reuses it), subscribing, pull-to-refresh, background refresh (every 6 hours by default) |
| Episode download ([#13](https://github.com/igarashitm/shadowcast/issues/13)) | The audio URL in the feed (often a hosting or analytics redirect chosen by the publisher) | A plain HTTP GET for the file (a Range request when resuming) | In use: manual and automatic downloads (Wi-Fi only by default) |
| Publisher transcript ([#21](https://github.com/igarashitm/shadowcast/issues/21)) | The `podcast:transcript` URL in the feed | A plain HTTP GET for the file | In use: the first time an episode whose feed links a timed (WebVTT, SRT or JSON) transcript is opened |
| Chapters ([#26](https://github.com/igarashitm/shadowcast/issues/26)) | The `podcast:chapters` URL in the feed | A plain HTTP GET for the JSON file | In use: when an episode page whose feed lists chapters is opened |
| Artwork ([#20](https://github.com/igarashitm/shadowcast/issues/20)) | The image URLs in the feed | A plain HTTP GET for the image (cached on disk) | In use |
| Translation models ([#32](https://github.com/igarashitm/shadowcast/issues/32), [#33](https://github.com/igarashitm/shadowcast/issues/33)) | Google's ML Kit model servers, through ML Kit Translation | A download request for the language's model (about 30 MB); the text you translate never leaves the device | In use: the first lookup or translation that needs translating into a language other than English (a model that answers in that language itself needs none) |
| Speaker model ([#36](https://github.com/igarashitm/shadowcast/issues/36)) | The [sherpa-onnx release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/speaker-recongition-models) on GitHub | A plain HTTP GET for the model file (about 27 MB), checked against a pinned SHA-256 | In use: once, when speaker labels are turned on with the default model. A model file you pick yourself is copied from your device and never sent anywhere |
| Speech recognition models ([#40](https://github.com/igarashitm/shadowcast/issues/40)) | Hugging Face (`huggingface.co`, sherpa-onnx conversions; its file CDN on redirect) | A plain HTTP GET for each model file, pinned to a repository commit and checked against its SHA-256; the audio is never sent | In use: once, when you choose a Parakeet model for on-device transcription (Settings or the first-use prompt); debug builds also download the benchmark's Japanese candidates from [#60](https://github.com/igarashitm/shadowcast/issues/60) (ReazonSpeech, Parakeet-ja) |
| FLEURS ja test set ([#60](https://github.com/igarashitm/shadowcast/issues/60)) | Hugging Face (`huggingface.co`, `google/fleurs`, CC BY 4.0; its file CDN on redirect) | A plain HTTP GET for the transcript list and the test audio archive (449 MB), pinned to a dataset revision and checked against their SHA-256 | Debug builds only, when the ASR benchmark runs on FLEURS; the archive is deleted after the clips are extracted |
| Small language models ([#43](https://github.com/igarashitm/shadowcast/issues/43)) | Hugging Face (`huggingface.co`, `litert-community` LiteRT-LM conversions of Apache-2.0 models; for Japanese lookups LFM2.5 1.2B JP, LFM Open License v1.0, from its author `LiquidAI` ([#93](https://github.com/igarashitm/shadowcast/issues/93)); for the debug translation benchmark CAT-Translate 0.8B, MIT, from `mmnga-o` and `cyberagent`; its file CDN on redirect) | A plain HTTP GET for each model file, pinned to a repository commit and checked against its SHA-256; prompts and answers never leave the device | Only when you turn on *Settings › Lookups › An on-device model (beta)* (off by default) and download a model from the lookup card or Settings; debug builds also download the benchmarks' models on the Debug screen |
| Dictionary packs ([#50](https://github.com/igarashitm/shadowcast/issues/50)) | GitHub (`github.com/igarashitm/dictpack` release assets; its file CDN on redirect) | A plain HTTP GET for the pack file, pinned to a release and checked against its SHA-256; lookups never leave the device | Once per pack, when you download it in Settings › Dictionaries |
| Dictionary updates ([#50](https://github.com/igarashitm/shadowcast/issues/50)) | GitHub API (`api.github.com/repos/igarashitm/dictpack/releases/latest`), then the release's `manifest.json` and its signature | Asks for the newest dictpack release; a signed manifest (ECDSA P-256) says which pack files changed, and only installed packs that changed are downloaded and checked | About once a month on Wi-Fi when *Update dictionaries automatically* is on (default), or *Check now*; a first download also asks for the newest release |
| Car artwork ([#48](https://github.com/igarashitm/shadowcast/issues/48)) | The podcast's or episode's artwork URL (https only) | A plain HTTP GET for the image, cached on the device, so Android Auto (which reads only local images) can show it | When Android Auto browses the library |
| Podcast search ([#24](https://github.com/igarashitm/shadowcast/issues/24)) | [Apple Podcasts Search API](https://performance-partners.apple.com/search-api) (`itunes.apple.com`) | Only the text you type in the search box (no country, language or device details), with a half-typed last word completed on the device from its English word list ("softw" is sent as "software") | In use: when you search in *Add podcast*, which searches as you type (half a second after typing stops), unless turned off in *Settings › Podcast search* |
| Podcast search, fyyd ([#71](https://github.com/igarashitm/shadowcast/issues/71)) | [fyyd](https://fyyd.de/dev/) (`api.fyyd.de`) | Only the text you type in the search box | In use: searched together with Apple in *Add podcast*, unless turned off in *Settings › Podcast search* |
| Category charts ([#53](https://github.com/igarashitm/shadowcast/issues/53)) | Apple Podcasts top charts and lookup (`itunes.apple.com`) | The two-letter chart country (from the study language, or *Settings › Podcast search › Charts region*; never the device's locale or location) and the category's genre id, then the chart's show ids in one lookup | Only when you pick a category in *Add podcast* with nothing typed |

Episode audio is requested from the enclosure URL exactly as the feed publishes it, following any
redirects. Every request uses HTTPS: `http://` addresses in feeds and redirects are upgraded, since
Android blocks unencrypted connections and Shadowcast keeps it that way. Publishers often route downloads through an analytics or hosting service to count
listeners, which is how many shows get paid, so Shadowcast deliberately doesn't bypass it.

Requests carry no identifier, cookie or account information. As with any podcast app, the
servers you fetch from see your IP address and the app's User-Agent. Search terms go to the
podcast directories turned on in *Settings › Podcast search* (Apple Podcasts and fyyd) only when
you search.

On-device AI models (Gemini Nano, the speech recognition model) are downloaded and updated by
Android's AICore and Google Play services, not by Shadowcast. Translation models are the exception:
ML Kit Translation downloads them on Shadowcast's request, once per language, and then translates
offline. The language guess behind the search filters uses ML Kit Language Identification's
bundled model, which ships inside the app and makes no network request.

Adding any other network connection requires updating this section first (see [AGENTS.md](AGENTS.md)).

## Building

You need JDK 17 and the Android SDK (Android Studio installs both).

```bash
./gradlew :app:assembleDebug   # debug APK in app/build/outputs/apk/debug/
./gradlew verify               # formatting, Android Lint and unit tests, as CI runs them
```

[AGENTS.md](AGENTS.md) has the development rules (architecture, code style, tests, commits) and
[CONTRIBUTING.md](CONTRIBUTING.md) how to get involved; pull requests need the
[Contributor License Agreement](CLA.md), signed once with a comment on the first one.

The build downloads the [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) Android library
(Apache-2.0) from its GitHub release once and checks its SHA-256, since it isn't published to a
Maven repository.

Builds for arm64 also contain [llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT), for the
explanations in Japanese lookups. The build downloads its source the same way and compiles it with
the Android SDK's NDK and CMake, in the versions `app/build.gradle.kts` names. Without them a debug
build leaves llama.cpp out and says so, and a release build fails.

## Measuring accuracy

`scripts/test-podcast/` generates a synthetic two-person podcast (piper TTS plus procedurally
generated music) with known sentence timings. CI checks the phrase segmenter against it, and in
debug builds *Debug → Open test podcast* followed by *Timing report* measures, per sentence, how
far the first highlighted word is from where speech really starts.

## Licence

Shadowcast is free software, licensed under the GNU General Public License version 3 only
(SPDX: `GPL-3.0-only`); see [LICENSE](LICENSE). An additional permission under section 7 allows
combining it with Google Play services and ML Kit libraries; see
[LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md).

Models and dictionaries are downloaded on first use and never bundled; each keeps its own licence,
and the app credits them in *Settings › About › Model credits*. Models under non-commercial or
research-only terms aren't used, as they conflict with the GPL. [THIRD_PARTY.md](THIRD_PARTY.md)
lists the libraries, models and data with their licences.

Third-party models, downloaded on first use and never bundled (credits in *Settings › About › Model credits*): the default speaker model is WeSpeaker ResNet34-LM, trained on VoxCeleb (CC BY 4.0), as converted by sherpa-onnx; the speech models are NVIDIA's Parakeet TDT 0.6B v2 and Parakeet TDT 110M (CC BY 4.0), as int8 ONNX conversions by sherpa-onnx.

Bundled data: `app/src/main/assets/common-words.txt`, the common English words that keep name correction away from ordinary words, comes from [SCOWL](http://wordlist.aspell.net/) 2020.12.07 (sizes 10 to 35, English and American) by Kevin Atkinson, under its permissive licence, whose notice ships beside it as `common-words-LICENSE.txt`. Japanese words are found with [Kuromoji](https://github.com/atilika/kuromoji) (Apache-2.0) and its bundled mecab-ipadic dictionary (NAIST; its licence asks that the no-warranty notice travel with it, so it ships as `kuromoji-ipadic-NOTICE.md` in the app's assets). Offline dictionaries (downloaded, not bundled): English and Japanese from Wiktionary (CC BY-SA 4.0 and GFDL, by its contributors, via wiktextract); Japanese → English from JMdict, which this app uses in conformance with the licence of the Electronic Dictionary Research and Development Group (CC BY-SA 4.0); and English → Japanese from Japanese Wiktionary's English entries and English Wiktionary's Japanese translations (CC BY-SA 4.0 and GFDL) with JMdict's glosses reversed (EDRDG, CC BY-SA 4.0); credits in *Settings › About › Model credits*.

## Trademark

The name "Shadowcast" and the app icon are not covered by the code licence. If you distribute a
modified version publicly, give it another name and icon.
