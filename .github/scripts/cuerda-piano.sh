#!/bin/bash
adb shell settings put global hide_error_dialogs 1
adb install -r cuerda/build/outputs/apk/debug/cuerda-debug.apk
P=com.davacada.cuerda
adb shell pm grant $P android.permission.RECORD_AUDIO
adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cat > shared_prefs/cuerda.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><string name="instrument">piano</string></map>
XML
adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 6
adb exec-out screencap -p > p0.png
for f in p0.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -iE "FATAL|AndroidRuntime: " | head -20
