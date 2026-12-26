#!/usr/bin/env bash
set -eo pipefail
source lab/setup.sh
test "$(adb shell getprop ro.kernel.qemu)" = 1
setup test-apks/current.apk
adb logcat -c
if [[ "$1" = audio ]]; then
    args='--es sound 1'
else
    args='--es counts 100,2000'
fi
adb shell am start -W -n "$P/me.kavishdevar.librepods.BenchActivity" $args
for i in $(seq 90); do
  sleep 4
  adb logcat -d -s LABRESULT >report
  grep -q ' done$' report && break
  adb shell pidof "$P" >/dev/null || break
done
cat report
adb logcat -b crash -d | head -35
grep -q ' done$' report
if [[ "$1" = audio ]]; then
  test "$(grep -c first_audio_ms report)" = 8
  test "$(grep -c stop_after report)" = 3
  ! grep 'never started' report
else
  grep 'recordings_2000 files=2000' report
  grep 'airpods.while_recording_133_per_s' report
fi
