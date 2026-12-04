#!/usr/bin/env python3
"""Plays the README screencast's script on the emulator with adb, saving the stills into OUT_DIR.

    screenplay.py OUT_DIR

Starts on the library after flows/demo/prepare.yaml. record.sh records the screen around it, then
shortens the stretches where nothing moves (reading the UI, the Pause to repeat hold).

This uses adb rather than Maestro: while a transcript plays, its UI never settles, and Maestro waits
several seconds before each step, which made a 30-second script take over 100 seconds. Here, taps
go to positions read from the UI while it's still, and Maestro keeps the setup and the test flows.
"""

import os
import re
import subprocess
import sys
import time

ADB = [os.path.join(os.environ.get("ANDROID_HOME", os.path.expanduser("~/Android/Sdk")), "platform-tools", "adb")]
NODE = re.compile(r"<node [^>]*>")


def adb(*args: str, **kwargs) -> subprocess.CompletedProcess:
    return subprocess.run(ADB + list(args), check=True, capture_output=True, **kwargs)


def screen() -> list[tuple[str, int, int]]:
    """
    The labelled nodes on screen (text or content description) with their centres, in reading
    order: by top edge, since words on one line differ in height (descenders, commas).
    """
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
    xml = adb("shell", "cat", "/sdcard/window.xml", text=True).stdout
    nodes = []
    for match in NODE.finditer(xml):
        node = match.group(0)
        label = re.search(r' text="([^"]*)"', node)[1] or re.search(r' content-desc="([^"]*)"', node)[1]
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if label:
            nodes.append((y1, x1, (label, (x1 + x2) // 2, (y1 + y2) // 2)))
    return [node for _, _, node in sorted(nodes)]


def find(nodes, label: str, after=None) -> tuple[str, int, int]:
    start = nodes.index(after) if after else 0
    found = next((n for n in nodes[start:] if n[0] == label), None)
    if found is None:
        sys.exit(f'"{label}" is not on screen')
    return found


def wait_for(label: str, seconds: float) -> tuple[list[tuple[str, int, int]], tuple[str, int, int]]:
    """
    The screen once [label] is on it, and its node: a slower machine (CI's emulator) opens screens
    and menus, and transcribes on the device, later than the script's pauses assume.
    """
    nodes = wait_until(lambda text: text == label, seconds)
    return nodes, find(nodes, label)


def wait_until(test, seconds: float) -> list[tuple[str, int, int]]:
    """The screen once a node's label passes [test], or after [seconds] without one."""
    deadline = time.monotonic() + seconds
    nodes = screen()
    while not any(test(n[0]) for n in nodes) and time.monotonic() < deadline:
        time.sleep(0.5)
        nodes = screen()
    return nodes


def tap(node) -> None:
    adb("shell", "input", "tap", str(node[1]), str(node[2]))


def still(out: str, name: str) -> None:
    with open(os.path.join(out, f"{name}.png"), "wb") as file:
        file.write(adb("exec-out", "screencap", "-p").stdout)


def select(first, last) -> None:
    """Long-press [first] and drag to [last], the gesture that selects a phrase to look up."""
    event = lambda kind, x, y: adb("shell", "input", "motionevent", kind, str(x), str(y))
    event("DOWN", first[1], first[2])
    time.sleep(0.9)
    steps = 8
    for i in range(1, steps + 1):
        event("MOVE", first[1] + (last[1] - first[1]) * i // steps, first[2] + (last[2] - first[2]) * i // steps)
    event("UP", last[1], last[2])


def main(out: str) -> None:
    time.sleep(1)
    tap(wait_for("Shadow Practice", 30)[1])
    time.sleep(1.5)
    still(out, "library")
    time.sleep(0.5)
    tap(wait_for("Idioms you can use today", 30)[1])

    # The player opens while Parakeet transcribes the episode; wait for its first phrase.
    player, _ = wait_for("Welcome", 60)
    play_button = find(player, "Play")
    tap(find(player, "⋮"))
    time.sleep(0.8)
    tap(wait_for("Pause to repeat", 30)[1])
    time.sleep(0.8)

    # The first phrase plays, Pause to repeat holds after it (record.sh shortens the hold), and
    # the next phrase starts.
    tap(find(player, "Welcome"))
    time.sleep(1.2)
    still(out, "player")
    time.sleep(7)
    tap(play_button)
    time.sleep(0.6)

    width, height = map(int, re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size", text=True).stdout).groups())
    adb("shell", "input", "swipe", str(width // 2), str(height * 6 // 10), str(width // 2), str(height * 3 // 10), "400")
    time.sleep(1)
    tap(wait_for("piece", 120)[1])
    time.sleep(4)
    tap(play_button)
    time.sleep(0.6)

    words = screen()
    piece = find(words, "piece")
    select(piece, find(words, "cake,", after=piece))
    # The transcript's words are separate nodes, so only the lookup sheet has the whole phrase.
    if not any("piece of cake" in n[0] for n in wait_until(lambda text: "piece of cake" in text, 30)):
        sys.exit("The lookup sheet didn't open")
    time.sleep(3)
    still(out, "lookup")
    time.sleep(2)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
