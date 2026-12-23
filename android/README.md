# BudBridge

Use AirPods on Android much like on an iPhone. BudBridge is a fork of
[LibrePods](https://github.com/kavishdevar/librepods) by kavishdevar and contributors, under the same
[GPL-3.0 license](../LICENSE). It is not affiliated with Apple or with the LibrePods project.

## Which phones

| Phone | What works |
| --- | --- |
| Android 17, any maker | everything below |
| Pixel with Android 16 (March 2026 update or later) | everything below |
| OnePlus, Oppo, Realme with Android 16 | everything below |
| Any other phone with Android 13 or later | basic features only: battery, ear detection, popups, alerts, announcements, finding |
| Rooted phone with Xposed | everything, plus the features marked "root" |

## Features

- Lid-open card, connected popup, battery for each bud and the case, widgets, quick settings tiles
  (listening mode, background sounds), the same as shortcuts on a long press of the app icon
- Listening time left, learned from how fast your own pair drains; shown once it has used 5% while worn
- Noise cancellation, transparency, adaptive and off; press and hold per bud
- Ear detection with play and pause, automatic connection, disconnect when not worn
- Conversation awareness, personalized volume, adaptive strength, one-bud noise cancellation
- Head gestures for calls, head tracking view, posture alert
- Heart rate with a history chart (hour, day, week, month), alerts and Health Connect
  (AirPods Pro 3). The app keeps the last month; Health Connect has its own copy
- Equalizer, microphone side, call controls, charge limit, swipe and press timing, rename
- Find: play a sound, follow the signal, last place seen, left-behind alert
- Spoken notifications, low battery and fully charged alerts
- Camera remote from the stem, voice recorder
- Live Listen (the phone's microphone in your AirPods) and background sounds with a sleep timer;
  press and hold can start and stop the sound
- Shortcuts to what Android has itself: live translation, sound detection, mono audio, spatial sound,
  playing to a second pair
- Charging case sounds, on pairs whose case has a speaker
- Root only: hearing aid, transparency tuning, loud sound reduction, switching with Apple devices

Nothing is paid: the `foss` build below has every feature unlocked. Only upstream's Google Play
build sells some of them.

Not possible in any Android app: the Find My network, firmware updates, Apple's Audio Sharing, Apple's
Personalized Spatial Audio, the ear tip fit test and the hearing test.

## Install

1. Build the app (below) or take the file you were given.
2. Copy `app-foss-release.apk` to the phone and open it. Allow installing from that source when asked.
3. Pair the AirPods in the phone's Bluetooth settings: lid open, hold the button on the case until
   the light flashes white.
4. Open BudBridge and grant the permissions. On Android 17, choose **Allow** when it asks to access
   the AirPods; Android requires that before an app may connect them.

For the iPhone look: Settings, Appearance, Apple.

## Build

Needs JDK 21 and the Android SDK.

```sh
./gradlew :app:assembleFossRelease   # app/build/outputs/apk/foss/release/app-foss-release.apk
./gradlew :core:testDebugUnitTest :app:testFossDebugUnitTest
```

Without the `RELEASE_*` entries in `local.properties` the app is signed with your machine's debug key.
That is fine for your own phone. An update must be signed with the same key as the installed app.

## Test without AirPods

`tools/fake_airpods.py` pretends to be a pair on the emulator's virtual radio. Start an emulator, then:

```sh
pip install "bumble[android]"
python tools/fake_airpods.py android-netsim A3048    # the model number to imitate
echo "lid open" | nc -q1 localhost 7777              # also: ear in in, battery left 15, press left long, nod
```

It checks the app and Android's Bluetooth stack, not Apple's firmware.

## If something does not work

- **Settings do not appear:** the phone may be in the basic group above. Battery and popups still work.
- **It stops in the background:** exempt BudBridge from battery optimization in the phone's settings.
- **Connecting hangs:** put the AirPods in the case, close the lid for a few seconds, and try again.
- **"Off" is missing:** newer AirPods hide it until you turn on "Off listening mode" on their page.
- **Old name after renaming:** pair the AirPods again. Android keeps the name from pairing.
- **Rooted, but no connection:** check the module's scope in LSPosed and restart the phone.
