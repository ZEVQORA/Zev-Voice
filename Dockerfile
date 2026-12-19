# ZEV Voice backend — Linux container. NOT yet built/verified on this machine
# (Docker daemon was not reachable when this was written).
#
# Build:  docker build -t zev-voice-backend:dev .
# Run (mock, development, loopback only):
#   docker run --rm -p 127.0.0.1:8000:8000 -e ZEV_ENV=development -e ZEV_ENGINE=mock zev-voice-backend:dev
# Run (asr; /readyz stays 503 until a model dir is mounted and ASR deps are added):
#   docker run --rm -p 127.0.0.1:8000:8000 -v /srv/models/buzz:/models/buzz:ro \
#     -e ZEV_ASR_MODEL_PATH=/models/buzz zev-voice-backend:dev

FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /srv/app

COPY requirements.lock ./
RUN pip install -r requirements.lock

COPY app ./app

RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin zev
USER zev

# Inside the container the server must listen on all container interfaces;
# exposure to the host is controlled by `-p 127.0.0.1:...` at run time.
ENV ZEV_HOST=0.0.0.0 \
    ZEV_PORT=8000 \
    ZEV_ENV=production \
    ZEV_ENGINE=asr

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD python -c "import urllib.request,sys; urllib.request.urlopen('http://127.0.0.1:8000/healthz', timeout=2); sys.exit(0)" || exit 1

CMD ["python", "-m", "app"]
