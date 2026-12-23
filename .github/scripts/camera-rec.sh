#!/bin/bash
# Pro Camera: record a take with the new recorder, check the file, show the sound panel and the status bar.
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r camera/build/outputs/apk/debug/camera-debug.apk
for p in CAMERA RECORD_AUDIO; do adb shell pm grant com.davacada.camera android.permission.$p; done
adb shell am start -n com.davacada.camera/.CameraActivity --ez anylens true; sleep 6; adb shell am force-stop com.davacada.camera; sleep 1
adb logcat -c
adb shell am start -n com.davacada.camera/.CameraActivity --ez anylens true
sleep 10
adb exec-out screencap -p > rec0.png
adb shell input keyevent KEYCODE_VOLUME_DOWN
sleep 5
adb exec-out screencap -p > rec1.png
adb shell input keyevent KEYCODE_VOLUME_DOWN
sleep 4
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
B=$(grep -o 'content-desc="Sound"[^>]*bounds="[^"]*"' ui.xml | grep -o 'bounds="[^"]*"')
read X1 Y1 X2 Y2 <<< $(echo $B | grep -o '[0-9]\+' | tr '\n' ' ')
adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 )); sleep 2
adb exec-out screencap -p > rec2.png
F=$(adb shell ls /sdcard/Movies/ProCamera/ | grep PRO_ | tail -1 | tr -d '\r')
echo "FILE $F"
adb pull "/sdcard/Movies/ProCamera/$F" take.mp4
ffprobe -v error -show_entries stream=codec_name,profile,width,height,r_frame_rate,avg_frame_rate,nb_frames,duration,start_time,channels,sample_rate,color_transfer -of compact take.mp4
ffmpeg -v error -i take.mp4 -f null - && echo DECODE-OK
for f in rec0 rec1 rec2; do ffmpeg -loglevel error -i $f.png -vf "scale=-2:900" -y s_$f.png; echo "BEGIN-$f.png"; base64 -w0 s_$f.png; echo; echo "END-$f.png"; done
adb logcat -d | grep -iE "ProCamera|FATAL|AndroidRuntime: (FATAL|java|\tat)" | grep -v uiautomator | head -80
