#!/bin/sh
# Builds the recogniser for the iPhone from native/zev-asr into ios/Native. Needs Rust; on Linux only for a real iPhone (xtool).
#   sh ios/native.sh [iphoneos] [iphonesimulator]
set -e
cd "$(dirname "$0")/../native/zev-asr"
[ $# -gt 0 ] || { if [ "$(uname)" = Darwin ]; then set -- iphoneos iphonesimulator; else set -- iphoneos; fi; }
T=${ZEV_TARGET_DIR:-target}
make() { rustup target add "$1" >/dev/null 2>&1 || true; IPHONEOS_DEPLOYMENT_TARGET=17.0 cargo rustc --release --locked --lib --crate-type staticlib --target "$1" --target-dir "$T"; }
for sdk; do
  out=../../ios/Native/$sdk; mkdir -p "$out"
  case $sdk in
    iphoneos) make aarch64-apple-ios; cp "$T/aarch64-apple-ios/release/libzev_asr.a" "$out/" ;;
    iphonesimulator) make aarch64-apple-ios-sim; make x86_64-apple-ios
      lipo -create "$T/aarch64-apple-ios-sim/release/libzev_asr.a" "$T/x86_64-apple-ios/release/libzev_asr.a" -output "$out/libzev_asr.a" ;;
    *) echo "unknown: $sdk"; exit 1 ;;
  esac
  ls -l "$out/libzev_asr.a"
done
