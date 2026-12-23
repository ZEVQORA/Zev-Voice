#!/bin/sh
# Standalone Android beta. Uses the OS voice service. No Firebase, API or network permission.
set -eu
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?}" "${ANDROID_BUILD_TOOLS:?}" "${BETA_KEYSTORE:?}" "${BETA_PASS_FILE:?}"
output="${1:-$PWD/Zev-Voice-0.7-beta.apk}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
bt="$ANDROID_BUILD_TOOLS"
mkdir -p "$work/classes" "$work/dex"
"$bt/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
sed -e 's/<manifest /<manifest package="com.zevqora.zevvoice" /' -e 's/${appLabel}/Zev Voice Beta/g' \
    -e '/android.permission.INTERNET/d' -e '/ZEV_API_BASE_URL/d' -e '/ZEV_FIREBASE_KEY/d' \
    -e '/<application /i\    <queries><intent><action android:name="android.speech.RecognitionService"/></intent></queries>' \
    app/src/main/AndroidManifest.xml > "$work/AndroidManifest.xml"
"$bt/aapt2" link -I "$ANDROID_JAR" --manifest "$work/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --rename-manifest-package com.zevqora.zevvoice.beta --version-code 7 --version-name 0.7-beta --java "$work/gen" --custom-package com.zevqora.zevvoice -A ../shared -o "$work/unsigned.apk" "$work/resources.zip"
cat > "$work/Compile.java" <<'JAVA'
import javax.tools.ToolProvider;
class Compile { public static void main(String[] args) { System.exit(ToolProvider.getSystemJavaCompiler().run(null,null,null,args)); } }
JAVA
java "$work/Compile.java" -Xlint:-options -source 17 -target 17 -encoding UTF-8 -classpath "$ANDROID_JAR" -d "$work/classes" $(find app/src/main/java "$work/gen" -name '*.java')
(cd "$work/classes" && zip -qr "$work/classes.jar" .)
"$bt/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$work/dex" "$work/classes.jar"
(cd "$work/dex" && zip -q "$work/unsigned.apk" classes.dex)
"$bt/zipalign" -p -f 4 "$work/unsigned.apk" "$work/aligned.apk"
"$bt/apksigner" sign --ks "$BETA_KEYSTORE" --ks-pass "file:$BETA_PASS_FILE" --v4-signing-enabled false --out "$output" "$work/aligned.apk"
"$bt/apksigner" verify --verbose "$output"
"$bt/aapt2" dump badging "$output" > "$work/info"
grep -F "package: name='com.zevqora.zevvoice.beta'" "$work/info"
grep -F "uses-permission: name='android.permission.RECORD_AUDIO'" "$work/info"
if grep -Eq 'application-debuggable|android.permission.INTERNET' "$work/info"; then exit 1; fi
