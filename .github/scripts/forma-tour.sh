#!/bin/bash
# Forma: setup screen, then demo data: today, workout player, food, add food, progress, plan.
adb shell settings put global hide_error_dialogs 1
adb install -r forma/build/outputs/apk/debug/forma-debug.apk
shot() { adb exec-out screencap -p > $1.png; }
tapdesc() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1
  B=$(grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" ui.xml | head -1 | grep -o 'bounds="[^"]*"')
  read X1 Y1 X2 Y2 <<< $(echo $B | grep -o '[0-9]\+' | tr '\n' ' '); [ -n "$X1" ] && adb shell input tap $(( (X1+X2)/2 )) $(( (Y1+Y2)/2 )) || echo "no $1"; }
adb shell am start -n com.davacada.forma/.FormaActivity; sleep 4; shot f0
adb shell pm clear com.davacada.forma; sleep 1
adb shell am start -n com.davacada.forma/.FormaActivity --ez demo true; sleep 4; shot f1
tapdesc "Gym"; sleep 2; shot f2
tapdesc "FOOD"; sleep 2; shot f3
tapdesc "  +  "; sleep 4; shot f4
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml ui.xml >/dev/null 2>&1; grep -o '<node[^>]*>' ui.xml | grep -o 'class="[^"]*"\|text="[^"]*"\|bounds="[^"]*"' | paste -sd' ' | sed 's/class=/\nclass=/g' | head -40
adb shell dumpsys window | grep -iE "mInputMethodWindow|isVisible|imeVisible|InputMethod" | head -5
adb shell input text "chick"; sleep 3; shot f5
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_BACK; sleep 1
tapdesc "FOOD"; sleep 2; tapdesc "BUILD A MEAL"; sleep 2
tapdesc "Egg"; sleep 1; tapdesc "Egg"; sleep 1; tapdesc "Wholegrain bread"; sleep 1; tapdesc "Avocado"; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1; shot f6
tapdesc "✕"; sleep 2
tapdesc "STATS"; sleep 2
tapdesc "PLAN"; sleep 2; shot f7
tapdesc "TODAY"; sleep 2
tapdesc "START WORKOUT"; sleep 2; shot f8
tapdesc "SKIP WARM-UP"; sleep 2; shot f9
tapdesc "Home"; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1; tapdesc "Stop"; sleep 2; tapdesc "Home"; sleep 2
tapdesc "START WORKOUT"; sleep 2; tapdesc "SKIP WARM-UP"; sleep 2; tapdesc "SET DONE ✓"; sleep 3; shot f10
for f in f0 f1 f2 f3 f4 f5 f6 f7 f8 f9 f10; do ffmpeg -loglevel error -i $f.png -vf "scale=-2:800" -y s_$f.png; echo "BEGIN-$f.png"; base64 -w0 s_$f.png; echo; echo "END-$f.png"; done
adb logcat -d | grep -E "AndroidRuntime" -A12 | head -40
