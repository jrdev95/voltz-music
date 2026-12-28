#!/bin/bash
cd "$(dirname "$0")"; P="$(cygpath -m "${TMPDIR:-/tmp}")/mock-chrome"
for t in glass:hyperos-liquid-glass nothing:nothing-os m3:material-3-expressive; do "/c/Program Files/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --user-data-dir="$P" --allow-file-access-from-files --hide-scrollbars --force-device-scale-factor=2 --window-size=1080,1040 --virtual-time-budget=12000 --screenshot="$(cd .. && pwd -W)/equalizador-${t#*:}.png" "file:///$(pwd -W)/eq.html?theme=${t%:*}" 2>&1 | grep written; done
