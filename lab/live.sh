#!/usr/bin/env bash
# screens and recordings with fake AirPods; $1 is the build
. lab/setup.sh; setup apk/$1.apk
export O=$PWD/out; mkdir -p $O
python tools/fake_airpods.py android-netsim A3063 > $O/airpods.txt 2>&1 &
sleep 8
adb shell svc bluetooth enable; sleep 4
seen() { adb shell "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml" > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml > $O/u.xml; python3 -I lab/ui.py find "$1" < $O/u.xml 2> /dev/null; }
adb shell am start -a android.settings.BLUETOOTH_SETTINGS > /dev/null; sleep 4
at=$(seen "Pair new device") && adb shell input tap $at; sleep 12
for t in "Test AirPods Pro" Pair PAIR; do for i in 1 2 3 4; do at=$(seen "$t") && { adb shell input tap $at; sleep 5; break; }; sleep 2; done; done
echo "RESULT bonded $(adb shell dumpsys bluetooth_manager | grep -A3 'Bonded devices' | tr '\n' ' ')"
grep -o 'text="[^"]\+"' $O/u.xml | tr '\n' ' ' | sed 's/^/RESULT ui /'; echo
tail -8 $O/airpods.txt | sed 's/^/RESULT fake /'
adb shell am start -W -n $A > /dev/null; sleep 15
adb exec-out screencap -p > $O/live.png; adb logcat -d | grep -iE "librepods|AACP|FATAL|createSocket" | tail -25 | sed 's/^/RESULT log /'
printf 'state\n\n' | timeout 5 nc -q2 localhost 7777 | sed 's/^/RESULT state /'
SECONDS_EACH=15 bash lab/screens.sh 2>&1 | sed "s/^/RESULT $1 /"
COUNTS="0 500 2000" bash lab/recordings.sh 2>&1 | sed "s/^/RESULT $1 /"
tail -8 $O/airpods.txt | sed 's/^/RESULT fake /'
