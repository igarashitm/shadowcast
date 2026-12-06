# Translation models for the Debug benchmark (#88)

The Debug screen's **Translation benchmark…** compares ML Kit with two on-device models:

- **M2M100 418M** (Meta, MIT) downloads itself from
  [Xenova/m2m100_418M](https://huggingface.co/Xenova/m2m100_418M), a community ONNX export, pinned to
  a revision and checked by SHA-256 (about 646 MB).
- **ElanMT-BT** (Mitsua, [CC BY-SA 4.0](https://huggingface.co/Mitsua/elan-mt-bt-en-ja)) has no
  ONNX export of both directions, so `convert.py` makes one on your computer. Its files are never
  committed or hosted anywhere.

## Convert ElanMT-BT

Python 3.11 or 3.12, in a fresh virtual environment (the versions are pinned):

```bash
cd scripts/translation-models
python3 -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
python convert.py --out ~/elan-mt-onnx
```

It downloads both directions at pinned revisions from Hugging Face (about 0.6 GB), exports an
encoder and a merged decoder with Optimum, quantizes their weights to int8 and writes two
folders, each about 80–100 MB:

```
elan-mt-bt-en-ja/  encoder_model.onnx  decoder_model_merged.onnx  source.spm  target.spm  vocab.json  config.json  ATTRIBUTION.txt
elan-mt-bt-ja-en/  (the same)
```

If quantizing a file fails, the script says so and keeps its float weights. `--fp32` keeps float
weights for both files (about four times larger), and `--direction en-ja` converts
one direction.

## Load them on the phone

1. Copy both folders to the phone (USB, or any file app).
2. Debug → **Translation benchmark…** → under *ElanMT-BT en→ja*, **Load model from file…**, and
   select the six files of `elan-mt-bt-en-ja` (multi-select). Do the same for *ja→en*.
3. The dialog shows ✓ when a model has all its files. **Delete** removes them again.

Then **Download** M2M100 if you want it, choose what to compare and **Run**. **Copy all** copies
the report, which ends with the models' attribution.
