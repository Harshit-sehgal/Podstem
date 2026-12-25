#!/usr/bin/env bash
# draws the real screens with made-up AirPods; $1 is the build
. lab/setup.sh
setup apk/$1.apk
adb shell cmd package compile -m speed -f $P | sed "s/^/RESULT $1 compile /"
adb logcat -c
adb shell am start -W -n $P/me.kavishdevar.librepods.BenchActivity --es counts "${COUNTS:-100,0,10,500}" $EXTRA | grep -i "status\|error" | sed "s/^/RESULT $1 /"
( adb logcat -s LABRESULT | grep --line-buffered -o "hold .*" | while read -r _ what; do
    for n in 1 2 3; do adb exec-out screencap -p > hold.png < /dev/null; convert hold.png -crop 1080x500+0+0 +repage -resize 540x -quality 70 hold.jpg; echo "RESULT $1 picture_${what}_$n $(base64 -w0 hold.jpg)"; done
  done ) &
for i in $(seq 150); do
  sleep 5
  adb logcat -d -s LABRESULT | grep -q " done$" && break
  adb shell pidof $P > /dev/null || { echo "RESULT $1 app is gone"; break; }
  if [ $i = 4 ]; then adb exec-out screencap -p > look.png; convert look.png -resize 320x -quality 45 look.jpg && echo "RESULT $1 picture_bench $(base64 -w0 look.jpg)"; fi
done
adb logcat -d -s LABRESULT | grep -v beginning | sed "s/.*LABRESULT *: */RESULT $1 /"
adb logcat -b crash -d | head -25 | sed "s/^/RESULT $1 /"

kill %1 2> /dev/null; true
