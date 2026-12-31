//! Sound in the form the recogniser takes: 16 kHz, one channel, f32 in [-1, 1].

/// A recorded .wav. None when it is not one.
pub fn wav(path: &str) -> Option<Vec<f32>> {
    let b = std::fs::read(path).ok()?;
    let (mut at, mut rate, mut ch, mut bits, mut kind) = (12, 0u32, 0usize, 0u16, 0u16);
    while at + 8 <= b.len() {
        let len = u32::from_le_bytes(b[at + 4..at + 8].try_into().ok()?) as usize;
        let d = &b[at + 8..at.checked_add(8 + len)?.min(b.len())];
        if &b[at..at + 4] == b"fmt " && d.len() >= 16 {
            let g = |i: usize| u16::from_le_bytes([d[i], d[i + 1]]);
            (kind, ch, bits, rate) = (g(0), g(2) as usize, g(14), u32::from_le_bytes(d[4..8].try_into().ok()?));
        } else if &b[at..at + 4] == b"data" {
            if ch == 0 || rate == 0 { return None }
            let mono: Vec<f32> = match (kind, bits) {
                (3, 32) => d.chunks_exact(4 * ch).map(|c| f32::from_le_bytes([c[0], c[1], c[2], c[3]])).collect(),
                (_, 16) => pcm16(d, ch),
                _ => return None,
            };
            return Some(if rate == 16000 { mono } else { tinyasr::lid::resample(&mono, rate, 16000) });
        }
        at += 8 + len + (len & 1);
    }
    None
}
/// Little-endian 16-bit samples; of several channels the first.
pub fn pcm16(bytes: &[u8], channels: usize) -> Vec<f32> {
    bytes.chunks_exact(2 * channels.max(1)).map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0).collect()
}
