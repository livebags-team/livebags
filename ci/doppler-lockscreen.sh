#!/usr/bin/env bash
# LiveBags for Doppler: sell a bag from the LOCKED screen on an emulator and keep evidence.
#   OUT=artifacts APK=app-debug.apk bash ci/doppler-lockscreen.sh
# Needs the local API (doppler/scripts/local-api.ts) on the host at :8788 (10.0.2.2 from the emulator).
# The wallet bag is a debug dry run: every stage runs on the card, nothing is signed or sent on chain.
# The real routes are checked separately with eth_call against Base (route-simulation.json).
set -u
OUT=${OUT:-artifacts}; APK=${APK:?}
PKG=com.castlemints.livebags.doppler
API=http://127.0.0.1:8788
PIN=1234
mkdir -p "$OUT"
S="$OUT/summary.txt"; : > "$S"
note() { echo "$*" | tee -a "$S"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; note "shot $1"; }
keyguard() { adb shell dumpsys window 2>/dev/null | grep -iE "isKeyguardShowing|mDreamingLockscreen|KeyguardController|mShowingLockscreen|keyguardShowing" | head -5 | tr -s ' '; }
locked() { keyguard | grep -qiE "showing=true|isKeyguardShowing=true|mShowingLockscreen=true|keyguardShowing=true" && echo yes || echo no; }
uidump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml 2>/dev/null; }
# Centre of the first element with this resource id, as "x y".
centre() {
  uidump | tr '>' '\n' | grep "resource-id=\"$PKG:id/$1\"" | head -1 | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' |
    sed -E 's/bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"/\1 \2 \3 \4/' | awk '{ printf "%d %d", ($1+$3)/2, ($2+$4)/2 }'
}
# The live card redraws too often for uiautomator's idle wait; fall back to finding Bagsy by colour.
bagsy() { local xy; xy=$(centre bagsy); [ -n "$xy" ] || xy=$(adb exec-out screencap | python3 ci/find_bagsy.py 2>/dev/null); echo "$xy"; }
lock() { adb shell input keyevent KEYCODE_SLEEP; sleep 2; adb shell input keyevent KEYCODE_WAKEUP; sleep 3; }

adb shell getprop ro.build.version.release > "$OUT/android-version.txt"
adb install -r -g "$APK" >/dev/null && note "installed"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell appops set $PKG RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true
adb shell dumpsys deviceidle whitelist +$PKG >/dev/null 2>&1 || true

# Recent Doppler launches with a live pool price; one that trades against ETH for the route checks.
MINT=""; SIM=""
for m in $(curl -s "$API/api/recent?limit=20" | jq -r '.[].address'); do
  j=$(curl -s "$API/api/phone?op=prices&tokens=$m")
  p=$(echo "$j" | jq -r '.tokens[0].priceUsd // empty'); n=$(echo "$j" | jq -r '.tokens[0].numeraire // empty')
  [ -n "$p" ] || continue
  [ -n "$MINT" ] || { MINT=$m; note "card token $m ($n) price \$$p"; }
  if [ -z "$SIM" ] && { [ "$n" = "ETH" ] || [ "$n" = "WETH" ]; }; then SIM=$m; note "route token $m ($n)"; fi
  [ -n "$MINT" ] && [ -n "$SIM" ] && break
done
[ -n "$MINT" ] || { note "no priced Doppler token found"; exit 1; }

# The real phone routes, dry-run on Base with eth_call: buy with plain ETH, sell paid out as ETH to a main wallet.
if [ -n "$SIM" ]; then
  curl -s -m 90 "$API/api/probe?simulatePhone=$SIM" > "$OUT/route-simulation.json"
  note "route simulation: buy=$(jq -c .buy.result "$OUT/route-simulation.json" 2>/dev/null) sell=$(jq -c .sell.result "$OUT/route-simulation.json" 2>/dev/null) steps=$(jq -c '[.buy.steps,.sell.steps]' "$OUT/route-simulation.json" 2>/dev/null)"
else
  note "no ETH-paired launch in the last 20 to simulate"
fi

# ---- A: two taps on the lock screen, no fingerprint ----
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/fingerprint?on=0" $PKG >/dev/null
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/walletbag?mint=$MINT&tp=60&sl=60" $PKG >/dev/null
sleep 14; shot a1-app-wallet-bag
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin $PIN >/dev/null 2>&1 && note "PIN lock set"
lock; sleep 4
shot a2-locked-live-card
note "A locked before taps: $(locked)"
keyguard > "$OUT/keyguard.txt"
XY=$(bagsy)
note "bagsy on lock screen at: ${XY:-not found}"
if [ -n "$XY" ]; then
  # The second tap has to land within 6 seconds of the first, so reuse the spot instead of searching again.
  adb shell input tap $XY; sleep 1.0; shot a3-first-tap-half-zipped
  adb shell input tap $XY
  sleep 0.6; shot a4-second-tap-signing
  sleep 1.4; shot a5-confirming-on-base
  sleep 2.4; shot a6-zipped-shut
  sleep 2.5; shot a7-result-on-lock-screen
fi
note "A locked after sale: $(locked)"
keyguard >> "$OUT/keyguard.txt"

# ---- B: "Fingerprint to sell" on. The first tap arms on the lock screen as before; the second asks for
# the phone's own unlock (fingerprint, face or PIN; the emulator has only a PIN), then the phone sells. ----
adb shell locksettings clear --old $PIN >/dev/null 2>&1; adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard 2>/dev/null; sleep 2
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/clearalerts" $PKG >/dev/null
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/fingerprint?on=1" $PKG >/dev/null
adb shell am start -W -a android.intent.action.VIEW -d "livebags://debug/walletbag?mint=$MINT&tp=60&sl=60" $PKG >/dev/null
sleep 14
adb shell input keyevent KEYCODE_HOME
adb shell locksettings set-pin $PIN >/dev/null 2>&1
lock; sleep 4
shot b1-locked-live-card
XY=$(bagsy)
note "B bagsy at: ${XY:-not found}"
if [ -n "$XY" ]; then
  adb shell input tap $XY; sleep 1.0; shot b2-first-tap-armed
  note "B locked after first tap: $(locked)"
  adb shell input tap $XY
  sleep 2.5; shot b3-asks-for-unlock
  adb shell input text $PIN; adb shell input keyevent 66
  sleep 1.5; shot b4-selling-after-unlock
  sleep 7; shot b5-result
  adb shell cmd statusbar expand-notifications 2>/dev/null; sleep 2; shot b6-shade-result; adb shell cmd statusbar collapse 2>/dev/null
fi
note "B locked after sale (expected no: this mode unlocks): $(locked)"
keyguard >> "$OUT/keyguard.txt"

adb shell dumpsys notification --noredact 2>/dev/null | grep -A3 "pkg=$PKG" | head -60 > "$OUT/notification-summary.txt"
adb logcat -d > "$OUT/logcat-full.txt" 2>/dev/null
grep -iE "LiveBags|livebags|AndroidRuntime|FATAL" "$OUT/logcat-full.txt" | tail -300 > "$OUT/logcat.txt"
adb shell locksettings clear --old $PIN >/dev/null 2>&1 || true
note "done"
