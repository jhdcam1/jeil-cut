#!/usr/bin/env bash
# jeil-capture.yml: real screens of JEIL Cut in Korean for the jmv.kr detail page
set -x
P=kr.jmv.jeilcut
O=out; mkdir -p $O
adb root; sleep 3
adb shell setprop persist.sys.locale ko-KR
adb shell setprop ctl.restart zygote
sleep 25
adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
adb shell settings put system screen_off_timeout 1800000
adb install -r -g apk/*.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 12
adb shell am force-stop $P
adb push clip.mp4 /sdcard/Android/data/$P/files/smoke-export.mp4
adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1
for i in $(seq 1 200); do adb logcat -d | grep -qE "smoke: (export finished|the export run failed)" && break; sleep 1; done
sleep 3
adb shell rm /sdcard/Android/data/$P/files/smoke-export.mp4
adb shell am force-stop $P
sleep 2
shot() { sleep ${2:-2}; adb exec-out screencap -p > $O/$1.png; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml $O/$1.xml >/dev/null 2>&1; }
tapt() { python3 scripts/ci/jeil-tap.py "$O/$2.xml" "$1" && adb shell input tap $(cat /tmp/xy); }
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1
shot 01-home 6
# open the project
tapt "smoke" 01-home; shot 02-editor 6
# every labelled button along the bottom of the editor, one at a time
python3 scripts/ci/jeil-tap.py $O/02-editor.xml --list > $O/tools.txt
n=3
while IFS='|' read -r label x y; do
  [ -z "$label" ] && continue
  adb shell input tap $x $y
  name=$(printf '%02d-tool' $n)
  shot "$name" 3
  echo "$name $label" >> $O/index.txt
  # look one level deeper: first labelled item of the panel that opened
  python3 scripts/ci/jeil-tap.py $O/$name.xml --sub > /tmp/sub.txt || true
  if [ -s /tmp/sub.txt ]; then
    IFS='|' read -r sl sx sy < /tmp/sub.txt
    adb shell input tap $sx $sy; shot "$name-b" 3; echo "$name-b $label > $sl" >> $O/index.txt
    adb shell input keyevent KEYCODE_BACK; sleep 1
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 1
  # make sure we are still in the editor
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/now.xml >/dev/null 2>&1
  if ! python3 scripts/ci/jeil-tap.py /tmp/now.xml --is-editor; then
    adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 3
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/now.xml >/dev/null 2>&1
    python3 scripts/ci/jeil-tap.py /tmp/now.xml "smoke" && adb shell input tap $(cat /tmp/xy); sleep 4
  fi
  n=$((n+1))
done < $O/tools.txt
# settings from home
adb shell am force-stop $P; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 5
shot 90-home2 1
adb shell input tap 970 230; shot 91-settings 3
ls -l $O
