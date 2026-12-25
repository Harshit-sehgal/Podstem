#!/usr/bin/env bash
# (c) Cold starts: how much each suspect adds, by switching it off in the settings, then what the main
# thread did, section by section. No fake AirPods needed; with them linked the start is a bit longer.
source "$(dirname "$0")/lib.sh"
N=${STARTS:-10}
SYSTEM_FONT="fontSettings=X'BF70666F6E7446616D696C794F7074696F6E6D53797374656D44656661756C74FF'"

starts() { # starts <name>: median and worst TotalTime in ms, first run dropped
  launch; sleep 3
  for _ in $(seq "$N"); do
    stop_app; adb shell am start -W -n "$A" | tr -d '\r' | sed -n 's/^TotalTime: //p'; sleep 2
  done | sort -n | awk -v n="$1" '{t[NR] = $1} END {if (NR) {print n ".median_ms " t[int((NR + 1) / 2)]; print n ".worst_ms " t[NR]}}'
}
traced() { # traced <name>
  stop_app
  adb shell atrace --async_start -a "$P" -b 65536 am view dalvik res gfx wm > /dev/null
  launch; sleep 2
  adb shell atrace --async_stop > "$O/trace_$1.txt"
  python3 -I "$LIB/ui.py" trace "start_$1" < "$O/trace_$1.txt"
}

adb shell cmd package compile -m verify -f "$P" > /dev/null                    # as right after installing
stop_app; settings; starts start_default
traced default
stop_app; settings "$SYSTEM_FONT"; starts start_system_font
stop_app; settings "blurTopBarInMaterial=0"; starts start_no_blur
stop_app; settings
adb shell cmd package compile -m speed -f "$P" > /dev/null                     # the most a baseline profile could give
starts start_compiled
traced compiled
adb shell cmd package compile -m verify -f "$P" > /dev/null
# the process without the activity, as after a reboot: Application.onCreate and the service only
stop_app
