#!/bin/bash
# Cuenta on screens like OnePlus phones: OnePlus 5 (1080×1920, 16:9) … OnePlus 12 (1440×3168).
adb shell settings put global hide_error_dialogs 1
adb install -r cuenta/build/outputs/apk/debug/cuenta-debug.apk || exit 1
adb shell getprop ro.build.version.sdk
P=com.davacada.cuenta/.CuentaActivity
run() { # name size density
  adb shell wm size $2; adb shell wm density $3; sleep 2
  adb shell am start -S -n $P --es sum "$4" --es lang sl --ei thing $5 >/dev/null; sleep 6
  adb exec-out screencap -p > $1.png
}
run op5_add 1080x1920 420 "8+7" 0
run op5_mul 1080x1920 420 "4×5" 1
run op5_div 1080x1920 420 "17÷3" 12
run op5_big 1080x1920 420 "236+148" 3
run op7_mul 1080x2340 400 "4×5" 1
run op12_div 1440x3168 560 "17÷3" 12
adb shell wm size reset; adb shell wm density reset
for f in op*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime: E" | head -20
