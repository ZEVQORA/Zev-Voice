//! Firebase email and password sign-in over HTTPS, the same steps as android/.../Account.java.
//! The password is never stored. The session goes to Windows Credential Manager or the Linux keyring.

use crate::net;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::time::{Duration, Instant};

const USERS: &str = "https://identitytoolkit.googleapis.com";
const TOKENS: &str = "https://securetoken.googleapis.com";

#[derive(Clone, Default, Serialize, Deserialize)]
struct Saved {
    refresh: String,
    email: String,
    confirmed: bool,
    #[serde(default)]
    google: bool,
}

pub struct Session(Saved);

#[derive(Default)]
pub struct Account {
    key: String,
    session: Option<Saved>,
    access: Option<(String, Instant)>,
}

/// For the screen only: the server checks the signature.
fn claims(token: &str) -> Value {
    let part = token.split('.').nth(1).unwrap_or("");
    base64::engine::general_purpose::URL_SAFE_NO_PAD
        .decode(part.trim_end_matches('='))
        .ok()
        .and_then(|b| serde_json::from_slice::<Value>(&b).ok())
        .unwrap_or_default()
}

fn confirmed(token: &str) -> bool {
    claims(token)["email_verified"] == true
}

/// Gmail misspelled so that no letter can reach it. shared/mail.tsv
fn misspelled(address: &str) -> bool {
    const NO_MAIL: [&str; 13] = [
        "gmail.co", "gmail.cm", "gmail.om", "gmail.con", "gmail.cim", "gmail.comm", "gmail.vom",
        "gmail.xom", "gmail.mn", "gmai.com", "gmial.com", "gmal.com", "gmaill.com",
    ];
    let host = address.trim().rsplit('@').next().unwrap_or("").to_lowercase();
    NO_MAIL.contains(&host.as_str())
}

fn error_code(status: u16, body: &Value) -> &'static str {
    let message = body["error"]["message"].as_str().unwrap_or("");
    match message.split(' ').next().unwrap_or("") {
        "INVALID_LOGIN_CREDENTIALS" | "INVALID_PASSWORD" | "EMAIL_NOT_FOUND" => "wrong_password",
        "EMAIL_EXISTS" => "exists",
        "CREDENTIAL_TOO_OLD_LOGIN_AGAIN" => "sign_in_again",
        "WEAK_PASSWORD" | "PASSWORD_DOES_NOT_MEET_REQUIREMENTS" => "weak_password",
        "INVALID_EMAIL" => "bad_email",
        "TOO_MANY_ATTEMPTS_TRY_LATER" | "RESET_PASSWORD_EXCEED_LIMIT" | "QUOTA_EXCEEDED" => "rate_limited",
        _ if status == 429 => "rate_limited",
        _ if message.contains("API key") || message.starts_with("API_KEY") => "bad_key",
        _ => "engine_error",
    }
}

/// On its own thread: the Linux keyring refuses to work on one that already runs async code,
/// and it may never answer when the computer has none.
fn vault<T: Send + 'static>(name: &'static str, work: impl FnOnce(keyring::Entry) -> keyring::Result<T> + Send + 'static) -> Option<T> {
    let (done, answer) = std::sync::mpsc::channel();
    std::thread::spawn(move || {
        let _ = done.send(keyring::Entry::new("com.zevqora.zevvoice", name).and_then(work).ok());
    });
    answer.recv_timeout(Duration::from_secs(20)).ok().flatten()
}

/// The key that own words and the learned style are locked with (own.rs). Made the first time. None: no keyring here.
pub fn own_key() -> Option<Vec<u8>> {
    vault("own", |v| match v.get_secret() {
        Err(keyring::Error::NoEntry) => {
            let key = crate::own::new_key();
            v.set_secret(&key)?;
            Ok(key)
        }
        other => other,
    })
}

