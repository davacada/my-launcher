#!/bin/bash
# Pro Camera: run "Check this phone", then open (i) to see the results and the HEAT light.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell dumpsys media.camera | grep -iE "Number of camera|== Camera|facing \\(|availableStreamConfigurations" -A0 | head -20
adb install -r camera/build/outputs/apk/debug/camera-debug.apk
for p in CAMERA RECORD_AUDIO; do adb shell pm grant com.davacada.camera android.permission.$p; done
adb shell am start -n com.davacada.camera/.CameraActivity; sleep 6; adb shell am force-stop com.davacada.camera; sleep 1
adb logcat -c
adb shell am start -n com.davacada.camera/.CameraActivity --ez check true --ez anylens true
sleep 14
adb exec-out screencap -p > chk0.png
for i in $(seq 1 40); do
  sleep 6
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
  T=$(grep -o 'text="Checking[^"]*"' ui.xml | head -1); echo "$i: $T"
  [ -z "$T" ] && break
done
adb exec-out screencap -p > chk1.png
B=$(grep -o 'content-desc="What this camera can do"[^>]*bounds="[^"]*"' ui.xml | grep -o 'bounds="[^"]*"')
read X1 Y1 X2 Y2 <<< $(echo $B | grep -o '[0-9]\+' | tr '\n' ' ')
adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 )); sleep 2
adb exec-out screencap -p > chk2.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
grep -o 'text="PHONE CHECK[^"]*"' ui.xml | head -c 1500; echo
adb shell run-as com.davacada.camera cat shared_prefs/phonecheck.xml 2>&1 | head -40
for f in chk*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "ProCamera|FATAL|AndroidRuntime: (FATAL|java|\tat)" | grep -v uiautomator | head -150
