#!/bin/bash
adb shell settings put global hide_error_dialogs 1
adb install -r suma/build/outputs/apk/debug/suma-debug.apk
adb logcat -c
adb shell am start -n com.davacada.suma/.SumaActivity --es selftest 1
sleep 6
adb exec-out screencap -p > suma0.png
adb logcat -d -s SUMATEST:I | cut -c 30- | head -60
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 5
adb exec-out screencap -p > suma1.png
for f in suma*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime" | head -20
