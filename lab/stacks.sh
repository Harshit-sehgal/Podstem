#!/usr/bin/env bash
# what the main thread does while the first frame is late, and starts in alternating order
. lab/setup.sh; setup apk/main.apk
. lab/lib.sh
RETRACE=$(ls $ANDROID_HOME/cmdline-tools/*/bin/retrace | head -1)
t() { adb shell am force-stop $1; sleep 2; echo "RESULT start $3 $(adb shell am start -W -n $2 | sed -n 's/^TotalTime: //p' | tr -d '\r')"; sleep 3; }
settings; t $P $A warmup; t $P $A warmup
for i in 1 2 3 4 5 6; do
  stop_app; settings; t $P $A default
  stop_app; settings "blurTopBarInMaterial=0"; t $P $A no_blur
  t com.android.settings com.android.settings/.Settings system_settings
done
stop_app; settings
adb shell "rm -f /data/anr/*"
adb shell "am start -n $A > /dev/null; for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18; do p=\$(pidof $P); [ -n \"\$p\" ] && kill -3 \$p; sleep 0.2; done"; sleep 3
adb pull /data/anr anr > /dev/null
for f in $(ls anr/* | sort); do echo "RESULT stack $f"; awk '/^"main"/ {on=1} on && /^$/ {exit} on' $f | grep -v "  | " | head -45 | $RETRACE apk/main.txt; done
for i in 1 2 3; do
  adb shell "am force-stop $P; sleep 2; am start -n $A > /dev/null; sleep 1.$((i * 3)); debuggerd -b \$(pidof $P)" > bt.txt
  echo "RESULT native $i"; awk '/^"(RenderThread|'$P')"/ {on=1} /^"/ && !/RenderThread|'$P'/ {on=0} on' bt.txt | head -60
done
