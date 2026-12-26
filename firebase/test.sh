#!/bin/sh
# Runs firestore.rules in Google's Firestore emulator (Java 21+, downloaded once, 60 MB). No account, no real project.
set -eu
cd "$(dirname "$0")/.."
version=1.19.8; port=${PORT:-8787}; dir=${EMULATOR_DIR:-$HOME/.cache/firebase/emulators}; jar="$dir/cloud-firestore-emulator-v$version.jar"
mkdir -p "$dir"
[ -s "$jar" ] || { curl -fsSL "https://storage.googleapis.com/firebase-preview-drop/emulator/cloud-firestore-emulator-v$version.jar" -o "$jar.part" && mv "$jar.part" "$jar"; }
log=$(mktemp); java -jar "$jar" --host 127.0.0.1 --port "$port" --rules firebase/firestore.rules > "$log" 2>&1 & pid=$!
trap 'kill $pid 2>/dev/null || true; rm -f "$log"' EXIT
i=0; until curl -s "http://127.0.0.1:$port/" > /dev/null; do i=$((i+1)); [ $i -lt 60 ] || { cat "$log"; exit 1; }; sleep 0.5; done
FIRESTORE_EMULATOR_HOST=127.0.0.1:$port "${PYTHON:-python3}" -m pytest -q tests/test_firebase.py || { cat "$log" | tail -40; exit 1; }
