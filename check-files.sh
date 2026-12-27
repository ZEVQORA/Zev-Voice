set -eo pipefail
url=$1
curl -fsS "$url/" -o /tmp/home
grep -Fq "/downloads/Zev-Voice-0.17-Android-Preview.apk" /tmp/home
curl -fsS "$url/iphone" -o /tmp/guide
grep -Fq '/downloads/Zev-Voice-0.15-iPhone.ipa' /tmp/guide
curl -fsS "$url/updates/android.json" | grep -F '0.16-Android.apk'
curl -fsS "$url/updates/iphone.json" | grep -F '0.15-iPhone.ipa'
for f in Zev-Voice-0.17-Android-Preview.apk Zev-Voice-0.15-iPhone.ipa Zev-Voice-0.16-Android.apk; do
  curl -fsSL --retry 2 -D /tmp/fileheaders "$url/downloads/$f" -o "$f"
  grep -iF "content-disposition: attachment; filename=\"$f\"" /tmp/fileheaders
done
sha256sum -c - <<EOF
02bc1f71ca0c70c58b003d582e840d0ff1df391ce15ff50113b08a973631a3e0  Zev-Voice-0.17-Android-Preview.apk
e18b079dd7f991e9891c7468652b8c371a2f5b7151bc945cb9b8e99393bdfaea  Zev-Voice-0.15-iPhone.ipa
1c4db4fa5f0a0952d90dff77e871f0627c9a47528e04b35a2ae889e82aba5f1d  Zev-Voice-0.16-Android.apk
EOF
