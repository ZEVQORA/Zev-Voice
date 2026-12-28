"""Audio decoding and validation, entirely in memory.

The client's declared MIME type is never trusted: the bytes are decoded and
checked. For now only RIFF/WAVE 16-bit PCM is accepted. Android formats
(M4A/AAC/WebM) are added only after a real decoder is wired in and tested.
"""

from __future__ import annotations

import io
import sys
import warnings
import wave
from array import array
from dataclasses import dataclass, replace

try:
    with warnings.catch_warnings():
        warnings.simplefilter("ignore", DeprecationWarning)
        import audioop  # part of Python up to 3.12, which the server runs
except ImportError:
    audioop = None

from . import errors
from .errors import ApiError

MIN_SAMPLE_RATE = 8_000
MAX_SAMPLE_RATE = 48_000
MIN_DURATION_SECONDS = 0.1
# Peak amplitude (16-bit) below which the clip is treated as having no signal.
SILENCE_PEAK_THRESHOLD = 64


@dataclass(frozen=True)
class AudioClip:
    pcm16: bytes  # little-endian signed 16-bit, interleaved if stereo
    sample_rate: int
    channels: int
    duration_seconds: float

    def mono_samples(self) -> array:
        samples = array("h")
        samples.frombytes(self.pcm16)
        if sys.byteorder != "little":
            samples.byteswap()
        if self.channels == 1:
            return samples
        mono = array("h", (
            (samples[i] + samples[i + 1]) // 2 for i in range(0, len(samples) - 1, 2)
        ))
        return mono


def _looks_like_wav(data: bytes) -> bool:
    return len(data) >= 12 and data[0:4] == b"RIFF" and data[8:12] == b"WAVE"


def decode_audio(data: bytes, *, max_bytes: int, max_seconds: float) -> AudioClip:
    if len(data) == 0:
        raise ApiError(422, errors.AUDIO_EMPTY, "Audio file is empty")
    if len(data) > max_bytes:
        raise ApiError(413, errors.AUDIO_TOO_LARGE, f"Audio exceeds {max_bytes} bytes")
    if not _looks_like_wav(data):
        raise ApiError(415, errors.UNSUPPORTED_AUDIO_FORMAT,
                       "Only WAV (RIFF/WAVE, 16-bit PCM) is supported right now")

    try:
        with wave.open(io.BytesIO(data), "rb") as wav:
            channels = wav.getnchannels()
            sample_width = wav.getsampwidth()
            sample_rate = wav.getframerate()
            # Sound that is sent while the user speaks cannot name its length up front: count what arrived.
            declared_frames = min(wav.getnframes(), len(data) // max(1, wav.getsampwidth() * wav.getnchannels()))

            if sample_width != 2:
                raise ApiError(415, errors.UNSUPPORTED_AUDIO_FORMAT,
                               "Only 16-bit PCM WAV is supported right now")
            if channels not in (1, 2):
                raise ApiError(415, errors.UNSUPPORTED_AUDIO_FORMAT,
                               "Only mono or stereo WAV is supported")
            if not (MIN_SAMPLE_RATE <= sample_rate <= MAX_SAMPLE_RATE):
                raise ApiError(415, errors.UNSUPPORTED_AUDIO_FORMAT,
                               f"Sample rate must be {MIN_SAMPLE_RATE}-{MAX_SAMPLE_RATE} Hz")
            if declared_frames / sample_rate > max_seconds:
                raise ApiError(422, errors.AUDIO_TOO_LONG,
                               f"Audio is longer than {max_seconds:g} seconds")

            pcm = wav.readframes(declared_frames)
    except ApiError:
        raise
    except (wave.Error, EOFError, ValueError, OSError):
        raise ApiError(415, errors.UNSUPPORTED_AUDIO_FORMAT, "Audio could not be decoded as WAV") from None

    frame_bytes = sample_width * channels
    actual_frames = len(pcm) // frame_bytes
    pcm = pcm[: actual_frames * frame_bytes]
    duration = actual_frames / sample_rate

    # The header can lie; trust what was actually decoded.
    if duration > max_seconds:
        raise ApiError(422, errors.AUDIO_TOO_LONG, f"Audio is longer than {max_seconds:g} seconds")
    if duration < MIN_DURATION_SECONDS:
        raise ApiError(422, errors.AUDIO_EMPTY, "Audio contains no samples or is too short")

    if audioop is not None:  # 30 s of sound: 1 ms instead of 16, in which nobody else is served
        peak = audioop.max(pcm, 2)
    else:
        samples = array("h")
        samples.frombytes(pcm)
        if sys.byteorder != "little":
            samples.byteswap()
        peak = max(max(samples), -min(samples))
    if peak < SILENCE_PEAK_THRESHOLD:
        raise ApiError(422, errors.AUDIO_EMPTY, "Audio is silent")

    return AudioClip(pcm16=pcm, sample_rate=sample_rate, channels=channels,
                     duration_seconds=round(duration, 3))


FRAME_MS, EDGE_FRAMES, PAUSE_FRAMES = 20, 15, 60


def tighten(clip: AudioClip) -> AudioClip:
    """Leaves out silence: nobody has to wait for it or pay for it. Speech keeps 300 ms on both sides, and only pauses
    longer than 1.2 s get shorter, so sentences stay apart. The same limits as Wav.trim in the apps, which cannot do
    this any more when the sound leaves while the user is still speaking. Keeps everything when speech cannot be told
    from noise."""
    size = clip.sample_rate * FRAME_MS // 1000 * 2 * clip.channels
    count = len(clip.pcm16) // size
    if audioop is None or count < 25:
        return clip
    loud = [audioop.rms(clip.pcm16[i * size:(i + 1) * size], 2) / 32768 for i in range(count)]
    peak = max(loud)
    limit = min(peak * 0.25, max(0.0015, sorted(loud)[count // 10] * 2))
    speech = [i for i, v in enumerate(loud) if v >= limit]
    if peak < 0.002 or not speech:
        return clip
    spans = [[max(0, speech[0] - EDGE_FRAMES), speech[0]]]
    for i in speech[1:]:
        if i - spans[-1][1] > PAUSE_FRAMES:
            spans[-1][1] += EDGE_FRAMES
            spans.append([i - EDGE_FRAMES, i])
        spans[-1][1] = i
    spans[-1][1] = min(count - 1, spans[-1][1] + EDGE_FRAMES)
    last = spans[-1][1] == count - 1
    pcm = b"".join(clip.pcm16[a * size:(b + 1) * size] for a, b in spans) + (clip.pcm16[count * size:] if last else b"")
    return replace(clip, pcm16=pcm, duration_seconds=round(len(pcm) / (2 * clip.channels * clip.sample_rate), 3))
