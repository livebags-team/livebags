#!/usr/bin/env bash
# Runs inside the Android emulator job: installs the debug APK, opens a paper bag on BONK via the
# debug deep link, pins its Live Update and captures proof (screenshots + notification dump).
set -u
OUT=${OUT:-artifacts}
APK=${APK:-apk/app-debug.apk}
PKG=com.castlemints.livebags
BONK=DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "saved $1.png"; }

adb wait-for-device
adb shell getprop ro.build.version.release > "$OUT/android-version.txt"
adb shell getprop ro.build.version.sdk >> "$OUT/android-version.txt"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82 || true

adb install -r -g "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true

# Proxy runs on the CI host; the emulator reaches it at 10.0.2.2.
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/open?mint=$BONK\&size=100\&tp=5\&sl=5" $PKG
sleep 25
shot 01-bag-detail
adb shell input keyevent KEYCODE_BACK
sleep 3
shot 02-home

# Let the tracker post a couple of updates.
sleep 35
adb shell input keyevent KEYCODE_HOME
sleep 3
shot 03-status-bar
adb shell cmd statusbar expand-notifications
sleep 3
shot 04-notification-shade
adb shell cmd statusbar collapse

# Lock screen: sleep then wake without unlocking.
adb shell input keyevent KEYCODE_SLEEP
sleep 3
adb shell input keyevent KEYCODE_WAKEUP
sleep 3
shot 05-lock-screen

# Evidence for the report: is the notification promoted, and what does the chip say?
adb shell dumpsys notification --noredact > "$OUT/dumpsys-notification.txt" 2>&1 || true
grep -n -i -E "livebags|PROMOTED|shortCriticalText|ProgressStyle|android.requestPromotedOngoing" "$OUT/dumpsys-notification.txt" | head -80 > "$OUT/notification-summary.txt" || true
adb logcat -d -s BagTracker:V AndroidRuntime:E > "$OUT/logcat.txt" 2>&1 || true
adb logcat -d | grep -i -E "livebags|FATAL" | tail -200 > "$OUT/logcat-app.txt" || true
echo "done"
