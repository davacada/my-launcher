#!/bin/bash
# Pro Camera: open the LOOK panel, choose LOG, record a few seconds, check the LUT was saved.
adb shell settings put global hide_error_dialogs 1
adb install -r camera/build/outputs/apk/debug/camera-debug.apk
for p in CAMERA RECORD_AUDIO; do adb shell pm grant com.davacada.camera android.permission.$p; done
adb logcat -c
adb shell am start -n com.davacada.camera/.CameraActivity
sleep 10
tapText() {
  adb shell uiautomator dump /sdcard/ui.xml; adb pull /sdcard/ui.xml ui.xml >/dev/null; grep -c "$1" ui.xml
  B=$(grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" ui.xml | grep -o 'bounds="[^"]*"' | tail -1)
  read X1 Y1 X2 Y2 <<< $(echo $B | grep -o '[0-9]\+' | tr '\n' ' ')
  echo "tap $1 at $B"
  [ -z "$X1" ] && grep -o 'text="[^"]*"' ui.xml | head -40 | tr '\n' ' '
  [ -n "$X1" ] && adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 ))
}
adb shell input tap 857 656; sleep 2
adb exec-out screencap -p > cam0.png
adb shell input tap 930 85; sleep 2
adb exec-out screencap -p > cam1.png
tapText LOG; sleep 4
adb exec-out screencap -p > cam2.png
adb shell input keyevent 4; sleep 1
adb shell ls -la /sdcard/Movies/ProCamera/ 2>&1
adb shell head -c 300 "'/sdcard/Movies/ProCamera/PRO Log to Rec709.cube'" 2>&1; echo
for f in cam*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime|problem|session" | head -30
