#!/usr/bin/env bash
# Captures clean, dark-theme LiveBags screens for the livebags.fun landing page.
# Same app and same flow as ci/emulator-demo.sh, but with the phone in dark mode (like the Solana
# Seeker's own look) and a tidy status bar, so the shots carry no emulator clutter.
set -u
OUT=${OUT:-shots}
APK=${APK:-apk/app-debug.apk}
PKG=com.castlemints.livebags
BONK=DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263
mkdir -p "$OUT"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb exec-out cat /sdcard/ui.xml > "$OUT/$1.xml" 2>/dev/null; echo "saved $1"; }

adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 1800000 || true
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell input keyevent 82 || true

# Dark theme, like the Seeker's own imagery.
adb shell cmd uimode night yes || true
# Tidy status bar: fixed time, full battery (not charging), full signal, no notification icons.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 0941
demo battery -e level 100 -e plugged false -e powersave false
demo network -e wifi show -e level 4 -e fully true
demo network -e mobile show -e datatype none -e level 4 -e fully true
demo notifications -e visible false
# Clear what can be cleared before the app posts anything.
adb shell service call notification 1 >/dev/null 2>&1 || true

for i in $(seq 1 60); do curl -sf http://127.0.0.1:8787/health >/dev/null && { echo "proxy ready after ${i}s"; break; }; sleep 1; done
adb install -r -g "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb shell am start -W -n $PKG/.MainActivity
sleep 6
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/open?mint=$BONK\&size=100\&tp=5\&sl=5" $PKG
sleep 25
shot 01-bag-detail
adb shell input keyevent KEYCODE_BACK
sleep 3
shot 02-home
sleep 35
adb shell input keyevent KEYCODE_HOME
sleep 3
demo enter; demo clock -e hhmm 0941; demo notifications -e visible false
adb shell cmd statusbar expand-notifications
sleep 3
shot 03-shade
adb shell cmd statusbar collapse

adb shell locksettings set-disabled false || true
adb shell input keyevent KEYCODE_SLEEP
sleep 3
adb shell input keyevent KEYCODE_WAKEUP
sleep 4
shot 04-lock-screen
adb shell input keyevent 82 || true
adb shell wm dismiss-keyguard || true
sleep 2

# Desk mode, landscape.
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/desk" $PKG
sleep 12
shot 05-desk-mode
adb shell settings put system user_rotation 0
adb shell input keyevent KEYCODE_BACK
sleep 3

# Close the bag with two zips (the same broadcast a tap on the card sends), then show "Profit bagged".
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
sleep 1
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/zip" $PKG >/dev/null
adb shell cmd statusbar expand-notifications; sleep 1
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/zip" $PKG >/dev/null
adb shell cmd statusbar expand-notifications
sleep 8
shot 06-bag-secured
sleep 6
shot 07-bag-secured-later
adb shell cmd statusbar collapse
echo done
