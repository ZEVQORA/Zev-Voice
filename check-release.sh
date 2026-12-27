set -eo pipefail
url=$1
curl -fsS --retry 6 --retry-connrefused --retry-delay 2 "$url/" -o /tmp/zev-home
grep -Fq 'href="/downloads/Zev-Voice-0.16-Android.apk"' /tmp/zev-home
grep -Fq 'href="/downloads/Zev-Voice-0.16-iPhone.ipa"' /tmp/zev-home
if grep -Fq 'Android-Preview.apk' /tmp/zev-home; then exit 1; fi
curl -fsS "$url/iphone" -o /tmp/guide
grep -Fq '/downloads/Zev-Voice-0.16-iPhone.ipa' /tmp/guide
curl -fsS "$url/updates/android.json" | grep -F '0.16-Android.apk'
curl -fsS "$url/updates/iphone.json" | grep -F '0.16-iPhone.ipa'
for f in Zev-Voice-0.16-iPhone.ipa Zev-Voice-0.16-Android.apk; do
  curl -fsSL --retry 2 -D /tmp/fileheaders "$url/downloads/$f" -o "$f"
  grep -iF "content-disposition: attachment; filename=\"$f\"" /tmp/fileheaders
done
sha256sum -c - <<EOF
62acae9813d1221b5d5a0b67c628103fa4c3aef11fae558956804f0e517ff07c  Zev-Voice-0.16-iPhone.ipa
1c4db4fa5f0a0952d90dff77e871f0627c9a47528e04b35a2ae889e82aba5f1d  Zev-Voice-0.16-Android.apk
EOF