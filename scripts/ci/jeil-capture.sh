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
shot() { sleep ${2:-2}; A exec-out screencap -p > $O/$1.png; dump $O/$1.xml; echo "$1" >> $O/index.txt; }
tap() { A shell input tap $1 $2; }
tapt() { dump /tmp/t.xml; python3 scripts/ci/jeil-tap.py /tmp/t.xml "$1" && tap $(cat /tmp/xy); sleep ${2:-2}; }
panel() { dump /tmp/t.xml; python3 scripts/ci/jeil-tap.py /tmp/t.xml --panel > /tmp/p.txt && cat /tmp/p.txt && IFS='|' read -r PL PX PY < /tmp/p.txt && tap $PX $PY; sleep 3; }
home() {
  A shell am force-stop com.google.android.providers.media.module; A shell am force-stop com.android.providers.media.module
  A shell am force-stop $P; A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 6
}
editor() { home; tapt "smoke" 8; A shell input swipe 800 1900 400 1900 600; sleep 3; }
editor; tap 935 2282; shot 30-effects 6
panel; shot 31-effect-on 4
[ -n "$PX" ] && tap $PX $PY; shot 32-effect-off 4
editor; A shell input swipe 900 2282 300 2282 500; sleep 1; tapt "필터"; shot 33-filters 6
panel; shot 34-filter-on 4
editor; tapt "편집"; tapt "속도"; shot 35-speed 3
editor; tapt "편집"; tapt "페이드"; shot 36-fade 3
editor; tapt "편집"; tapt "볼륨"; shot 37-volume 3
editor; tapt "오디오"; tapt "텍스트 음성 변환"; shot 38-tts 4
editor; tapt "오디오"; tapt "효과음"; shot 39-sfx 5
editor; tapt "텍스트"; tapt "텍스트 추가"; shot 40-text 4
A shell input keyevent KEYCODE_BACK; sleep 1; shot 40-text-b 2
editor; tapt "텍스트"; tapt "자동 자막"; shot 41-autocap 4
editor; tap 950 191; sleep 2; shot 42-export-sheet 1
tap 540 2180; shot 43-exporting 5
for i in $(seq 1 120); do dump /tmp/t.xml; grep -q "공유\|저장됨\|완료" /tmp/t.xml && break; sleep 2; done
shot 44-exported 2
home; shot 01-home 2
tap 969 225; shot 90-settings 3
A shell input swipe 540 1800 540 500 400; shot 91-settings2 2
ls -l $O
