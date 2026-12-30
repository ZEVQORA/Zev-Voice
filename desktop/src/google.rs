//! The way back from Google's page: a door on this computer, open only while the user is signing in.
//! Nothing outside can reach it, and the code that comes through is worth nothing without the session the app kept.

use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::atomic::{AtomicU32, Ordering};
use std::time::{Duration, Instant};

/// Google and Firebase know exactly this address: docs/deploy.md.
pub const PAGE: &str = "http://localhost:47811/google";
/// The page of our site that the browser shows afterwards.
const DONE: &str = "https://zev-voice.xyz/auth/google?done=computer";
/// A second try takes the place of the first.
static TRY: AtomicU32 = AtomicU32::new(0);

pub struct Door {
    listener: TcpListener,
    number: u32,
}

/// What Google sent back, from the first line of the browser's request.
fn query(request: &str) -> Option<String> {
    let query = request.strip_prefix("GET /google?")?.split_whitespace().next()?;
    let has = |name: &str| query.split('&').any(|p| p.starts_with(name));
    (has("state=") && (has("code=") || has("error="))).then(|| query.to_owned())
}

/// The person changed their mind on Google's page.
fn refused(query: &str) -> bool {
    query.split('&').any(|p| p.starts_with("error="))
}

fn answer(mut browser: TcpStream) -> Option<String> {
    let _ = (browser.set_nonblocking(false), browser.set_read_timeout(Some(Duration::from_secs(3))));
    let (mut request, mut piece) = (Vec::new(), [0; 2048]);
    while !request.windows(4).any(|w| w == b"\r\n\r\n") && request.len() < 32_768 {
        match browser.read(&mut piece) {
            Ok(n) if n > 0 => request.extend_from_slice(&piece[..n]),
            _ => break,
        }
    }
    let query = query(&String::from_utf8_lossy(&request));
    // Signed in: the browser goes on to our site, which says so. Google's code does not go along.
    if query.as_ref().is_some_and(|q| !refused(q)) {
        let _ = write!(browser, "HTTP/1.1 303 See Other\r\nLocation: {DONE}\r\nContent-Length: 0\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n");
        return query;
    }
    let (status, text) = if query.is_some() { ("200 OK", "Нэвтэрсэнгүй. Zev Voice руугаа буцаад дахин оролдоорой.") } else { ("404 Not Found", "") };
    let page = format!(
        "<!doctype html><html lang=mn><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Zev Voice</title>\
         <style>body{{margin:0;min-height:100vh;display:grid;place-items:center;background:#cfe3fb;color:#022259;font:600 24px system-ui}}</style><p>{text}</p>\
         <script>history.replaceState(null,'','/')</script>"
    );
    let _ = write!(
        browser,
        "HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n{page}",
        page.len()
    );
    query
}

impl Door {
    pub fn open() -> Option<Self> {
        let number = TRY.fetch_add(1, Ordering::SeqCst) + 1;
        // The first try looks every 100 ms whether it was replaced, and lets go of the address then.
        for _ in 0..12 {
            if let Ok(listener) = TcpListener::bind("127.0.0.1:47811") {
                listener.set_nonblocking(true).ok()?;
                return Some(Self { listener, number });
            }
            std::thread::sleep(Duration::from_millis(100));
        }
        None
    }
    /// What Google answered. "stopped": the user began again.
    pub fn wait(self, most: Duration) -> Result<String, &'static str> {
        let until = Instant::now() + most;
        while Instant::now() < until {
            if TRY.load(Ordering::SeqCst) != self.number {
                return Err("stopped");
            }
            match self.listener.accept() {
                Ok((browser, _)) => {
                    if let Some(query) = answer(browser) {
                        return if refused(&query) { Err("google") } else { Ok(query) };
                    }
                }
                Err(_) => std::thread::sleep(Duration::from_millis(100)),
            }
        }
        Err("google")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_googles_answer_comes_in() {
        assert_eq!(query("GET /google?state=a&code=b%2Fc HTTP/1.1\r\nHost: x").as_deref(), Some("state=a&code=b%2Fc"));
        for odd in ["GET /favicon.ico HTTP/1.1", "POST /google?state=a&code=b HTTP/1.1", "GET /google?code=b HTTP/1.1", "GET /google?state=a HTTP/1.1", ""] {
            assert_eq!(query(odd), None, "{odd}");
        }
        let knock = |path: &'static str| {
            std::thread::spawn(move || {
                let mut s = TcpStream::connect("127.0.0.1:47811").unwrap();
                write!(s, "GET {path} HTTP/1.1\r\nHost: localhost\r\n\r\n").unwrap();
                let mut text = String::new();
                s.read_to_string(&mut text).unwrap();
                text
            })
        };
        let first = Door::open().unwrap();
        let old = std::thread::spawn(move || first.wait(Duration::from_secs(5)));
        let door = Door::open().unwrap();
        assert_eq!(old.join().unwrap(), Err("stopped"));
        let (other, right) = (knock("/favicon.ico"), knock("/google?state=s&code=c"));
        assert_eq!(door.wait(Duration::from_secs(5)).as_deref(), Ok("state=s&code=c"));
        let went = right.join().unwrap();
        assert!(went.starts_with("HTTP/1.1 303") && went.contains(DONE) && !went.contains("code="));
        drop(other); // answered with 404, or the door was closed already
        let door = Door::open().unwrap();
        knock("/google?state=s&error=access_denied");
        assert_eq!(door.wait(Duration::from_secs(5)), Err("google"));
    }
}
