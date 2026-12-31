# Demo recording and end-to-end flows

Records the README's screencast and stills (`docs/media/`) on an emulator, with the synthetic test
podcast (`scripts/test-podcast/`) served as an ordinary feed and transcribed on the device by
Parakeet TDT 110M. The same Maestro flows run as end-to-end tests, with the publisher's transcript
and with on-device transcription. Nothing here is part of the app or its build.

```bash
scripts/demo/record.sh          # boots the emulator if needed, writes docs/media/
scripts/demo/test.sh            # the flows on both feed variants (emulator and debug build ready)
```

Re-record whenever the UI in the video changes, then check every frame before committing: only
the synthetic podcast, no debug menu, nothing personal.

## Pieces

| File | What it does |
|------|--------------|
| `emulator.sh` | Creates the `shadowcast-demo` AVD once and boots it headless (`--window` to watch). Sets the light theme and status-bar demo mode. |
| `serve.py` | Serves the test podcast at `http://10.0.2.2:8000/feed.xml`: the feed, its MP3, a WebVTT `podcast:transcript` built from `ground-truth.json`, and generated artwork. `/feed-ondevice.xml` is the same feed without the transcript link. Debug builds allow cleartext to `10.0.2.2` only. |
| `models.py` | Downloads a speech model's files into `~/.cache/shadowcast-demo/models`, checked against the app's own catalogue (`AsrModel.kt`: repository, revision, sizes, SHA-256). `models.py key` prints a cache key for CI. |
| `provision.sh` | Resets the app, with downloads allowed on mobile data (an emulator can come up without Wi-Fi). With `--ondevice`, also copies Parakeet TDT 110M into it (`run-as`, so the in-app download is skipped) and sets the engine to Parakeet; the setting keys are read from the app's source. `--no-ahead` turns off transcribing ahead. |
| `flows/*.yaml` | Maestro tests: `library`, `player`, `lookup`, `pause-to-repeat`, `up-next`, `dictionary-offer` (the last three on the publisher variant only). `VARIANT=ondevice` switches the checks that depend on the transcript's source. |
| `flows/common/` | Steps the flows share: subscribe, open the episode, download the dictionary. |
| `flows/demo/prepare.yaml` | Gets the app ready for recording (subscribed, dictionary downloaded in Settings), off camera. |
| `test.sh` | Runs each flow on each feed variant, from an app reset by `provision.sh`. |
| `screenplay.py` | Plays the script with adb while `record.sh` records the screen. |
| `record.sh` | Runs all of the above, then converts the recording with ffmpeg. |

The script: library → podcast page → episode, which Parakeet transcribes as the player opens; turn
on Pause to repeat; play from the first sentence (the highlight follows the words, and playback
pauses after the phrase); scroll and tap a word to jump there; long-press and drag over "piece of
cake" for the lookup sheet with the dictionary card (dictpack's public English pack).

The flows launch the app without Maestro's `clearState`, which would also delete the provisioned
model; `provision.sh` resets the app before each one instead.

Maestro drives setup and tests, but not the recorded part: while a transcript plays its UI never
settles, and Maestro waits several seconds before each step, so a 30-second script took over
100 seconds. It also can't drag after a long press, which is how a phrase is selected.

To run the tests (after `emulator.sh` and installing a debug build):

```bash
scripts/demo/test.sh                      # both variants, every flow
scripts/demo/test.sh ondevice -- player   # one variant, one flow
```

CI runs the same script on every push to `main` (the `e2e` job in `.github/workflows/build.yml`)
and uploads the Maestro and logcat logs when a flow fails. The job is required: when it fails, the
build fails and the `latest-debug` APK isn't updated. If the emulator was at fault, use *Re-run all
jobs* (the APK is deleted after each run, so *Re-run failed jobs* can't work). A newer push cancels
or skips the flows of the commit before it, and only the newer commit is published.

To re-record the README media on CI instead, run the Build workflow by hand with **record** checked
(`gh workflow run build.yml -f record=true`). The same job then runs `record.sh` with the APK it
built and uploads `demo.webp` and the stills as the `demo-media` artifact (kept 3 days) for review.
CI never commits them; copy them into `docs/media/` yourself if they're better.

## Pinned versions

| Tool | Version |
|------|---------|
| System image | `system-images;android-35;google_apis;x86_64`, revision 9 |
| Device profile | `pixel_5` (1080 × 2340), 4 GB RAM, 4 cores |
| Emulator | 37.3.10, `-gpu swangle_indirect -no-audio` |
| Maestro | 2.13.0 (`record.sh` warns on another version) |
| ffmpeg | 8.1.3 with `libwebp_anim` |

Headless on Linux with KVM, other combinations failed: the API 37 Play Store image never finished
booting, and `-gpu swiftshader_indirect` crashed the emulator on both images. Playback works with
`-no-audio`.

The emulator has no ML Kit speech recognizer or Gemini Nano, so transcription runs on Parakeet
(TDT 110M; 0.6B needs about 1 GB, too much for this AVD), and lookups show the dictionary, not
model explanations.

## Conversion

`record.sh` crops the status bar (the emulator draws it clipped) and the navigation bar (its
gesture handle would sit over the lookup sheet's text like a strikethrough), then makes an animated
WebP at 12 fps and 480 px wide, at normal speed, lowering the quality until it's at most 4 MB. The
stills are 540 px wide.

Stretches where nothing moves (reading the UI between steps, the Pause to repeat hold) are cut to
1.5 s each: ffmpeg's `mpdecimate` finds them in the cropped picture. While recording, the status
bar's demo clock ticks, cropped off, because the emulator's `screenrecord` otherwise captures a
frame only when something redraws and missed the lookup sheet's animation.

Override with `DEMO_KEEP` (seconds kept of a still stretch), `DEMO_TAIL` (seconds the last frame
is held), `DEMO_FPS`, `DEMO_WIDTH`, `DEMO_QUALITY` and `DEMO_STILL_WIDTH`, write elsewhere with
`DEMO_OUT`, or keep the raw recording with `DEMO_RAW=path.mp4`.

## Credits

- Voices: piper `en_US-ljspeech-high` and `en_US-norman-medium`, both trained from scratch on
  public-domain LibriVox recordings (see `scripts/test-podcast/README.md`). Script and music were
  made for this project.
- Transcript: the output of NVIDIA's Parakeet TDT 110M (CC BY 4.0), as converted by sherpa-onnx.
- Dictionary text in the lookup frames: [Wiktionary](https://en.wiktionary.org) contributors,
  CC BY-SA 4.0 and GFDL, through the [dictpack](https://github.com/igarashitm/dictpack) English pack.
