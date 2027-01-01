//! Speech to text on the device. One core for Android (jni.rs), the iPhone (ffi.rs) and the desktop app (as a crate).
pub mod audio;
pub mod desk;
pub mod engine;
pub mod ffi;
#[cfg(feature = "jni")]
pub mod jni;
pub mod numbers;
pub mod spoken;
pub mod store;
pub mod text;
pub mod words;
pub use tinyasr;
