//! HTTPS calls. Nothing said or typed is ever logged.

use crate::live::{Own, Show};
use crate::mic;
use serde_json::Value;
use std::io::{Cursor, Read};
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::{sync::LazyLock, time::Duration};
use ureq::tls::{RootCerts, TlsConfig};

const API: &str = "https://zev-voice-api-lovat.vercel.app";
/// Which app this is, for our own server only: the system and the version, nothing else about the computer.
pub const APP: &str = if cfg!(windows) {
    concat!("windows/", env!("CARGO_PKG_VERSION"))
} else if cfg!(target_os = "macos") {
    concat!("mac/", env!("CARGO_PKG_VERSION"))
} else {
    concat!("linux/", env!("CARGO_PKG_VERSION"))
};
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
/// The addresses for tests are environment variables, which all threads share: one test at a time.
#[cfg(test)]
pub static ADDRESSES: std::sync::Mutex<()> = std::sync::Mutex::new(());

pub fn test_address(name: &str) -> Option<String> {
    if !cfg!(debug_assertions) {
        return None;
    }
    std::env::var(name).ok().filter(|u| u.starts_with("http://127.0.0.1:"))
}

/// A request to our own server says which app it comes from.
fn ours<T>(request: ureq::RequestBuilder<T>) -> ureq::RequestBuilder<T> {
    request.header("X-Zev-App", APP)
}

fn send(url: &str, headers: &[(&str, &str)], body: &[u8]) -> Result<(u16, Value), &'static str> {
    let mut request = AGENT.post(url);
    if url.starts_with(&format!("{}/", api())) {
        request = ours(request);
    }
    for (name, value) in headers {
        request = request.header(*name, *value);
    }
    read(request.send(body))
}

fn api() -> String {
    test_address("ZEV_API_BASE_URL").unwrap_or(API.into())
}

/// The public Firebase web key, from our own server, so that nobody has to type it.
pub fn web_key() -> Option<String> {
    let (status, body) = read(ours(AGENT.get(format!("{}/v1/config", api()))).call()).ok()?;
    body["firebase_web_key"].as_str().filter(|_| status == 200).map(str::to_owned)
}

/// Wakes the server up while the user still types, so that the first answer is quick.
pub fn warm(token: &str) {
    if let Ok((200, ready)) = read(ours(AGENT.get(format!("{}/v1/warm", api()))).header("Authorization", format!("Bearer {token}")).call()) {
        TAKES_WORDS.store(ready["words"] == true, Relaxed);
    }
}

/// What the server offers now: sign-in with Google, the prices. Asked without an account.
pub fn offer() -> Option<Value> {
    read(ours(AGENT.get(format!("{}/v1/config", api()))).call()).ok().filter(|(status, _)| *status == 200).map(|(_, body)| body)
}

/// A payment page for a plan: its number and address. Only our own payment page and Byl's are ever opened.
pub fn checkout(plan: &str, token: &str) -> Result<(u64, String), &'static str> {
    page(&pay("checkout", &serde_json::json!({"plan": plan}), token)?)
}

fn page(body: &Value) -> Result<(u64, String), &'static str> {
    match (body["id"].as_u64(), body["url"].as_str()) {
        (Some(id), Some(url)) if ["https://zev-voice.xyz/pay/", "https://zev-voice.vercel.app/pay/", "https://byl.mn/"].iter().any(|p| url.starts_with(p)) => Ok((id, url.into())),
        _ => Err("not_opened"),
    }
}

/// The plan that was paid for, or None while it is not paid.
pub fn paid(number: u64, token: &str) -> Result<Option<String>, &'static str> {
    Ok(pay(&format!("checkout/{number}"), &serde_json::json!({}), token)?["plan"].as_str().map(str::to_owned))
}

fn pay(path: &str, body: &Value, token: &str) -> Result<Value, &'static str> {
    match post_json(&format!("{}/v1/{path}", api()), &[("Authorization", &format!("Bearer {token}"))], body)? {
        (200, body) => Ok(body),
        _ => Err("not_opened"),
    }
}

/// The plan and this month's use, for the screen only: the server and the database hold the limits.
pub fn plan(token: &str) -> Option<Value> {
    let bearer = format!("Bearer {token}");
    let (status, body) = read(ours(AGENT.get(format!("{}/v1/account", api()))).header("Authorization", bearer).call()).ok()?;
    (status == 200).then_some(body)
}

