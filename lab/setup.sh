# source it: setup <apk> installs the app, grants what it asks for and skips the onboarding
export P=app.podstem; A=$P/me.kavishdevar.librepods.presentation.activities.MainActivity
setup() {
  adb root > /dev/null; sleep 3; adb wait-for-device
  adb install -r "$1" > /dev/null
  for p in BLUETOOTH_CONNECT BLUETOOTH_SCAN BLUETOOTH_ADVERTISE POST_NOTIFICATIONS READ_PHONE_STATE ANSWER_PHONE_CALLS ACCESS_FINE_LOCATION RECORD_AUDIO; do adb shell pm grant $P android.permission.$p; done
  adb shell appops set $P SYSTEM_ALERT_WINDOW allow
  adb shell am start -W -n $A > /dev/null; sleep 8; adb shell am force-stop $P; sleep 1
  adb shell "sqlite3 /data/data/$P/databases/librepods.db \"INSERT OR REPLACE INTO AppStateEntity (id,isPremium,hasCompletedOnboarding,lastVersionShown,hasConnectedToAACP,firstSuccessfulConnectionTime,reviewPrompted,timeUntilFOSSPremiumExpiry) VALUES (0,1,1,'$(sed -n 's/.*[nN]ame *= *//p' android/version.properties | head -1)',1,1,1,0);\""
  # Android 16 emulators aren't on the app's list of supported phones, so take its own bypass
  adb shell "mkdir -p /data/data/$P/shared_prefs; echo '<map><boolean name=\"bypass_device_check.v2\" value=\"true\" /></map>' > /data/data/$P/shared_prefs/settings.xml; chown -R \$(stat -c %u:%g /data/data/$P) /data/data/$P/shared_prefs; restorecon -R /data/data/$P/shared_prefs"
}
