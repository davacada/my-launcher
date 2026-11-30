#!/bin/bash
adb shell settings put global hide_error_dialogs 1
adb install -r cuenta/build/outputs/apk/debug/cuenta-debug.apk || exit 1
P=com.davacada.cuenta/.CuentaActivity
shot() { sleep 5; adb exec-out screencap -p > $1.png; }
adb shell wm size 1080x1920; adb shell wm density 420; sleep 2
adb shell am start -S -n $P --es sum "7c5" --es lang sl --ei thing 2 >/dev/null; shot q1_cmp
adb shell am start -S -n $P --es quiz "3+4:2" --es lang sl >/dev/null; shot q2_ask
adb shell am start -S -n $P --es quiz "3+4:2" --es answer 5 --ez check true --ez hint true --es lang sl >/dev/null; shot q3_wrong
adb shell am start -S -n $P --es quiz "3+4:2" --es answer 4 --ez check true --es lang sl >/dev/null; shot q4_right
adb shell am start -S -n $P --es quiz "8c12" --es lang en >/dev/null; shot q5_sign
adb shell am start -S -n $P --es quiz "3×4:1" --es lang sl >/dev/null; shot q6_mul
adb shell am start -S -n $P --es quiz "12÷3:3" --es lang sl >/dev/null; shot q7_div
adb shell wm size reset; adb shell wm density reset; sleep 2
adb shell am start -S -n $P --es quiz "8c12" --es answer '\<' --ez check true --es lang sl >/dev/null; shot q8_signok
for f in q*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime" | head -20
