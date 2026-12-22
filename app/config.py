"""Runtime configuration, read only from environment variables.

Safety rules enforced here (not left to callers):
- The mock engine can only run when ZEV_ENV=development AND ZEV_ENGINE=mock are
  both set explicitly. Any other combination with mock is a startup error.
- The default bind address is loopback (127.0.0.1).
"""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from typing import Mapping

ENVIRONMENTS = ("development", "production")
ENGINES = ("mock", "asr", "gemini")


class ConfigError(ValueError):
    """Raised when the environment describes an unsafe or invalid setup."""


def _get_int(env: Mapping[str, str], key: str, default: int, *, minimum: int = 1) -> int:
    raw = env.get(key)
    if raw is None or raw.strip() == "":
        return default
    try:
        value = int(raw)
    except ValueError as exc:
        raise ConfigError(f"{key} must be an integer, got {raw!r}") from exc
    if value < minimum:
        raise ConfigError(f"{key} must be >= {minimum}, got {value}")
    return value


def _get_float(env: Mapping[str, str], key: str, default: float, *, minimum: float = 0.0) -> float:
    raw = env.get(key)
    if raw is None or raw.strip() == "":
        return default
    try:
        value = float(raw)
    except ValueError as exc:
        raise ConfigError(f"{key} must be a number, got {raw!r}") from exc
    if value <= minimum:
        raise ConfigError(f"{key} must be > {minimum}, got {value}")
    return value


def _get_list(env: Mapping[str, str], key: str) -> tuple[str, ...]:
    return tuple(item.strip() for item in env.get(key, "").split(",") if item.strip())


@dataclass(frozen=True)
class Settings:
    env: str = "production"
    engine: str = "asr"
    host: str = "127.0.0.1"
    port: int = 8000
    max_audio_seconds: float = 30.0
    max_upload_bytes: int = 8 * 1024 * 1024
    request_timeout_seconds: float = 20.0
    max_concurrency: int = 2
    asr_model_path: str | None = None
    asr_device: str = "cpu"
    log_level: str = "info"
    # Gemini speech-to-text (ZEV_ENGINE=gemini).
    gemini_api_key: str | None = field(default=None, repr=False)
    gemini_model: str = "gemini-transcribe-1"
    gemini_languages: tuple[str, ...] = ()
    gemini_vocabulary: tuple[str, ...] = ()

    @property
    def is_mock(self) -> bool:
        return self.engine == "mock"

    @property
    def is_development(self) -> bool:
        return self.env == "development"

    @classmethod
    def from_env(cls, env: Mapping[str, str] | None = None) -> "Settings":
        env = os.environ if env is None else env

        app_env = env.get("ZEV_ENV", "production").strip().lower()
        if app_env not in ENVIRONMENTS:
            raise ConfigError(f"ZEV_ENV must be one of {ENVIRONMENTS}, got {app_env!r}")

        engine = env.get("ZEV_ENGINE", "asr").strip().lower()
        if engine not in ENGINES:
            raise ConfigError(f"ZEV_ENGINE must be one of {ENGINES}, got {engine!r}")

        if engine == "mock" and app_env != "development":
            raise ConfigError(
                "ZEV_ENGINE=mock is only allowed with ZEV_ENV=development. "
                "Production never falls back to fixture output."
            )

        if engine == "gemini" and app_env != "development" \
                and env.get("ZEV_GEMINI_TIER", "").strip().lower() != "paid":
            raise ConfigError(
                "ZEV_ENGINE=gemini outside development needs ZEV_GEMINI_TIER=paid. On the free tier "
                "Google uses the audio to improve its products and forbids personal information."
            )

        model_path = env.get("ZEV_ASR_MODEL_PATH", "").strip() or None

        return cls(
            env=app_env,
            engine=engine,
            host=env.get("ZEV_HOST", "127.0.0.1").strip() or "127.0.0.1",
            port=_get_int(env, "ZEV_PORT", 8000),
            max_audio_seconds=_get_float(env, "ZEV_MAX_AUDIO_SECONDS", 30.0),
            max_upload_bytes=_get_int(env, "ZEV_MAX_UPLOAD_BYTES", 8 * 1024 * 1024, minimum=1024),
            request_timeout_seconds=_get_float(env, "ZEV_REQUEST_TIMEOUT_SECONDS", 20.0),
            max_concurrency=_get_int(env, "ZEV_MAX_CONCURRENCY", 2),
            asr_model_path=model_path,
            asr_device=env.get("ZEV_ASR_DEVICE", "cpu").strip() or "cpu",
            log_level=env.get("ZEV_LOG_LEVEL", "info").strip().lower() or "info",
            gemini_api_key=env.get("ZEV_GEMINI_API_KEY", "").strip() or None,
            gemini_model=env.get("ZEV_GEMINI_MODEL", "").strip() or "gemini-transcribe-1",
            gemini_languages=_get_list(env, "ZEV_GEMINI_LANGUAGES"),
            gemini_vocabulary=_get_list(env, "ZEV_GEMINI_VOCABULARY"),
        )
