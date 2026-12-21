#!/bin/sh
# Runs on the emulator: installs nothing (caller installs), launches the app and
# fails if the process does not stay alive or logs a FATAL EXCEPTION.
set -e
adb logcat -c
adb shell monkey -p com.operagram.messenger -c android.intent.category.LAUNCHER 1 || true
sleep 20
adb shell pidof com.operagram.messenger > pid.txt || true
adb logcat -d -v threadtime > logcat.txt
if grep -q "FATAL EXCEPTION" logcat.txt; then
  echo "=== APP CRASHED ON LAUNCH ==="
  grep -A 80 "FATAL EXCEPTION" logcat.txt | head -160
  exit 1
fi
if [ ! -s pid.txt ]; then
  echo "=== APP NOT RUNNING AFTER LAUNCH ==="
  tail -200 logcat.txt
  exit 1
fi
echo "=== APP RUNNING, NO CRASH ON LAUNCH (pid $(cat pid.txt)) ==="
