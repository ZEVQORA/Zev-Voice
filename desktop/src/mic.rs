//! The microphone. Sound stays in memory and is dropped as soon as the text is back.

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{FromSample, Sample, SampleFormat, SizedSample};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;

pub const RATE: u32 = 16_000;
/// One dictation. The server takes 30 seconds at a time: speech.rs cuts it at the pauses.
pub const LIMIT: Duration = Duration::from_secs(300);

/// The microphones of this computer: what each is remembered by, and its name.
pub fn list() -> Vec<(String, String)> {
    let Ok(all) = cpal::default_host().input_devices() else { return Vec::new() };
    let mut out: Vec<(String, String)> = Vec::new();
    for d in all {
        let (Ok(id), Ok(about)) = (d.id(), d.description()) else { continue };
        let (id, name) = (id.to_string(), about.name().trim().to_owned());
        // Linux lists each one many times over, once for every way to open it. This way takes any speed of sound.
        if cfg!(target_os = "linux") && !id.contains("plughw:") || name.is_empty() || out.iter().any(|(i, _)| *i == id) {
            continue;
        }
        out.push((id, name));
    }
    out
}

/// The chosen one, or the computer's own choice when it is unplugged or none was chosen.
fn devices(chosen: &str) -> Vec<cpal::Device> {
    let host = cpal::default_host();
    let own = chosen.parse().ok().and_then(|id| host.device_by_id(&id));
    own.into_iter().chain(host.default_input_device()).collect()
}

pub struct Recording {
    stop: Sender<()>,
    sound: Receiver<Result<Vec<f32>, &'static str>>,
}

#[derive(Default)]
struct Buffer {
    mono: Vec<f32>,
    peak: f32,
    failed: bool,
}

fn open<T>(device: &cpal::Device, config: cpal::StreamConfig, buffer: Arc<Mutex<Buffer>>) -> Result<cpal::Stream, cpal::Error>
where
    T: SizedSample,
    f32: FromSample<T>,
{
    let channels = config.channels.max(1) as usize;
    let errors = buffer.clone();
    device.build_input_stream(
        config,
        move |data: &[T], _: &_| {
            let mut b = buffer.lock().unwrap();
            for frame in data.chunks(channels) {
                let v = frame.iter().map(|s| f32::from_sample(*s)).sum::<f32>() / frame.len() as f32;
                b.peak = b.peak.max(v.abs());
                b.mono.push(v);
            }
        },
        move |e: cpal::Error| {
            use cpal::ErrorKind::*;
            if !matches!(e.kind(), Xrun | DeviceChanged | RealtimeDenied) {
                errors.lock().unwrap().failed = true;
            }
        },
        None,
    )
}

/// Starts at once. `level` gets the loudness about 20 times a second, `heard` the new sound as it comes in,
/// and `full` runs when the time limit is reached or the microphone was pulled out. `chosen`: one of `list`, or empty.
pub fn start(
    chosen: String,
    level: impl Fn(f32) + Send + 'static,
    mut heard: impl FnMut(&[f32]) + Send + 'static,
    full: impl FnOnce() + Send + 'static,
) -> Result<Recording, &'static str> {
    let (stop, stopped) = channel::<()>();
    let (done, sound) = channel();
    let (opened, ready) = channel();
    std::thread::spawn(move || {
        let buffer = Arc::new(Mutex::new(Buffer::default()));
        let begin = |device: cpal::Device| -> Option<(cpal::Stream, u32)> {
            let config = device.default_input_config().ok()?;
            let (rate, b) = (config.sample_rate(), buffer.clone());
            let stream = match config.sample_format() {
                SampleFormat::F32 => open::<f32>(&device, config.into(), b),
                SampleFormat::I16 => open::<i16>(&device, config.into(), b),
                SampleFormat::I32 => open::<i32>(&device, config.into(), b),
                SampleFormat::U8 => open::<u8>(&device, config.into(), b),
                _ => return None,
            }
            .ok()?;
            stream.play().ok()?;
            Some((stream, rate))
        };
        let Some((stream, rate)) = devices(&chosen).into_iter().find_map(begin) else {
            let _ = opened.send(false);
            return;
        };
        let _ = opened.send(true);
        let (started, mut full) = (std::time::Instant::now(), Some(full));
        let limit = (rate as f32 * LIMIT.as_secs_f32()) as usize;
        let mut sound = Vec::new();
        let mut more = |b: &Buffer| {
            let from = sound.len();
            resample(&b.mono[..b.mono.len().min(limit)], rate, &mut sound);
            heard(&sound[from..]);
            sound.len()
        };
        // A closed channel also ends the recording.
        while let Err(std::sync::mpsc::RecvTimeoutError::Timeout) = stopped.recv_timeout(Duration::from_millis(50)) {
            let mut b = buffer.lock().unwrap();
            level(std::mem::take(&mut b.peak));
            more(&b);
            let gone = b.failed;
            drop(b);
            if gone || started.elapsed() >= LIMIT {
                if let Some(f) = full.take() {
                    f();
                }
            }
        }
        drop(stream);
        let b = std::mem::take(&mut *buffer.lock().unwrap());
        more(&b);
        let _ = done.send(if b.failed && sound.is_empty() { Err("microphone_unavailable") } else { Ok(sound) });
    });
    match ready.recv() {
        Ok(true) => Ok(Recording { stop, sound }),
        _ => Err("microphone_unavailable"),
    }
}

