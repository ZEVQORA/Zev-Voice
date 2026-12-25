#!/bin/sh
# Internal, signed build of the authenticated Zev Voice client.
set -eu
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?}" "${ANDROID_BUILD_TOOLS:?}" "${BETA_KEYSTORE:?}" "${BETA_PASS_FILE:?}"
output="${1:-$PWD/Zev-Voice-0.8-team.apk}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
bt="$ANDROID_BUILD_TOOLS"
mkdir -p "$work/classes" "$work/dex"
"$bt/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
python3 - "$work/AndroidManifest.xml" <<'PY'
import json,os,sys,re
from pathlib import Path
saved=Path('../firebase/web-key.txt')
key=saved.read_text().strip() if saved.exists() else ''
if os.getenv('ZEV_FIREBASE_CLIENT_CONFIG'):
    cfg=json.loads(Path(os.environ['ZEV_FIREBASE_CLIENT_CONFIG']).read_text())
    if cfg.get("projectId")!='zev-voice' or not re.fullmatch(r'AIza[\w-]{35}',cfg.get('apiKey',''),re.ASCII):
        sys.exit('Expected the restricted zev-voice Firebase Web SDK configuration')
    key=cfg['apiKey']
src=Path('app/src/main/AndroidManifest.xml').read_text()
src=src.replace('<manifest ','<manifest package="com.zevqora.zevvoice" ').replace('${appLabel}','Zev Voice Team')
src=src.replace('${zevApiBaseUrl}','https://zev-voice-api-lovat.vercel.app').replace('${zevFirebaseKey}',key)
Path(sys.argv[1]).write_text(src)
PY
"$bt/aapt2" link -I "$ANDROID_JAR" --manifest "$work/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --rename-manifest-package com.zevqora.zevvoice.team --version-code 8 --version-name 0.8-team --java "$work/gen" --custom-package com.zevqora.zevvoice -A ../shared -o "$work/unsigned.apk" "$work/resources.zip"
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
grep -F "package: name='com.zevqora.zevvoice.team'" "$work/info"
grep -F "uses-permission: name='android.permission.RECORD_AUDIO'" "$work/info"
if grep -Eq 'application-debuggable' "$work/info"; then exit 1; fi
grep -F "uses-permission: name='android.permission.INTERNET'" "$work/info"
"$bt/aapt2" dump xmltree "$output" --file AndroidManifest.xml |grep -qF "https://zev-voice-api-lovat.vercel.app"
