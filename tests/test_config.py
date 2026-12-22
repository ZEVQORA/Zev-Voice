import pytest

from app.config import ConfigError, Settings

TEST_SECRET = "t" * 40  # test-only value, not a real Supabase secret


@pytest.fixture
def tls_files(tmp_path):
    cert, key = tmp_path / "c.pem", tmp_path / "k.pem"
    cert.write_text("x")
    key.write_text("x")
    return str(cert), str(key)


def prod_env(tls_files, **extra):
    cert, key = tls_files
    env = {"ZEV_SUPABASE_URL": "https://example.supabase.co",
           "ZEV_TLS_CERT_FILE": cert, "ZEV_TLS_KEY_FILE": key}
    env.update(extra)
    return env


def test_production_defaults(tls_files):
    s = Settings.from_env(prod_env(tls_files))
    assert s.env == "production" and s.engine == "asr"
    assert s.host == "127.0.0.1"
    assert s.auth_mode == "supabase" and s.tls_mode == "direct"
    assert s.max_audio_seconds == 30.0
    assert s.max_upload_bytes == 8 * 1024 * 1024
    assert s.asr_dtype == "float16"


def test_production_requires_auth_config():
    with pytest.raises(ConfigError, match="SUPABASE"):
        Settings.from_env({"ZEV_TLS_MODE": "proxy"})


def test_production_refuses_auth_none(tls_files):
    with pytest.raises(ConfigError, match="AUTH_MODE=none"):
        Settings.from_env(prod_env(tls_files, ZEV_AUTH_MODE="none"))


def test_production_refuses_plain_http():
    with pytest.raises(ConfigError, match="TLS_MODE=off"):
        Settings.from_env({"ZEV_SUPABASE_URL": "https://x.supabase.co", "ZEV_TLS_MODE": "off"})


def test_direct_tls_needs_existing_files():
    with pytest.raises(ConfigError, match="TLS_CERT_FILE"):
        Settings.from_env({"ZEV_SUPABASE_URL": "https://x.supabase.co"})


def test_proxy_tls_mode_ok_without_files():
    s = Settings.from_env({"ZEV_SUPABASE_JWT_SECRET": TEST_SECRET, "ZEV_TLS_MODE": "proxy"})
    assert s.tls_mode == "proxy" and s.forwarded_allow_ips == "127.0.0.1"


@pytest.mark.parametrize("extra", [
    {"ZEV_SUPABASE_URL": "http://insecure.supabase.co"},
    {"ZEV_SUPABASE_URL": "", "ZEV_SUPABASE_JWT_SECRET": "short"},
    {"ZEV_ASR_DTYPE": "int8"},
])
def test_bad_prod_values(tls_files, extra):
    with pytest.raises(ConfigError):
        Settings.from_env(prod_env(tls_files, **extra))


def test_secret_not_in_repr():
    s = Settings.from_env({"ZEV_SUPABASE_JWT_SECRET": TEST_SECRET, "ZEV_TLS_MODE": "proxy"})
    assert TEST_SECRET not in repr(s)


def test_mock_refused_in_production(tls_files):
    with pytest.raises(ConfigError):
        Settings.from_env(prod_env(tls_files, ZEV_ENGINE="mock"))
    with pytest.raises(ConfigError):
        Settings.from_env(prod_env(tls_files, ZEV_ENGINE="mock", ZEV_ENV="production"))


def test_development_defaults_no_auth_no_tls():
    s = Settings.from_env({"ZEV_ENGINE": "mock", "ZEV_ENV": "development"})
    assert s.is_mock and s.is_development
    assert s.auth_mode == "none" and s.tls_mode == "off"


@pytest.mark.parametrize("env", [
    {"ZEV_ENV": "staging"},
    {"ZEV_ENGINE": "whisper"},
    {"ZEV_PORT": "abc"},
    {"ZEV_PORT": "0"},
    {"ZEV_MAX_AUDIO_SECONDS": "-1"},
    {"ZEV_MAX_UPLOAD_BYTES": "10"},
    {"ZEV_RATE_LIMIT_PER_MINUTE": "0"},
    {"ZEV_AUTH_MODE": "basic"},
])
def test_invalid_values_rejected(env):
    with pytest.raises(ConfigError):
        Settings.from_env({"ZEV_ENV": "development", **env})


def test_overrides():
    s = Settings.from_env({"ZEV_ENV": "development", "ZEV_PORT": "9001", "ZEV_MAX_CONCURRENCY": "4",
                           "ZEV_ASR_MODEL_PATH": "  /models/buzz  ", "ZEV_ASR_DTYPE": "float32"})
    assert s.port == 9001
    assert s.max_concurrency == 4
    assert s.asr_model_path == "/models/buzz"
    assert s.asr_dtype == "float32"
