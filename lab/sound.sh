#!/usr/bin/env bash
# how long the background sounds take to start; $1 is the build
. lab/setup.sh
setup apk/$1.apk
adb shell cmd package compile -m speed -f $P > /dev/null
adb logcat -c
adb shell am start -W -n $P/me.kavishdevar.librepods.BenchActivity --es sound 3 > /dev/null
for i in $(seq 100); do sleep 4; adb logcat -d -s LABRESULT | grep -q " done$" && break; done
adb logcat -d -s LABRESULT ListenService | grep -v beginning | sed "s/^.\{0,18\}//; s/^/RESULT $1 /"
adb logcat -b crash -d | head -25 | sed "s/^/RESULT $1 /"
