#!/bin/bash
# Runs the debug build on an emulator: does the page load, does listening start, does it go on with the screen locked?
P=io.github.noy030.shiningfaces
mkdir -p results
adb install -g debug.apk
adb logcat -c
adb shell dumpsys webviewupdate | head -4 > results/webview.txt
sudo apt-get install -y -qq espeak-ng ffmpeg > /dev/null 2>&1
say() { espeak-ng -v "$1" -s 130 -w s.wav "$2" && ffmpeg -v error -y -i s.wav -af "adelay=1500,apad=pad_dur=4" -ar 16000 -ac 1 -f s16le "$1.pcm"; adb push "$1.pcm" "/data/local/tmp/$1.pcm" > /dev/null; adb shell chmod 644 "/data/local/tmp/$1.pcm"; }
say en "hello my friend. I love this song. Where is the cat? This is a wonderful day."
say he "כן."
mv he.pcm he0.pcm; say he "שלום חברים. יש פה שריפה גדולה. איפה החתול?"; cat he0.pcm he.pcm > hh.pcm; adb push hh.pcm /data/local/tmp/he.pcm > /dev/null; adb shell chmod 644 /data/local/tmp/he.pcm
adb shell am start -W -n $P/.MainActivity
sleep 12
adb exec-out screencap -p > results/open.png
adb forward tcp:9222 localabstract:webview_devtools_remote_$(adb shell pidof $P | tr -d '\r')
python3 app/smoke.py 2>&1 | tee results/smoke.txt
adb exec-out screencap -p > results/after.png
adb shell dumpsys activity services $P > results/service.txt
adb logcat -d | grep -E "Shining|AndroidRuntime|FATAL|chromium" | tail -150 > results/log.txt
true
