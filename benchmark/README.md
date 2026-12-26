# ZEV Voice AI Benchmark V1 — Монгол ASR, 12 FLEURS клип

Энэ хавтас өмнө хийсэн 12 клипийн хэмжилтийг давтаж ажиллуулахад шаардлагатай бүхнийг агуулна: код, оролтын hash, үр дүн. **Аудио болон текст (жишиг ба таньсан) Git-д ороогүй.** Тэдгээрийн SHA-256 нь `manifest.json`, `sources.json`-д бий.

## Baseline (V1)

Linux, Intel Xeon Platinum 8573C (cloud), зөвхөн CPU, 4 thread. GPU, batch, warmup ашиглаагүй.

| Загвар | Тохиргоо | CER | WER | Хоосон | Алдаа | Ачаалалт | Медиан / клип |
|---|---|---:|---:|---:|---:|---:|---:|
| **BuzzASR/mongolian** | Transformers Whisper, FP16 | **8.28%** (119/1437) | **22.75%** (53/233) | 0 | 0 | 0.99 s | **16.28 s** |
| faster-whisper-base | CTranslate2 INT8, `language=mn`, beam 3, VAD | 109.60% | 151.50% | 1 | 0 | 0.78 s | 9.59 s |

Үр дүнгийн файлууд:
- [results/v1-linux-xeon-cpu/buzz.json](results/v1-linux-xeon-cpu/buzz.json), [base.json](results/v1-linux-xeon-cpu/base.json)
- `*_metrics.csv`: клип бүрийн засварын тоо ба хугацаа, текстгүй.

`test_v1.py` нь эдгээр файл хоорондоо зөрөхгүй байгааг шалгана.

### Клипүүд — Google FLEURS `mn_mn`, **test** split

Сонголт: archive дарааллаар эхний 12 давтагдаагүй жишиг. Санамсаргүй түүвэр биш.

| ID (`.wav`) | Урт, s | BuzzASR, s | Тэмдэгтийн алдаа | Үгийн алдаа |
|---|---:|---:|---:|---:|
| 10004504842788937788 | 6.84 | 16.94 | 1/77 | 1/10 |
| 10015936363308776303 | 14.82 | 16.86 | 7/173 | 4/32 |
| 10033386781925078488 | 14.94 | 16.44 | 14/140 | 8/23 |
| 10055001215883035948 | 7.26 | 13.53 | 1/69 | 1/11 |
| 10080791365839576730 | 10.68 | 17.48 | 19/126 | 7/20 |
| 10157648931983538849 | 9.30 | 14.87 | 16/108 | 4/15 |
| 10203438597156331365 | 9.48 | 15.66 | 8/128 | 5/20 |
| 10220656698937121168 | 9.00 | 16.39 | 4/102 | 2/16 |
| 10238274304052071964 | 10.26 | 15.55 | 17/126 | 6/23 |
| 10246810576319367710 | 15.00 | 16.18 | 23/162 | 10/24 |
| 10248386710825903100 | 6.66 | 13.57 | 1/55 | 1/9 |
| 10263047335632227424 | 14.34 | 18.52 | 8/171 | 4/30 |

## Хувилбар (pinned)

| Зүйл | Утга |
|---|---|
| BuzzASR | `BuzzASR/mongolian` @ `185f1bf1f562ad4b1bdbfc71811fb165a9235416`. Файл бүрийн SHA-256 нь `sources.json`-д. |
| Base | `Systran/faster-whisper-base` @ `ebe41f70d5b6dfa9166e2c581c45c9c0cfc57b66` |
| FLEURS | `google/fleurs` @ `70bb2e84b976b7e960aa89f1c648e09c59f894dd`, `data/mn_mn/test.tsv`, `audio/test.tar.gz` (CC BY 4.0) |
| Python / torch / transformers | 3.12 / 2.16.0+cpu / 4.57.6. Бусад сан `requirements.txt`-д. |

## Decode ба хугацаа

BuzzASR-ийн decode зам:
- нэг checkpoint-оос `WhisperProcessor`, `WhisperForConditionalGeneration` (FP16), `GenerationConfig`-ийг ачаална;
- `attention_mask`-ийг `generate`-д дамжуулна;
- хэл, task-ийг дарж тохируулахгүй — checkpoint өөрөө `mn`/`transcribe` гэж заасан.

Backend `app/engines/buzz.py` (`0ff627f`) яг энэ замыг ашигладаг.

Generic `transformers.pipeline` замыг энэ laptop дээр нэг dev клипээр туршихад хоосон текст буцаасан. Тиймээс тэр замыг бүү ашигла.

