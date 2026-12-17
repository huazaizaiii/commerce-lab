#!/bin/bash
set -eu
profile=$(mktemp -d)
chrome=${CHROME:-/Applications/Google Chrome.app/Contents/MacOS/Google Chrome}
for i in $(seq "${1:-0}" "${2:-7}"); do
 "$chrome" --headless --no-first-run --disable-background-networking --disable-extensions --user-data-dir="$profile" --hide-scrollbars --window-size=1480,1000 --screenshot="$PWD/screenshots/v$i.png" "file://$PWD/dashboard.html#$i" 2>>"$profile/capture.log"
 test -s "screenshots/v$i.png"
done
