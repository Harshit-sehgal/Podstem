#!/usr/bin/env bash
# what a background sound costs while the app is not on screen; $1 is the build
. lab/setup.sh
setup apk/$1.apk
adb shell cmd package compile -m speed -f $P > /dev/null
count() { # times woken, and CPU in 10 ms ticks, since the process started: app, its sound thread, audioserver
  adb shell "for p in \$(pidof $P) \$(pidof audioserver); do cat /proc/\$p/task/*/status | awk '/^voluntary/ {n += \$2} END {printf \"%d \", n}'; awk '{printf \"%d \", \$14 + \$15}' /proc/\$p/stat; done
    for t in /proc/\$(pidof $P)/task/*; do grep -q '^listen' \$t/comm && awk '/^voluntary/ {printf \"%d \", \$2}' \$t/status; done"
}
for s in BALANCED RAIN; do
  adb logcat -c; adb shell am force-stop $P
  adb shell am start -W -n $P/me.kavishdevar.librepods.BenchActivity --es sound $s > /dev/null
  for i in $(seq 30); do adb logcat -d -s LABRESULT | grep -q ready && break; sleep 1; done
  adb shell dumpsys media.audio_flinger | grep -A3 -i "$(adb shell pidof $P | tr -d '\r')" | head -8 | sed "s/^/RESULT $1 $s flinger /"
  adb shell input keyevent HOME; sleep 5
  a=($(count)); sleep 40; b=($(count))
  echo "RESULT $1 $s per second: app wakes $(( (b[0]-a[0])/40 )), sound thread wakes $(( (b[4]-a[4])/40 )), audioserver wakes $(( (b[2]-a[2])/40 )); CPU ms: app $(( (b[1]-a[1])/4 ))/10, audioserver $(( (b[3]-a[3])/4 ))/10"
  adb shell dumpsys media.audio_flinger | grep -i underrun | head -5 | sed "s/^/RESULT $1 $s /"
  echo "RESULT $1 $s memory $(adb shell dumpsys meminfo $P | grep -E 'TOTAL PSS|Dalvik Heap' | tr -s ' \n' ' ')"
  for i in $(seq 60); do adb logcat -d -s LABRESULT | grep -q " done$" && break; sleep 1; done
  adb logcat -d -s LABRESULT ListenService | grep -v beginning | sed "s/^.\{0,18\}//; s/^/RESULT $1 /"
done
adb logcat -b crash -d | head -25 | sed "s/^/RESULT $1 /"
