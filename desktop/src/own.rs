//! Own words, short phrases and the learned style, locked on the disk. The key is in the system's keyring, so a copy of the
//! settings file says nothing.

use base64::{engine::general_purpose::STANDARD, Engine};
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM, NONCE_LEN};
use ring::rand::{SecureRandom, SystemRandom};

fn random<const N: usize>() -> [u8; N] {
    let mut out = [0; N];
    SystemRandom::new().fill(&mut out).expect("the system has random numbers");
    out
}

pub fn new_key() -> Vec<u8> {
    random::<32>().to_vec()
}

fn lock(key: &[u8]) -> Option<LessSafeKey> {
    UnboundKey::new(&AES_256_GCM, key).ok().map(LessSafeKey::new)
}

pub fn seal(key: &[u8], text: &[u8]) -> Option<String> {
    let (nonce, mut out) = (random::<NONCE_LEN>(), text.to_vec());
    lock(key)?.seal_in_place_append_tag(Nonce::assume_unique_for_key(nonce), Aad::empty(), &mut out).ok()?;
    Some(STANDARD.encode([&nonce[..], &out].concat()))
}

pub fn open(key: &[u8], sealed: &str) -> Option<Vec<u8>> {
    let all = STANDARD.decode(sealed).ok()?;
    let (nonce, text) = all.split_at_checked(NONCE_LEN)?;
    let mut text = text.to_vec();
    let bare = lock(key)?.open_in_place(Nonce::try_assume_unique_for_key(nonce).ok()?, Aad::empty(), &mut text).ok()?;
    Some(bare.to_vec())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_the_same_key_opens_it() {
        let (key, text) = (new_key(), "миний хаяг: Сүхбаатар дүүрэг".as_bytes());
        let (a, b) = (seal(&key, text).unwrap(), seal(&key, text).unwrap());
        assert!(a != b && open(&key, &a).as_deref() == Some(text) && open(&key, &b).as_deref() == Some(text));
        assert!(open(&new_key(), &a).is_none() && open(&key, &a[4..]).is_none() && open(&key, "").is_none() && open(&key, "???").is_none());
        assert!(seal(b"short", text).is_none());
    }
}
