#!/usr/bin/env bash
# the recordings list, with pictures of the screen; $1 is the build
. lab/setup.sh
which convert > /dev/null || { sudo apt-get update -q > /dev/null; sudo apt-get install -y -q imagemagick > /dev/null; }
sed '/^SECONDS_EACH/,$d; /logcat/d' lab/live.sh > /tmp/first.sh
. /tmp/first.sh
adb shell cmd companiondevice associate 0 $P F5:F4:F3:F2:F1:F0 2>&1 | sed 's/^/RESULT companion /'
adb shell dumpsys companiondevice | grep -i "F5:F4\|podstem" | head -3 | sed 's/^/RESULT companion /'
. lab/lib.sh
{ settings; open_connected; look connected; tap 'Not connected'; sleep 4; look device; } 2>&1 | sed "s/^/RESULT $1 /"
COUNTS="100 500 2000" bash lab/recordings.sh 2>&1 | grep -v pushed | sed "s/^/RESULT $1 /"
{ adb logcat -b crash -d | head -25; } 2>&1 | sed "s/^/RESULT $1 /"
