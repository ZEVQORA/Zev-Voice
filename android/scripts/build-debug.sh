#!/usr/bin/env sh
# Node-free fallback for Linux with JDK 17+ and Android SDK command-line tools.
set -eu
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?Set path to Android 35 android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set path to Android build-tools 35 directory}"
: "${ZEV_DEBUG_KEYSTORE:?Set a test keystore with androiddebugkey and the standard Android debug password}"
output="${1:-$PWD/ZEV-Voice-Android-0.6-qa.apk}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
bt="$ANDROID_BUILD_TOOLS"
mkdir -p "$work/classes" "$work/dex"
"$bt/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
api="${ZEV_API_BASE_URL:-http://10.0.2.2:8000}"
sed -e 's/<manifest /<manifest package="com.zevqora.zevvoice" /' -e 's/\${appLabel}/ZEV Voice QA/g' \
    -e "s|\\\${zevApiBaseUrl}|$api|g" -e "s|\\\${zevFirebaseKey}|${ZEV_FIREBASE_WEB_KEY:-}|g" app/src/main/AndroidManifest.xml > "$work/AndroidManifest.xml"
"$bt/aapt2" link -I "$ANDROID_JAR" --manifest "$work/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --rename-manifest-package com.zevqora.zevvoice.qa --version-code 6 --version-name 0.6-qa --java "$work/gen" --custom-package com.zevqora.zevvoice -A ../shared --debug-mode -o "$work/unsigned.apk" "$work/resources.zip"
cat > "$work/Compile.java" <<'JAVA'
import javax.tools.ToolProvider;
class Compile { public static void main(String[] args) { System.exit(ToolProvider.getSystemJavaCompiler().run(null,null,null,args)); } }
JAVA
java "$work/Compile.java" -Xlint:-options -source 17 -target 17 -encoding UTF-8 -classpath "$ANDROID_JAR" -d "$work/classes" $(find app/src/main/java "$work/gen" -name '*.java')
(cd "$work/classes" && zip -qr "$work/classes.jar" .)
"$bt/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$work/dex" "$work/classes.jar"
(cd "$work/dex" && zip -q "$work/unsigned.apk" classes.dex)
"$bt/zipalign" -p -f 4 "$work/unsigned.apk" "$work/aligned.apk"
"$bt/apksigner" sign --ks "$ZEV_DEBUG_KEYSTORE" --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out "$output" "$work/aligned.apk"
"$bt/apksigner" verify --verbose "$output"
