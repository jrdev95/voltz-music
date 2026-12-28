#!/bin/bash
cd "$(dirname "$0")"; P="$(cygpath -m "${TMPDIR:-/tmp}")/mock-chrome"
for m in dark:escuro light:claro; do "/c/Program Files/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --user-data-dir="$P" --allow-file-access-from-files --hide-scrollbars --force-device-scale-factor=2 --window-size=1560,1090 --virtual-time-budget=12000 --screenshot="$(cd .. && pwd -W)/hyperos-player-opcoes-${m#*:}.png" "file:///$(pwd -W)/index.html?theme=glass&view=opcoes&mode=${m%:*}" 2>&1 | grep written; done
