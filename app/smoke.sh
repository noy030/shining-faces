#!/bin/bash
# Runs the debug build on an emulator: does the page load, does listening start, does it go on with the screen locked?
P=io.github.noy030.shiningfaces
mkdir -p results
adb install -g debug.apk
adb logcat -c
adb shell dumpsys webviewupdate | head -4 > results/webview.txt
adb shell am start -W -n $P/.MainActivity
sleep 12
adb exec-out screencap -p > results/open.png
adb forward tcp:9222 localabstract:webview_devtools_remote_$(adb shell pidof $P | tr -d '\r')
python3 app/smoke.py 2>&1 | tee results/smoke.txt
adb exec-out screencap -p > results/after.png
adb shell dumpsys activity services $P > results/service.txt
adb logcat -d | grep -E "Shining|AndroidRuntime|FATAL|chromium" | tail -150 > results/log.txt
true
