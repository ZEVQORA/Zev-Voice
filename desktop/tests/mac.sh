#!/bin/sh
# On a real Mac: the disk image opens, the app is signed as built, runs on both kinds of Mac and starts every time.
# Usage: sh desktop/tests/mac.sh <folder for pictures> <Zev Voice.dmg>
set -eu
mkdir -p "$1"
hdiutil attach -nobrowse -quiet -mountpoint /tmp/zev "$2"
cp -R "/tmp/zev/Zev Voice.app" /Applications/
hdiutil detach -quiet /tmp/zev
app="/Applications/Zev Voice.app"
codesign --verify --deep --strict "$app"
lipo "$app/Contents/MacOS/zev-voice" -verify_arch arm64 x86_64
plutil -extract NSMicrophoneUsageDescription raw "$app/Contents/Info.plist"
codesign -d --entitlements - "$app" 2>/dev/null | grep -q audio-input
cat > /tmp/windows.swift <<'S'
import CoreGraphics
let all = CGWindowListCopyWindowInfo([.optionOnScreenOnly], kCGNullWindowID) as? [[String: Any]] ?? []
print(all.filter { ($0["kCGWindowOwnerName"] as? String) == "Zev Voice" && ($0["kCGWindowLayer"] as? Int) == 0 }.count)
S
swiftc -o /tmp/windows /tmp/windows.swift
for n in 1 2 3 4 5 6 7 8; do
  open "$app"
  i=0; until [ "$(/tmp/windows)" -ge 1 ]; do i=$((i+1)); [ $i -lt 40 ] || { screencapture -x "$1/app.png"; echo "No window (start $n)"; exit 1; }; sleep 0.5; done
  [ "$n" = 8 ] || { pkill -x zev-voice; sleep 1; }
done
sleep 6
screencapture -x "$1/app.png"
pgrep -x zev-voice > /dev/null || { echo "The app closed by itself"; exit 1; }
echo "Opened 8 of 8 times"
