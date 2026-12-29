#!/usr/bin/env bash
# Starts the watch app on an emulator with a sample car and takes pictures of it. Fails when the app crashes.
# watch-shots.sh <apk> <folder for the pictures>
set -uo pipefail
apk="$1"; out="$2"; pkg=no.lionflow.app.r8test
mkdir -p "$out"
adb install -r "$apk" || exit 1
# A new watch shows "Starting…" and then the charging picture for a while after Android says it is up.
adb shell dumpsys battery unplug; adb shell settings put global stay_on_while_plugged_in 7; adb shell settings put system screen_off_timeout 1800000
sleep 90
adb shell input keyevent KEYCODE_WAKEUP
adb logcat -c

shot() { sleep 2; adb exec-out screencap -p > "$out/$1.png"; echo "$1: $(stat -c %s "$out/$1.png") bytes"; }
start() { adb shell am force-stop $pkg; adb shell am start -W -n $pkg/no.lionflow.wear.MainActivity "$@"; }
# Taps the first thing on the screen with this text.
tap() {
  adb shell uiautomator dump /sdcard/w.xml >/dev/null; adb pull /sdcard/w.xml /tmp/w.xml >/dev/null
  local at; at=$(python3 - "$1" <<'P'
import re, sys
for t, a, b, c, d in re.findall(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', open('/tmp/w.xml', encoding='utf-8').read()):
    if t == sys.argv[1]: print((int(a) + int(c)) // 2, (int(b) + int(d)) // 2); break
P
)
  echo "tap $1 at $at"; [ -n "$at" ] && adb shell input tap $at
}
up() { adb shell input swipe 227 340 227 "$1" 900; }

sample=$(python3 - <<'P'
import base64, json
print(base64.b64encode(json.dumps({
    "name": "E-5008", "battery": "64 %", "range": "≈ 275 km", "fuel": False, "locked": True, "status": "Charging at 11 kW",
    "place": "Home", "today": "38 km", "yesterday": "52 km", "updated": "2 min ago", "cars": 1,
    "extras": [{"id": "doors", "label": "Doors", "value": "All closed"}, {"id": "odometer", "label": "Odometer", "value": "13,412 km"},
               {"id": "outside", "label": "Outside", "value": "4 °C"}],
    "garage": {"state": "Closed", "one": False},
}).encode()).decode())
P
)

start; sleep 8; shot 0-start
sleep 32; shot 0-no-phone
start --es sample "$sample"; sleep 4
shot 1-battery
up 190; shot 2-buttons
cp /tmp/w.xml "$out/w.xml" 2>/dev/null
tap Unlock; shot 3-unlock
adb shell input keyevent KEYCODE_BACK; sleep 1
up 120; up 160; shot 4-parked
up 120; shot 5-more
tap "Garage door"; shot 6-garage

adb logcat -d -v brief AndroidRuntime:E '*:S' > "$out/crash.txt"
if grep -q "$pkg" "$out/crash.txt"; then cat "$out/crash.txt"; echo "::error::The watch app crashed"; exit 1; fi
adb shell pidof $pkg || { echo "::error::The watch app isn't running"; exit 1; }
