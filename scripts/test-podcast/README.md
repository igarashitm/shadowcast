# Synthetic test podcast

`generate.py` builds a ~70-second two-person "podcast" with **known timings**, used to measure
transcription and word-timing accuracy:

- **CI:** `app/src/test/.../FixturePhraseTest` runs the phrase segmenter on it against the ground truth.
- **Device:** debug builds bundle it. *Debug → Open test podcast*, let it transcribe, then
  *Debug → Timing report* shows how far each sentence's first highlighted word is from its true start.

The script (`script.json`) covers the cases that matter: a music intro before the first word,
short and long pauses, two voices, speech over a quiet music bed, a music sting, a long sentence
(>15 s, forcing a cut mid-sentence), an outro, and idioms for testing lookup.

## Generate

Needs Python 3.9+. Run from the repository root:

```bash
python3 -m venv .venv-tts && . .venv-tts/bin/activate
pip install piper-tts numpy

mkdir -p scripts/test-podcast/voices && cd scripts/test-podcast/voices
base=https://huggingface.co/rhasspy/piper-voices/resolve/7d1912925c997866f80a3948d2122926c87a6058/en/en_US
for v in ljspeech/high/en_US-ljspeech-high norman/medium/en_US-norman-medium; do
  curl -LO "$base/$v.onnx" && curl -LO "$base/$v.onnx.json"
done
sha256sum -c - <<'SUMS'
5d4f08ba6a2a48c44592eed3ce56bf85e9de3dd4e20df90541ae68a8310c029a  en_US-ljspeech-high.onnx
b9739443232a80a59c7d18810dd856899bf16a7964725f5ab81ea49b1351cb71  en_US-norman-medium.onnx
SUMS
cd -

python3 scripts/test-podcast/generate.py          # add --mp3 to also get an MP3 for listening
```

This writes `app/src/test/resources/test-podcast/test-podcast.wav` (16 kHz mono, ~2.2 MB) and
`ground-truth.json`. Commit both. The voice models (`voices/`) are git-ignored.

To try a different voice, change `voice` in `script.json`, after checking its licence lineage (below).

## Ground truth format

```json
{
  "sampleRate": 16000,
  "durationMs": 75210,
  "sentences": [{ "index": 0, "speaker": "host", "text": "Welcome back…", "startMs": 6000, "endMs": 11420 }],
  "music": [{ "kind": "intro", "startMs": 0, "endMs": 6000 }]
}
```

Sentence times are measured on the synthesized audio after trimming the TTS's own leading and
trailing silence, so they mark where speech actually starts and ends.

## Licenses

- Script text and generated music: written for this project.
- Host voice (female): piper `en_US-ljspeech-high`. Its [model card](https://huggingface.co/rhasspy/piper-voices/blob/7d1912925c997866f80a3948d2122926c87a6058/en/en_US/ljspeech/high/MODEL_CARD)
  says "Trained from scratch" on the [LJ Speech dataset](https://keithito.com/LJ-Speech-Dataset/), LibriVox
  recordings in the public domain.
- Guest voice (male): piper `en_US-norman-medium`. Its [model card](https://huggingface.co/rhasspy/piper-voices/blob/7d1912925c997866f80a3948d2122926c87a6058/en/en_US/norman/medium/MODEL_CARD)
  says "US English male voice. Single Speaker. Trained from scratch on medium quality settings for 1200
  epochs … All recordings came from LibriVox.org", licence "public domain".
- Neither voice is fine-tuned from another, so no other dataset is in their lineage. The earlier guest
  voice (`en_US-libritts_r-medium`, until #54) was fine-tuned from `en_US-lessac-medium`, whose Blizzard
  2013 data is licensed for research only, so it was replaced; the old WAV stays in git history.
- [Piper](https://github.com/OHF-Voice/piper1-gpl) itself is only used to generate the file; it is not part of the app.

Check each voice's `MODEL_CARD` on Hugging Face if you switch voices: the dataset licence **and** the
training line. Many piper voices are "Finetuned from" another voice (often lessac, which is
research-only), and the base voice's data counts too.
