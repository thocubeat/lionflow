#!/bin/bash
# Runs inside an emulator job: goes through the Map tab and the trip planner in demo mode the way a person would, and
# takes a picture of every step. The address search and the route need the internet, as in the app.
APK=Android/app/build/outputs/apk/debug/app-debug.apk
PKG=no.lionflow.app.debug
OUT=${1:-/tmp/planner}
mkdir -p "$OUT"
adb install -r "$APK"
sleep 40
adb shell settings put global hide_error_dialogs 1   # the emulator's own launcher sometimes hangs: its message would lie over everything
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
adb shell input keyevent KEYCODE_ENTER
adb shell am force-stop com.google.android.apps.nexuslauncher || true
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
adb emu geo fix 10.7522 59.9139

snap() { N=$((N + 1)); adb exec-out screencap -p > "$OUT/$PRE$(printf %02d $N)-$1.png"; }
# Taps the middle of the first thing whose text or description holds the words. Waits for it up to $2 seconds.
tap() {
  local end=$((SECONDS + ${2:-8})) at
  while :; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
    adb pull /sdcard/ui.xml /tmp/ui.xml > /dev/null 2>&1
    at=$(python3 - "$1" <<'PY'
import re, sys
try: s = open('/tmp/ui.xml', encoding='utf-8').read()
except OSError: sys.exit()
want = sys.argv[1].lower()
for m in re.finditer(r'<node [^>]*>', s):
    n = m.group(0)
    if 'class="android.widget.EditText"' in n: continue   # what was typed is not what is looked for
    t = re.search(r' text="([^"]*)"', n).group(1) + '|' + re.search(r'content-desc="([^"]*)"', n).group(1)
    if want in t.lower():
        a, b, c, d = map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n).groups())
        if c > a and d > b: print((a + c) // 2, (b + d) // 2); break
PY
)
    [ -n "$at" ] && { adb shell input tap $at; sleep 1.5; return 0; }
    [ $SECONDS -ge $end ] && { [ -n "$3" ] || { echo "NOT FOUND: $1"; snap "missing-${1// /-}"; }; return 1; }
    sleep 1
  done
}
open_map() { adb shell am force-stop $PKG; adb shell am start -W -n $PKG/no.lionflow.app.MainActivity --es demo_tab Map > /dev/null; sleep "${1:-9}"; }
plan_to() { tap "where to" && sleep 1 && adb shell input text "$1" && sleep 5; }

