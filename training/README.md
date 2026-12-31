# ZEV Voice • small local ASR LoRA pilot

Run in this directory on Windows x64, Python 3.12, with an RTX 4060 Laptop and a driver compatible with CUDA 13.2. Use a separate environment. Close GPU-heavy programs. The memory target is 8 GB. Windows, CUDA and peak VRAM remain unverified. Stop on OOM. Recordings go to hosted compute only through `colab.ipynb`, and only from people who agreed to that. No account or API key is required.

## Setup in PowerShell

```powershell
cd training
py -3.12 -m venv .venv
$py = ".\.venv\Scripts\python.exe"
& $py -m pip install torch==2.16.0+cu132 --index-url https://download.pytorch.org/whl/cu132
& $py -m pip install -r requirements.txt
& $py -m pip check
& $py -c "import torch; assert torch.cuda.is_available(); print(torch.cuda.get_device_name(0))"
& $py -m unittest -v test_data
& $py fetch.py
```

Stop on any error. The fetcher uses Windows curl, checks SHA-256 and writes local cache files. Allow several GB for downloads. The dependency file pins direct dependencies and key model libraries. Use a fresh output directory on each run.

**One public training step on CUDA**

```powershell
& $py experiment.py smoke --device cuda --out runs/smoke01
```

**Longer local run with automatic paired evaluation**

```powershell
& $py experiment.py pilot --device cuda --manifest C:\ZEV-local\manifest.jsonl --steps 32 --out runs/pilot01
```

This requires the fresh dataset below. It never substitutes public test examples. Verify result.json has nonzero delta_l2, finite loss after adapter reload and peak_allocated_bytes / peak_reserved_bytes within budget. These are PyTorch allocator figures, excluding other applications and driver overhead. The adapter.safetensors is a custom LoRA state for this script only. It is not loaded by the backend. Keep runs and data local. Never commit output, recordings, identifiers or consent forms.

## Free GPU: colab.ipynb

[Open it in Colab](https://colab.research.google.com/github/ZEVQORA/Zev-Voice/blob/main/training/colab.ipynb), choose T4, Run all. It trains Whisper turbo with LoRA on public FLEURS and measures the same clips before and after. Own recordings are off by default: switching them on copies them to Google's machine, so the speaker must have agreed to that. Checked end to end on CPU with whisper-tiny and two training steps of turbo. Not yet run on a T4: no quality result and no time.

## Evidence and scope

Cloud Linux CPU, Torch 2.16.0+cpu, four threads. One actual update on Google FLEURS mn_mn **train**, 10009537996232518777.wav, took 30.7 s including verification and loading inside main. Loss 1.98242, gradient norm 0.24578, parameter change L2 0.02023. After resetting adapter tensors and reading them back from disk into the same frozen model, loss on the same item was 1.97949. This verifies update and serialization only. No CUDA or held-out quality result. Four synthetic data tests cover paired scoring and rejection paths.

The [publisher card](https://huggingface.co/BuzzASR/mongolian/blob/185f1bf1f562ad4b1bdbfc71811fb165a9235416/README.md) lists FLEURS, Common Voice 25 and Goldfish text. The model is monolingual. Overlap with prior training is possible. Use [Google FLEURS](https://huggingface.co/datasets/google/fleurs/tree/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/mn_mn), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), only for wiring here. Only the train TSV and first 4 MiB of the train archive are fetched. Earlier 12 test clips are regression-only, excluded here. No public examples count as independent acceptance evidence.

The FP16 base stays frozen in eval mode with gradients enabled for FP32 rank-4 adapters on q/v self- and cross-attention in the last two decoder layers. Scale 2, 81,920 parameters, batch one, seed 4060, AdamW 1e-4, clip norm 1. Decoder prompt uses the local generation config, masking prompt targets. The 1–100 step loop cycles a shuffled training order. Keep pilot settings fixed before viewing the holdout. The small adapter may fail to recover English terms. Unsupported training text round trips or excessive length stop the run.

## Record the clips

Open `training/record.html` in Chrome or Edge. It works from disk and sends nothing: each speaker reads 40 training or 20 holdout sentences and saves one ZIP. Unpack all ZIPs into one folder outside Git, listen to every clip, correct `text` to what was really said, set `native_review` to `true`, then join the `.jsonl` files into `manifest.jsonl`. Keep a signed consent form per speaker. Aim for at least 10 training and 3 holdout speakers: with fewer, the result says little about new voices.

## Consent and manifest

Use fresh purpose-recorded, rights-cleared clips only, with separate consent records covering the specific training or evaluation use. No chat recordings. Keep pseudonymous IDs stable. Store one JSON object per UTF-8 line outside Git. Example schema only, synthetic text below.

```json
{"id":"m01","speaker":"s01","group":"prompt01","wav":"audio/m01.wav","text":"Slack дээр 12 файл байна","kind":"mixed","split":"train","terms":["Slack"],"numbers":["12"],"consent":true,"fresh":true,"native_review":true}
```

- Both train and holdout must contain mn and mixed. Include holdout numbers. Use mono 16 kHz WAV, 0.5–15 s, relative paths within the dataset. Use verbatim native-reviewed spelling. Preserve case, boundaries, acronyms, numbers, units and negation. Annotate every English term and numeric expression including spoken forms, exactly as written. Plain mn uses an empty terms array. Keep annotation items unique per clip for presence scoring.
- Before splitting, cluster all takes, paraphrases, re-encodings, near audio matches and repeated scripts under one group. Put connected speaker/group components in a single split. Have a human check consent, source provenance, speaker identity and near matches. Flags are attestations. The validator rejects shared speakers/groups, identical waveforms, cross-split text similarity ≥0.90 or trimmed envelope cosine ≥0.985. Heuristics can miss overlaps or flag unrelated audio. Review and regroup, never silently waive. Quadratic checks suit small pilots.
- Use a separate development set for tuning. Lock a fresh final holdout before any selection. For each held-out clip the script disables then enables the same reloaded adapter. pairs.jsonl holds local predictions by ID. Compare corpus CER/WER and blanks by language group in result.json. Exact annotations use case-sensitive bounded substring presence, independent of normalized CER/WER. Review insertions, repeats, altered quantities, English names and suffixes with native speakers. Require mixed gains, no exact-number or English-term regression, no new critical errors and no worsening of plain Mongolian CER, WER or blanks. Check uncertainty by speaker before any rollout. If evidence is sparse or ambiguous, keep the base.
