#!/usr/bin/env python3
"""Generate Shadowcast's synthetic test podcast with known timings.

Speech comes from piper TTS; music is generated procedurally (no samples, so no licensing questions).
Outputs, by default into app/src/test/resources/test-podcast/:
  test-podcast.wav    16 kHz mono 16-bit PCM, the format the transcription pipeline works in
  ground-truth.json   exact start/end of every sentence and music section

Usage: see scripts/test-podcast/README.md
"""

from __future__ import annotations

import argparse
import io
import json
import math
import shutil
import subprocess
import sys
import wave
from pathlib import Path

import numpy as np

SAMPLE_RATE = 16_000
ROOT = Path(__file__).resolve().parents[2]
DEFAULT_OUT = ROOT / "app/src/test/resources/test-podcast"
SILENCE_DBFS = -40.0  # below this a 10 ms frame counts as silence when trimming TTS output


# ---------------------------------------------------------------- speech

def load_voice(voices_dir: Path, name: str):
    from piper import PiperVoice  # imported lazily so --help works without piper installed

    model = voices_dir / f"{name}.onnx"
    if not model.exists():
        sys.exit(f"Voice model not found: {model}\nSee scripts/test-podcast/README.md for download steps.")
    return PiperVoice.load(str(model))


def synthesize(voice, text: str, speaker_id: int | None) -> tuple[np.ndarray, int]:
    """Returns mono float32 samples in [-1, 1] and their sample rate. Supports piper-tts 1.2 and 1.3+."""
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as wav:
        if hasattr(voice, "synthesize_wav"):  # piper-tts >= 1.3 (OHF-Voice/piper1-gpl)
            from piper import SynthesisConfig

            voice.synthesize_wav(text, wav, syn_config=SynthesisConfig(speaker_id=speaker_id))
        else:  # piper-tts 1.2 (rhasspy/piper)
            voice.synthesize(text, wav, speaker_id=speaker_id)
    buffer.seek(0)
    with wave.open(buffer, "rb") as wav:
        rate = wav.getframerate()
        pcm = np.frombuffer(wav.readframes(wav.getnframes()), dtype=np.int16)
    return pcm.astype(np.float32) / 32768.0, rate


def resample(samples: np.ndarray, rate: int) -> np.ndarray:
    if rate == SAMPLE_RATE:
        return samples
    duration = len(samples) / rate
    out_len = int(round(duration * SAMPLE_RATE))
    x_old = np.linspace(0.0, duration, num=len(samples), endpoint=False)
    x_new = np.linspace(0.0, duration, num=out_len, endpoint=False)
    return np.interp(x_new, x_old, samples).astype(np.float32)


def trim_silence(samples: np.ndarray) -> np.ndarray:
    """Strips the TTS's leading/trailing silence so sentence start/end times are exact."""
    frame = SAMPLE_RATE // 100
    n = len(samples) // frame
    if n == 0:
        return samples
    rms = np.sqrt(np.mean(samples[: n * frame].reshape(n, frame) ** 2, axis=1) + 1e-12)
    voiced = np.nonzero(20 * np.log10(rms) > SILENCE_DBFS)[0]
    if len(voiced) == 0:
        return samples
    return samples[voiced[0] * frame : (voiced[-1] + 1) * frame]


# ---------------------------------------------------------------- music

def midi(note: int) -> float:
    return 440.0 * 2 ** ((note - 69) / 12)


CHORDS = [[57, 60, 64], [53, 57, 60], [48, 52, 55], [55, 59, 62]]  # Am F C G
BPM = 100


