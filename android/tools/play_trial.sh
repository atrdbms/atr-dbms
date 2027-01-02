#!/bin/bash
# TEMPORARY trial of the Play version on an emulator
P=org.atr.dbms
shot(){ adb exec-out screencap -p > s.png; python3 -c "from PIL import Image;i=Image.open('s.png').convert('RGB');i.thumbnail((360,800));i.save('s.jpg',quality=45)"; echo "SHOT $1"; base64 -w0 s.jpg; echo; echo "ENDSHOT"; }
texts(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; echo "TEXT $1:"; adb shell cat /sdcard/u.xml | grep -o ' text="[^"]\+"' | head -40; }
tap(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; c=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read(),re.I)
print(*( [(int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2] if m else []))"); echo "TAP $1: $c"; [ -n "$c" ] && adb shell input tap $c; sleep 3; }
pip install -q pillow
adb install old.apk; adb shell dumpsys package $P | grep versionCode
echo "== install the Play version over the staff version"
adb install play/app-play.apk; adb shell dumpsys package $P | grep -E "versionCode|versionName"
adb logcat -c
adb root; sleep 4
# offline from here: nothing of this test person may reach the real sheets
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 4
adb shell ping -c1 -W2 8.8.8.8 && { echo 'still online, stopping'; exit 1; }
# a registered officer, so the location question comes
adb shell am force-stop $P
U=$(adb shell stat -c %U /data/data/$P)
adb shell "mkdir -p /data/data/$P/shared_prefs; echo '<map><string name=\"name\">Test Officer</string><string name=\"designation\">Forest Beat Officer</string><string name=\"emailToken\">x</string><string name=\"email\">test@example.com</string><string name=\"mobile\">+910000000000</string><boolean name=\"placeAsked\" value=\"true\" /></map>' > /data/data/$P/shared_prefs/atr_live.xml; chown -R $U:$U /data/data/$P/shared_prefs; restorecon -R /data/data/$P"
adb shell am start -W -n $P/.MainActivity; sleep 12
texts first; shot disclosure
tap "I agree"; texts permission; shot permission
tap "While using the app"; sleep 2; tap "Allow"; sleep 6; texts after; shot after
echo "== location service"; adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground|types="
echo "== back button"; adb shell input keyevent 4; sleep 3; adb shell dumpsys activity activities | grep -E "topResumedActivity" ; shot back
echo "== crashes"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime" -A12 | head -60
echo "== end"
