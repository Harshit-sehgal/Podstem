# Shared by the scenarios. Source it. Needs: adb root, the app installed with its permissions and the
# onboarding skipped, and (a, b) tools/fake_airpods.py paired and listening on localhost:7777.
P=${P:-app.podstem}
A=$P/me.kavishdevar.librepods.presentation.activities.MainActivity
O=${O:-$PWD/out}; mkdir -p "$O"
LIB=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

say() { echo "$1 $2"; }
fake() { printf '%s\n\n' "$1" | timeout 5 nc -q2 localhost 7777; }   # one command, then the empty line that hangs up
linked() { fake state | grep -q 'aacp=True'; }
sql() { adb shell "sqlite3 /data/data/$P/databases/librepods.db \"$1\""; }

# puts a named settings row in place, with column=value pairs on top of the defaults. App must be stopped.
settings() {
  sql "INSERT OR IGNORE INTO AppSettingsEntity (id, overrideMaterialColor) VALUES (0, -71922358402678784);"
  sql "UPDATE AppSettingsEntity SET fontSettings=X'BFFF', blurTopBarInMaterial=1, debugMode=0, designSystem='Material'${1:+, $1} WHERE id=0;"
}

launch() { adb shell am start -W -n "$A" > /dev/null; }
stop_app() { adb shell am force-stop "$P"; sleep 2; }
front() { adb shell dumpsys activity activities | grep -m1 -i 'ResumedActivity' | grep -q "$P"; }

# starts the app and waits until it is connected to the fake AirPods; it then opens their screen by itself
open_connected() {
  stop_app; launch
  for _ in $(seq 40); do linked && { sleep 5; return 0; }; sleep 1; done
  say not_connected 1; return 1
}

dump() { # the dump fails while the screen keeps changing, so try again
  for _ in 1 2 3 4 5; do
    adb shell "rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml" > /dev/null 2>&1
    adb exec-out cat /sdcard/u.xml > "$O/u.xml" 2> /dev/null
    grep -q '<hierarchy' "$O/u.xml" && return 0
  done
  return 1
}
# puts the screen into the log: its text, and a small picture as base64
look() {
  adb exec-out screencap -p > "$O/look.png"; dump; echo "look_$1 $(grep -oE '(text|content-desc)="[^"]+"' "$O/u.xml" | cut -d'"' -f2 | tr '\n' '|')"
  convert "$O/look.png" -resize 320x -quality 45 "$O/look.jpg" && echo "picture_$1 $(base64 -w0 "$O/look.jpg")"
}
scans() { echo "scans_$1 $(adb shell dumpsys bluetooth_manager | grep -A14 "^ *$P" | grep -iE 'result|scan' | head -8 | tr -s ' \n' ' ')"; }
seen() { dump && python3 -I "$LIB/ui.py" find "$1" < "$O/u.xml" > /dev/null; }

# taps the item with this exact text, scrolling down until it shows up
tap() {
  local at
  for _ in $(seq 14); do
    dump && at=$(python3 -I "$LIB/ui.py" find "$1" < "$O/u.xml") && { adb shell input tap $at; return 0; }
    adb shell input swipe 540 1700 540 1000 300; sleep 1
  done
  look "after_failed_tap"
  say "tap_failed_$(echo "$1" | tr ' ' _)" 1; return 1
}
to_top() { for _ in 1 2 3 4 5 6; do adb shell input swipe 540 900 540 2000 100; done; sleep 1; }
back() { adb shell input keyevent BACK; sleep 2; }

# CPU ticks (10 ms) used so far: whole process, main thread, RenderThread
ticks() {
  adb shell "p=\$(pidof $P); sed 's/.*) //' /proc/\$p/stat | cut -d' ' -f12,13; sed 's/.*) //' /proc/\$p/task/\$p/stat | cut -d' ' -f12,13
    for t in /proc/\$p/task/*; do grep -q '^RenderThread' \$t/comm && { sed 's/.*) //' \$t/stat | cut -d' ' -f12,13; break; }; done" |
    awk '{printf "%d ", $1 + $2} END {print ""}'
}
gfx_reset() { adb shell dumpsys gfxinfo "$P" reset > /dev/null; }

# what just looking at the screen costs: watch <name> [seconds]
watch() {
  local n=$1 s=${2:-20} a b
  gfx_reset; a=($(ticks)); sleep "$s"; b=($(ticks))
  say "$n.cpu_ms_per_s" $(( (b[0] - a[0]) * 10 / s ))
  say "$n.main_thread_ms_per_s" $(( (b[1] - a[1]) * 10 / s ))
  say "$n.render_thread_ms_per_s" $(( (${b[2]:-0} - ${a[2]:-0}) * 10 / s ))
  adb shell dumpsys gfxinfo "$P" framestats > "$O/gfx_$n.txt"
  python3 -I "$LIB/ui.py" frames "$n" "$s" < "$O/gfx_$n.txt"
}
pss() { say "$1.pss_kb" "$(adb shell dumpsys meminfo "$P" | awk '/TOTAL PSS:/ {print $3; exit}')"; }

# where the main thread's time goes; names are R8's, see the mapping in the artifact
profile() { # profile <name> [seconds]
  adb shell "command -v simpleperf > /dev/null && simpleperf record -p \$(pidof $P) -e cpu-clock -f 1000 -g --duration ${2:-15} -o /data/local/tmp/p.data > /dev/null 2>&1 &&
    simpleperf report -i /data/local/tmp/p.data --children --sort comm,symbol --percent-limit 1" > "$O/prof_$1.txt" 2>&1 || true
}