def make_music(ms: int, seed: int) -> np.ndarray:
    """A simple loop: pad chords, plucked arpeggio, kick and hi-hat. Deterministic for a given seed."""
    rng = np.random.default_rng(seed)
    n = int(SAMPLE_RATE * ms / 1000)
    t = np.arange(n) / SAMPLE_RATE
    beat = 60.0 / BPM
    out = np.zeros(n, dtype=np.float64)

    for i in range(n // int(SAMPLE_RATE * beat * 4) + 1):  # one chord per bar
        chord = CHORDS[i % len(CHORDS)]
        start, end = int(i * 4 * beat * SAMPLE_RATE), min(n, int((i + 1) * 4 * beat * SAMPLE_RATE))
        if start >= n:
            break
        seg = t[start:end] - t[start]
        env = np.minimum(1.0, seg / 0.3) * np.minimum(1.0, (seg[-1] - seg + 1e-3) / 0.3)
        for note in chord:
            f = midi(note - 12)
            out[start:end] += 0.08 * env * (np.sin(2 * math.pi * f * seg) + 0.3 * np.sin(2 * math.pi * 2.01 * f * seg))
        for k in range(8):  # arpeggio, eighth notes
            a = start + int(k * beat / 2 * SAMPLE_RATE)
            if a >= end:
                break
            b = min(end, a + int(0.4 * SAMPLE_RATE))
            s = t[a:b] - t[a]
            f = midi(chord[k % 3] + 12)
            out[a:b] += 0.12 * np.exp(-s * 8) * np.sin(2 * math.pi * f * s)

    for k in range(int(ms / 1000 / beat) + 1):
        a = int(k * beat * SAMPLE_RATE)
        if a >= n:
            break
        b = min(n, a + int(0.25 * SAMPLE_RATE))
        s = t[a:b] - t[a]
        out[a:b] += 0.5 * np.exp(-s * 18) * np.sin(2 * math.pi * (50 + 80 * np.exp(-s * 30)) * s)  # kick
        h = a + int(beat / 2 * SAMPLE_RATE)
        if h < n:
            hb = min(n, h + int(0.05 * SAMPLE_RATE))
            noise = rng.standard_normal(hb - h)
            out[h:hb] += 0.08 * np.diff(noise, prepend=0) * np.exp(-np.arange(hb - h) / SAMPLE_RATE * 60)  # hat

    fade = int(0.2 * SAMPLE_RATE)
    out[:fade] *= np.linspace(0, 1, fade)
    out[-fade:] *= np.linspace(1, 0, fade)
    return (out / (np.max(np.abs(out)) + 1e-9) * 0.6).astype(np.float32)


# ---------------------------------------------------------------- assembly

def db(gain_db: float) -> float:
    return 10 ** (gain_db / 20)


def build(script: dict, voices_dir: Path) -> tuple[np.ndarray, dict]:
    voices = {}
    for speaker in script["speakers"].values():
        if speaker["voice"] not in voices:
            voices[speaker["voice"]] = load_voice(voices_dir, speaker["voice"])

    speech = []  # (offset samples, samples, bed?)
    music = []  # (offset samples, samples, kind)
    sentences = []
    beds = []
    cursor = 0

    for item in script["timeline"]:
        if "music" in item:
            samples = make_music(item["ms"], seed=len(music))
            music.append((cursor, samples, item["music"]))
            cursor += len(samples)
        elif "pause" in item:
            length = int(SAMPLE_RATE * item["pause"] / 1000)
            if item.get("bed"):
                beds.append((cursor, cursor + length))
            cursor += length
        else:
            speaker = script["speakers"][item["say"]]
            samples, rate = synthesize(voices[speaker["voice"]], item["text"], speaker.get("speaker_id"))
            samples = trim_silence(resample(samples, rate))
            speech.append((cursor, samples))
            if item.get("bed"):
                beds.append((cursor, cursor + len(samples)))
            sentences.append({
                "index": len(sentences),
                "speaker": item["say"],
                "text": item["text"],
                "startMs": round(cursor * 1000 / SAMPLE_RATE),
                "endMs": round((cursor + len(samples)) * 1000 / SAMPLE_RATE),
            })
            print(f"  {sentences[-1]['startMs']:>6} ms  {item['say']:<5} {item['text'][:60]}")
            cursor += len(samples)

    mix = np.zeros(cursor, dtype=np.float32)
    for offset, samples in speech:
        mix[offset : offset + len(samples)] += samples * db(-3)
    music_sections = []
    for offset, samples, kind in music:
        mix[offset : offset + len(samples)] += samples * db(-6)
        music_sections.append({"kind": kind, "startMs": round(offset * 1000 / SAMPLE_RATE),
                               "endMs": round((offset + len(samples)) * 1000 / SAMPLE_RATE)})
    if beds:
        # One continuous quiet bed under the marked sentences, as podcasts often do.
        start, end = beds[0][0], beds[-1][1]
        bed = make_music(round((end - start) * 1000 / SAMPLE_RATE), seed=99)
        mix[start : start + len(bed)] += bed[: end - start] * db(-20)
        music_sections.append({"kind": "bed", "startMs": round(start * 1000 / SAMPLE_RATE),
                               "endMs": round(end * 1000 / SAMPLE_RATE)})

    peak = float(np.max(np.abs(mix)))
    if peak > 0.98:
        mix *= 0.98 / peak
    truth = {
        "title": script["title"],
        "sampleRate": SAMPLE_RATE,
        "durationMs": round(cursor * 1000 / SAMPLE_RATE),
        "sentences": sentences,
        "music": sorted(music_sections, key=lambda m: m["startMs"]),
    }
    return mix, truth


def write_wav(path: Path, samples: np.ndarray) -> None:
    pcm = np.clip(samples * 32767, -32768, 32767).astype("<i2")
    with wave.open(str(path), "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(SAMPLE_RATE)
        wav.writeframes(pcm.tobytes())


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    here = Path(__file__).resolve().parent
    parser.add_argument("--script", type=Path, default=here / "script.json")
    parser.add_argument("--voices", type=Path, default=here / "voices", help="directory with *.onnx(.json) voices")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--mp3", action="store_true", help="also write test-podcast.mp3 (needs ffmpeg), not committed")
    args = parser.parse_args()

    script = json.loads(args.script.read_text())
    print(f"Synthesizing {sum('say' in i for i in script['timeline'])} sentences…")
    mix, truth = build(script, args.voices)

    args.out.mkdir(parents=True, exist_ok=True)
    wav_path = args.out / "test-podcast.wav"
    write_wav(wav_path, mix)
    (args.out / "ground-truth.json").write_text(json.dumps(truth, indent=2) + "\n")
    print(f"Wrote {wav_path} ({truth['durationMs'] / 1000:.1f} s, {wav_path.stat().st_size // 1024} KiB)")
    print(f"Wrote {args.out / 'ground-truth.json'}")

    if args.mp3:
        if not shutil.which("ffmpeg"):
            sys.exit("--mp3 needs ffmpeg")
        mp3 = args.out / "test-podcast.mp3"
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(wav_path), "-ar", "44100",
                        "-b:a", "128k", str(mp3)], check=True)
        print(f"Wrote {mp3} (for manual listening; don't commit)")


if __name__ == "__main__":
    main()
