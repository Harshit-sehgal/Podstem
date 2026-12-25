#!/usr/bin/env bash
# (a) The Recorder screen with 0, 100, 500 and 2000 recordings: opening it, and 20 s of just looking at it.
# "quiet" is the same screen with the advertisements stopped, which shows how much of it they cause.
source "$(dirname "$0")/lib.sh"
D=/data/media/0/Android/data/$P/files/Recordings

make_files() { # valid headers and names, 50 ms of silence each, modification times in no order
  rm -rf "$O/rec"; mkdir -p "$O/rec"
  python3 -I - "$1" "$O/rec" <<'PY'
import os, random, struct, sys, uuid
n, where = int(sys.argv[1]), sys.argv[2]
hours = list(range(n)); random.Random(1).shuffle(hours)
data = bytes(6400)
head = b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " + struct.pack("<IHHIIHH", 16, 1, 1, 64000, 128000, 2, 16) + b"data" + struct.pack("<I", len(data))
for h in hours:
    t = 1_750_000_000 + h * 3600
    path = f"{where}/{uuid.uuid4()}_{t}000.wav"
    open(path, "wb").write(head + data)
    os.utime(path, (t, t))
PY
  tar -C "$O/rec" -cf "$O/rec.tar" .
  adb push "$O/rec.tar" /data/local/tmp/rec.tar > /dev/null
  adb shell "rm -rf $D; mkdir -p $D; tar -xpf /data/local/tmp/rec.tar -C $D
    chown -R \$(stat -c %u /data/data/$P):ext_data_rw $D; chmod 770 $D; chmod 660 $D/*.wav; restorecon -R $D; sync" 2> /dev/null
  say "recorder_$1.files" "$(adb shell "ls $D | wc -l")"
}

settings_done=0
for n in ${COUNTS:-0 100 500 2000}; do
  stop_app; [ $settings_done = 1 ] || { settings; settings_done=1; }
  make_files "$n"
  open_connected || continue
  tap "Not connected"; sleep 4
  tap Recorder || continue
  sleep 6; back                       # the first time also loads code, so the second is measured
  tap_at=
  dump && tap_at=$(python3 -I "$LIB/ui.py" find Recorder < "$O/u.xml") || { say "recorder_$n.lost" 1; continue; }
  sleep 3; gfx_reset; a=($(ticks))
  adb shell input tap $tap_at; sleep 5
  b=($(ticks))
  adb shell dumpsys gfxinfo "$P" framestats > "$O/gfx_open_$n.txt"
  python3 -I "$LIB/ui.py" frames "recorder_$n.open" 5 < "$O/gfx_open_$n.txt"   # frame_worst_ms = the freeze
  say "recorder_$n.open.main_thread_ms" $(( (b[1] - a[1]) * 10 ))
  watch "recorder_$n.look"
  pss "recorder_$n"
  adb exec-out screencap -p > "$O/recorder_$n.png"
  [ "$n" = 500 ] && profile recorder_500
  fake silent > /dev/null; sleep 3
  watch "recorder_$n.quiet"
  fake state > /dev/null                                                       # advertises again
  look "recorder_$n"
  front || say "recorder_$n.app_gone" 1
done
stop_app; adb shell "rm -rf $D/*"
