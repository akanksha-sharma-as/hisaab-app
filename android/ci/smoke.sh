#!/bin/bash
# Runs on a CI emulator: installs the test app, opens it, takes screenshots,
# then taps "Continue with Google" to show Google's sign-in page opens inside the app.
set -x
APK="$1"; OUT="$2"; mkdir -p "$OUT"
adb wait-for-device
adb shell pm list packages | grep -iE "chrome|webview" > "$OUT/browsers.txt"
adb shell dumpsys package com.android.chrome | grep -m1 versionName >> "$OUT/browsers.txt"
# Test phone only: skip Chrome's first-run screens and its notification prompt.
echo "_ --disable-fre --no-default-browser-check --no-first-run --disable-features=NotificationPermissionRationaleDialog" > /tmp/chrome-command-line
for f in /data/local/tmp/chrome-command-line; do adb push /tmp/chrome-command-line $f; adb shell chmod 644 $f; done
adb shell am set-debug-app --persistent com.android.chrome
adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS
adb shell am force-stop com.android.chrome
adb install -r "$APK"

tapText() { # tap the first element whose text/content-desc contains $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null && adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null
  XY=$(python3 - /tmp/ui.xml "$1" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
for m in re.finditer(r'<node [^>]*>', x):
    n = m.group(0)
    if re.search(r'(text|content-desc)="[^"]*' + re.escape(sys.argv[2]), n):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            a = list(map(int, b.groups())); print((a[0]+a[2])//2, (a[1]+a[3])//2); break
PY
)
  echo "tap '$1' at: $XY" >> "$OUT/steps.txt"
  [ -n "$XY" ] && adb shell input tap $XY
}

# Open Chrome once so its first start is out of the way.
adb shell am start -a android.intent.action.VIEW -d https://contribox.onrender.com/privacy.html com.android.chrome
sleep 20; adb exec-out screencap -p > "$OUT/0-chrome-alone.png"
tapText "No thanks"; sleep 2; tapText "Allow"; sleep 2; adb exec-out screencap -p > "$OUT/0b-chrome-after.png"
adb shell input keyevent KEYCODE_HOME
adb logcat -c

adb shell monkey -p com.contribox.app -c android.intent.category.LAUNCHER 1
for i in 1 2 3 4 5 6; do sleep 5; adb exec-out screencap -p > "$OUT/1-open-${i}.png"; adb shell dumpsys activity activities | grep -m1 topResumedActivity >> "$OUT/steps.txt"; done
sleep 15; adb exec-out screencap -p > "$OUT/2-open.png"
adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml "$OUT/ui.xml"
tapText "Continue with Google"
sleep 20; adb exec-out screencap -p > "$OUT/3-google-sign-in.png"
adb shell dumpsys activity activities | grep -m1 topResumedActivity >> "$OUT/steps.txt"
adb logcat -d -v time > "$OUT/logcat-all.txt"
exit 0
