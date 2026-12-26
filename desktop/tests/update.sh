#!/bin/sh
# Linux and Mac: an installed older version finds the new one, refuses it under a false version number, and replaces
# itself. The keys, the site and the older version are made here and thrown away.
# Usage: sh desktop/tests/update.sh <new .deb or .app.tar.gz>
set -eu
new=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
t=$(mktemp -d); site=$t/site; mkdir "$site"
tauri() { npx -y @tauri-apps/cli@2.13.1 "$@"; }
tauri signer generate --ci -p test -w "$t/key" > /dev/null
case "$new" in
  *.deb) kind=deb; os=linux-x86_64-deb; file=new.deb; target= ;;
  *) kind=app; os="darwin-$(uname -m | sed s/arm64/aarch64/)"; file=new.app.tar.gz; target="--target universal-apple-darwin" ;;
esac
cp "$new" "$site/$file"
tauri signer sign -f "$t/key" -p test --app-version "$version" "$site/$file" > /dev/null
cat > "$t/old.json" <<J
{ "version": "0.0.1", "plugins": { "updater": { "endpoints": ["http://127.0.0.1:4777/desktop.json"], "dangerousInsecureTransportProtocol": true, "pubkey": "$(cat "$t/key.pub")" } } }
J
# shellcheck disable=SC2086
ZEV_UPDATE_QUIET=4 tauri build $target --bundles $kind --config "$t/old.json"
offer() { printf '{"version":"%s","platforms":{"%s":{"url":"http://127.0.0.1:4777/%s","signature":"%s"}}}' "$1" "$os" "$file" "$(cat "$site/$file.sig")" > "$site/desktop.json"; }
if [ $kind = deb ]; then
  sudo=$(command -v sudo || true)
  $sudo dpkg -i target/release/bundle/deb/*_0.0.1_*.deb
  # In place of the window that asks for the password.
  mkdir "$t/bin"; printf '#!/bin/sh\nexec %s "$@"\n' "$sudo" > "$t/bin/pkexec"; chmod +x "$t/bin/pkexec"
  installed() { dpkg-query -W -f '${Version}' zev-voice; }
  # A screen and a message bus that outlive the app, as on a real computer: it closes and starts again.
  Xvfb :77 -screen 0 1280x800x24 > /dev/null 2>&1 & screen=$!
  eval "$(dbus-launch --sh-syntax)"
  start() { DISPLAY=:77 PATH="$t/bin:$PATH" zev-voice --hidden > "$t/app.log" 2>&1 & }
else
  app="/Applications/Zev Voice.app"
  rm -rf "$app"; cp -R "target/universal-apple-darwin/release/bundle/macos/Zev Voice.app" /Applications/
  installed() { plutil -extract CFBundleShortVersionString raw "$app/Contents/Info.plist"; }
  start() { open "$app" --args --hidden; }
fi
stop() { pkill -x zev-voice || true; sleep 2; }
python3 -m http.server 4777 --bind 127.0.0.1 --directory "$site" > "$t/site.log" 2>&1 & server=$!
trap 'kill $server ${screen:-} ${DBUS_SESSION_BUS_PID:-}; pkill -x zev-voice || true' EXIT
stop
[ "$(installed)" = 0.0.1 ]
offer 9.9.9
# Python on a Mac can take half a minute to open the site.
i=0; until curl -fs -o /dev/null http://127.0.0.1:4777/desktop.json; do i=$((i+1)); [ $i -lt 60 ] || { echo "The test site did not open"; exit 1; }; sleep 1; done
start
i=0; until grep -q "$file" "$t/site.log" || [ $i -ge 60 ]; do i=$((i+1)); sleep 1; done
sleep 15
grep -q "$file" "$t/site.log" || { echo "It never asked for the file"; cat "$t/site.log" "$t/app.log"; pgrep -fl zev-voice; exit 1; }
[ "$(installed)" = 0.0.1 ] || { echo "It took a file signed for another version"; exit 1; }
echo "A false version number is refused"
stop; offer "$version"; start
i=0; until [ "$(installed 2>/dev/null)" = "$version" ]; do i=$((i+1)); [ $i -lt 60 ] || { echo "Still $(installed)"; cat "$t/site.log" "$t/app.log"; exit 1; }; sleep 1; done
sleep 6
pgrep -x zev-voice > /dev/null || { echo "It did not start again"; cat "$t/app.log"; exit 1; }
[ $kind = deb ] || codesign --verify --deep --strict "$app"
echo "Updated itself from 0.0.1 to $version and started again"
