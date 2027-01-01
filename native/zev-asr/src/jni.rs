//! For Android: Offline.java. The same functions as ffi.rs.
use crate::{desk, store};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

fn text(e: &mut JNIEnv, s: &JString) -> String { if s.is_null() { String::new() } else { e.get_string(s).map(String::from).unwrap_or_default() } }
fn give(e: &mut JNIEnv, s: &str) -> jstring { e.new_string(s).map_or(std::ptr::null_mut(), |s| s.into_raw()) }
fn safe<T>(or: T, f: impl FnOnce() -> T) -> T { catch_unwind(AssertUnwindSafe(f)).unwrap_or(or) }

#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_warm(mut e: JNIEnv, _: JClass, dir: JString, lang: JString, threads: jint) -> jboolean { let (d, l) = (text(&mut e, &dir), text(&mut e, &lang)); safe(false, || desk::warm(&d, &l, threads.max(1) as usize)) as jboolean }
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_start(mut e: JNIEnv, _: JClass, dir: JString, lang: JString, words: JString, threads: jint) -> jlong { let (d, l, w) = (text(&mut e, &dir), text(&mut e, &lang), text(&mut e, &words)); safe(0, || desk::start(&d, &l, &w, threads.max(1) as usize)) }
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_push(e: JNIEnv, _: JClass, id: jlong, pcm: JByteArray, n: jint) {
    let have = e.get_array_length(&pcm).unwrap_or(0);
    let mut b = vec![0i8; n.clamp(0, have) as usize];
    if e.get_byte_array_region(&pcm, 0, &mut b).is_err() { return }
    let a: Vec<f32> = b.chunks_exact(2).map(|x| i16::from_le_bytes([x[0] as u8, x[1] as u8]) as f32 / 32768.0).collect();
    safe((), || desk::push(id, &a))
}
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_finish(mut e: JNIEnv, _: JClass, id: jlong) -> jstring { let r = safe("-model".into(), || desk::finish(id)); give(&mut e, &r) }
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_cancel(_: JNIEnv, _: JClass, id: jlong) { safe((), || desk::cancel(id)) }
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_rest(_: JNIEnv, _: JClass) { safe((), desk::rest) }
#[no_mangle] pub extern "system" fn Java_com_zevqora_zevvoice_Offline_install(mut e: JNIEnv, _: JClass, dir: JString, name: JString, got: JString) -> jstring {
    let (d, n, g) = (text(&mut e, &dir), text(&mut e, &name), text(&mut e, &got));
    match safe(Err("wrong file"), || store::install(Path::new(&d), &n, Path::new(&g))) { Ok(()) => std::ptr::null_mut(), Err(w) => give(&mut e, w) }
}
