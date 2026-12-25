#!/usr/bin/env bash
# (b) Each main screen, 20 s of just looking, AirPods connected and idle. The pair "x" and "x.quiet"
# (advertisements stopped) tells what the screen redraws although nothing on it changed.
source "$(dirname "$0")/lib.sh"
S=${SECONDS_EACH:-20}
adb shell "rm -f /data/media/0/Android/data/$P/files/Recordings/*"

both() {
  watch "$1" "$S"
  fake silent > /dev/null; sleep 3
  watch "$1.quiet" "$S"
  fake state > /dev/null; sleep 2
}

stop_app; settings; open_connected || exit 0
both airpods
profile airpods
pss airpods
for screen in "Find AirPods" Recorder "Heart Rate" "Listen and sounds" "Head Gestures"; do
  to_top
  tap "$screen" || continue
  name=$(echo "$screen" | tr 'A-Z ' 'a-z_')
  sleep 4
  adb exec-out screencap -p > "$O/screen_$name.png"
  # Head Gestures is not idle: it asks for 25 reports a second and draws them
  both "$name"
  [ "$screen" = "Head Gestures" ] && profile head_gestures
  back
done
back # from the AirPods to the list of devices
sleep 2; adb exec-out screencap -p > "$O/screen_devices.png"
both devices

# in the background nothing should be drawn, and little should run
adb shell input keyevent HOME; sleep 8
watch background "$S"

# the debug screen, with a full list of packets (each command to the fake sends one)
stop_app; settings "debugMode=1"; open_connected || exit 0
for i in $(seq ${PACKETS:-300}); do echo "battery left $((50 + i % 2))"; done > "$O/packets.txt"; echo >> "$O/packets.txt"
timeout 120 nc -q5 localhost 7777 < "$O/packets.txt" > /dev/null; sleep 3
tap debug && { sleep 5; both debug_300; pss debug_300; }
stop_app; settings
