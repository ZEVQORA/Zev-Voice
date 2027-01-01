//! For Swift: ios/Sources/ZevASR/include/zev_asr.h. Every text is UTF-8 and is given back with zev_free.
use crate::{desk, store};
use std::ffi::{c_char, CStr, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

unsafe fn text(p: *const c_char) -> String { if p.is_null() { String::new() } else { CStr::from_ptr(p).to_string_lossy().into_owned() } }
fn give(s: String) -> *mut c_char { CString::new(s.replace('\0', "")).map_or(std::ptr::null_mut(), CString::into_raw) }
fn safe<T>(or: T, f: impl FnOnce() -> T) -> T { catch_unwind(AssertUnwindSafe(f)).unwrap_or(or) }

/// # Safety
/// Texts are null or end with a zero.
#[no_mangle] pub unsafe extern "C" fn zev_warm(dir: *const c_char, lang: *const c_char, threads: i32) -> bool { let (d, l) = (text(dir), text(lang)); safe(false, || desk::warm(&d, &l, threads.max(1) as usize)) }
/// # Safety
/// Texts are null or end with a zero.
#[no_mangle] pub unsafe extern "C" fn zev_start(dir: *const c_char, lang: *const c_char, words: *const c_char, threads: i32) -> i64 { let (d, l, w) = (text(dir), text(lang), text(words)); safe(0, || desk::start(&d, &l, &w, threads.max(1) as usize)) }
/// # Safety
/// `sound` holds `n` samples, 16 kHz, one channel.
#[no_mangle] pub unsafe extern "C" fn zev_push(id: i64, sound: *const i16, n: usize) { if sound.is_null() { return } let a: Vec<f32> = std::slice::from_raw_parts(sound, n).iter().map(|x| *x as f32 / 32768.0).collect(); safe((), || desk::push(id, &a)) }
#[no_mangle] pub extern "C" fn zev_finish(id: i64) -> *mut c_char { give(safe("-model".into(), || desk::finish(id))) }
#[no_mangle] pub extern "C" fn zev_cancel(id: i64) { safe((), || desk::cancel(id)) }
#[no_mangle] pub extern "C" fn zev_rest() { safe((), desk::rest) }
/// # Safety
/// Texts are null or end with a zero.
#[no_mangle] pub unsafe extern "C" fn zev_ready(dir: *const c_char, pack: *const c_char) -> bool { let (d, p) = (text(dir), text(pack)); store::ready(Path::new(&d), &p) }
/// Null when it is in its place, otherwise why not: "wrong file", "no space".
/// # Safety
/// Texts are null or end with a zero.
#[no_mangle] pub unsafe extern "C" fn zev_install(dir: *const c_char, name: *const c_char, got: *const c_char) -> *mut c_char {
    let (d, n, g) = (text(dir), text(name), text(got));
    match safe(Err("wrong file"), || store::install(Path::new(&d), &n, Path::new(&g))) { Ok(()) => std::ptr::null_mut(), Err(e) => give(e.into()) }
}
/// # Safety
/// Texts are null or end with a zero.
#[no_mangle] pub unsafe extern "C" fn zev_remove(dir: *const c_char, pack: *const c_char) { let (d, p) = (text(dir), text(pack)); desk::rest(); store::remove(Path::new(&d), &p) }
/// # Safety
/// `s` came from here and was not given back before.
#[no_mangle] pub unsafe extern "C" fn zev_free(s: *mut c_char) { if !s.is_null() { drop(CString::from_raw(s)) } }
