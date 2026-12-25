#!/usr/bin/env bash
. lab/setup.sh; sed '/^SECONDS_EACH/,$d; /^\. lab\/setup.sh/d' lab/live.sh > /tmp/first.sh
export P A
(. lab/setup.sh; . /tmp/first.sh) 2>&1 | grep -v "RESULT log"
. lab/lib.sh
adb shell which convert; which convert || sudo apt-get install -y -q imagemagick > /dev/null
{ settings; open_connected; look connected; scans before; ticks; sleep 20; ticks; scans after; back; look back; tap Recorder; look recorder; } 2>&1 | sed "s/^/RESULT $1 /"
