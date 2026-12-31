#!/bin/sh
# Speech without the internet on a real Android: an emulator, or a phone by USB with debugging on. Installs the QA app, turns
# airplane mode on, lets the app's own service hear one sentence and puts airplane mode back.
#   ZEV_MODELS=<folder of scripts/voices.py> sh android/tests/offline.sh
# First: sh android/native.sh, gradle -p android :app:assembleDebug :app:assembleDebugAndroidTest
set -e
cd "$(dirname "$0")/../.."
: "${ZEV_MODELS:?the folder scripts/voices.py made}"
out=android/app/build/outputs/apk; there=/data/local/tmp/zev-voices
adb install -r -g "$(ls $out/debug/*.apk | head -1)"; adb install -r "$(ls $out/androidTest/debug/*.apk | head -1)"
adb shell mkdir -p $there; for f in mn.tzf en-ru-uk.tzf silero_vad.onnx tinylid.bin; do adb push "$ZEV_MODELS/$f" $there/ >/dev/null; done
adb push native/zev-asr/tests/mn.wav $there/ >/dev/null; adb shell chmod -R a+rX $there
adb shell cmd connectivity airplane-mode enable; trap 'adb shell cmd connectivity airplane-mode disable; adb shell rm -r '$there EXIT; sleep 5
adb shell am instrument -w -e from $there com.zevqora.zevvoice.qa.test/com.zevqora.zevvoice.OfflineOnDevice | tee /tmp/zev-offline.txt
grep -q "offline: ok" /tmp/zev-offline.txt
