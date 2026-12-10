#!/bin/bash
# Foco: screens in each theme, and the OSC that reaches a pretend console (a UDP listener on this machine; the emulator sees it at 10.0.2.2).
adb shell settings put global hide_error_dialogs 1
adb install -r foco/build/outputs/apk/debug/foco-debug.apk || exit 1
cat > /tmp/osc_listen.py <<'PY'
import socket, struct, sys
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(("0.0.0.0", 8000)); s.settimeout(1)
out = open("/tmp/osc.log", "a")
def rs(b, i):
    e = b.index(b"\0", i); v = b[i:e].decode(); i = e + 1; i += (4 - i % 4) % 4; return v, i
import time; end = time.time() + 400
while time.time() < end:
    try: b, a = s.recvfrom(4096)
    except socket.timeout: continue
    addr, i = rs(b, 0); tags, i = rs(b, i); args = []
    for t in tags[1:]:
        if t == "f": args.append(round(struct.unpack(">f", b[i:i+4])[0], 3)); i += 4
        elif t == "i": args.append(struct.unpack(">i", b[i:i+4])[0]); i += 4
        elif t == "s": v, i = rs(b, i); args.append(v)
    out.write(addr + " " + " ".join(map(str, args)) + "\n"); out.flush()
PY
rm -f /tmp/osc.log; python3 /tmp/osc_listen.py >/dev/null 2>&1 &
LP=$!
P=com.davacada.foco/.FocoActivity
shot() { sleep 4; adb exec-out screencap -p > $1.png; }
adb shell am start -S -n $P --es theme neon --es tab select --ez demo true --es host 10.0.2.2 >/dev/null; shot f_neon_select
adb shell am start -S -n $P --es theme paper --es tab colour --ez demo true --es host 10.0.2.2 >/dev/null; shot f_paper_colour
adb shell am start -S -n $P --es theme clay --es tab faders --ez demo true --es host 10.0.2.2 >/dev/null; shot f_clay_faders
adb shell am start -S -n $P --es theme clay --es tab select --ez demo true --es host 10.0.2.2 >/dev/null; shot f_clay_select
adb shell am start -S -n $P --es theme clay --es tab colour --ez demo true --es host 10.0.2.2 >/dev/null; shot f_clay_colour
adb shell am start -S -n $P --es theme clay --es tab move --ez demo true --es host 10.0.2.2 >/dev/null; shot f_clay_move
adb shell am start -S -n $P --es theme neon --es tab move --ez demo true --es host 10.0.2.2 >/dev/null; shot f_neon_move
adb shell am start -S -n $P --es theme clay --es tab cues --ez demo true --es host 10.0.2.2 --ez settings true >/dev/null; shot f_clay_settings
# faders: a sideways swipe scrolls the row and must not move a fader; a drag up does
adb shell am start -S -n $P --es theme clay --es tab faders --es host 10.0.2.2 >/dev/null; sleep 4
echo "MARK swipe-sideways" >> /tmp/osc.log
adb shell input swipe 950 1300 150 1320 400; sleep 2; adb exec-out screencap -p > f_faders_scrolled.png
echo "MARK drag-up" >> /tmp/osc.log
adb shell input swipe 300 1700 302 1300 500; sleep 2
echo "MARK channels" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab select --es host 10.0.2.2 --es press "'ch:5;ch:45;ch:7;ch:5'" >/dev/null; sleep 4
echo "MARK cobalt73-channels" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab stage --es host 10.0.2.2 --es press "'clear;ch:19;ch:131;ch:20;ch:19;level:0.8'" >/dev/null; sleep 5
echo "MARK desk-keys" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab cues --es host 10.0.2.2 --es press "'rec;upd;recgroup;recpreset'" >/dev/null; sleep 4
echo "MARK rec-master" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab faders --ez demo true --es host 10.0.2.2 --es press "'recmaster:0:5'" >/dev/null; sleep 7
echo "MARK pad" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab move --es host 10.0.2.2 --es press "'swap:1;pad:0.3:0.2'" >/dev/null; sleep 4
echo "MARK group-fader" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab faders --ez demo true --es host 10.0.2.2 --es press "'gfader:0:0.5;gfader:0:0.7'" >/dev/null; sleep 4
adb exec-out screencap -p > f_group_faders.png
echo "MARK looks" >> /tmp/osc.log
adb shell am start -S -n $P --es theme clay --es tab cues --ez demo true --es host 10.0.2.2 --es press "'look:2;preset:0'" >/dev/null; sleep 5
adb exec-out screencap -p > f_looks_cues.png
adb shell am start -S -n $P --es theme clay --es tab cues --ez demo true --es open look >/dev/null; sleep 4; adb exec-out screencap -p > f_looks_save.png
adb shell am start -S -n $P --es theme neon --es tab cues --ez demo true >/dev/null; sleep 4; adb exec-out screencap -p > f_looks_neon.png
echo "MARK end" >> /tmp/osc.log
# text boxes in pop-ups and settings, light and dark
for th in clay neon; do
  adb shell am start -S -n $P --es theme $th --es tab select --ez demo true --es open group >/dev/null; sleep 3; adb shell input text "Front"; sleep 1; adb exec-out screencap -p > f_box_${th}_group.png
  adb shell am start -S -n $P --es theme $th --es tab cues --ez demo true --es open cue >/dev/null; sleep 4; adb exec-out screencap -p > f_box_${th}_cue.png
