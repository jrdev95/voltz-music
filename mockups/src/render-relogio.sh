#!/bin/bash
cd "$(dirname "$0")"; P="$(cygpath -m "${TMPDIR:-/tmp}")/mock-chrome"
for t in glass:hyperos-liquid-glass nothing:nothing-os m3:material-3-expressive; do "/c/Program Files/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --user-data-dir="$P" --allow-file-access-from-files --hide-scrollbars --force-device-scale-factor=2.5 --window-size=1240,400 --virtual-time-budget=12000 --screenshot="$(cd .. && pwd -W)/relogio-${t#*:}.png" "file:///$(pwd -W)/relogio.html?theme=${t%:*}" 2>&1 | grep written; done
