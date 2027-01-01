#!/usr/bin/env bash
set -euo pipefail
exec > >(tee install-result.txt) 2>&1
adb install --no-streaming OperaGram.apk
if [[ -f previous/OperaGram.apk ]]; then
  adb uninstall com.operagram.messenger
  adb install --no-streaming previous/OperaGram.apk
  adb install --no-streaming -r OperaGram.apk
fi