done
adb shell am start -S -n $P --es theme paper --es tab faders --ez demo true --es open name >/dev/null; sleep 4; adb exec-out screencap -p > f_box_paper_name.png
adb shell am start -S -n $P --es theme clay --ez settings true >/dev/null; sleep 3; adb shell input swipe 500 1800 500 300 300; sleep 1; adb shell input swipe 500 1800 500 300 300; sleep 2; adb exec-out screencap -p > f_settings_rec.png
adb shell am start -S -n $P --es theme console --ez settings true >/dev/null; sleep 4; adb exec-out screencap -p > f_box_console_settings.png
# the Stage tab: the theatre plan
for th in clay neon stage; do
  adb shell am start -S -n $P --es theme $th --es tab stage --ez demo true --es host 10.0.2.2 >/dev/null; sleep 5; adb exec-out screencap -p > f_stage_${th}.png
done
adb shell am start -S -n $P --es theme clay --es tab stage --ez demo true >/dev/null; sleep 4
adb shell input tap 450 1100; sleep 1; adb shell input tap 450 1100; sleep 2; adb exec-out screencap -p > f_stage_whole.png
adb shell am start -S -n $P --es theme clay --es tab select --ez demo true --es open groupmenu >/dev/null; sleep 4; adb exec-out screencap -p > f_groupmenu.png
adb shell am start -S -n $P --es theme neon --es tab select --ez demo true --es open groupmenu >/dev/null; sleep 4; adb exec-out screencap -p > f_groupmenu_neon.png
adb shell am start -S -n $P --es theme neon --es tab cues --ez demo true --es open lookmenu >/dev/null; sleep 4; adb exec-out screencap -p > f_lookmenu.png
adb shell am start -S -n $P --es theme clay --es tab move --ez demo true >/dev/null; sleep 3; adb shell input tap 1000 330; sleep 2; adb exec-out screencap -p > f_orient.png
for b in 0 1; do adb shell am start -S -n $P --es theme clay --es tab faders --ei bank $b --ez demo true >/dev/null; sleep 4; adb exec-out screencap -p > f_bank$b.png; done
adb shell am start -S -n $P --es theme clay --es tab select --ez demo true --es open tofader >/dev/null; sleep 4; adb exec-out screencap -p > f_tofader.png
for sec in position; do
  adb shell am start -S -n $P --es theme clay --es tab move --es section $sec --ez demo true >/dev/null; sleep 4; adb exec-out screencap -p > f_move_$sec.png
done
# the update button: check GitHub, then try installing (Foco needs "install unknown apps" first)
adb shell appops set com.davacada.foco REQUEST_INSTALL_PACKAGES allow
adb shell am start -S -n $P --es theme clay --ez update true >/dev/null; sleep 5; adb exec-out screencap -p > f_upd1.png; sleep 25; adb exec-out screencap -p > f_upd2.png
adb shell input keyevent KEYCODE_BACK; sleep 1
# the console messages
adb shell am start -S -n $P --es theme clay --es tab cues --es host 10.0.2.2 --es press "'go;back;master:3:0.5;colour:0.6:1;pantilt:0.3:0.7;select:5;page:2;macro:901;goto:4:2;level:0.75;refresh'" >/dev/null; sleep 5
# real taps on GO (big green key) in the app
adb shell input tap 800 900; sleep 2
kill $LP 2>/dev/null; echo "=== OSC received ==="; cat /tmp/osc.log; echo "=== end ==="
for f in f_*.png; do ffmpeg -loglevel error -i $f -vf "scale=-2:900" -y s_$f; echo "BEGIN-$f"; base64 -w0 s_$f; echo; echo "END-$f"; done
adb logcat -d | grep -E "FATAL|AndroidRuntime: (E|at|Caused)" | head -30
