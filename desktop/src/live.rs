//! Speech recognized while it is spoken: the sound goes out over one WebSocket, the words so far come back over it.
//! Anything unusual means None, and the recording goes the ordinary way.

use crate::net::{self, Heard, Mode};
use serde_json::{json, Value};
use std::io::ErrorKind;
use std::net::TcpStream;
use std::sync::mpsc::{channel, Receiver, RecvTimeoutError, TryRecvError};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tungstenite::client::IntoClientRequest;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Connector, Error, Message, WebSocket};

/// Called with everything heard so far in this piece.
pub type Show = Arc<dyn Fn(&str) + Send + Sync>;
/// Waits for what this computer heard of the same sound. The server joins the two (app/ears.py).
pub type Own = Box<dyn FnOnce() -> String + Send>;
/// How long to wait for words before looking for new sound again.
const TURN: Duration = Duration::from_millis(25);

fn open(base: &str, bearer: &str) -> Option<WebSocket<MaybeTlsStream<TcpStream>>> {
    let secure = base.starts_with("https://");
    let host = base.split("://").nth(1)?;
    let mut request = format!("{}://{host}/v1/live", if secure { "wss" } else { "ws" }).into_client_request().ok()?;
    request.headers_mut().insert("Authorization", bearer.parse().ok()?);
    request.headers_mut().insert("X-Zev-App", net::APP.parse().ok()?);
    let address = if host.contains(':') { host.to_owned() } else { format!("{host}:443") };
    let stream = std::net::ToSocketAddrs::to_socket_addrs(&address).ok()?.find_map(|a| TcpStream::connect_timeout(&a, Duration::from_secs(4)).ok())?;
    stream.set_nodelay(true).ok()?;
    stream.set_read_timeout(Some(Duration::from_secs(5))).ok()?;
    stream.set_write_timeout(Some(Duration::from_secs(5))).ok()?;
    let connector = if secure { Connector::Rustls(tls()?) } else { Connector::Plain };
    let (socket, _) = tungstenite::client_tls_with_config(request, stream, None, Some(connector)).ok()?;
    match socket.get_ref() {
        MaybeTlsStream::Plain(s) => s.set_read_timeout(Some(TURN)).ok()?,
        MaybeTlsStream::Rustls(s) => s.sock.set_read_timeout(Some(TURN)).ok()?,
        _ => return None,
    }
    Some(socket)
}

/// Checks the server the way the system does, like every other request.
#[allow(deprecated)] // the same cryptography as `ureq` uses: one is enough in the program
fn tls() -> Option<Arc<rustls::ClientConfig>> {
    use rustls_platform_verifier::BuilderVerifierExt;
    let ring = Arc::new(rustls::crypto::ring::default_provider());
    let config = rustls::ClientConfig::builder_with_provider(ring).with_safe_default_protocol_versions().ok()?.with_platform_verifier().ok()?;
    Some(Arc::new(config.with_no_client_auth()))
}

