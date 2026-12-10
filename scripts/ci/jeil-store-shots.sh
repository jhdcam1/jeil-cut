#!/usr/bin/env bash
# jeil-store-shots.yml: the same screens in every store language, for the store listings
set -x
O=out; mkdir -p $O
A() { adb "$@" < /dev/null; }
A root; sleep 3
A install -r -g apk/*.apk
P=$(A shell pm list packages | tr -d '\r' | grep -o 'kr\.jmv\.jeilcut[a-z.]*' | head -1)
echo "package $P"
A shell settings put system screen_off_timeout 1800000
A shell pm grant $P android.permission.POST_NOTIFICATIONS
# a project: the smoke export makes "smoke" from the pushed clip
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
tap() { A shell input tap $1 $2; }
tapt() { dump /tmp/t.xml; python3 scripts/ci/jeil-tap.py /tmp/t.xml "$1" && tap $(cat /tmp/xy); local r=$?; sleep ${2:-2}; return $r; }
tapk() { tapt "=$(python3 scripts/ci/L.py $LG "$1")" ${2:-2} || tapt "$(python3 scripts/ci/L.py $LG "$1")" ${2:-2}; }
tool() { for k in 1 2 3 4 5 6; do tapk "$1" 3 && return 0; if [ $k -le 2 ]; then A shell input swipe 250 2282 950 2282 300; else A shell input swipe 900 2282 250 2282 400; fi; sleep 1; done; return 1; }
shot() { sleep ${2:-2}; A exec-out screencap -p > $O/$LG-$1.png; dump $O/$LG-$1.xml; }
fresh() { A shell am force-stop $P; sleep 1; A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 7; }
editor() { fresh; tapt "smoke" 8; }
for pair in ${LANGS:-ko:ko-KR en:en-US}; do
  LG=${pair%%:*}; TAG=${pair#*:}
  A shell setprop persist.sys.locale $TAG
  A shell setprop ctl.restart zygote
  sleep 20; A wait-for-device
  for i in $(seq 1 60); do [ "$(A shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
  sleep 5
  fresh; shot 1-home 3
  editor; shot 2-editor 2
  tool "Effects"; shot 3-effects 4
  editor; tool "Text"; tapk "Add text" 3; A shell input text "JEIL"; sleep 1; A shell input keyevent KEYCODE_BACK; sleep 1; shot 4-text 3
  editor; tool "AI edit"; shot 5-ai 3
  editor; tapk "Export" 3; shot 6-export 2
done
A shell am force-stop $P
A logcat -d | grep -E "JeilAds|Ads|AndroidRuntime|FATAL" | tail -200 > $O/ads-log.txt
ls -l $O