impl Recording {
    pub fn finish(self) -> Result<Vec<f32>, &'static str> {
        let _ = self.stop.send(());
        self.sound.recv_timeout(Duration::from_secs(3)).unwrap_or(Err("microphone_unavailable"))
    }
}

/// To 16 kHz by averaging the samples each new one covers, which also removes most of what 16 kHz cannot hold.
/// `out` already holds the beginning: only what is new and complete is added.
fn resample(input: &[f32], rate: u32, out: &mut Vec<f32>) {
    let step = rate as f64 / RATE as f64;
    loop {
        let from = out.len() as f64 * step;
        let to = from + step;
        if to > input.len() as f64 {
            return;
        }
        if step < 1.0 {
            let (k, t) = (from as usize, from.fract() as f32);
            let Some(next) = input.get(k + 1) else { return };
            out.push(input[k] * (1.0 - t) + next * t);
            continue;
        }
        let (mut sum, mut k) = (0.0, from as usize);
        while (k as f64) < to && k < input.len() {
            sum += input[k] as f64 * (to.min(k as f64 + 1.0) - from.max(k as f64));
            k += 1;
        }
        out.push((sum / step) as f32);
    }
}

/// Nothing at all or only digital silence: a muted microphone. Not worth sending.
pub fn silent(sound: &[f32]) -> bool {
    sound.iter().all(|v| v.abs() < 0.002)
}

/// `size` is the number of sound bytes. Sound that is still being recorded says u32::MAX.
pub fn wav_header(size: u32) -> Vec<u8> {
    let mut out = Vec::with_capacity(44);
    out.extend(b"RIFF");
    out.extend(size.saturating_add(36).to_le_bytes());
    out.extend(b"WAVEfmt ");
    out.extend(16u32.to_le_bytes());
    out.extend([1, 0, 1, 0]); // PCM, one channel
    out.extend(RATE.to_le_bytes());
    out.extend((RATE * 2).to_le_bytes());
    out.extend([2, 0, 16, 0]);
    out.extend(b"data");
    out.extend(size.to_le_bytes());
    out
}

pub fn pcm(sound: &[f32]) -> Vec<u8> {
    sound.iter().flat_map(|v| ((v.clamp(-1.0, 1.0) * 32767.0) as i16).to_le_bytes()).collect()
}

pub fn wav(sound: &[f32]) -> Vec<u8> {
    let mut out = wav_header(sound.len() as u32 * 2);
    out.extend(pcm(sound));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resampling_keeps_length_and_pitch() {
        for rate in [8_000u32, 16_000, 44_100, 48_000, 96_000] {
            let tone: Vec<f32> = (0..rate).map(|i| (i as f32 / rate as f32 * 440.0 * std::f32::consts::TAU).sin()).collect();
            let mut out = Vec::new();
            resample(&tone, rate, &mut out);
            // In pieces, as it comes from the microphone: exactly the same sound.
            let mut pieces = Vec::new();
            for end in (0..=tone.len()).step_by(777).chain([tone.len()]) {
                resample(&tone[..end], rate, &mut pieces);
            }
            assert!(pieces.len() == out.len() && pieces.iter().zip(&out).all(|(a, b)| (a - b).abs() < 1e-3), "{rate}");
            assert!((out.len() as i32 - 16_000).abs() <= 2, "{rate}: {}", out.len());
            let ups = out.windows(2).filter(|w| w[0] <= 0.0 && w[1] > 0.0).count();
            assert!((438..=441).contains(&ups), "{rate}: {ups}");
            assert!(out.iter().cloned().fold(0.0, f32::max) > 0.95);
        }
    }

    #[test]
    fn a_microphone_that_is_gone_is_not_the_end() {
        // The build machines may have none at all: then there is nothing to choose, and nothing breaks.
        for (id, name) in list() {
            assert!(!name.is_empty() && id.parse::<cpal::DeviceId>().is_ok(), "{id}");
        }
        assert_eq!(devices("no such thing").len(), devices("").len());
    }

    #[test]
    fn wav_header() {
        let w = wav(&[0.0, 1.0, -1.0]);
        assert_eq!((w.len(), &w[..4], &w[36..40]), (50, &b"RIFF"[..], &b"data"[..]));
        assert_eq!(&w[46..48], &32767i16.to_le_bytes());
        assert!(silent(&[0.0; 10]) && !silent(&[0.0, 0.1]));
    }
}
