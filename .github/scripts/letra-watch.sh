#!/bin/bash
# Letra: reminders on, app closed; the phone "walks" into work and out again. Do the questions come?
adb shell settings put global hide_error_dialogs 1
adb install -r letra/build/outputs/apk/debug/letra-debug.apk
P=com.davacada.letra
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb shell dumpsys deviceidle whitelist +$P
# work at Mestni trg 5b (Šentjur), home far away
adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cat > shared_prefs/work_places.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="on" value="true" />
    <int name="watchPriority" value="100" />
    <string name="places">[{&quot;n&quot;:&quot;Work&quot;,&quot;a&quot;:&quot;Mestni trg 5b, Šentjur&quot;,&quot;w&quot;:true,&quot;lat&quot;:46.2177,&quot;lng&quot;:15.3972},{&quot;n&quot;:&quot;Home&quot;,&quot;a&quot;:&quot;Home&quot;,&quot;w&quot;:false,&quot;lat&quot;:46.3,&quot;lng&quot;:15.5}]</string>
</map>
XML
adb shell cmd location set-location-enabled true; adb shell cmd location is-location-enabled
adb shell appops set com.android.shell android:mock_location allow
adb shell cmd location providers add-test-provider gps
adb shell cmd location providers set-test-provider-enabled gps true
put() { adb shell cmd location providers set-test-provider-location gps --location $1,$2 --accuracy 8; }
put 46.25 15.45        # somewhere else
# the app updated → MY_PACKAGE_REPLACED isn't sent on first install, so start it once and close it
adb shell am start -n $P/.LetraActivity; sleep 6
# closed the way swiping it away does: process gone, registrations kept
adb shell input keyevent 3; sleep 2; adb shell am kill $P; sleep 3
adb shell pidof $P || echo "letra not running"
adb shell run-as $P cat shared_prefs/work_places.xml | head -5
adb shell dumpsys location | grep -iA3 letra | head -20
echo "--- walking in to work"
for k in $(seq 1 12); do put 46.2177 15.3972; sleep 15; done
adb shell cmd jobscheduler run -f com.davacada.letra 4201; sleep 20; put 46.2177 15.3972; sleep 70; adb shell cmd jobscheduler run -f com.davacada.letra 4201; sleep 20
adb shell dumpsys notification --noredact | grep -E "android.title=|android.text=" | grep -iE "work" | head -5
echo "--- leaving"
for k in $(seq 1 6); do put 46.24 15.43; sleep 15; done
adb shell cmd jobscheduler run -f com.davacada.letra 4201; sleep 20
adb shell dumpsys notification --noredact | grep -E "android.title=|android.text=" | grep -iE "work" | head -5
adb shell run-as $P cat shared_prefs/work_watch.xml
adb logcat -d | grep -iE "FATAL|AndroidRuntime|LetraWatch|Geofenc" | head -40
adb shell dumpsys notification --noredact | grep -iE "letra" | head -10
