//! The microphone. Sound stays in memory and is dropped as soon as the text is back.

use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{FromSample, Sample, SampleFormat, SizedSample};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;

pub const RATE: u32 = 16_000;
/// The server accepts 30 seconds.
pub const LIMIT: Duration = Duration::from_millis(29_500);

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

/// Starts at once. `level` gets the loudness about 20 times a second, `full` runs when the time limit is reached.
pub fn start(level: impl Fn(f32) + Send + 'static, full: impl FnOnce() + Send + 'static) -> Result<Recording, &'static str> {
    let (stop, stopped) = channel::<()>();
    let (done, sound) = channel();
    let (opened, ready) = channel();
    std::thread::spawn(move || {
        let buffer = Arc::new(Mutex::new(Buffer::default()));
        let begin = || -> Option<(cpal::Stream, u32)> {
            let device = cpal::default_host().default_input_device()?;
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
        let Some((stream, rate)) = begin() else {
            let _ = opened.send(false);
            return;
        };
        let _ = opened.send(true);
        let (started, mut full) = (std::time::Instant::now(), Some(full));
        // A closed channel also ends the recording.
        while let Err(std::sync::mpsc::RecvTimeoutError::Timeout) = stopped.recv_timeout(Duration::from_millis(50)) {
            level(std::mem::take(&mut buffer.lock().unwrap().peak));
            if started.elapsed() >= LIMIT {
                if let Some(f) = full.take() {
                    f();
                }
            }
        }
        drop(stream);
        let b = std::mem::take(&mut *buffer.lock().unwrap());
        let limit = (rate as f32 * LIMIT.as_secs_f32()) as usize;
        let _ = done.send(if b.failed {
            Err("microphone_unavailable")
        } else {
            Ok(resample(&b.mono[..b.mono.len().min(limit)], rate))
        });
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
fn resample(input: &[f32], rate: u32) -> Vec<f32> {
    if rate == RATE {
        return input.to_vec();
    }
    let step = rate as f64 / RATE as f64;
    (0..(input.len() as f64 / step) as usize)
        .map(|i| {
            let (from, to) = (i as f64 * step, (i as f64 + 1.0) * step);
            if step < 1.0 {
                let (k, t) = (from as usize, from.fract() as f32);
                return input[k] * (1.0 - t) + input[(k + 1).min(input.len() - 1)] * t;
            }
            let (mut sum, mut k) = (0.0, from as usize);
            while (k as f64) < to && k < input.len() {
                sum += input[k] as f64 * (to.min(k as f64 + 1.0) - from.max(k as f64));
                k += 1;
            }
            (sum / step) as f32
        })
        .collect()
}

/// Nothing at all or only digital silence: a muted microphone. Not worth sending.
pub fn silent(sound: &[f32]) -> bool {
    sound.iter().all(|v| v.abs() < 0.002)
}

pub fn wav(sound: &[f32]) -> Vec<u8> {
    let size = sound.len() as u32 * 2;
    let mut out = Vec::with_capacity(44 + size as usize);
    out.extend(b"RIFF");
    out.extend((36 + size).to_le_bytes());
    out.extend(b"WAVEfmt ");
    out.extend(16u32.to_le_bytes());
    out.extend([1, 0, 1, 0]); // PCM, one channel
    out.extend(RATE.to_le_bytes());
    out.extend((RATE * 2).to_le_bytes());
    out.extend([2, 0, 16, 0]);
    out.extend(b"data");
    out.extend(size.to_le_bytes());
    out.extend(sound.iter().flat_map(|v| ((v.clamp(-1.0, 1.0) * 32767.0) as i16).to_le_bytes()));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resampling_keeps_length_and_pitch() {
        for rate in [8_000u32, 16_000, 44_100, 48_000, 96_000] {
            let tone: Vec<f32> = (0..rate).map(|i| (i as f32 / rate as f32 * 440.0 * std::f32::consts::TAU).sin()).collect();
            let out = resample(&tone, rate);
            assert!((out.len() as i32 - 16_000).abs() <= 1, "{rate}: {}", out.len());
            let ups = out.windows(2).filter(|w| w[0] <= 0.0 && w[1] > 0.0).count();
            assert!((438..=441).contains(&ups), "{rate}: {ups}");
            assert!(out.iter().cloned().fold(0.0, f32::max) > 0.95);
        }
    }

    #[test]
    fn wav_header() {
        let w = wav(&[0.0, 1.0, -1.0]);
        assert_eq!((w.len(), &w[..4], &w[36..40]), (50, &b"RIFF"[..], &b"data"[..]));
        assert_eq!(&w[46..48], &32767i16.to_le_bytes());
        assert!(silent(&[0.0; 10]) && !silent(&[0.0, 0.1]));
    }
}
