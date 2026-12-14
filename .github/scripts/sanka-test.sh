#!/bin/bash
# Sanka: the lock screen (preview, no PIN), at rest, with digits typed, and lit by a recognised finger.
adb shell settings put global hide_error_dialogs 1
adb install -r sanka/build/outputs/apk/debug/sanka-debug.apk || exit 1
P=com.davacada.sanka/.SankaActivity
adb shell am start -n $P >/dev/null; sleep 8; adb shell am force-stop com.davacada.sanka; sleep 2
for m in lock lock-typed lock-lit; do
  adb shell am start -S -n $P --es preview $m >/dev/null; sleep 5
  [ $m = lock-lit ] && sleep 0
  adb exec-out screencap -p > s_$m.png; ls -la s_$m.png
done
adb logcat -d | grep -a -A12 "FATAL EXCEPTION" | head -30
for f in s_*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y z_$f; echo "BEGIN-$f"; base64 -w0 z_$f; echo; echo "END-$f"; done
