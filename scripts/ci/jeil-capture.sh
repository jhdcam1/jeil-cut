#!/usr/bin/env bash
# jeil-capture.yml: real screens of JEIL Cut in Korean for the jmv.kr detail page
set -x
P=kr.jmv.jeilcut
O=out; mkdir -p $O
A() { adb "$@" < /dev/null; }
A root; sleep 3
A shell setprop persist.sys.locale ko-KR
A shell setprop ctl.restart zygote
sleep 25
A wait-for-device
for i in $(seq 1 60); do [ "$(A shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
A shell settings put system screen_off_timeout 1800000
A install -r -g apk/*.apk
A shell pm grant $P android.permission.POST_NOTIFICATIONS
A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 12
A shell am force-stop $P
A push clip.mp4 /sdcard/Android/data/$P/files/smoke-export.mp4
A logcat -c
A shell monkey -p $P -c android.intent.category.LAUNCHER 1
for i in $(seq 1 200); do A logcat -d | grep -qE "smoke: (export finished|the export run failed)" && break; sleep 1; done
sleep 3
A shell rm /sdcard/Android/data/$P/files/smoke-export.mp4
A shell am force-stop $P; sleep 2
dump() { A shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; A pull /sdcard/ui.xml "$1" >/dev/null 2>&1; }
shot() { sleep ${2:-2}; A exec-out screencap -p > $O/$1.png; dump $O/$1.xml; }
tap() { A shell input tap $1 $2; }
tapt() { dump /tmp/t.xml; python3 scripts/ci/jeil-tap.py /tmp/t.xml "$1" && tap $(cat /tmp/xy); }
open_editor() {
  A shell am force-stop $P; A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 6
  tapt "smoke"; sleep 8
  # move the playhead into the clip so the preview shows a picture
  tap 700 1900; sleep 1; A shell input swipe 800 1900 300 1900 600; sleep 4
}
A shell monkey -p $P -c android.intent.category.LAUNCHER 1
shot 01-home 6
tapt "자동 자막"; shot 04-captions 4; A shell input keyevent KEYCODE_BACK; sleep 2
tapt "텍스트 음성 변환"; shot 05-tts 4; A shell input keyevent KEYCODE_BACK; sleep 2
tapt "새 프로젝트"; shot 06-newproject 4; A shell input keyevent KEYCODE_BACK; sleep 2
open_editor; shot 10-editor 3
tapt "1080P"; shot 11-resolution 2; A shell input keyevent KEYCODE_BACK; sleep 1
tapt "내보내기"; shot 12-export 3; A shell input keyevent KEYCODE_BACK; sleep 1
python3 scripts/ci/jeil-tap.py $O/10-editor.xml --list > $O/tools.txt
mapfile -t TOOLS < $O/tools.txt
n=20
for line in "${TOOLS[@]}"; do
  IFS='|' read -r label x y <<< "$line"
  [ -z "$label" ] && continue
  open_editor
  tap $x $y
  name="$n-tool"
  shot "$name" 4
  echo "$name $label" >> $O/index.txt
  # first two labelled items of the panel that opened
  python3 scripts/ci/jeil-tap.py $O/$name.xml --sub > /tmp/sub.txt || true
  k=0
  mapfile -t SUBS < /tmp/sub.txt
  for s in "${SUBS[@]:0:2}"; do
    IFS='|' read -r sl sx sy <<< "$s"
    tap $sx $sy; shot "$name-$k" 4; echo "$name-$k $label > $sl" >> $O/index.txt
    k=$((k+1))
  done
  n=$((n+1))
done
A shell am force-stop $P; A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 5
tap 970 230; shot 90-settings 3
A shell input swipe 540 1800 540 500 400; shot 91-settings2 2
ls -l $O
