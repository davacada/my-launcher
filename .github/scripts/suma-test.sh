#!/bin/bash
adb shell settings put global hide_error_dialogs 1
adb install -r suma/build/outputs/apk/debug/suma-debug.apk
P=com.davacada.suma/.SumaActivity
adb logcat -c
adb shell am start -S -n $P --es selftest 1; sleep 10
adb logcat -d -s SUMATEST:I | cut -c 30- | head -40
shot() { adb shell am start -S -n $P "$@" >/dev/null; sleep 4; }
i=0
for t in original swiss pocket clay terminal tape blocks; do
  shot --es theme $t --es mode calc --es demo 1 --es answer 1; adb exec-out screencap -p > c_$t.png
done
shot --es theme pocket --es mode graph --es demo 1; adb exec-out screencap -p > g_pocket.png
shot --es theme blocks --es mode graph --es demo 1; adb exec-out screencap -p > g_blocks.png
shot --es theme clay --es mode solve --es demo 1; adb exec-out screencap -p > s_clay.png
shot --es theme terminal --es mode solve --es demo 1; adb exec-out screencap -p > s_terminal.png
adb shell input keyevent 4 >/dev/null
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
shot --es theme swiss --es mode calc --es demo 1; adb exec-out screencap -p > l_swiss.png
shot --es theme tape --es mode graph --es demo 1; adb exec-out screencap -p > l_tape.png
for f in c_*.png g_*.png s_*.png l_*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:800" -y s__$f; echo "BEGIN-$f"; base64 -w0 s__$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime: " | head -20