/// This computer heard so many seconds by itself. A number, neither sound nor text.
pub fn heard(seconds: i64, token: &str) -> Option<Value> {
    let (status, body) = send(&format!("{}/v1/heard", api()), &[("Authorization", &format!("Bearer {token}")), ("Content-Type", "application/json")], serde_json::json!({ "seconds": seconds }).to_string().as_bytes()).ok()?;
    (status == 200).then_some(body)
}

fn read(answer: Result<ureq::http::Response<ureq::Body>, ureq::Error>) -> Result<(u16, Value), &'static str> {
    let mut response = answer.map_err(|e| match e {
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

pub fn confirm_email(token: &str) -> Result<(u16, Value), &'static str> {
    post_json(&format!("{}/v1/confirm-email", api()), &[("Authorization", &format!("Bearer {token}"))], &serde_json::json!({}))
}

/// One answer of Zev that the person found wrong, after they said yes to sending it.
pub fn report(text: &str, token: &str) -> Result<(), String> {
    let text: String = text.chars().take(4000).collect();
    let (status, _) = post_json(&format!("{}/v1/report", api()), &[("Authorization", &format!("Bearer {token}"))], &serde_json::json!({"text": text}))?;
    match status {
        200 => Ok(()),
        401 => Err("unauthorized".into()),
        _ => Err("report".into()),
    }
}

/// Without a sign-in: who forgot the password has none.
pub fn reset_password(email: &str) -> Result<(u16, Value), &'static str> {
    post_json(&format!("{}/v1/reset-password", api()), &[], &serde_json::json!({"email": email}))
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

/// The server takes the user's own names as a hint. An older one would refuse the whole request.
static TAKES_WORDS: AtomicBool = AtomicBool::new(false);

fn form_start(mode: Mode, words: &str) -> Vec<u8> {
    let mut out = Vec::new();
    let words = if TAKES_WORDS.load(Relaxed) { words } else { "" };
    for (name, value) in [
        ("output_language", if mode == Mode::English { "en" } else { "mn" }),
        ("style", if mode == Mode::Tidy { "natural" } else { "raw" }),
        ("words", words),
    ].into_iter().filter(|(_, v)| !v.is_empty()) {
        out.extend(format!("--{BOUNDARY}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n").bytes());
    }
    out.extend(format!("--{BOUNDARY}\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n").bytes());
    out
}

fn form_end() -> Vec<u8> {
    format!("\r\n--{BOUNDARY}--\r\n").into_bytes()
}

fn multipart(wav: &[u8], mode: Mode, words: &str) -> Vec<u8> {
    [&form_start(mode, words), wav, &form_end()].concat()
}

#[derive(Debug, PartialEq)]
pub struct Heard {
    pub text: String,
    /// The text is as spoken because tidying or translation failed or was refused by the server's checks.
    pub fallback: bool,
    /// How full the month is now, for the screen.
    pub usage: Option<Value>,
}

/// Single spaces inside a line. A line the user asked for ("шинэ мөр") stays, two at most.
fn tidy_lines(text: &str) -> String {
    let lines: Vec<String> = text.trim().lines().map(|l| l.split_whitespace().collect::<Vec<_>>().join(" ")).collect();
    let mut out = lines.join("\n");
    while out.contains("\n\n\n") {
        out = out.replace("\n\n\n", "\n\n");
    }
    out
}

pub fn parse(status: u16, body: &Value) -> Result<Heard, String> {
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
        Some(t) => Ok(Heard { text: tidy_lines(t), fallback: last.is_none(), usage: body.get("usage").filter(|u| u.is_object()).cloned() }),
        None => Err("no_speech_recognized".into()),
    }
}

pub fn transcribe(wav: &[u8], mode: Mode, words: &str, token: &str) -> Result<Heard, String> {
    let base = api();
    let kind = format!("multipart/form-data; boundary={BOUNDARY}");
    let bearer = format!("Bearer {token}");
    let (status, body) =
        send(&format!("{base}/v1/transcribe"), &[("Content-Type", &kind), ("Authorization", &bearer)], &multipart(wav, mode, words))?;
    parse(status, &body)
}

