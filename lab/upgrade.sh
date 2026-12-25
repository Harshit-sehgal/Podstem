#!/usr/bin/env bash
# PR 2: a month of samples from the old build, then the new build on top of it
. lab/setup.sh; setup apk/main.apk
D=/data/data/$P/databases/librepods.db
sql() { adb shell "sqlite3 $D \"$1\""; }
r() { echo "RESULT $1 $(echo "$2" | tr '\n' ' ')"; }
r old.version "$(sql 'PRAGMA user_version')"
NOW=$(($(date +%s) * 1000))
sql "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i < 2592000) INSERT INTO HeartRateSampleEntity (timestamp, bpm) SELECT $NOW - i * 1000, 60 + (i * 7919) % 61 FROM n;"
adb shell "chown \$(stat -c %u:%g /data/data/$P) $D*; restorecon -R /data/data/$P/databases"
SUM="SELECT min(bpm), max(bpm), count(*), sum(bpm) FROM HeartRateSampleEntity"
BOTH="SELECT min(l), max(h), sum(n), sum(s) FROM (SELECT min l, max h, count n, sum s FROM HeartRateMinuteEntity UNION ALL SELECT bpm, bpm, 1, bpm FROM HeartRateSampleEntity)"
r old.totals "$(sql "$SUM")"; r old.file_kb "$(adb shell du -k $D | cut -f1)"
adb install -r apk/heart-history.apk; adb logcat -c
r new.start "$(adb shell am start -W -n $A | grep TotalTime)"
r new.version "$(sql 'PRAGMA user_version')"
sleep 20; r during.samples_left "$(sql 'SELECT count(*) FROM HeartRateSampleEntity')"; r during.totals "$(sql "$BOTH")"
adb shell am kill $P; adb shell am force-stop $P; sleep 1; r killed.totals "$(sql "$BOTH")"
adb shell am start -W -n $A > /dev/null
s=$(date +%s); while [ "$(sql 'SELECT EXISTS (SELECT 1 FROM HeartRateSampleEntity)' | tr -d '\r')" != 0 ] && [ $(($(date +%s) - s)) -lt 400 ]; do sleep 3; done
r new.rest_of_move_s $(($(date +%s) - s))
r new.totals "$(sql "$BOTH")"; r new.minutes "$(sql 'SELECT count(*) FROM HeartRateMinuteEntity')"
adb shell am force-stop $P; r new.file_kb "$(adb shell du -k $D | cut -f1)"; r new.integrity "$(sql 'PRAGMA integrity_check')"
r new.crashes "$(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d | grep -A15 'FATAL EXCEPTION' | head -40
