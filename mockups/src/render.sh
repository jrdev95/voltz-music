#!/bin/bash
# Gera os seis PNGs a partir de index.html
cd "$(dirname "$0")"; B="file:///$(pwd -W)/index.html"; O="$(cd .. && pwd -W)"; P="$(cygpath -m "${TMPDIR:-/tmp}")/mock-chrome"
for t in glass:hyperos-liquid-glass nothing:nothing-os m3:material-3-expressive; do for m in dark:escuro light:claro; do
"/c/Program Files/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --user-data-dir="$P" --allow-file-access-from-files --hide-scrollbars --force-device-scale-factor=2 --window-size=1080,1040 --virtual-time-budget=12000 --screenshot="$O/${t#*:}-${m#*:}.png" "$B?theme=${t%:*}&mode=${m%:*}" 2>&1 | grep -i written
done; done