Клипийн хугацаанд дараах алхмууд орно:
- санах ой дахь WAV-ийг mono float32 16 kHz болгох;
- feature гаргах;
- inference;
- текст decode хийх.

Загвар ачаалах, сүлжээ, оноо тооцох, файл бичих хугацаа орохгүй.

## Текст нормчлол ба оноо (`benchmark.py`)

Нормчлолын алхмууд:
1. Unicode NFC.
2. `casefold`.
3. Unicode үсэг, тоон дарааллыг (`[^\W_]+`) үлдээгээд нэг зайгаар нийлүүлэх. Цэг таслал, `_` хасагдана.

Оноо:
- **CER**: зайг хассаны дараах тэмдэгтийн Levenshtein зай.
- **WER**: зайгаар хуваасан үгийн Levenshtein зай.
- Корпусын оноо = нийт засвар / нийт жишиг нэгж. Insertion-оос болж 1-ээс давж болно.
- Нормчилсны дараа хоосон бол «хоосон» гэж тоолно.
- Exception гарвал хоосон гэж тооцож, тусад нь бүртгэнэ.

`training/benchmark.py` нь яг ижил файл; `test_v1.py` үүнийг шалгана.

## Давтаж ажиллуулах

**Өнөөдөр 12 клипийг дахин ажиллуулаагүй.** Доорх командууд зөвхөн давтахад зориулсан.

Ажиллуулахдаа:
- `results/` хавтсыг бүү дар. `run.py` шинэ `buzz.csv`/`buzz.json`-ийг ажиллуулсан хавтсандаа бичнэ; эдгээр файл `.gitignore`-д орсон, текст агуулна, Git-д бүү оруул.
- `run.py` зөвхөн CPU-д зориулагдсан.

Linux (анхны орчин):
```sh
cd benchmark
python3.12 -m venv .venv && . .venv/bin/activate
python -m pip install torch==2.16.0+cpu --index-url https://download.pytorch.org/whl/cpu
python -m pip install -r requirements.txt
python fetch.py ../../zev-bench-inputs          # нийтийн файл, SHA-256 шалгана, Git-ээс гадна
export OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=4
python run.py check ../../zev-bench-inputs      # клипийн hash, жишгийн нийлбэр (1437 тэмдэгт / 233 үг)
python -u run.py buzz ../../zev-bench-inputs
python -u run.py base ../../zev-bench-inputs
```

Windows PowerShell дээр ижил дараалал (шалгаагүй):
```powershell
cd benchmark
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install torch==2.16.0+cpu --index-url https://download.pytorch.org/whl/cpu
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe fetch.py ..\..\zev-bench-inputs
$env:OPENBLAS_NUM_THREADS='1'; $env:OMP_NUM_THREADS='4'; .\.venv\Scripts\python.exe -u run.py buzz ..\..\zev-bench-inputs
```

Үр дүнгийн тууштай байдлыг шалгах. Зөвхөн stdlib, загвар хэрэггүй:
```powershell
cd benchmark; python -m unittest -v test_v1
```

## Юуг нотлохгүй вэ

- Түүвэр 12 клип, санамсаргүй биш. BuzzASR хөгжүүлэхэд FLEURS ашигласан тул энэ үр дүн цоо шинэ өгөгдөл дээрх үнэлгээ биш.
- Ярианы хэл, холимог хэл (mn+en), найруулга, утас дээрх хурд, бүтээгдэхүүнд тохирох эсэхийн талаар дүгнэлт гарахгүй.
- Хурдыг shared cloud CPU дээр хэмжсэн, тайлбар зорилготой. Энэ Windows laptop (i9-13900HX) дээр нэг dev клип (`17349100211160950991`, FLEURS **dev**, 7.08 s) FP32-оор 22.8–23.2 сек decode хийгдсэн. Энэ нь V1-ийн хэсэг биш.
- LoRA сургалтын код (`training/`) нэг CPU update хийж checkpoint-оо дахин ачаалж чадсан. Энэ нь **сургалтын кодын нотолгоо, чанарын өсөлт биш**. Adapter-ийг backend-д залгаагүй.

## GPU / CUDA

Энэ машин RTX 4060 Laptop 8 GB GPU-тэй, `nvidia-smi` GPU-г харж байна.

Гэхдээ venv-ийн torch нь `2.16.0+cpu` тул `torch.cuda.is_available()=False`. CUDA wheel татах албан эх сурвалж `download.pytorch.org` 15 сек-ийн дотор холбогдоогүй (connect timeout). Тиймээс GPU-гийн benchmark болон training smoke **блоклогдсон**.
