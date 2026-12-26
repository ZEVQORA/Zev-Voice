//! Speech recognized while it is spoken: the sound goes out over one WebSocket, the words so far come back over it.
//! Anything unusual means None, and the recording goes the ordinary way.

use crate::net::{self, Heard, Mode};
use serde_json::{json, Value};
use std::io::ErrorKind;
use std::net::TcpStream;
use std::sync::mpsc::{Receiver, RecvTimeoutError, TryRecvError};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tungstenite::client::IntoClientRequest;
use tungstenite::stream::MaybeTlsStream;
use tungstenite::{Connector, Error, Message, WebSocket};

/// Called with everything heard so far in this piece.
pub type Show = Arc<dyn Fn(&str) + Send + Sync>;
/// How long to wait for words before looking for new sound again.
const TURN: Duration = Duration::from_millis(25);

fn open(base: &str, bearer: &str) -> Option<WebSocket<MaybeTlsStream<TcpStream>>> {
    let secure = base.starts_with("https://");
    let host = base.split("://").nth(1)?;
    let mut request = format!("{}://{host}/v1/live", if secure { "wss" } else { "ws" }).into_client_request().ok()?;
    request.headers_mut().insert("Authorization", bearer.parse().ok()?);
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
pub fn listen(base: &str, bearer: &str, mode: Mode, words: &str, pieces: &Receiver<Vec<u8>>, go: &Receiver<()>, show: &Show) -> Result<Option<Heard>, Vec<Vec<u8>>> {
    // What was taken from the queue: the ordinary way needs it from the beginning.
    let mut taken: Vec<Vec<u8>> = Vec::new();
    let Some(mut socket) = open(base, bearer) else { return Err(taken) };
    let ask = json!({"style": if mode == Mode::Tidy { "natural" } else { "raw" }, "output_language": if mode == Mode::English { "en" } else { "mn" }, "words": words});
    if socket.send(Message::text(ask.to_string())).is_err() {
        return Err(taken);
    }
    let mut ended: Option<Instant> = None;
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
                    Ok(()) => {
                        if socket.send(Message::text(r#"{"end":true}"#)).is_err() {
                            return Err(taken);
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