/// A chosen text, changed the way the user said. `look`: a number or a "not" changed, the user should read it again.
pub struct Edited {
    pub text: String,
    pub look: bool,
    /// Not a change of the chosen text but a new one, such as a reply to it.
    pub new: bool,
    /// Zev's own answer to the person: shown, never put into the field by itself.
    pub answer: bool,
    /// Only for a reply to a message: other replies the person can pick instead.
    pub others: Vec<String>,
    pub usage: Option<Value>,
}

/// The user's own words with what their other devices changed. No body: delete them from the server.
pub fn lists(body: Option<&Value>, token: &str) -> Result<Value, String> {
    let (url, bearer) = (format!("{}/v1/words", api()), format!("Bearer {token}"));
    let (status, answer) = match body {
        Some(b) => post_json(&url, &[("Authorization", &bearer)], b)?,
        None => read(ours(AGENT.delete(&url)).header("Authorization", &bearer).call())?,
    };
    match status {
        200 => Ok(answer),
        401 | 403 => Err("unauthorized".into()),
        _ => Err("engine_error".into()),
    }
}

/// What the user's own assistant wrote about them through their link. None: nothing is waiting.
pub fn came(token: &str) -> Result<Option<String>, String> {
    let r = ours(AGENT.get(format!("{}/v1/about", api()))).header("Authorization", format!("Bearer {token}")).call();
    match read(r)? {
        (200, answer) => Ok(answer["text"].as_str().map(str::to_owned)),
        (401 | 403, _) => Err("unauthorized".into()),
        _ => Err("engine_error".into()),
    }
}

/// They read it and kept it or not: it goes from the server.
pub fn came_read(token: &str) -> Result<(), String> {
    read(ours(AGENT.delete(format!("{}/v1/about", api()))).header("Authorization", format!("Bearer {token}")).call())?;
    Ok(())
}

/// `manner`: how the user writes in chats (Style::manner), for a new text in their name.
/// `talk`: what the person and Zev said to each other before.
/// What to answer to a text or a picture the user copied (JPEG in base64). No instruction: Zev sees by itself whether it is
/// a question or a message.
pub fn reply(text: &str, picture: Option<&str>, manner: Option<Value>, about: &str, token: &str) -> Result<Edited, String> {
    let mut ask = serde_json::json!({"task": "reply", "text": text});
    if let Some(p) = picture {
        ask["image"] = p.into();
    }
    if let Some(m) = manner {
        ask["manner"] = m;
    }
    if !about.is_empty() {
        ask["about"] = about.into();
    }
    let (status, body) = post_json(&format!("{}/v1/text", api()), &[("Authorization", &format!("Bearer {token}"))], &ask)?;
    edited(status, &body)
}

/// `picture`: what the instruction is about, when the user copied one and speaks of it.
pub fn edit(text: &str, instruction: &str, picture: Option<&str>, manner: Option<Value>, about: &str, talk: &[(String, String)], token: &str) -> Result<Edited, String> {
    let bearer = format!("Bearer {token}");
    let mut ask = serde_json::json!({"task": "edit", "text": text, "instruction": instruction,
        "talk": talk.iter().map(|(asked, answered)| serde_json::json!({"asked": asked, "answered": answered})).collect::<Vec<_>>()});
    if let Some(p) = picture {
        ask["image"] = p.into();
    }
    if let Some(m) = manner {
        ask["manner"] = m;
    }
    if !about.is_empty() {
        ask["about"] = about.into();
    }
    let (status, body) = post_json(&format!("{}/v1/text", api()), &[("Authorization", &bearer)], &ask)?;
    edited(status, &body)
}

/// A ready-made change of a whole text: "proofread", "translate" or "mongolian".
pub fn rewrite(task: &str, text: &str, token: &str) -> Result<Edited, String> {
    let (status, body) = post_json(&format!("{}/v1/text", api()), &[("Authorization", &format!("Bearer {token}"))], &serde_json::json!({"task": task, "text": text}))?;
    edited(status, &body)
}

