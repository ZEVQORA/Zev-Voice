//! HTTPS calls. Nothing said or typed is ever logged.

use serde_json::Value;
use std::{sync::LazyLock, time::Duration};
use ureq::tls::{RootCerts, TlsConfig};

const API: &str = "https://zev-voice-api-lovat.vercel.app";
const BOUNDARY: &str = "zev-voice-7f3a91c25be84d06";

static AGENT: LazyLock<ureq::Agent> = LazyLock::new(|| {
    ureq::Agent::config_builder()
        .http_status_as_error(false)
        .max_redirects(0)
        .timeout_connect(Some(Duration::from_secs(8)))
        .timeout_global(Some(Duration::from_secs(28)))
        .user_agent(concat!("zev-voice-desktop/", env!("CARGO_PKG_VERSION")))
        .tls_config(TlsConfig::builder().root_certs(RootCerts::PlatformVerifier).build())
        .build()
        .into()
});

/// A server on this computer, for tests. Released builds always use the real addresses.
pub fn test_address(name: &str) -> Option<String> {
    if !cfg!(debug_assertions) {
        return None;
    }
    std::env::var(name).ok().filter(|u| u.starts_with("http://127.0.0.1:"))
}

fn send(url: &str, headers: &[(&str, &str)], body: &[u8]) -> Result<(u16, Value), &'static str> {
    let mut request = AGENT.post(url);
    for (name, value) in headers {
        request = request.header(*name, *value);
    }
    let mut response = request.send(body).map_err(|e| match e {
        ureq::Error::Timeout(_) => "timeout",
        _ => "no_network",
    })?;
    let text = response.body_mut().with_config().limit(1 << 20).read_to_string().unwrap_or_default();
    Ok((response.status().as_u16(), serde_json::from_str(&text).unwrap_or(Value::Null)))
}

pub fn post_json(url: &str, headers: &[(&str, &str)], body: &Value) -> Result<(u16, Value), &'static str> {
    let mut all = vec![("Content-Type", "application/json")];
    all.extend_from_slice(headers);
    send(url, &all, body.to_string().as_bytes())
}

/// How the text should come out.
#[derive(Clone, Copy, PartialEq, Debug, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Mode {
    /// Exactly what was said.
    Raw,
    /// Without "ааа", repeats and slips.
    Tidy,
    English,
}

fn multipart(wav: &[u8], mode: Mode) -> Vec<u8> {
    let mut out = Vec::with_capacity(wav.len() + 512);
    for (name, value) in [
        ("output_language", if mode == Mode::English { "en" } else { "mn" }),
        ("style", if mode == Mode::Tidy { "natural" } else { "raw" }),
    ] {
        out.extend(format!("--{BOUNDARY}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n").bytes());
    }
    out.extend(format!("--{BOUNDARY}\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n").bytes());
    out.extend_from_slice(wav);
    out.extend(format!("\r\n--{BOUNDARY}--\r\n").bytes());
    out
}

#[derive(Debug, PartialEq)]
pub struct Heard {
    pub text: String,
    /// The text is as spoken because tidying or translation failed or was refused by the server's checks.
    pub fallback: bool,
}

fn parse(status: u16, body: &Value) -> Result<Heard, String> {
    if status != 200 {
        return Err(match status {
            401 | 403 => "unauthorized".into(),
            _ => body["error"]["code"].as_str().unwrap_or(match status { 504 => "timeout", 503 => "busy", _ => "engine_error" }).into(),
        });
    }
    // A server in mock mode answers with fixed text. That must never look like recognized speech.
    if body["mode"] != "asr" {
        return Err("engine_error".into());
    }
    let get = |name: &str| body[name].as_str().map(str::trim).filter(|t| !t.is_empty());
    let last = get("final_text");
    match last.or(get("raw_text")) {
        // One line: a line break pasted into a terminal would run the command.
        Some(t) => Ok(Heard { text: t.split_whitespace().collect::<Vec<_>>().join(" "), fallback: last.is_none() }),
        None => Err("no_speech_recognized".into()),
    }
}

pub fn transcribe(wav: &[u8], mode: Mode, token: &str) -> Result<Heard, String> {
    let base = test_address("ZEV_API_BASE_URL").unwrap_or(API.into());
    let kind = format!("multipart/form-data; boundary={BOUNDARY}");
    let bearer = format!("Bearer {token}");
    let (status, body) =
        send(&format!("{base}/v1/transcribe"), &[("Content-Type", &kind), ("Authorization", &bearer)], &multipart(wav, mode))?;
    parse(status, &body)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn the_request_matches_the_contract() {
        let body = String::from_utf8(multipart(b"RIFF", Mode::Tidy)).unwrap();
        assert!(body.contains("name=\"output_language\"\r\n\r\nmn\r\n") && body.contains("name=\"style\"\r\n\r\nnatural\r\n"));
        assert!(body.contains("audio/wav\r\n\r\nRIFF\r\n--") && body.ends_with("--\r\n"));
        assert!(String::from_utf8(multipart(b"", Mode::English)).unwrap().contains("\r\n\r\nen\r\n"));
    }

    #[test]
    fn answers() {
        let ok = |v| parse(200, &v);
        assert_eq!(ok(json!({"mode":"asr","raw_text":"а","final_text":"б\nв"})).unwrap(), Heard { text: "б в".into(), fallback: false });
        assert_eq!(ok(json!({"mode":"asr","raw_text":"а","final_text":null})).unwrap(), Heard { text: "а".into(), fallback: true });
        assert_eq!(ok(json!({"mode":"mock","raw_text":"а","final_text":"а"})), Err("engine_error".into()));
        assert_eq!(ok(json!({"mode":"asr","raw_text":"","final_text":null})), Err("no_speech_recognized".into()));
        assert_eq!(parse(429, &json!({"error":{"code":"quota_exceeded"}})), Err("quota_exceeded".into()));
        assert_eq!(parse(403, &json!({"error":{"code":"forbidden"}})), Err("unauthorized".into()));
        assert_eq!(parse(502, &Value::Null), Err("engine_error".into()));
    }
}
