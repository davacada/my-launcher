#!/bin/bash
adb shell settings put global hide_error_dialogs 1
adb install -r cuenta/build/outputs/apk/debug/cuenta-debug.apk
P=com.davacada.cuenta/.CuentaActivity
shot() { adb shell am start -S -n $P "$@" >/dev/null; sleep 5; }
shot --es sum "3+2" --es lang sl --ei thing 0; adb exec-out screencap -p > k1.png
shot --es sum "7−3" --es lang sl --ei thing 2; adb exec-out screencap -p > k2.png
shot --es sum "3×4" --es lang en --ei thing 1; adb exec-out screencap -p > k3.png
shot --es sum "14÷4" --es lang sl --ei thing 12; adb exec-out screencap -p > k4.png
shot --es sum "48+27" --es lang sl --ei thing 3; adb exec-out screencap -p > k5.png
shot --es sum "123+211" --es lang en --ei thing 9; adb exec-out screencap -p > k6.png
for f in k*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime: [^>DIL]" | head -20
