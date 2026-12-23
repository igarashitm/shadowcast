#!/usr/bin/env python3
"""Converts ElanMT-BT (Mitsua, CC BY-SA 4.0) to ONNX for Shadowcast's Debug translation benchmark (#88).

For each direction it downloads the model at a pinned revision, exports Optimum's encoder and
merged decoder (with the cache branch), quantizes both to int8 weights, and writes a folder with
exactly the files the benchmark's "Load model from file..." picker expects:

    encoder_model.onnx  decoder_model_merged.onnx  source.spm  target.spm  vocab.json  config.json

Nothing here is committed or uploaded: copy the folders to the phone and load them there.
"""

import argparse
import shutil
import sys
from pathlib import Path

MODELS = {
    "en-ja": ("Mitsua/elan-mt-bt-en-ja", "02c48e7031386cd2d41974b0ff1aaf52f010c5fa"),
    "ja-en": ("Mitsua/elan-mt-bt-ja-en", "539f80eb05306e27a166b45e4264c7fa2eb4de97"),
}
TOKENIZER_FILES = ["source.spm", "target.spm", "vocab.json", "config.json"]
ONNX_FILES = ["encoder_model.onnx", "decoder_model_merged.onnx"]


def convert(direction: str, out: Path, int8: bool) -> None:
    from huggingface_hub import snapshot_download
    from optimum.exporters.onnx import main_export

    repo, revision = MODELS[direction]
    source = Path(snapshot_download(repo, revision=revision))
    export = out / f"elan-mt-bt-{direction}-export"
    main_export(str(source), output=str(export), task="text2text-generation-with-past")

    target = out / f"elan-mt-bt-{direction}"
    target.mkdir(parents=True, exist_ok=True)
    for name in ONNX_FILES:
        if int8:
            try:
                quantize(export / name, target / name)
                continue
            except Exception as e:
                print(f"Couldn't quantize {name} ({e}); keeping float weights", file=sys.stderr)
        shutil.copy(export / name, target / name)
    for name in TOKENIZER_FILES:
        shutil.copy(source / name, target / name)
    (target / "ATTRIBUTION.txt").write_text(
        f"{repo} at revision {revision}, by Mitsua, licensed CC BY-SA 4.0.\n"
        f"Converted to ONNX{' with int8 weights' if int8 else ''} by Shadowcast's scripts/translation-models.\n"
        "https://huggingface.co/" + repo + "\n",
        encoding="utf-8",
    )
    shutil.rmtree(export)
    sizes = ", ".join(f"{p.name} {p.stat().st_size / 1e6:.0f} MB" for p in sorted(target.iterdir()))
    print(f"{target}: {sizes}")


def quantize(source: Path, target: Path) -> None:
    """Quantizes the weights to int8, and raises if most of them stayed float.

    The merged decoder keeps its layers in the two branches of an `If` node, which ONNX Runtime
    skips without a word unless EnableSubgraph is set.
    """
    from onnxruntime.quantization import QuantType, quantize_dynamic

    quantize_dynamic(
        str(source), str(target), weight_type=QuantType.QInt8, extra_options={"EnableSubgraph": True}
    )
    ratio = target.stat().st_size / source.stat().st_size
    if ratio > 0.5:
        raise RuntimeError(f"the result is still {ratio:.0%} of the float size")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=Path, default=Path("elan-mt-onnx"), help="output folder")
    parser.add_argument("--direction", choices=[*MODELS, "both"], default="both")
    parser.add_argument("--fp32", action="store_true", help="keep float weights (larger, for comparison)")
    args = parser.parse_args()
    for direction in MODELS if args.direction == "both" else [args.direction]:
        convert(direction, args.out, int8=not args.fp32)
    return 0


if __name__ == "__main__":
    sys.exit(main())
