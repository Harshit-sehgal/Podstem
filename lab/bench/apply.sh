#!/usr/bin/env bash
# puts the bench screen into the checked out app: apply.sh <folder with BenchActivity.kt>
set -e
cp "$1/BenchActivity.kt" android/app/src/main/kotlin/me/kavishdevar/librepods/BenchActivity.kt
sed -i 's|</application>|<activity android:name="me.kavishdevar.librepods.BenchActivity" android:exported="true" android:theme="@style/Theme.LibrePods" /></application>|' android/app/src/main/AndroidManifest.xml
sed -i 's/internal fun updateConnectionState/fun updateConnectionState/' android/core/src/main/kotlin/me/kavishdevar/librepods/core/devices/AppleDevice.kt
sed -i 's/if (track.write(chunk, 0, chunk.size) < 0) break/if (track.write(chunk, 0, chunk.size) < 0) break; me.kavishdevar.librepods.BenchActivity.heard(what.sound)/' android/app/src/main/kotlin/me/kavishdevar/librepods/services/ListenService.kt
grep -q BenchActivity.heard android/app/src/main/kotlin/me/kavishdevar/librepods/services/ListenService.kt