/// `pieces` ends when the recording does; `go` says that the text is wanted. Without it the user cancelled.
pub fn listen(base: &str, bearer: &str, mode: Mode, words: &str, pieces: &Receiver<Vec<u8>>, go: &Receiver<Option<Own>>, show: &Show) -> Result<Option<Heard>, Vec<Vec<u8>>> {
    // What was taken from the queue: the ordinary way needs it from the beginning.
    let mut taken: Vec<Vec<u8>> = Vec::new();
    let Some(mut socket) = open(base, bearer) else { return Err(taken) };
    let ask = json!({"style": if mode == Mode::Tidy { "natural" } else { "raw" }, "output_language": if mode == Mode::English { "en" } else { "mn" }, "words": words});
    if socket.send(Message::text(ask.to_string())).is_err() {
        return Err(taken);
    }
    let mut ended: Option<Instant> = None;
    let (mine, heard) = channel();
    loop {
        while ended.is_none() {
            match pieces.try_recv() {
                Ok(p) => {
                    let sent = socket.send(Message::binary(p.clone()));
                    taken.push(p);
                    if sent.is_err() {
                        return Err(taken);
                    }
                }
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) => match go.recv_timeout(Duration::from_secs(60)) {
                    Ok(own) => {
                        let end = if own.is_some() { r#"{"end":true,"own":true}"# } else { r#"{"end":true}"# };
                        if socket.send(Message::text(end)).is_err() {
                            return Err(taken);
                        }
                        if let Some(own) = own {
                            let mine = mine.clone();
                            std::thread::spawn(move || mine.send(own()));
                        }
                        ended = Some(Instant::now());
                    }
                    Err(RecvTimeoutError::Timeout | RecvTimeoutError::Disconnected) => {
                        let _ = socket.close(None);
                        let _ = socket.flush();
                        return Ok(None);
                    }
                },
            }
        }
        if ended.is_some_and(|e| e.elapsed() > Duration::from_secs(12)) {
            return Err(taken);
        }
        if let Ok(own) = heard.try_recv() {
            let _ = socket.send(Message::text(json!({"own": own}).to_string()));
        }
        let message = match socket.read() {
            Ok(Message::Text(t)) => serde_json::from_str::<Value>(&t).unwrap_or_default(),
            Ok(Message::Close(_)) => return Err(taken),
            Ok(_) => continue,
            Err(Error::Io(e)) if matches!(e.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) => continue,
            Err(_) => return Err(taken),
        };
        if let Some(text) = message["partial"].as_str() {
            show(text);
        } else if let Some(status) = message["status"].as_u64() {
            // Only a whole answer counts. A refusal is asked again the ordinary way, which says why.
            return net::parse(status as u16, &message).map(Some).map_err(|_| taken);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Mutex;

    /// A server on this computer. `how`: what it does at the end, or when it breaks off.
    fn server(how: &'static str) -> (String, std::thread::JoinHandle<(Vec<u8>, Vec<String>)>) {
        let l = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", l.local_addr().unwrap());
        (base, std::thread::spawn(move || {
            let mut key = String::new();
            #[allow(clippy::result_large_err)]
            let look = |r: &tungstenite::handshake::server::Request, a| {
                key = ["Authorization", "X-Zev-App"].map(|h| r.headers()[h].to_str().unwrap()).join(" ");
                Ok(a)
            };
            let mut s = tungstenite::accept_hdr(l.accept().unwrap().0, look).unwrap();
            let (mut sound, mut texts) = (Vec::new(), Vec::new());
            while let Ok(m) = s.read() {
                match m {
                    Message::Binary(b) => {
                        sound.extend_from_slice(&b);
                        if how == "cut" {
                            break;
                        }
                        let _ = s.send(Message::text(r#"{"partial":"маргааш"}"#));
                    }
                    Message::Text(t) => {
                        texts.push(t.to_string());
                        // With a second hearing on its way the server waits for it.
                        if t.contains(if how == "good" { "ш ш" } else { "end" }) {
                            let _ = s.send(Message::text(if how == "good" { r#"{"status":200,"mode":"asr","raw_text":"Маргааш.","final_text":"Маргааш."}"# } else { r#"{"status":429,"error":{"code":"quota_exceeded"}}"# }));
                        }
                    }
                    _ => {}
                }
            }
            texts.push(key);
            (sound, texts)
        }))
    }

    #[test]
    fn words_come_while_speaking() {
        for how in ["good", "refused", "cut", "cancelled"] {
            let (base, work) = server(how);
            let ((sound, pieces), (go, told)) = (channel(), channel());
            let shown = Arc::new(Mutex::new(Vec::new()));
            let seen = shown.clone();
            let show: Show = Arc::new(move |t: &str| seen.lock().unwrap().push(t.to_owned()));
            let speaking = std::thread::spawn(move || {
                for n in 1..=4u8 {
                    let _ = sound.send(vec![n; 3200]);
                    std::thread::sleep(Duration::from_millis(60));
                }
                drop(sound);
                if how != "cancelled" {
                    let _ = go.send((how == "good").then(|| Box::new(|| "ш ш".to_owned()) as Own));
                }
            });
            let answer = listen(&base, "Bearer t", Mode::Tidy, "Тэнүүн", &pieces, &told, &show);
            speaking.join().unwrap();
            let all: Vec<u8> = (1..=4u8).flat_map(|n| vec![n; 3200]).collect();
            match how {
                "good" => {
                    assert_eq!(answer.unwrap().unwrap().text, "Маргааш.");
                    let (sound, texts) = work.join().unwrap();
                    assert_eq!(sound, all);
                    assert!(texts[0].contains("Тэнүүн") && texts[0].contains("natural") && texts[1] == r#"{"end":true,"own":true}"# && texts[2] == r#"{"own":"ш ш"}"# && texts[3] == format!("Bearer t {}", net::APP));
                    assert!(shown.lock().unwrap().contains(&"маргааш".to_owned()));
                }
                "cancelled" => assert!(answer.unwrap().is_none()),
                // Nothing of the sound is lost: what was taken, and what still waits.
                _ => assert_eq!(answer.err().unwrap().into_iter().chain(pieces.try_iter()).flatten().collect::<Vec<_>>(), all),
            }
        }
        assert!(listen("http://127.0.0.1:1", "Bearer t", Mode::Raw, "", &channel().1, &channel().1, &(Arc::new(|_: &str| {}) as Show)).is_err());
    }
}
