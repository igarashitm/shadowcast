# Synthetic test podcast

`generate.py` builds a ~75-second two-person "podcast" with **known timings**, used to measure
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
base=https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US
for v in ljspeech/high/en_US-ljspeech-high libritts_r/medium/en_US-libritts_r-medium; do
  curl -LO "$base/$v.onnx" && curl -LO "$base/$v.onnx.json"
done
cd -

python3 scripts/test-podcast/generate.py          # add --mp3 to also get an MP3 for listening
```

This writes `app/src/test/resources/test-podcast/test-podcast.wav` (16 kHz mono, ~2.4 MB) and
`ground-truth.json`. Commit both. The voice models (`voices/`) are git-ignored.

To try a different guest voice, change `speaker_id` in `script.json` (LibriTTS-R has 900+ speakers).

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
- Host voice: piper `en_US-ljspeech-high`, trained on the [LJ Speech dataset](https://keithito.com/LJ-Speech-Dataset/) (public domain).
- Guest voice: piper `en_US-libritts_r-medium`, trained on [LibriTTS-R](https://www.openslr.org/141/) (CC BY 4.0).
  Attribution: Koizumi et al., "LibriTTS-R: A Restored Multi-Speaker Text-to-Speech Corpus", 2023.
- [Piper](https://github.com/OHF-Voice/piper1-gpl) itself is only used to generate the file; it is not part of the app.

Check each voice's `MODEL_CARD` on Hugging Face if you switch voices; some piper voices have
restrictive licenses.
