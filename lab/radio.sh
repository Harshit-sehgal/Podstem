#!/usr/bin/env bash
# screens and recordings with fake AirPods; $1 is the build
. lab/setup.sh; setup test-apks/current.apk
export O=$PWD/out; mkdir -p $O
python tools/fake_airpods.py android-netsim A3063 > $O/airpods.txt 2>&1 &
sleep 8
adb shell svc bluetooth enable; sleep 4
seen() { adb shell "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml" > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml > $O/u.xml; python3 -I lab/ui.py find "$1" < $O/u.xml 2> /dev/null; }
adb shell am start -a android.settings.BLUETOOTH_SETTINGS > /dev/null; sleep 4
at=$(seen "Pair new device") && adb shell input tap $at; sleep 12
for t in "Test AirPods Pro" Pair PAIR; do for i in 1 2 3 4; do at=$(seen "$t") && { adb shell input tap $at; sleep 5; break; }; sleep 2; done; done
tail -4 "$O/airpods.txt"
adb shell am start -W -n "$A" >/dev/null; sleep 10
fake() { printf '%s\n\n' "$1" | timeout 4 nc -q1 localhost 7777; }
cache() { adb shell "sqlite3 /data/data/$P/databases/librepods.db 'SELECT hex(cache) FROM AppleEntity;'" ; }
for i in $(seq 1 12); do fake state |grep -q 'aacp=True' && break; sleep 2; done
fake state
seen "Noise Cancellation" || true
grep -o 'text="[^"]\+"' "$O/u.xml" | head -25
for i in 1 2 3; do
  if at=$(seen "Not connected"); then adb shell input tap $at; sleep 5; fi
  fake state |grep 'aacp=True' && break
  sleep 2
done
tail -20 "$O/airpods.txt"
adb logcat -d -b crash |head -20
adb logcat -d |grep -E 'LibrePodsService|AACP'|tail -15
set -eo pipefail
trap 'echo failure at line $LINENO; tail -14 "$O/airpods.txt"; adb logcat -d -b crash |head -14' ERR
fake state | grep "aacp=True"
fake 'ear in in'
fake 'battery left 15'
sleep 4
first=$(cache)
echo "first cache bytes ${#first}"
test -n "$first"
fake 'control 0D 03'
sleep 2
other=$(cache)
echo "second cache bytes ${#other}"
test "$first" != "$other"
fake 'control 0D 02'
sleep 2
test "$(cache)" = "$first"
echo 'Listening mode cache round-trip verified'
printf 'control 0D 03\n\n' | nc -q1 localhost 7777 &
sleep 0.15
printf 'drop\n\n' | timeout 5 nc -q1 localhost 7777 || true
sleep 2
test "$(cache)" = "$other"
echo 'Disconnect flush passed'
adb shell pidof "$P"
adb logcat -b crash -d |head -12
adb shell "sqlite3 /data/data/$P/databases/librepods.db 'PRAGMA integrity_check;'"
