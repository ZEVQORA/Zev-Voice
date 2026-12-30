"""Runtime configuration, read only from environment variables.

Safety rules enforced here (not left to callers):
- The mock engine can only run when ZEV_ENV=development AND ZEV_ENGINE=mock are
  both set explicitly. Any other combination with mock is a startup error.
- The default bind address is loopback (127.0.0.1).
"""

from __future__ import annotations

import json
import logging
import os
import re
from dataclasses import dataclass, field
from pathlib import Path
from typing import Mapping

from .loanwords import LANGUAGES

log = logging.getLogger("zev.config")

ENVIRONMENTS = ("development", "production")
ENGINES = ("mock", "asr", "gemini")
AUTH_MODES = ("none", "supabase", "firebase")
TLS_MODES = ("off", "direct", "proxy")


class ConfigError(ValueError):
    """Raised when the environment describes an unsafe or invalid setup."""


_HTTPS_ORIGIN = re.compile(r"^https://[a-z0-9.-]+(:[0-9]{1,5})?$")
_FIREBASE_PROJECT = re.compile(r"^[a-z][a-z0-9-]{4,28}[a-z0-9]$")
_LOCAL_ORIGIN = re.compile(r"^http://(localhost|127\.0\.0\.1)(:[0-9]{1,5})?$")


def _cors_origins(raw: str | None, development: bool) -> tuple[str, ...]:
    """Explicit browser origins only. Empty = no CORS headers at all (native apps need none)."""
    if not raw or not raw.strip():
        return ()
    out = []
    for item in raw.split(","):
        origin = item.strip().lower().rstrip("/")
        if not origin:
            continue
        if _HTTPS_ORIGIN.match(origin) or (development and _LOCAL_ORIGIN.match(origin)):
            out.append(origin)
        else:
            raise ConfigError("ZEV_CORS_ORIGINS entries must be exact https:// origins "
                              f"(no '*', path or http outside development), got {item.strip()!r}")
    return tuple(dict.fromkeys(out))


def _google_account(raw: str | None, project: str | None) -> str | None:
    """The whole JSON key of the small service account, of the same Firebase project."""
    try:
        a = json.loads(raw or "")
        return raw if project and a["project_id"] == project and a["client_email"] and "PRIVATE KEY" in a["private_key"] else None
    except (ValueError, KeyError, TypeError):
        return None


def _mail(user: str | None, password: str | None, account: str | None) -> tuple[str | None, str | None]:
    """Our own confirmation email needs all three settings. Anything missing or wrong only turns it off: Firebase's plain
    email takes over, and speech must never stop because of an email."""
    if user and "@" in user and password and account:
        return user, "".join(password.split())  # Google shows the password in four groups
    if user or password:
        log.warning("confirmation_mail_off: ZEV_MAIL_USER, ZEV_MAIL_PASSWORD and ZEV_MAIL_GOOGLE_ACCOUNT (the whole JSON key, same Firebase project) are all needed")
    return None, None


def _byl(project: str | None, token: str | None, secret: str | None, account: str | None) -> tuple[str, str, str] | None:
    """Buying needs all three of Byl's settings and the Google account that writes the plan. Otherwise it is simply not offered."""
    if project and re.fullmatch(r"[0-9]{1,12}", project) and token and secret and account:
        return project, token, secret
    if project or token or secret:
        log.warning("payments_off: BYL_PROJECT_ID (a number), BYL_TOKEN, BYL_WEBHOOK_SECRET and ZEV_MAIL_GOOGLE_ACCOUNT are all needed")
    return None


def _qpay(url: str | None, key: str | None, secret: str | None, account: str | None) -> tuple[str, str, str] | None:
    """QPay through qpay.asuu.app (app/qpay.py). Its keys go nowhere but to its own two addresses."""
    url = (url or "https://qpay.asuu.app").rstrip("/")
    if key and secret and account and url in ("https://qpay.asuu.app", "https://staging.qpay.asuu.app"):
        return url, key, secret
    if key or secret:
        log.warning("payments_off: QPAY_HUB_KEY, QPAY_HUB_SECRET, one of the two addresses in QPAY_HUB_URL and ZEV_MAIL_GOOGLE_ACCOUNT are all needed")
    return None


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


def _get_bool(env: Mapping[str, str], key: str, default: bool) -> bool:
    raw = env.get(key)
    if raw is None or raw.strip() == "":
        return default
    value = raw.strip().lower()
    if value in ("1", "true", "yes"):
        return True
    if value in ("0", "false", "no"):
        return False
    raise ConfigError(f"{key} must be true or false, got {raw!r}")


