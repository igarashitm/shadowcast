# Demo recording and end-to-end flows

Records the README's screencast and stills (`docs/media/`) on an emulator, with the synthetic test
podcast (`scripts/test-podcast/`) served as an ordinary feed. The same Maestro flows run as
end-to-end tests. Nothing here is part of the app or its build.

```bash
scripts/demo/record.sh          # boots the emulator if needed, writes docs/media/
```

Re-record whenever the UI in the video changes, then check every frame before committing: only
the synthetic podcast, no debug menu, nothing personal.

## Pieces

| File | What it does |
|------|--------------|
| `emulator.sh` | Creates the `shadowcast-demo` AVD once and boots it headless (`--window` to watch). Sets the light theme and status-bar demo mode. |
| `serve.py` | Serves the test podcast at `http://10.0.2.2:8000/feed.xml`: the feed, its MP3, a WebVTT `podcast:transcript` built from `ground-truth.json`, and generated artwork. Debug builds allow cleartext to `10.0.2.2` only. |
| `flows/*.yaml` | Maestro tests, each from a clean app: `library`, `player`, `lookup`. |
| `flows/common/` | Steps the flows share: subscribe with the debug menu off, open the episode, download the dictionary. |
| `flows/demo/prepare.yaml` | Gets the app ready for recording (subscribed, dictionary downloaded), off camera. |
| `screenplay.py` | Plays the script with adb while `record.sh` records the screen. |
| `record.sh` | Runs all of the above, then converts the recording with ffmpeg. |

The script: library → podcast page → episode; turn on Pause to repeat; play from the first
sentence (the highlight follows the words, and playback pauses after the phrase); scroll and tap
a word to jump there; long-press and drag over "piece of cake" for the lookup sheet with the
dictionary card (dictpack's public English pack).

Maestro drives setup and tests, but not the recorded part: while a transcript plays its UI never
settles, and Maestro waits several seconds before each step, so a 30-second script took over
100 seconds. It also can't drag after a long press, which is how a phrase is selected.

To run the tests (after `emulator.sh`, installing a debug build, and starting `serve.py`):

```bash
maestro test scripts/demo/flows
```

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

The emulator has no on-device speech recognizer or Gemini Nano, so the video shows the
publisher's transcript and the dictionary, not on-device transcription or model explanations.

## Conversion

`record.sh` crops the status bar (the emulator draws it clipped), then makes an animated WebP at
12 fps and 480 px wide, lowering the quality until it's at most 4 MB. The stills are 540 px wide.
Override with `DEMO_SPEED` (`1.25` plays a quarter faster, for a shorter video), `DEMO_FPS`,
`DEMO_WIDTH`, `DEMO_QUALITY` and `DEMO_STILL_WIDTH`, or write elsewhere with `DEMO_OUT`.

## Credits

- Voices: piper `en_US-ljspeech-high` and `en_US-norman-medium`, both trained from scratch on
  public-domain LibriVox recordings (see `scripts/test-podcast/README.md`). Script and music were
  made for this project.
- Dictionary text in the lookup frames: [Wiktionary](https://en.wiktionary.org) contributors,
  CC BY-SA 4.0 and GFDL, through the [dictpack](https://github.com/igarashitm/dictpack) English pack.
