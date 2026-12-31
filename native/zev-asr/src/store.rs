//! The language files on the device: which are there, and putting a downloaded one in its place. The app downloads; here it is
//! checked, unpacked and moved in one step, so a file is either whole and right or not there.
use crate::engine::{Lang, Setup};
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};

const LIST: &str = include_str!("../../../shared/voices.tsv");
pub struct Item { pub pack: &'static str, pub langs: Vec<&'static str>, pub name: &'static str, pub bytes: u64, pub sha: &'static str, pub size: u64, pub whole: &'static str }

/// Where the files come from: fixed, so a new version there changes nothing here.
pub fn base() -> &'static str { LIST.lines().filter_map(|l| l.strip_prefix("# ")).find(|l| l.starts_with("https://")).unwrap_or("") }
pub fn items() -> Vec<Item> {
    LIST.lines().filter(|l| !l.starts_with('#')).filter_map(|l| {
        let mut c = l.split('\t');
        let (pack, langs) = (c.next()?, c.next()?);
        Some(Item { pack, langs: langs.split(',').filter(|x| *x != "-").collect(), name: c.next()?, bytes: c.next()?.parse().ok()?, sha: c.next()?, size: c.next()?.parse().ok()?, whole: c.next()? })
    }).collect()
}
fn there(dir: &Path, i: &Item) -> bool { std::fs::metadata(dir.join(i.name)).is_ok_and(|m| m.len() == i.size) }
/// What is still to download for a language pack.
pub fn missing(dir: &Path, pack: &str) -> Vec<Item> { items().into_iter().filter(|i| i.pack == pack && !there(dir, i)).collect() }
pub fn ready(dir: &Path, pack: &str) -> bool { items().iter().any(|i| i.pack == pack) && missing(dir, pack).is_empty() }

/// Puts a downloaded file in its place. The download is gone afterwards, also when it was wrong.
pub fn install(dir: &Path, name: &str, got: &Path) -> Result<(), &'static str> {
    let r = put(dir, name, got);
    let _ = std::fs::remove_file(got);
    let _ = std::fs::remove_file(dir.join(format!("{name}.new")));
    r
}
fn put(dir: &Path, name: &str, got: &Path) -> Result<(), &'static str> {
    let i = items().into_iter().find(|i| i.name == name).ok_or("unknown file")?;
    let mut f = File::open(got).map_err(|_| "not downloaded")?;
    if f.metadata().map_or(0, |m| m.len()) != i.bytes || hash(&mut f, None, u64::MAX)? != i.sha { return Err("wrong file") }
    let zip = File::open(got).map_err(|_| "not downloaded")?;
    std::fs::create_dir_all(dir).map_err(|_| "no space")?;
    let new = dir.join(format!("{name}.new"));
    let mut out = File::create(&new).map_err(|_| "no space")?;
    if hash(&mut flate2::read::GzDecoder::new(std::io::BufReader::new(zip)), Some(&mut out), i.size)? != i.whole { return Err("wrong file") }
    out.sync_all().map_err(|_| "no space")?;
    drop(out);
    std::fs::rename(&new, dir.join(name)).map_err(|_| "no space")
}
fn hash(from: &mut impl Read, mut to: Option<&mut File>, most: u64) -> Result<String, &'static str> {
    let (mut h, mut b, mut n) = (Sha256::new(), vec![0; 1 << 16], 0u64);
    loop {
        let k = from.read(&mut b).map_err(|_| "wrong file")?;
        if k == 0 { break }
        n += k as u64;
        if n > most { return Err("wrong file") }
        h.update(&b[..k]);
        if let Some(f) = to.as_deref_mut() { f.write_all(&b[..k]).map_err(|_| "no space")? }
    }
    Ok(h.finalize().iter().map(|x| format!("{x:02x}")).collect())
}
/// Deletes a pack, but not what another pack still needs.
pub fn remove(dir: &Path, pack: &str) {
    let keep: Vec<&str> = items().iter().filter(|i| i.pack != pack).map(|i| i.pack).filter(|p| ready(dir, p)).collect();
    let needed: Vec<&str> = items().iter().filter(|i| keep.contains(&i.pack)).map(|i| i.name).collect();
    for i in items().iter().filter(|i| i.pack == pack && !needed.contains(&i.name)) { let _ = std::fs::remove_file(dir.join(i.name)); }
}
/// What to recognise with: `lang` is one code, or "" for every language that is on the device, Mongolian first.
pub fn setup(dir: &Path, lang: &str, words: Vec<String>, threads: usize) -> Option<Setup> {
    let mut langs: Vec<Lang> = items().iter().filter(|i| !i.langs.is_empty() && ready(dir, i.pack))
        .flat_map(|i| i.langs.iter().map(|l| Lang { code: l.to_string(), model: dir.join(i.name) }).collect::<Vec<_>>()).collect();
    if !lang.is_empty() { langs.retain(|l| l.code == lang) }
    let at = |n: &str| -> PathBuf { dir.join(n) };
    (!langs.is_empty()).then(|| Setup { langs, vad: at("silero_vad.onnx"), lid: at("tinylid.bin"), words: words.into_iter().take(64).collect(), threads })
}
