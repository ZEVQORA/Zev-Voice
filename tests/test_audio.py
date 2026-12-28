import io
import struct
import wave

import pytest

from app.audio import decode_audio
from app.errors import ApiError
from tests.conftest import make_wav

MAX = 8 * 1024 * 1024


def decode(data, max_bytes=MAX, max_seconds=30.0):
    return decode_audio(data, max_bytes=max_bytes, max_seconds=max_seconds)


def code_of(data, **kw):
    with pytest.raises(ApiError) as e:
        decode(data, **kw)
    return e.value.status_code, e.value.code


def test_valid_mono():
    clip = decode(make_wav(1.0))
    assert clip.sample_rate == 16_000 and clip.channels == 1
    assert clip.duration_seconds == pytest.approx(1.0)


def test_valid_stereo_44k():
    clip = decode(make_wav(0.5, rate=44_100, channels=2))
    assert clip.channels == 2
    assert len(clip.mono_samples()) == int(0.5 * 44_100)


def test_empty_bytes():
    assert code_of(b"") == (422, "audio_empty")


def test_zero_frames():
    assert code_of(make_wav(0.0)) == (422, "audio_empty")


def test_silent():
    assert code_of(make_wav(1.0, amplitude=0)) == (422, "audio_empty")


def test_not_wav_regardless_of_mime():
    assert code_of(b"ID3\x03" + b"\x00" * 200) == (415, "unsupported_audio_format")
    assert code_of(b"hello world, not audio at all") == (415, "unsupported_audio_format")


def test_8bit_rejected():
    assert code_of(make_wav(0.5, sample_width=1)) == (415, "unsupported_audio_format")


def test_bad_sample_rate():
    assert code_of(make_wav(0.5, rate=4_000)) == (415, "unsupported_audio_format")


def test_too_long_by_header():
    assert code_of(make_wav(3.0), max_seconds=2.0) == (422, "audio_too_long")


def test_too_large_bytes():
    assert code_of(make_wav(1.0), max_bytes=1024) == (413, "audio_too_large")


def test_truncated_header_trusts_actual_frames():
    data = bytearray(make_wav(1.0))
    # Cut the payload in half; header still claims 1 s.
    cut = bytes(data[: 44 + 16_000])
    clip = decode(cut)
    assert clip.duration_seconds == pytest.approx(0.5, abs=0.01)


def test_garbage_after_riff_header():
    data = b"RIFF" + struct.pack("<I", 100) + b"WAVE" + b"\x00" * 50
    assert code_of(data) == (415, "unsupported_audio_format")


def test_the_loudest_sample_is_the_same_with_and_without_audioop(monkeypatch):
    import app.audio as audio
    from tests.conftest import make_wav
    for loud in (0, 63, 64, 65, 30_000):
        found = []
        for module in (audio.audioop, None):
            monkeypatch.setattr(audio, "audioop", module)
            wav = make_wav(1.0)
            pcm = b"".join((v if i % 2 else -v).to_bytes(2, "little", signed=True) for i, v in enumerate([loud] * 16_000))
            try:
                found.append(audio.decode_audio(wav[:44] + pcm[:len(wav) - 44], max_bytes=10**6, max_seconds=30).duration_seconds)
            except audio.ApiError as exc:
                found.append(exc.code)
        monkeypatch.undo()
        assert found[0] == found[1] and (found[0] == "audio_empty") == (loud < 64)
