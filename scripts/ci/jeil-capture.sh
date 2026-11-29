#!/usr/bin/env bash
# jeil-capture.yml: music mode and export settings, on an emulator, in Korean
set -x
P=kr.jmv.jeilcut
O=out; mkdir -p $O
A() { adb "$@" < /dev/null; }
ffmpeg -loglevel error -f lavfi -i "aevalsrc='0.9*sin(2*PI*55*t)*exp(-25*mod(t,0.5))+0.25*sin(2*PI*1800*t)*exp(-80*mod(t+0.25,0.5))+0.15*sin(2*PI*220*t)':s=44100:d=24" -ac 2 -b:a 192k beat.mp3
A root; sleep 3
A shell setprop persist.sys.locale ko-KR
A shell setprop ctl.restart zygote
sleep 25
A wait-for-device
for i in $(seq 1 60); do [ "$(A shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
A shell settings put system screen_off_timeout 1800000
A install -r -g apk/*.apk
A shell pm grant $P android.permission.POST_NOTIFICATIONS
A push beat.mp3 /sdcard/Download/beat-120bpm.mp3
A shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/beat-120bpm.mp3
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
tapt() { dump /tmp/t.xml; python3 scripts/ci/jeil-tap.py /tmp/t.xml "$1" && tap $(cat /tmp/xy); local r=$?; sleep ${2:-2}; return $r; }
tool() { for k in 1 2 3 4 5 6; do tapt "$1" 3 && return 0; if [ $k -le 2 ]; then A shell input swipe 250 2282 950 2282 300; else A shell input swipe 900 2282 250 2282 400; fi; sleep 1; done; return 1; }
A shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 6
tapt "smoke" 8
shot 10-editor 2
tool "음악 편집"; shot 20-music-empty 3
tapt "휴대폰에서 음악 넣기" 4; shot 21-picker 2
tapt "=beat-120bpm.mp3" 4 || { tapt "루트 표시" 2; tapt "다운로드" 2; tapt "=beat-120bpm.mp3" 4; }
A shell am force-stop com.google.android.apps.youtube.music
shot 22-after-pick 4
tapt "음악 편집" 3 || tool "음악 편집" || true
shot 23-music 2
tapt "박자 찾기" 1
for i in $(seq 1 60); do dump /tmp/t.xml; grep -q "BPM" /tmp/t.xml && break; sleep 2; done
shot 24-beats 2
tapt "자르기 (" 4; shot 25-cut 3
A shell input keyevent KEYCODE_BACK; sleep 3`nA logcat -c
tool "AI 편집"; shot 40-ai 4
A logcat -d > $O/ai-full-log.txt
A exec-out uiautomator dump /dev/tty > $O/ai-dump.txt 2>&1 || true
tapt "음악 마디마다" 2
for i in $(seq 1 60); do dump /tmp/t.xml; grep -q "AI가 작업 중" /tmp/t.xml || break; sleep 2; done
shot 41-ai-done 3
tapt "9:16 쇼츠로" 2
for i in $(seq 1 60); do dump /tmp/t.xml; grep -q "AI가 작업 중" /tmp/t.xml || break; sleep 2; done
shot 42-ai-done2 3
tapt "AI 설정" 2; shot 43-ai-settings 2
tapt "내 ChatGPT 계정" 2; shot 44-ai-chatgpt 2
tapt "내 Claude API 키" 2; shot 45-ai-claude 2
tapt "제일 AI (크레딧)" 2
A shell input keyevent KEYCODE_BACK; sleep 3`nshot 46-after-ai 2
tapt "내보내기" 3 || tapt "Export" 3; shot 30-export 2
tapt "비트레이트 지정" 2; shot 31-bitrate 2
A shell input swipe 540 2000 540 1400 300; sleep 1
tapt "고급 설정 ▼" 2; shot 32-advanced 2
A shell input keyevent KEYCODE_BACK; sleep 2
tool "텍스트"; tapt "텍스트 추가" 3
A shell input text "JEIL"; sleep 1; A shell input keyevent KEYCODE_BACK; sleep 1
shot 50-text-styles 2
tapt "예능 노랑" 8; shot 51-variety 3
tapt "글꼴" 2; shot 52-fonts 2
tapt "주아" 8; shot 53-font-jua 2
tapt "모션" 2; shot 54-motion 2
tapt "통통" 1; tapt "색·크기" 2; shot 55-look 2
tapt "완료" 4; shot 56-placed 3
A logcat -d | grep -E " concat|jeil-ai|AndroidRuntime|FATAL" | tail -120 > $O/app-log.txt
ls -l $O
