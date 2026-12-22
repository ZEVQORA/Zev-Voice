# ZEV Voice backend — production image (API + BuzzASR, CPU PyTorch).
# NOT built on the authoring machine: the Docker daemon there refused access.
#
# Build:
#   docker build -t zev-voice-backend:asr-cpu .
# Run (loopback publish only; model + TLS files mounted read-only; secrets via --env-file):
#   docker run --rm -p 127.0.0.1:8443:8443 --env-file /srv/zev/.env \
#     -v /srv/zev/models/buzz:/models/buzz:ro -v /srv/zev/tls:/tls:ro \
#     zev-voice-backend:asr-cpu
#
# GPU: use a CUDA PyTorch index via --build-arg TORCH_INDEX_URL=https://download.pytorch.org/whl/cu128
# with a CUDA-capable base/runtime and `--gpus all`; not verified.

FROM python:3.12-slim

ARG TORCH_INDEX_URL=https://download.pytorch.org/whl/cpu

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /srv/app

COPY requirements.txt requirements.lock requirements-asr.lock ./
RUN pip install --extra-index-url "${TORCH_INDEX_URL}" -r requirements-asr.lock

COPY app ./app

RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin zev
USER zev

# Inside the container listen on all container interfaces; host exposure is
# decided by `-p 127.0.0.1:...` (or a private network) at run time.
ENV ZEV_HOST=0.0.0.0 \
    ZEV_PORT=8443 \
    ZEV_ENV=production \
    ZEV_ENGINE=asr \
    ZEV_ASR_MODEL_PATH=/models/buzz \
    ZEV_ASR_DEVICE=cpu \
    ZEV_TLS_MODE=direct \
    ZEV_TLS_CERT_FILE=/tls/fullchain.pem \
    ZEV_TLS_KEY_FILE=/tls/privkey.pem \
    HF_HUB_OFFLINE=1 \
    TRANSFORMERS_OFFLINE=1 \
    OMP_NUM_THREADS=4 \
    OPENBLAS_NUM_THREADS=1

EXPOSE 8443

# Model load takes a while; /healthz is liveness only. Use /readyz for traffic.
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s --retries=3 \
  CMD ["python", "-m", "app.healthcheck"]

CMD ["python", "-m", "app"]