fn edited(status: u16, body: &Value) -> Result<Edited, String> {
    if status != 200 {
        return parse(status, body).map(|_| unreachable!("only 200 is an answer"));
    }
    let told = |code: &str| body["warnings"].as_array().is_some_and(|w| w.iter().any(|w| w["code"] == code));
    if told("no_selection") {
        return Err("no_selection".into());
    }
    let text = body["final_text"].as_str().map(str::trim).filter(|t| !t.is_empty()).ok_or("edit_failed")?;
    Ok(Edited { text: text.into(), look: told("check_meaning"), new: body["new_text"] == true, answer: body["answer"] == true, others: body["others"].as_array().into_iter().flatten().filter_map(|o| o.as_str().map(String::from)).take(2).collect(), usage: body.get("usage").filter(|u| u.is_object()).cloned() })
}

/// Sound on its way to the server while the user still speaks, so that almost nothing is left to send after
/// the last word. Dropping it breaks the request off: the server counts and keeps nothing of it.
pub struct Upload {
    go: Sender<Option<Own>>,
    answer: Receiver<Option<Result<Heard, String>>>,
}

struct Live {
    now: Cursor<Vec<u8>>,
    pieces: Receiver<Vec<u8>>,
    /// The end of the form, sent only after `go`. Without `go` the user cancelled.
    end: Option<Vec<u8>>,
    go: Receiver<Option<Own>>,
}

impl Read for Live {
    fn read(&mut self, out: &mut [u8]) -> std::io::Result<usize> {
        loop {
            let n = self.now.read(out)?;
            if n > 0 {
                return Ok(n);
            }
            self.now = Cursor::new(match self.pieces.recv() {
                Ok(piece) => piece,
                Err(_) => {
                    let Some(end) = self.end.take() else { return Ok(0) };
                    self.go.recv().map_err(|_| std::io::Error::other("cancelled"))?;
                    end
                }
            });
        }
    }
}

impl Upload {
    /// Gets everything ready at once: the sign-in token, the connection and the server itself.
    /// The sender takes the sound as 16-bit PCM and must be dropped when the recording ends.
    pub fn start(mode: Mode, words: String, token: impl FnOnce() -> Result<String, &'static str> + Send + 'static, show: Show) -> (Self, Sender<Vec<u8>>) {
        let (sound, pieces) = channel();
        let (go, told) = channel();
        let (done, answer) = channel();
        std::thread::spawn(move || {
            let _ = done.send(live(mode, &words, token, pieces, told, &show));
        });
        (Self { go, answer }, sound)
    }
    /// None: this way did not work, send the whole recording as usual.
    pub fn finish(self, own: Option<Own>) -> Option<Result<Heard, String>> {
        let _ = self.go.send(own);
        self.answer.recv_timeout(Duration::from_secs(30)).unwrap_or(None)
    }
}

