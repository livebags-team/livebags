#!/usr/bin/env bash
# Records the real MWA connect + Sign-In with Solana flow against Solana Mobile's Fake Wallet.
set -x
OUT=${OUT:-wallet}; mkdir -p "$OUT"
PKG=com.castlemints.livebags
adb install -r -g "$FAKE" ; adb install -r -g "$APK"
adb shell settings put system screen_off_timeout 600000
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
n=0
shot(){ n=$((n+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; }
# tap the first node whose text or content-desc matches the regex (case-insensitive)
tap_re(){
  dump
  python3 - "$1" <<'PY'
import re,sys,xml.etree.ElementTree as E,subprocess
rx=re.compile(sys.argv[1],re.I)
try: root=E.parse('/tmp/u.xml').getroot()
except Exception: sys.exit(1)
for n in root.iter('node'):
  t=(n.get('text') or '')+' '+(n.get('content-desc') or '')
  if rx.search(t.strip()):
    b=re.findall(r'\d+',n.get('bounds'));x=(int(b[0])+int(b[2]))//2;y=(int(b[1])+int(b[3]))//2
    print('tap',t,x,y); subprocess.run(['adb','shell','input','tap',str(x),str(y)]); sys.exit(0)
sys.exit(1)
PY
}
try(){ for i in $(seq 1 ${2:-8}); do tap_re "$1" && return 0; sleep 1.5; done; return 1; }
adb shell screenrecord --bit-rate 6000000 --time-limit 170 /sdcard/wallet.mp4 &
REC=$!
sleep 1
# Fake Wallet first-run: open it once so it creates its keypair
adb shell monkey -p com.solana.mobilewalletadapter.fakewallet -c android.intent.category.LAUNCHER 1; sleep 4; shot fakewallet
adb shell am start -W -n $PKG/.MainActivity; sleep 5; shot home
for s in 1 2 3; do try 'connect' 2 && break; adb shell input swipe 540 1700 540 700 300; sleep 1; done
sleep 4; shot after-connect
dump; cp /tmp/u.xml "$OUT/ui-wallet-1.xml"
# Fake Wallet: authorize, then sign the SIWS message (button labels vary by version)
try '^(authorize|approve|allow|accept|connect|ok|sign in|sign|yes)$' 10; sleep 4; shot authorize
dump; cp /tmp/u.xml "$OUT/ui-wallet-2.xml"
try '^(sign|approve|sign in|authorize|ok|yes|accept)$' 8; sleep 5; shot signed
try '^(sign|approve|ok)$' 3; sleep 5; shot back-in-app
dump; cp /tmp/u.xml "$OUT/ui-app.xml"
# show the verified state, then re-run "Verify wallet" (another real sign)
try 'verify wallet' 3 && { sleep 3; shot verify; try '^(sign|approve|authorize|ok)$' 6; sleep 5; shot verified; }
sleep 3; shot final
kill -INT $REC 2>/dev/null; sleep 3
adb pull /sdcard/wallet.mp4 "$OUT/wallet.mp4"
adb logcat -d | grep -iE "livebags|mobilewallet|fakewallet|siws" | tail -300 > "$OUT/logcat.txt"
ls -la "$OUT"
exit 0