walk() {
  N=0
  open_map 14; snap map
  plan_to Lillehammer; snap search-typed
  tap "Lillehammer" 6
  sleep 5; snap trip-first
  sleep 40; snap trip-plan
  adb shell input swipe $((W/2)) $((H*55/100)) $((W/2)) $((H*12/100)) 300; sleep 2; snap plan-tall
  adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*25/100)) 500; sleep 1; snap plan-tall-2
  adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*25/100)) 500; sleep 1; snap plan-tall-3
  adb shell input keyevent KEYCODE_BACK; sleep 2; snap map-with-recent
  tap "Map type"; snap map-type; tap "Map type"
  # A long trip, with charging stops.
  plan_to Trondheim; tap "Trondheim" 6; sleep 60; snap long-plan
  # The row of choices goes on to the right.
  adb shell input swipe $((W*90/100)) $((H*207/1000)) $((W*30/100)) $((H*207/1000)) 300; sleep 1; snap choices
  tap "Trip options" 4 && { snap options; adb shell input keyevent KEYCODE_BACK; sleep 1; }
  adb shell input swipe $((W*30/100)) $((H*207/1000)) $((W*95/100)) $((H*207/1000)) 300; sleep 1
  tap "Add stop"; snap add-stop
  adb shell input text "Hamar"; sleep 5; tap "Hamar" 6; sleep 45; snap with-stop
  adb shell input swipe $((W/2)) $((H*55/100)) $((W/2)) $((H*12/100)) 300; sleep 2; snap with-stop-tall
  tap " kW" 5; snap stop-open
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 2
  open_map; tap "where to"; sleep 2; snap search-recent
  # The Battery page's help for a car that doesn't charge.
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/no.lionflow.app.MainActivity --es demo_tab Charging > /dev/null; sleep 6
  for i in 1 2 3 4 5 6; do adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*48/100)) 500; sleep 1; tap "Car not charging" 1 quiet && break; done
  sleep 2; snap charge-help
  adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*25/100)) 400; sleep 1; snap charge-help-2
  tap "Fast chargers on the map" 4; sleep 8; snap charge-help-map
  open_map; plan_to Trondheim; tap "Trondheim" 6; sleep 45
  # Only some charging networks: one that is all along the road, then one that is not.
  tap "Charging networks"; snap networks; tap "Ionity" 4; snap networks-picked; tap "Done"; sleep 20; snap one-network
  tap "Ionity" 4; sleep 1; tap "Ionity" 4; tap "Show all" 3; adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*30/100)) 300; sleep 1; snap networks-all
  tap "Recharge" 4; tap "Done"; sleep 25; snap few-chargers
  adb shell input swipe $((W/2)) $((H*55/100)) $((W/2)) $((H*12/100)) 300; sleep 2; snap few-chargers-tall
  adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*25/100)) 500; sleep 1; snap few-chargers-tall-2
  open_map; plan_to Trondheim; tap "Trondheim" 6; sleep 25; tap "Recharge" 4; tap "All networks" 4; tap "Done"; sleep 3
}
# Favourites and saved trips, which lie on drums that roll up and down.
drums() {
  N=0
  open_map 14
  for q in Hamar Bergen; do
    tap "where to"; sleep 1; snap open-$q; adb shell input text $q; sleep 5; for i in 1 2 3; do tap "Save this place" 3; done; snap stars-$q
    adb shell input keyevent KEYCODE_BACK; sleep 1; open_map
  done
  for q in Lillehammer Drammen Moss; do
    plan_to $q; tap "$q" 6; sleep 35
    adb shell input swipe $((W/2)) $((H*55/100)) $((W/2)) $((H*12/100)) 300; sleep 2
    for i in 1 2 3 4 5 6 7 8; do tap "Save trip" 1 quiet && break; adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*35/100)) 400; sleep 1; done
    sleep 1; snap save-$q; tap "Exactly as planned" 4; sleep 1; open_map
  done
  tap "where to"; sleep 2; snap drums-typing
  adb shell input keyevent KEYCODE_BACK; sleep 2; snap drums
  adb shell settings put global animator_duration_scale 1   # so that a flick rolls on
  adb shell input swipe $((W/2)) $((H*28/100)) $((W/2)) $((H*21/100)) 500; sleep 2; snap drums-rolled
  adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*19/100)) 60; snap drums-rolling; sleep 2; snap drums-end
  adb shell settings put global animator_duration_scale 0
}
PRE=drums-; W=1080; H=2400; adb shell wm size ${W}x$H; adb shell wm density 420; sleep 3; drums
PRE=phone-; W=1080; H=2400; adb shell wm size ${W}x$H; adb shell wm density 420; sleep 3; walk
PRE=small-; W=1080; H=1920; adb shell wm size ${W}x$H; adb shell wm density 420; sleep 3
N=0; open_map; snap map; plan_to Trondheim; tap "Trondheim" 6; sleep 50; snap plan
PRE=tablet-; adb shell wm size 2560x1600; adb shell wm density 320; sleep 3
N=0; open_map; snap map; plan_to Trondheim; snap search; tap "Trondheim" 6; sleep 50; snap plan
adb shell wm size reset; adb shell wm density reset
adb logcat -d -v brief AndroidRuntime:E '*:S' > "$OUT/crashes.txt" || true
grep -q "$PKG" "$OUT/crashes.txt" && { cat "$OUT/crashes.txt"; exit 1; }
exit 0
