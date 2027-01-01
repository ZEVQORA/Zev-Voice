#!/bin/sh
# Builds the recogniser for Android from native/zev-asr into app/src/main/jniLibs. Needs Rust and the NDK: ANDROID_NDK_HOME.
#   sh android/native.sh [abi ...]
# All four kinds of phone, or an older one could not install the app any more; speaking without the internet is offered on 64-bit ones.
set -e
cd "$(dirname "$0")/../native/zev-asr"
: "${ANDROID_NDK_HOME:?the folder of the NDK}"
BIN=$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
[ $# -gt 0 ] || set -- arm64-v8a x86_64 armeabi-v7a x86
for abi; do
  case $abi in
    arm64-v8a) t=aarch64-linux-android c=$t ;; x86_64) t=x86_64-linux-android c=$t ;;
    armeabi-v7a) t=thumbv7neon-linux-androideabi c=armv7a-linux-androideabi ;; x86) t=i686-linux-android c=$t ;;
    *) echo "unknown: $abi"; exit 1 ;;
  esac
  up=$(echo $t | tr a-z- A-Z_)
  # 16 KB pages: newer phones and Google Play want them.
  env "CARGO_TARGET_${up}_LINKER=$BIN/${c}26-clang" "CARGO_TARGET_${up}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,--build-id=none" \
    cargo rustc --release --lib --crate-type cdylib --features jni --target $t ${ZEV_TARGET_DIR:+--target-dir "$ZEV_TARGET_DIR"}
  out=../../android/app/src/main/jniLibs/$abi; mkdir -p $out
  cp "${ZEV_TARGET_DIR:-target}/$t/release/libzev_asr.so" $out/
  ls -l $out/libzev_asr.so
done
