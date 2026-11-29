#!/usr/bin/env bash
# Driven by jeil-fgs-demo.yml inside the emulator runner.
set -x
P=kr.jmv.jeilcut
mkdir -p out
adb install -r -g apk/*.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
# first start makes the app's files folder, then stop it
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1
sleep 12
adb shell am force-stop $P
adb push clip.mp4 /sdcard/Android/data/$P/files/smoke-export.mp4
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell screenrecord --bit-rate 6000000 --time-limit 170 /sdcard/demo1.mp4 &
REC=$!
sleep 2
adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1
# wait for the export to start
for i in $(seq 1 60); do adb logcat -d | grep -q "smoke: exporting" && break; sleep 1; done
sleep 6
adb shell cmd statusbar expand-notifications
sleep 6
adb shell cmd statusbar collapse
sleep 2
# leave the app: the export carries on in the foreground service
adb shell input keyevent KEYCODE_HOME
sleep 4
adb shell cmd statusbar expand-notifications
for i in $(seq 1 150); do adb logcat -d | grep -qE "smoke: (export finished|the export run failed)" && break; sleep 1; done
sleep 6
adb shell cmd statusbar collapse
sleep 2
adb shell pkill -INT screenrecord || true
wait $REC
sleep 3
adb pull /sdcard/demo1.mp4 out/demo-raw.mp4
adb logcat -d | grep -E " concat +:" > out/concat.txt || true
adb exec-out screencap -p > out/end.png || true
ls -l out