impl Account {
    pub fn new(key: String) -> Self {
        Self { key, ..Self::default() }
    }
    /// The kept session. Slow on some computers, so the window does not wait for it.
    pub fn saved() -> Option<Session> {
        vault("session", |v| v.get_secret()).and_then(|b| serde_json::from_slice(&b).ok()).map(Session)
    }
    /// Someone who signed in meanwhile stays.
    pub fn restore(&mut self, Session(saved): Session) {
        self.session.get_or_insert(saved);
    }
    pub fn set_key(&mut self, key: String) {
        self.key = key;
    }
    pub fn configured(&self) -> bool {
        self.key.starts_with("AIza")
    }
    pub fn email(&self) -> Option<String> {
        self.session.as_ref().map(|s| s.email.clone())
    }
    /// Signed in and the link in the email was opened. The server refuses anyone else.
    pub fn ready(&self) -> bool {
        self.session.as_ref().is_some_and(|s| s.confirmed)
    }

    fn post(&self, url: String, body: Value) -> Result<(u16, Value), &'static str> {
        net::post_json(&url, &[("X-Goog-Api-Key", &self.key)], &body)
    }
    fn users(&self, what: &str, body: Value) -> Result<Value, &'static str> {
        let base = net::test_address("ZEV_AUTH_BASE_URL").unwrap_or(USERS.into());
        match self.post(format!("{base}/v1/accounts:{what}"), body)? {
            (200, v) => Ok(v),
            (status, v) => Err(error_code(status, &v)),
        }
    }
    fn keep(&mut self, body: &Value, email: &str) -> Result<(), &'static str> {
        let get = |a: &str, b: &str| body[a].as_str().or(body[b].as_str()).map(str::to_owned);
        let access = get("idToken", "id_token").ok_or("engine_error")?;
        let refresh = get("refreshToken", "refresh_token").ok_or("engine_error")?;
        let seconds: u64 = get("expiresIn", "expires_in").and_then(|s| s.parse().ok()).ok_or("engine_error")?;
        let saved = Saved { refresh, email: email.into(), confirmed: confirmed(&access), google: claims(&access)["firebase"]["sign_in_provider"] == "google.com" };
        self.access = Some((access, Instant::now() + Duration::from_secs(seconds.saturating_sub(60))));
        // Not saved (no keyring on this computer): signed in until the app closes.
        if let Ok(bytes) = serde_json::to_vec(&saved) {
            std::thread::spawn(move || vault("session", move |v| v.set_secret(&bytes)));
        }
        self.session = Some(saved);
        Ok(())
    }
    /// "unconfirmed" means the email with the link is on its way.
    pub fn enter(&mut self, create: bool, email: &str, password: &str) -> Result<(), &'static str> {
        let email = email.trim();
        if create && misspelled(email) {
            return Err("gmail");
        }
        let what = if create { "signUp" } else { "signInWithPassword" };
        let body = self.users(what, json!({"email": email, "password": password, "returnSecureToken": true}))?;
        self.keep(&body, email)?;
        if self.ready() {
            return Ok(());
        }
        self.send_link()?;
        Err("unconfirmed")
    }
    /// Signed in with Google: there is no password to ask for.
    pub fn google(&self) -> bool {
        self.session.as_ref().is_some_and(|s| s.google)
    }
    /// Google's page opens in the browser. The session never leaves this computer and Firebase wants it back, so a stolen
    /// answer is worth nothing (the same as Account.java and Backend.swift).
    pub fn ask_google(&self, page: &str) -> Result<(String, String), &'static str> {
        let body = self.users("createAuthUri", json!({"providerId": "google.com", "continueUri": page, "oauthScope": "email", "customParameter": {"prompt": "select_account"}}));
        let body = body.map_err(|e| if e == "no_network" { e } else { "google" })?;
        match (body["authUri"].as_str(), body["sessionId"].as_str()) {
            (Some(to), Some(session)) if to.starts_with("https://accounts.google.com/") => Ok((to.into(), session.into())),
            _ => Err("google"),
        }
    }
    pub fn enter_google(&mut self, page: &str, query: &str, session: &str) -> Result<(), &'static str> {
        let body = self.users("signInWithIdp", json!({"requestUri": format!("{page}?{query}"), "sessionId": session, "returnSecureToken": true}));
        let body = body.map_err(|e| if e == "no_network" { e } else { "google" })?;
        let email = body["email"].as_str().ok_or("google")?.to_owned();
        self.keep(&body, &email)
    }
    pub fn send_link(&mut self) -> Result<(), &'static str> {
        let token = self.token()?;
        // Our own email if the server can send it, otherwise Firebase's plain one.
        if matches!(net::confirm_email(&token), Ok((200, _))) {
            return Ok(());
        }
        self.users("sendOobCode", json!({"requestType": "VERIFY_EMAIL", "idToken": token})).map(|_| ())
    }
    /// Before something that cannot be undone: the password once more.
    pub fn prove(&mut self, password: &str) -> Result<(), &'static str> {
        if self.google() {
            return self.token().map(|_| ()); // Firebase itself refuses when the sign-in is too old
        }
        let email = self.email().ok_or("unauthorized")?;
        let body = self.users("signInWithPassword", json!({"email": email, "password": password, "returnSecureToken": true}))?;
        self.keep(&body, &email)
    }
    /// The account is gone for good after this.
    pub fn delete(&mut self) -> Result<(), &'static str> {
        let token = self.token()?;
        self.users("delete", json!({"idToken": token})).map(|_| ()).map_err(|e| if ["no_network", "sign_in_again"].contains(&e) { e } else { "not_deleted" })
    }
    /// The same key with nobody signed in, for work that must not hold up the real one.
    pub fn nobody(&self) -> Self {
        Self::new(self.key.clone())
    }
    /// Our own email if the server can send it, otherwise Firebase's. Unknown addresses get the same answer, so nobody can
    /// find out who has an account.
    pub fn reset_password(&self, email: &str) -> Result<(), &'static str> {
        if matches!(net::reset_password(email.trim()), Ok((200, _))) {
            return Ok(());
        }
        match self.users("sendOobCode", json!({"requestType": "PASSWORD_RESET", "email": email.trim()})) {
            Ok(_) | Err("wrong_password") => Ok(()),
            Err(e) => Err(e),
        }
    }
    /// After the link was opened: only a new token says so.
    pub fn confirm(&mut self) -> Result<(), &'static str> {
        self.access = None;
        self.token()?;
        if self.ready() { Ok(()) } else { Err("unconfirmed") }
    }
    /// The server refused the token: the next one must be fresh.
    pub fn forget_access(&mut self) {
        self.access = None;
    }
    pub fn token(&mut self) -> Result<String, &'static str> {
        let Some(session) = self.session.clone() else { return Err("unauthorized") };
        if let Some((token, until)) = &self.access {
            if Instant::now() < *until {
                return Ok(token.clone());
            }
        }
        let base = net::test_address("ZEV_AUTH_BASE_URL").unwrap_or(TOKENS.into());
        let (status, body) = self.post(
            format!("{base}/v1/token"),
            json!({"grant_type": "refresh_token", "refresh_token": session.refresh}),
        )?;
        if status == 200 {
            self.keep(&body, &session.email)?;
            return Ok(self.access.as_ref().map(|a| a.0.clone()).unwrap_or_default());
        }
        let message = body["error"]["message"].as_str().unwrap_or("");
        if ["TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN"].iter().any(|c| message.starts_with(c)) {
            self.sign_out();
            return Err("unauthorized");
        }
        Err(error_code(status, &body))
    }
    pub fn sign_out(&mut self) {
        self.session = None;
        self.access = None;
        vault("session", |v| v.delete_credential());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_misspelled_gmail_is_noticed() {
        for line in include_str!("../../shared/mail.tsv").lines().filter(|l| !l.starts_with('#')) {
            let (address, answer) = line.split_once('\t').unwrap();
            assert_eq!(misspelled(address), answer == "yes", "{address}");
        }
    }

    #[test]
    fn firebase_errors_become_our_codes() {
        let e = |m: &str| error_code(400, &json!({"error": {"message": m}}));
        assert_eq!(e("INVALID_LOGIN_CREDENTIALS"), "wrong_password");
        assert_eq!(e("WEAK_PASSWORD : Password should be at least 6 characters"), "weak_password");
        assert_eq!(e("API key not valid. Please pass a valid API key."), "bad_key");
        assert_eq!(e("CREDENTIAL_TOO_OLD_LOGIN_AGAIN"), "sign_in_again");
        assert_eq!(e("SOMETHING_NEW"), "engine_error");
        assert_eq!(error_code(429, &Value::Null), "rate_limited");
    }

    #[test]
    fn a_new_password_comes_from_us_first() {
        use std::io::{BufRead, BufReader, Read, Write};
        let _one = net::ADDRESSES.lock();
        // Ours and Google's in one; ours answers with `ours`.
        let ask = |ours: u16, reachable: bool| {
            let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
            let address = format!("http://{}", listener.local_addr().unwrap());
            std::env::set_var("ZEV_API_BASE_URL", if reachable { &address } else { "http://127.0.0.1:1" });
            std::env::set_var("ZEV_AUTH_BASE_URL", &address);
            let (tell, told) = std::sync::mpsc::channel();
            std::thread::spawn(move || {
                for socket in listener.incoming().flatten() {
                    let (mut r, mut w) = (BufReader::new(socket.try_clone().unwrap()), socket);
                    let mut head = String::new();
                    while !head.ends_with("\r\n\r\n") && r.read_line(&mut head).unwrap_or(0) > 0 {}
                    let head = head.to_lowercase();
                    let size = head.split("content-length: ").nth(1).and_then(|s| s.lines().next()?.parse().ok()).unwrap_or(0);
                    let mut body = vec![0; size];
                    r.read_exact(&mut body).unwrap();
                    let own = head.starts_with("post /v1/reset-password ");
                    let _ = tell.send((own, head, serde_json::from_slice::<Value>(&body).unwrap())); // first: the answer lets the test go on
                    let _ = write!(w, "HTTP/1.1 {} X\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{{}}", if own { ours } else { 200 });
                }
            });
            assert_eq!(Account::new("AIzaTest".into()).reset_password(" me@x.mn "), Ok(()));
            told.try_iter().collect::<Vec<_>>()
        };
        let firebase = json!({"requestType": "PASSWORD_RESET", "email": "me@x.mn"});
        let seen = ask(200, true);
        assert_eq!(seen.len(), 1, "Firebase is not asked");
        assert!(seen[0].0 && seen[0].2 == json!({"email": "me@x.mn"}));
        assert!(seen[0].1.contains("x-zev-app: ") && !seen[0].1.contains("authorization: ") && !seen[0].1.contains("aiza"));
        let seen = ask(503, true);
        assert!(seen.len() == 2 && seen[0].0 && !seen[1].0 && seen[1].1.starts_with("post /v1/accounts:sendoobcode ") && seen[1].2 == firebase);
        let seen = ask(200, false);
        assert!(seen.len() == 1 && !seen[0].0 && seen[0].2 == firebase);
        std::env::remove_var("ZEV_API_BASE_URL");
        std::env::remove_var("ZEV_AUTH_BASE_URL");
    }

    #[test]
    fn only_a_confirmed_email_counts() {
        let token = |body: &str| format!("h.{}.s", base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(body));
        assert!(confirmed(&token(r#"{"email_verified":true}"#)));
        assert!(!confirmed(&token(r#"{"email_verified":false}"#)));
        assert!(!confirmed("garbage"));
    }
}
