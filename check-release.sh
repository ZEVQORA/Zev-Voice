set -eo pipefail
url=$1
curl -fsS --retry 6 --retry-connrefused --retry-delay 2 "$url/" -o /tmp/zev-home
grep -Fq 'href="/downloads/Zev-Voice-0.18-Android.apk"' /tmp/zev-home
grep -Fq 'href="/downloads/Zev-Voice-0.16-iPhone.ipa"' /tmp/zev-home
if grep -Fq 'Android-Preview.apk' /tmp/zev-home; then exit 1; fi
curl -fsS "$url/iphone" -o /tmp/guide
grep -Fq '/downloads/Zev-Voice-0.16-iPhone.ipa' /tmp/guide
curl -fsS "$url/updates/android.json" | grep -F '0.18-Android.apk'
curl -fsS "$url/updates/iphone.json" | grep -F '0.16-iPhone.ipa'
for f in Zev-Voice-0.16-iPhone.ipa Zev-Voice-0.18-Android.apk; do
  curl -fsSL --retry 2 -D /tmp/fileheaders "$url/downloads/$f" -o "$f"
  grep -iF "content-disposition: attachment; filename=\"$f\"" /tmp/fileheaders
done
sha256sum -c - <<EOF
62acae9813d1221b5d5a0b67c628103fa4c3aef11fae558956804f0e517ff07c  Zev-Voice-0.16-iPhone.ipa
9fc13d36a05ad0b78126774e3a9f87f727e5282843e815c4a9154ba8176f33f8  Zev-Voice-0.18-Android.apk
EOF
curl -fsS "$url/updates/android.json" | python3 -c 'import json,sys; m=json.load(sys.stdin); assert m["code"]==18 and m["sha256"]=="9fc13d36a05ad0b78126774e3a9f87f727e5282843e815c4a9154ba8176f33f8"'
tools="$ANDROID_HOME/build-tools/35.0.0"
apk=Zev-Voice-0.18-Android.apk
"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/apksigner" verify --verbose --print-certs "$apk" | grep -F "certificate SHA-256 digest: 1d1ab997227497f417d60afcad8705e25bd65194cf93d9b655c430000f9c92fd"
"$tools/aapt" dump badging "$apk" > /tmp/apkmeta
grep -F "name='com.zevqora.zevvoice' versionCode='18' versionName='0.18'" /tmp/apkmeta
grep -F "application-label:'Zev Voice'" /tmp/apkmeta
