#!/usr/bin/env bash
# Runs inside the Android emulator job: installs the debug APK, opens a paper bag on BONK via the
# debug deep link, pins its Live Update and captures proof (screenshots + notification dump).
set -u
OUT=${OUT:-artifacts}
APK=${APK:-apk/app-debug.apk}
PKG=com.castlemints.livebags
BONK=DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263
mkdir -p "$OUT"

# The emulator's System UI sometimes reports "isn't responding" on a slow CI host. Press "Wait"
# on that dialog before each screenshot so it doesn't cover the app.
calm() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 0
  local xml; xml=$(adb exec-out cat /sdcard/ui.xml 2>/dev/null)
  case "$xml" in *"t responding"*) ;; *) return 0 ;; esac
  local b; b=$(printf '%s' "$xml" | grep -o 'text="Wait"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | head -1)
  if [ -n "$b" ]; then
    set -- $(echo "$b" | tr -c '0-9' ' ')
    adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); echo "dismissed a System UI dialog"; sleep 1
  fi
}
shot() { calm; adb exec-out screencap -p > "$OUT/$1.png"; echo "saved $1.png"; }

adb wait-for-device
adb shell getprop ro.build.version.release > "$OUT/android-version.txt"
adb shell getprop ro.build.version.sdk >> "$OUT/android-version.txt"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82 || true

# Wait for the local proxy before the app needs it (a race here made some runs open no bag).
for i in $(seq 1 60); do
  curl -sf http://127.0.0.1:8787/health >/dev/null && { echo "proxy ready after ${i}s"; break; }
  sleep 1
done
# Keep the emulator's screen on for the whole run (some runs went black mid-way).
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 1800000 || true
adb shell input keyevent KEYCODE_WAKEUP || true
adb install -r -g "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true

# First open: the app lands straight on Home, no setup screens in the way.
adb shell am start -W -n $PKG/.MainActivity
sleep 6
shot 00-first-open

# Proxy runs on the CI host; the emulator reaches it at 10.0.2.2.
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/open?mint=$BONK\&size=100\&tp=5\&sl=5" $PKG
sleep 25
adb logcat -d -s LiveBags:V > "$OUT/livebags-log.txt" || true
shot 01-bag-detail
calm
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

# Lock screen: enable the swipe keyguard, then sleep and wake without unlocking.
adb shell locksettings set-disabled false || true
adb shell input keyevent KEYCODE_SLEEP
sleep 3
adb shell input keyevent KEYCODE_WAKEUP
sleep 3
shot 05-lock-screen

adb shell input keyevent 82 || true
adb shell wm dismiss-keyguard || true
sleep 2
# Desk mode preview (debug deep link), landscape like a phone on a stand.
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/desk" $PKG
sleep 20
shot 06-desk-mode
adb shell settings put system user_rotation 0
adb shell input keyevent KEYCODE_BACK

# New screens: Discover (trending movers) and the open-bag card.
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/discover" $PKG
sleep 12
shot 07-discover
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/token?mint=$BONK" $PKG
sleep 12
shot 08-token
adb shell input swipe 540 1800 540 700 300
sleep 2
shot 09-open-bag-card
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/motion" $PKG
sleep 4
shot 10-motion-states

# Secure the bag with REAL taps on Bagsy in the notification shade (as a person would).
bagsy_xy() {
  # Colour search first (works while the card animates), uiautomator as a fallback.
  xy=$(adb exec-out screencap | python3 ci/find_bagsy.py 2>/dev/null) && { echo "$xy"; return; }
  for _ in 1 2; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -E 'content-desc="Close bag"' | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tail -1)
    if [ -n "$b" ]; then
      echo "$b" | sed -E 's/bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"/\1 \2 \3 \4/' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'
      return
    fi
    sleep 1
  done
}
adb shell input keyevent KEYCODE_WAKEUP
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell cmd statusbar expand-notifications
sleep 2
XY=$(bagsy_xy)
echo "Bagsy at: ${XY:-not found}" | tee "$OUT/bagsy-tap.txt"
if [ -n "$XY" ]; then
  adb logcat -c
  adb shell input tap $XY
  sleep 0.9
  shot 11-zip-armed
  sleep 0.6
  adb shell input tap $XY
  sleep 0.5
  shot 12-zip-closing
  sleep 3
  shot 13-bag-secured
  adb logcat -d -v time > "$OUT/logcat-taps.txt" || true
fi
adb shell dumpsys notification --noredact | grep -iE "Bag secured|Bag closed" | head -3 > "$OUT/secured.txt" || true
adb shell cmd statusbar collapse

# Premium polish: fixed states of the living Bagsy, the zip track, type and skeletons. The motion
# sheet above swaps the screen for a plain View, so restart the app before the Compose screens.
adb shell am force-stop $PKG
sleep 1
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/polish" $PKG
sleep 4
shot 14-polish-gallery

# Hold to zip, with REAL long presses on the bag page: a short press that lets go early (must not
# close), a screenshot mid-hold, then the full hold that zips the bag shut.
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/open?mint=$BONK\&size=100\&tp=5\&sl=5" $PKG
sleep 15
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/bag" $PKG
sleep 4
shot 15-bag-page
TXY=$(adb exec-out screencap | python3 ci/find_track.py 2>/dev/null)
if [ -z "$TXY" ]; then
  adb shell input swipe 540 1700 540 1100 300
  sleep 2
  TXY=$(adb exec-out screencap | python3 ci/find_track.py 2>/dev/null)
fi
echo "Hold track at: ${TXY:-not found}" | tee "$OUT/hold-track.txt"
if [ -n "$TXY" ]; then
  set -- $TXY
  calm
  adb shell input swipe $1 $2 $1 $2 400
  sleep 1.5
  shot 16-hold-released-early
  calm
  adb shell input swipe $1 $2 $1 $2 2200 &
  sleep 0.75
  adb exec-out screencap -p > "$OUT/17-hold-mid.png"; echo "saved 17-hold-mid.png"
  wait
  sleep 2
  shot 18-hold-zipped
  set --
fi
# Diagnostics report as the app would copy it (also proves the recorder works).
adb shell run-as $PKG cat files/diag.log > "$OUT/diag.log" 2>/dev/null || true

# Evidence for the report: is the notification promoted, and what does the chip say?
adb shell dumpsys notification --noredact > "$OUT/dumpsys-notification.txt" 2>&1 || true
# Pull out our app's records in full so the promoted flag / chip text are visible.
awk '/pkg=com.castlemints.livebags/{p=1} p&&/NotificationRecord/&&!/castlemints/{p=0} p' "$OUT/dumpsys-notification.txt" | head -200 > "$OUT/livebags-notifications.txt" || true
grep -n -i -E "livebags|PROMOTED|shortCriticalText|ProgressStyle|android.requestPromotedOngoing" "$OUT/dumpsys-notification.txt" | head -80 > "$OUT/notification-summary.txt" || true
adb logcat -d -s BagTracker:V AndroidRuntime:E > "$OUT/logcat.txt" 2>&1 || true
adb logcat -d | grep -i -E "livebags|FATAL" | tail -200 > "$OUT/logcat-app.txt" || true
echo "done"
