sleep 15; adb shell wm size | sed "s/^/@@ /"; adb install -r /tmp/t.apk
for m in good changing pipe; do for a in false true; do
adb logcat -c; adb shell am force-stop org.atr.ziptest; adb shell am start -n org.atr.ziptest/org.atr.dbms.T --es mode $m --ez app $a >/dev/null
for i in $(seq 25); do adb logcat -d -s ZIPT | grep -q "ZIPT ready" && break; sleep 1; done
for i in 1 2 3 4; do adb shell input tap 160 320; sleep 5; adb logcat -d -s ZIPT | grep -q RESULT && break; done
adb shell dumpsys window | grep mCurrentFocus | sed "s/^/@@ /"
adb logcat -d -s ZIPT | grep ZIPT | grep -v beginning | sed 's/^/@@ /' || echo "@@ $m $a NO RESULT"
done; done