def _choice(env: Mapping[str, str], key: str, allowed: tuple[str, ...], default: str) -> str:
    value = env.get(key, "").strip().lower() or default
    if value not in allowed:
        raise ConfigError(f"{key} must be one of {allowed}, got {value!r}")
    return value


def _web_key(env: Mapping[str, str]) -> str | None:
    file = Path(__file__).with_name("web-key.txt")
    key = (env.get("ZEV_FIREBASE_WEB_KEY") or (file.read_text(encoding="utf-8") if file.exists() else "")).strip()
    if key and not re.fullmatch(r"AIza[\w-]{35}", key, re.ASCII):
        raise ConfigError("ZEV_FIREBASE_WEB_KEY must be the Firebase Web API key (AIza...), never the Gemini key")
    return key or None


def _claude_key(key: str | None) -> str | None:
    """A wrong key must not stop the server: everything but Zev works without it, and Zev then asks Gemini."""
    # Keys do not all start with "sk-ant-api". A sign-in token (oat) and an admin key are never for this.
    if key and not re.fullmatch(r"sk-ant-(?!oat|admin)[\w-]{20,}", key, re.ASCII):
        log.warning("claude_key_unusable: ZEV_CLAUDE_API_KEY must be an API key of the Claude Console (sk-ant-...)")
        return None
    return key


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
    asr_dtype: str = "float16"  # benchmark default; float32 for CPUs without fast FP16
    log_level: str = "info"
    # Gemini speech-to-text (ZEV_ENGINE=gemini).
    gemini_api_key: str | None = field(default=None, repr=False)
    gemini_model: str = "gemini-transcribe-1"
    gemini_languages: tuple[str, ...] = LANGUAGES  # mixed speech: 12 -> 28 of 37 English words, docs/gemini-provider.md
    gemini_vocabulary: tuple[str, ...] = ()
    # Tidy, translate, Latin to Cyrillic. Google shuts this model down on 2027-05-07; move to gemini-3.5-flash-lite
    # before then (slower and worse at Mongolian when compared on 2026-12-22, docs/gemini-provider.md).
    gemini_text_model: str = "gemini-3.1-flash-lite"
    #: Zev's answers and edits by Claude (app/engines/claude_text.py). None: Gemini does them too.
    claude_api_key: str | None = field(default=None, repr=False)
    claude_model: str = "claude-sonnet-5-6"  # questions about the world, pictures: as right as Opus at half its price, docs/claude.md
    claude_fast_model: str = "claude-haiku-5-5"  # writing, changing, answering a message
    # Auth: "none" (development only), "firebase" or "supabase".
    auth_mode: str = "none"
    firebase_project_id: str | None = None
    # Public by design. Given to the apps by /v1/config; scripts/web_key.py writes the file after checking the key.
    firebase_web_key: str | None = None
    #: Google is switched on in Firebase and knows our page (docs/deploy.md). Until then no app shows the button.
    google_sign_in: bool = False
    supabase_url: str | None = None
    supabase_jwt_secret: str | None = field(default=None, repr=False)
    supabase_jwt_audience: str = "authenticated"
    # Closed beta: Supabase anonymous sign-in users (is_anonymous=true) are refused by default.
    allow_anonymous_users: bool = False
    # Rate limits for POST /v1/transcribe (per authenticated user; per IP is 3x).
    rate_limit_per_minute: int = 20
    rate_limit_burst_10s: int = 5
    # Daily per-user and total limits in the database. Needed whenever more than one process serves users.
    quota_mode: str = "off"  # off | firebase | supabase
    supabase_publishable_key: str | None = None
    # ZEVQORA model-call metadata; off without a token.
    zevqora_url: str = "https://zevqora.vercel.app/api/telemetry/ingest"
    zevqora_token: str | None = field(default=None, repr=False)
    gemini_live: bool = True
    mail_user: str | None = None
    mail_password: str | None = field(default=None, repr=False)
    resend_key: str | None = field(default=None, repr=False)  # the quick way for the letters of an account, app/mail.py
    google_account: str | None = field(default=None, repr=False)  # may change accounts, nothing else
    #: Byl's project number, token and signing secret (app/pay.py). None: nothing is sold and the apps say so.
    byl_live: bool = False
    byl: tuple[str, str, str] | None = field(default=None, repr=False)
    #: Address, key and secret of the QPay service (app/qpay.py). When they are there, Byl is not used.
    qpay_live: bool = False
    qpay: tuple[str, str, str] | None = field(default=None, repr=False)
    # TLS: "direct" (uvicorn serves HTTPS), "proxy" (TLS ends at a trusted
    # reverse proxy on the same host/network), "off" (development only).
    tls_mode: str = "off"
    tls_cert_file: str | None = None
    tls_key_file: str | None = field(default=None, repr=False)
    forwarded_allow_ips: str = "127.0.0.1"
    # Browser origins allowed by CORS; empty tuple disables CORS entirely.
    cors_origins: tuple[str, ...] = ()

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

        def opt(key: str) -> str | None:
            return env.get(key, "").strip() or None

        default_auth = "none" if app_env == "development" else "supabase"
        auth_mode = (env.get("ZEV_AUTH_MODE", "").strip().lower() or default_auth)
        if auth_mode not in AUTH_MODES:
            raise ConfigError(f"ZEV_AUTH_MODE must be one of {AUTH_MODES}, got {auth_mode!r}")
        if auth_mode == "none" and app_env != "development":
            raise ConfigError("ZEV_AUTH_MODE=none is only allowed with ZEV_ENV=development")
        supabase_url = opt("ZEV_SUPABASE_URL")
        jwt_secret = opt("ZEV_SUPABASE_JWT_SECRET")
        if auth_mode == "supabase":
            if not supabase_url and not jwt_secret:
                raise ConfigError("ZEV_AUTH_MODE=supabase needs ZEV_SUPABASE_URL (JWKS) "
                                  "and/or ZEV_SUPABASE_JWT_SECRET (legacy HS256)")
            if supabase_url and not supabase_url.startswith("https://"):
                raise ConfigError("ZEV_SUPABASE_URL must start with https://")
            if jwt_secret and len(jwt_secret) < 32:
                raise ConfigError("ZEV_SUPABASE_JWT_SECRET is too short")

        firebase_project = opt("ZEV_FIREBASE_PROJECT_ID")
        if auth_mode == "firebase" and not (firebase_project and _FIREBASE_PROJECT.match(firebase_project)):
            raise ConfigError("ZEV_AUTH_MODE=firebase needs ZEV_FIREBASE_PROJECT_ID (the project id, not its display name)")

        quota_mode = _choice(env, "ZEV_QUOTA_MODE", ("off", "supabase", "firebase"), "off")
        if quota_mode == "firebase" and auth_mode != "firebase":
            raise ConfigError("ZEV_QUOTA_MODE=firebase needs ZEV_AUTH_MODE=firebase")
        publishable = opt("ZEV_SUPABASE_PUBLISHABLE_KEY")
        if quota_mode == "supabase" and not (auth_mode == "supabase" and supabase_url and publishable):
            raise ConfigError("ZEV_QUOTA_MODE=supabase needs ZEV_AUTH_MODE=supabase, ZEV_SUPABASE_URL "
                              "and ZEV_SUPABASE_PUBLISHABLE_KEY")
        if publishable and not publishable.startswith("sb_publishable_"):
            raise ConfigError("ZEV_SUPABASE_PUBLISHABLE_KEY must be a publishable key (sb_publishable_...), "
                              "never a secret or service_role key")
        zevqora_url = opt("ZEV_ZEVQORA_URL") or cls.zevqora_url
        if not zevqora_url.startswith("https://"):
            raise ConfigError("ZEV_ZEVQORA_URL must start with https://")

        account = _google_account(opt("ZEV_MAIL_GOOGLE_ACCOUNT"), firebase_project if auth_mode == "firebase" else None)
        if opt("ZEV_MAIL_GOOGLE_ACCOUNT") and not account:
            log.warning("google_account_unusable: ZEV_MAIL_GOOGLE_ACCOUNT must be the whole JSON key of this Firebase project")
        mail = _mail(opt("ZEV_MAIL_USER"), opt("ZEV_MAIL_PASSWORD"), account)
        byl = _byl(opt("BYL_PROJECT_ID"), opt("BYL_TOKEN"), opt("BYL_WEBHOOK_SECRET"), account)

        default_tls = "off" if app_env == "development" else "direct"
        tls_mode = env.get("ZEV_TLS_MODE", "").strip().lower() or default_tls
        if tls_mode not in TLS_MODES:
            raise ConfigError(f"ZEV_TLS_MODE must be one of {TLS_MODES}, got {tls_mode!r}")
        if tls_mode == "off" and app_env != "development":
            raise ConfigError("ZEV_TLS_MODE=off is only allowed with ZEV_ENV=development; "
                              "use direct (cert+key) or proxy (TLS-terminating reverse proxy)")
        cert, key = opt("ZEV_TLS_CERT_FILE"), opt("ZEV_TLS_KEY_FILE")
        if tls_mode == "direct":
            for name, path in (("ZEV_TLS_CERT_FILE", cert), ("ZEV_TLS_KEY_FILE", key)):
                if not path or not os.path.isfile(path):
                    raise ConfigError(f"ZEV_TLS_MODE=direct needs {name} pointing to an existing file")

        return cls(
            env=app_env,
            engine=engine,
            host=env.get("ZEV_HOST", "127.0.0.1").strip() or "127.0.0.1",
            port=_get_int(env, "ZEV_PORT", 8000),
            max_audio_seconds=_get_float(env, "ZEV_MAX_AUDIO_SECONDS", 30.0),
            max_upload_bytes=_get_int(env, "ZEV_MAX_UPLOAD_BYTES", 8 * 1024 * 1024, minimum=1024),
            request_timeout_seconds=_get_float(env, "ZEV_REQUEST_TIMEOUT_SECONDS", 20.0),
            # A local model needs the whole processor. With Gemini a request only waits for the network: as many as it has connections.
            max_concurrency=_get_int(env, "ZEV_MAX_CONCURRENCY", 100 if engine == "gemini" else 2),
            asr_model_path=model_path,
            asr_device=env.get("ZEV_ASR_DEVICE", "cpu").strip() or "cpu",
            asr_dtype=_choice(env, "ZEV_ASR_DTYPE", ("float16", "float32"), "float16"),
            log_level=env.get("ZEV_LOG_LEVEL", "info").strip().lower() or "info",
            gemini_api_key=env.get("ZEV_GEMINI_API_KEY", "").strip() or None,
            gemini_model=env.get("ZEV_GEMINI_MODEL", "").strip() or "gemini-transcribe-1",
            gemini_languages=_get_list(env, "ZEV_GEMINI_LANGUAGES") or cls.gemini_languages,
            gemini_vocabulary=_get_list(env, "ZEV_GEMINI_VOCABULARY"),
            gemini_text_model=opt("ZEV_GEMINI_TEXT_MODEL") or cls.gemini_text_model,
            claude_api_key=_claude_key(opt("ZEV_CLAUDE_API_KEY")),
            claude_model=opt("ZEV_CLAUDE_MODEL") or cls.claude_model,
            claude_fast_model=opt("ZEV_CLAUDE_FAST_MODEL") or cls.claude_fast_model,
            quota_mode=quota_mode,
            firebase_project_id=firebase_project,
            firebase_web_key=_web_key(env),
            google_sign_in=(env.get("ZEV_GOOGLE_SIGN_IN") or "").strip().lower() in ("1", "true"),
            supabase_publishable_key=publishable,
            zevqora_url=zevqora_url,
            zevqora_token=opt("ZEV_ZEVQORA_TOKEN"),
            gemini_live=_get_bool(env, "ZEV_GEMINI_LIVE", True),
            mail_user=mail[0],
            mail_password=mail[1],
            resend_key=opt("ZEV_RESEND_API_KEY"),
            google_account=account,
            byl=byl,
            byl_live=opt("BYL_LIVE") == "true",
            qpay=_qpay(opt("QPAY_HUB_URL"), opt("QPAY_HUB_KEY"), opt("QPAY_HUB_SECRET"), account),
            qpay_live=opt("QPAY_LIVE") == "true",
            auth_mode=auth_mode,
            supabase_url=supabase_url,
            supabase_jwt_secret=jwt_secret,
            supabase_jwt_audience=opt("ZEV_SUPABASE_JWT_AUDIENCE") or "authenticated",
            allow_anonymous_users=_get_bool(env, "ZEV_ALLOW_ANONYMOUS_USERS", False),
            rate_limit_per_minute=_get_int(env, "ZEV_RATE_LIMIT_PER_MINUTE", 20),
            rate_limit_burst_10s=_get_int(env, "ZEV_RATE_LIMIT_BURST_10S", 5),
            tls_mode=tls_mode,
            tls_cert_file=cert,
            tls_key_file=key,
            forwarded_allow_ips=opt("ZEV_FORWARDED_ALLOW_IPS") or "127.0.0.1",
            cors_origins=_cors_origins(env.get("ZEV_CORS_ORIGINS"), app_env == "development"),
        )
