#!/usr/bin/env bash
# Baseline numbers from the minified release build on an emulator with fake AirPods.
set -x
P=app.podstem
A=$P/me.kavishdevar.librepods.presentation.activities.MainActivity
O=$PWD/out
adb root; sleep 3; adb wait-for-device
adb install -r android/app/build/outputs/apk/foss/release/*.apk
for p in BLUETOOTH_CONNECT BLUETOOTH_SCAN BLUETOOTH_ADVERTISE POST_NOTIFICATIONS READ_PHONE_STATE ANSWER_PHONE_CALLS ACCESS_FINE_LOCATION RECORD_AUDIO; do adb shell pm grant $P android.permission.$p; done
adb shell appops set $P SYSTEM_ALERT_WINDOW allow

db() { adb shell am force-stop $P; adb shell "sqlite3 /data/data/$P/databases/librepods.db \"$1\""; }

# first start creates the database; then skip the onboarding
adb shell am start -W -n $A; sleep 8
adb exec-out screencap -p > $O/first.png
db ".tables"
db "INSERT OR REPLACE INTO AppStateEntity (id,isPremium,hasCompletedOnboarding,lastVersionShown,hasConnectedToAACP,firstSuccessfulConnectionTime,reviewPrompted,timeUntilFOSSPremiumExpiry) VALUES (0,1,1,'$(sed -n 's/.*[nN]ame *= *//p' android/version.properties | head -1)',1,1,1,0);"

cold() { # cold start times, ms
  for i in $(seq 1 ${2:-12}); do
    adb shell am force-stop $P; sleep 2
    adb shell am start -W -n $A | sed -n "s/TotalTime: /$1 /p"
    sleep 3
  done
}
cold empty | tee $O/start.txt
adb shell cmd package compile -m speed -f $P
cold empty-aot | tee -a $O/start.txt
adb exec-out screencap -p > $O/home.png

# fake AirPods
python tools/fake_airpods.py android-netsim A3063 > $O/airpods.txt 2>&1 &
sleep 10
tail -5 $O/airpods.txt
adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml $O/
adb shell dumpsys meminfo $P > $O/mem.txt
adb shell dumpsys gfxinfo $P > $O/gfx.txt
adb logcat -d > $O/logcat.log
adb shell getprop ro.build.id
true
