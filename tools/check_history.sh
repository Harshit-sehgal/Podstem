#!/usr/bin/env bash
set -euo pipefail
P=app.podstem
A=$P/me.kavishdevar.librepods.presentation.activities.MainActivity
test "$(adb shell getprop ro.kernel.qemu)" = 1
adb root; sleep 3; adb wait-for-device
sql(){ adb shell "sqlite3 -cmd '.timeout 5000' /data/data/$P/databases/librepods.db \"$1\""; }
launch(){ adb shell am start -W -n "$A" >/dev/null; sleep 5; }
adb install test-apks/previous.apk
launch
adb shell am force-stop "$P"
test "$(sql 'pragma user_version;')" = 4
sql "WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<604800) INSERT INTO HeartRateSampleEntity(timestamp,bpm) SELECT (strftime('%s','now')-i)*1000, 51+(i%100) FROM n;"
expected=$(sql 'SELECT count(*),min(bpm),max(bpm),sum(bpm) FROM HeartRateSampleEntity;')
echo "before upgrade $expected"
adb install -r test-apks/current.apk
launch
test "$(sql 'pragma user_version;')" = 5
totals(){ sql 'SELECT sum(n),min(lo),max(hi),sum(total) FROM (SELECT count(*) n,min(bpm) lo,max(bpm) hi,sum(bpm) total FROM HeartRateSampleEntity UNION ALL SELECT sum(count),min(min),max(max),sum(sum) FROM HeartRateMinuteEntity);'; }
for i in $(seq 1 40); do
  rows=$(sql 'SELECT count(*) FROM HeartRateSampleEntity;')
  if ((rows > 0 && rows < 604800)); then break; fi
  sleep 0.4
done
echo "during $rows remaining"
((rows > 0 && rows < 604800))
adb shell am force-stop "$P"
test "$(totals)" = "$expected"
launch
for i in $(seq 1 60); do
  test "$(totals)" = "$expected"
  rows=$(sql 'SELECT count(*) FROM HeartRateSampleEntity;')
  if ((rows == 0)); then break; fi
  sleep 1
done
test "$rows" = 0
test "$(sql 'pragma integrity_check;')" = ok
echo "after forced stop and resume $(totals), minute rows $(sql 'SELECT count(*) FROM HeartRateMinuteEntity;')"
