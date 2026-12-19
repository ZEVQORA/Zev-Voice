import pytest

from app.config import ConfigError, Settings


def test_defaults_are_production_asr_on_loopback():
    s = Settings.from_env({})
    assert s.env == "production"
    assert s.engine == "asr"
    assert s.host == "127.0.0.1"
    assert s.max_audio_seconds == 30.0
    assert s.max_upload_bytes == 8 * 1024 * 1024


def test_mock_refused_in_production():
    with pytest.raises(ConfigError):
        Settings.from_env({"ZEV_ENGINE": "mock"})
    with pytest.raises(ConfigError):
        Settings.from_env({"ZEV_ENGINE": "mock", "ZEV_ENV": "production"})


def test_mock_allowed_only_with_explicit_development():
    s = Settings.from_env({"ZEV_ENGINE": "mock", "ZEV_ENV": "development"})
    assert s.is_mock and s.is_development


@pytest.mark.parametrize("env", [
    {"ZEV_ENV": "staging"},
    {"ZEV_ENGINE": "whisper"},
    {"ZEV_PORT": "abc"},
    {"ZEV_PORT": "0"},
    {"ZEV_MAX_AUDIO_SECONDS": "-1"},
    {"ZEV_MAX_UPLOAD_BYTES": "10"},
])
def test_invalid_values_rejected(env):
    with pytest.raises(ConfigError):
        Settings.from_env(env)


def test_overrides():
    s = Settings.from_env({"ZEV_PORT": "9001", "ZEV_MAX_CONCURRENCY": "4",
                           "ZEV_ASR_MODEL_PATH": "  /models/buzz  "})
    assert s.port == 9001
    assert s.max_concurrency == 4
    assert s.asr_model_path == "/models/buzz"
