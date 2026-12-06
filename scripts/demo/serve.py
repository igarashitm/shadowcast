#!/usr/bin/env python3
"""Serves the synthetic test podcast as an ordinary podcast feed, for the demo recording (#75).

The emulator reaches the host at 10.0.2.2, so the app subscribes to
http://10.0.2.2:<port>/feed.xml (debug builds allow cleartext to that address only).
/feed-ondevice.xml is the same feed without the transcript link, so the app transcribes the
episode on the device (the README demo, with Parakeet from provision.sh --ondevice).

Served files, built from scripts/test-podcast's output:
  feed.xml         RSS with one episode and a <podcast:transcript>
  feed-ondevice.xml  the same without <podcast:transcript>
  episode.mp3      app/src/test/resources/test-podcast/test-podcast.mp3, encoded from the
                   committed WAV with ffmpeg when it's missing or older (it isn't committed)
  transcript.vtt   WebVTT built from ground-truth.json, one cue per sentence with voice tags
  artwork.png      generated here (no text, no fonts needed)

Range requests are supported so the player can seek. Standard library only, plus ffmpeg the first
time.
"""

import argparse
import email.utils
import http.server
import json
import os
import shutil
import struct
import subprocess
import sys
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FIXTURE = ROOT / "app/src/test/resources/test-podcast"
SPEAKERS = {"host": "Linda", "guest": "Sam"}
PUBLISHED = email.utils.format_datetime(email.utils.parsedate_to_datetime("Mon, 30 Nov 2026 09:00:00 +0000"))


def timestamp(ms: int) -> str:
    hours, rest = divmod(ms, 3_600_000)
    minutes, rest = divmod(rest, 60_000)
    seconds, millis = divmod(rest, 1000)
    return f"{hours:02d}:{minutes:02d}:{seconds:02d}.{millis:03d}"


def transcript(truth: dict) -> str:
    cues = ["WEBVTT", ""]
    for sentence in truth["sentences"]:
        cues.append(f"{timestamp(sentence['startMs'])} --> {timestamp(sentence['endMs'])}")
        cues.append(f"<v {SPEAKERS.get(sentence['speaker'], sentence['speaker'])}>{sentence['text']}")
        cues.append("")
    return "\n".join(cues)


def artwork(size: int = 600) -> bytes:
    """A square cover: a teal-to-indigo gradient with a row of sound-wave bars."""
    bars = [0.30, 0.55, 0.80, 0.45, 0.65, 0.35, 0.70, 0.50, 0.25]
    bar_width = size // (len(bars) * 2 + 1)
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            t = (x + y) / (2 * size)
            r, g, b = int(20 + 60 * t), int(150 - 90 * t), int(160 + 40 * t)
            slot, offset = divmod(x - bar_width, 2 * bar_width)
            if 0 <= slot < len(bars) and offset < bar_width and x >= bar_width:
                half = bars[slot] * size * 0.32
                if abs(y - size / 2) <= half:
                    r, g, b = 250, 248, 240
            row += bytes((r, g, b))
        rows.append(bytes(row))

    def chunk(kind: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    header = struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")


def feed(base: str, truth: dict, audio_bytes: int, transcript: bool = True, second: bool = False) -> str:
    """The test podcast's feed; [second] adds another episode (the same audio) for the Up Next flow."""
    seconds = truth["durationMs"] // 1000
    link = f'\n      <podcast:transcript url="{base}/transcript.vtt" type="text/vtt" language="en"/>' if transcript else ""
    more = f"""
    <item>
      <title>More idioms to try</title>
      <guid isPermaLink="false">shadowcast-demo-episode-2</guid>
      <pubDate>{PUBLISHED}</pubDate>
      <description>The same conversation again, as a second episode for Up Next.</description>
      <itunes:duration>{seconds}</itunes:duration>
      <enclosure url="{base}/episode.mp3?2" length="{audio_bytes}" type="audio/mpeg"/>{link}
    </item>""" if second else ""
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0">
  <channel>
    <title>Shadow Practice</title>
    <link>{base}/</link>
    <language>en-us</language>
    <description>Everyday English idioms, one sentence at a time. A synthetic demo podcast for Shadowcast.</description>
    <itunes:author>Shadowcast demo</itunes:author>
    <itunes:image href="{base}/artwork.png"/>
    <image><url>{base}/artwork.png</url><title>Shadow Practice</title><link>{base}/</link></image>
    <item>
      <title>Idioms you can use today</title>
      <guid isPermaLink="false">shadowcast-demo-episode-1</guid>
      <pubDate>{PUBLISHED}</pubDate>
      <description>Linda and Sam walk through a handful of common English idioms.</description>
      <itunes:duration>{seconds}</itunes:duration>
      <enclosure url="{base}/episode.mp3" length="{audio_bytes}" type="audio/mpeg"/>{link}
    </item>{more}
  </channel>
</rss>
"""


def episode_audio() -> bytes:
    """The fixture as MP3, encoded (again when the WAV is newer) like generate.py --mp3."""
    mp3 = FIXTURE / "test-podcast.mp3"
    wav = FIXTURE / "test-podcast.wav"
    if not mp3.exists() or mp3.stat().st_mtime < wav.stat().st_mtime:
        if not shutil.which("ffmpeg"):
            sys.exit(f"{mp3} is missing and ffmpeg isn't installed to make it")
        print(f"Encoding {mp3}", file=sys.stderr)
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(wav),
                        "-ar", "44100", "-b:a", "128k", str(mp3)], check=True)
    return mp3.read_bytes()


def build(base: str) -> dict[str, tuple[bytes, str]]:
    truth = json.loads((FIXTURE / "ground-truth.json").read_text())
    audio = episode_audio()
    return {
        "/feed.xml": (feed(base, truth, len(audio)).encode(), "application/rss+xml"),
        "/feed-ondevice.xml": (feed(base, truth, len(audio), transcript=False).encode(), "application/rss+xml"),
        "/feed-two.xml": (feed(base, truth, len(audio), second=True).encode(), "application/rss+xml"),
        "/episode.mp3": (audio, "audio/mpeg"),
        "/transcript.vtt": (transcript(truth).encode(), "text/vtt"),
        "/artwork.png": (artwork(), "image/png"),
    }


def handler(files: dict[str, tuple[bytes, str]]):
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_HEAD(self):
            self.respond(body=False)

        def do_GET(self):
            self.respond(body=True)

        def respond(self, body: bool):
            entry = files.get(self.path.split("?")[0])
            if entry is None:
                self.send_error(404)
                return
            data, kind = entry
            start, end = 0, len(data) - 1
            ranged = self.headers.get("Range", "").startswith("bytes=")
            if ranged:
                first, _, last = self.headers["Range"][6:].split(",")[0].partition("-")
                if first:
                    start, end = int(first), min(int(last), end) if last else end
                else:
                    start = max(0, len(data) - int(last))
                if start > end:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{len(data)}")
                    self.end_headers()
                    return
            self.send_response(206 if ranged else 200)
            self.send_header("Content-Type", kind)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            if ranged:
                self.send_header("Content-Range", f"bytes {start}-{end}/{len(data)}")
            self.end_headers()
            if body:
                self.wfile.write(data[start : end + 1])

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--port", type=int, default=int(os.environ.get("DEMO_PORT", "8000")))
    parser.add_argument("--base", help="the feed's base address (default: http://10.0.2.2:<port>)")
    args = parser.parse_args()
    base = args.base or f"http://10.0.2.2:{args.port}"
    server = http.server.ThreadingHTTPServer(("127.0.0.1", args.port), handler(build(base)))
    print(f"Serving {base}/feed.xml", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