fn live(
    mode: Mode,
    words: &str,
    token: impl FnOnce() -> Result<String, &'static str>,
    pieces: Receiver<Vec<u8>>,
    go: Receiver<Option<Own>>,
    show: &Show,
) -> Option<Result<Heard, String>> {
    let base = api();
    let bearer = format!("Bearer {}", token().ok()?);
    let (status, ready) = read(ours(AGENT.get(format!("{base}/v1/warm"))).header("Authorization", &bearer).call()).ok()?;
    if status != 200 || ready["stream"] != true {
        return None; // an older server: the connection is open now, which already helps
    }
    TAKES_WORDS.store(ready["words"] == true, Relaxed);
    let mut before = Vec::new();
    if ready["live"] == true {
        match crate::live::listen(&base, &bearer, mode, words, &pieces, &go, show) {
            Ok(Some(heard)) => return Some(Ok(heard)),
            Ok(None) => return None, // cancelled
            Err(taken) => {
                // The sound is all there again. If the end was already asked for, the whole recording goes at once.
                if matches!(pieces.try_recv(), Err(std::sync::mpsc::TryRecvError::Disconnected)) {
                    return None;
                }
                before = taken.concat();
            }
        }
    }
    let now = Cursor::new([form_start(mode, words), mic::wav_header(u32::MAX), before].concat());
    let mut sound = Live { now, pieces, end: Some(form_end()), go };
    let request = ours(AGENT.post(format!("{base}/v1/transcribe")))
        .config()
        .timeout_global(Some(Duration::from_secs(70)))
        .timeout_recv_response(Some(Duration::from_secs(25)))
        .build()
        .header("Content-Type", format!("multipart/form-data; boundary={BOUNDARY}"))
        .header("Authorization", &bearer);
    let (status, body) = match read(request.send(ureq::SendBody::from_reader(&mut sound))) {
        Ok(answer) => answer,
        Err("timeout") => return Some(Err("timeout".into())),
        Err(_) => return None,
    };
    let again = ["unauthorized", "invalid_request", "audio_too_long", "audio_empty", "unsupported_audio_format"];
    Some(parse(status, &body)).filter(|r| !matches!(r, Err(code) if again.contains(&code.as_str())))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn the_request_matches_the_contract() {
        let body = String::from_utf8(multipart(b"RIFF", Mode::Tidy, "")).unwrap();
        assert!(body.contains("name=\"output_language\"\r\n\r\nmn\r\n") && body.contains("name=\"style\"\r\n\r\nnatural\r\n"));
        assert!(body.contains("audio/wav\r\n\r\nRIFF\r\n--") && body.ends_with("--\r\n"));
        assert!(String::from_utf8(multipart(b"", Mode::English, "")).unwrap().contains("\r\n\r\nen\r\n"));
    }

    #[test]
    fn answers() {
        let ok = |v| parse(200, &v);
        assert_eq!(ok(json!({"mode":"asr","raw_text":"а","final_text":"б\nв"})).unwrap(), Heard { text: "б\nв".into(), fallback: false, usage: None });
        assert_eq!(ok(json!({"mode":"asr","raw_text":"а","final_text":null,"usage":null})).unwrap(), Heard { text: "а".into(), fallback: true, usage: None });
        assert_eq!(ok(json!({"mode":"asr","raw_text":"а","usage":{"share":0.5}})).unwrap().usage, Some(json!({"share":0.5})));
        assert_eq!(ok(json!({"mode":"mock","raw_text":"а","final_text":"а"})), Err("engine_error".into()));
        assert_eq!(ok(json!({"mode":"asr","raw_text":"","final_text":null})), Err("no_speech_recognized".into()));
        assert_eq!(parse(429, &json!({"error":{"code":"quota_exceeded"}})), Err("quota_exceeded".into()));
        assert_eq!(edited(402, &json!({"error":{"code":"plan_required"}})).err(), Some("plan_required".into()));
        assert_eq!(tidy_lines(" нэг  хоёр\nгурав \n\n\n\nдөрөв "), "нэг хоёр\nгурав\n\nдөрөв");
        assert_eq!(parse(403, &json!({"error":{"code":"forbidden"}})), Err("unauthorized".into()));
        assert_eq!(parse(502, &Value::Null), Err("engine_error".into()));
        let e = edited(200, &json!({"final_text": "а", "new_text": true, "others": ["б", "в", "г"]})).ok().unwrap();
        assert_eq!(e.others, ["б", "в"]);
        let e = edited(200, &json!({"final_text": "б", "warnings": [{"code": "check_meaning"}]})).ok().unwrap();
        assert_eq!((e.text.as_str(), e.look), ("б", true));
        assert_eq!(edited(200, &json!({"final_text": null, "warnings": []})).err(), Some("edit_failed".into()));
        assert_eq!(edited(429, &json!({"error":{"code":"quota_exceeded"}})).err(), Some("quota_exceeded".into()));
    }

    #[test]
    fn only_the_payment_service_is_opened() {
        let page = |url: &str| page(&json!({"id": 77, "url": url}));
        assert_eq!(page("https://byl.mn/h/checkout/77/x"), Ok((77, "https://byl.mn/h/checkout/77/x".into())));
        assert_eq!(page("https://zev-voice.vercel.app/pay/ab").unwrap().1, "https://zev-voice.vercel.app/pay/ab");
        assert!(page("https://zev-voice.xyz/pay/ab").is_ok() && page("https://zev-voice.xyz.evil.example/pay/").is_err());
        assert!(page("https://zev-voice.vercel.app.evil.example/pay/").is_err() && page("https://byl.mn.evil.example/").is_err() && page("http://byl.mn/").is_err() && page("file:///etc/passwd").is_err());
    }

    /// A small server on this computer: answers /v1/warm, then reads the sound as it comes.
    fn server(stream: bool) -> (String, std::thread::JoinHandle<Vec<u8>>) {
        use std::io::{BufRead, BufReader, Write};
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let address = format!("http://{}", listener.local_addr().unwrap());
        let work = std::thread::spawn(move || {
            let (socket, _) = listener.accept().unwrap();
            socket.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
            let (mut r, mut w) = (BufReader::new(socket.try_clone().unwrap()), socket);
            let headers = |r: &mut BufReader<std::net::TcpStream>| {
                let mut all = String::new();
                while !all.ends_with("\r\n\r\n") {
                    if r.read_line(&mut all).unwrap() == 0 {
                        break;
                    }
                }
                all
            };
            let mut say = |body: &str| write!(w, "HTTP/1.1 200 OK\r\nContent-Length: {}\r\n\r\n{body}", body.len()).unwrap();
            let app = format!("x-zev-app: {APP}\r\n");
            let asked = headers(&mut r).to_lowercase();
            assert!(asked.starts_with("get /v1/warm") && asked.contains(&app), "{asked}");
            say(&json!({"stream": stream, "words": true}).to_string());
            let mut got = Vec::new();
            if !stream {
                return got;
            }
            let asked = headers(&mut r).to_lowercase();
            assert!(asked.contains("transfer-encoding: chunked") && asked.contains(&app), "{asked}");
            loop {
                let mut line = String::new();
                if r.read_line(&mut line).unwrap_or(0) == 0 {
                    return got; // broken off
                }
                let size = usize::from_str_radix(line.trim(), 16).unwrap();
                let mut piece = vec![0; size + 2];
                r.read_exact(&mut piece).unwrap();
                got.extend(&piece[..size]);
                if size == 0 {
                    break;
                }
            }
            say(r#"{"mode":"asr","raw_text":"сайн уу","final_text":"Сайн уу"}"#);
            got
        });
        (address, work)
    }

    #[test]
    fn only_our_own_server_is_told_which_app_asks() {
        use std::io::Read;
        // A server that is not ours, such as Google's sign-in.
        let other = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let to = format!("http://{}/v1/accounts:signUp", other.local_addr().unwrap());
        let asking = std::thread::spawn(move || post_json(&to, &[], &json!({})));
        let (mut socket, _) = other.accept().unwrap();
        let mut asked = [0; 4096];
        let n = socket.read(&mut asked).unwrap();
        drop(socket);
        let _ = asking.join();
        let asked = String::from_utf8_lossy(&asked[..n]).to_lowercase();
        assert!(asked.starts_with("post /v1/accounts:signup") && !asked.contains("x-zev-app"), "{asked}");
        let (system, version) = APP.split_once('/').unwrap();
        assert!(["windows", "mac", "linux"].contains(&system) && version == env!("CARGO_PKG_VERSION"));
    }

    #[test]
    fn sound_leaves_while_the_user_speaks() {
        let _one = ADDRESSES.lock();
        let speak = |stream: bool, cancel: bool| {
            let (address, work) = server(stream);
            std::env::set_var("ZEV_API_BASE_URL", &address);
            let (upload, sound) = Upload::start(Mode::Raw, "Тэнүүн\nZevqora".into(), || Ok("t".into()), std::sync::Arc::new(|_: &str| {}));
            for _ in 0..3 {
                let _ = sound.send(mic::pcm(&[0.5; 800]));
                std::thread::sleep(Duration::from_millis(20));
            }
            drop(sound);
            let answer = if cancel {
                drop(upload);
                None
            } else {
                upload.finish(None)
            };
            (answer, work.join().unwrap())
        };
        let (answer, got) = speak(true, false);
        assert_eq!(answer, Some(Ok(Heard { text: "Сайн уу".into(), fallback: false, usage: None })));
        let whole = [mic::wav_header(u32::MAX), mic::pcm(&[0.5; 2400])].concat();
        assert_eq!(got, multipart(&whole, Mode::Raw, "Тэнүүн\nZevqora"));
        assert!(String::from_utf8_lossy(&got).contains("name=\"words\"\r\n\r\nТэнүүн\nZevqora\r\n"));
        let (_, got) = speak(true, true);
        assert!(!got.ends_with(&form_end()), "a cancelled recording never looks complete");
        assert_eq!(speak(false, false).0, None);
        std::env::remove_var("ZEV_API_BASE_URL");
    }
}
