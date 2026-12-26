# Podstem

**AirPods settings and features on Android.** Noise control, battery, ear detection, head gestures,
heart rate and more, without an iPhone. Free, open source, no ads, no account and no internet
permission.

Podstem is a fork of [LibrePods](https://github.com/kavishdevar/librepods) by Kavish Devar and
contributors, who worked out how AirPods talk and wrote most of the code here. See
[what this fork adds](#what-podstem-adds-to-librepods).

[Download the latest beta](https://github.com/Harshit-sehgal/Podstem/releases) ·
[Report a problem](https://github.com/Harshit-sehgal/Podstem/issues/new/choose) ·
[GPL-3.0](LICENSE)

| Case opens | Home | AirPods page | Heart rate | Sounds |
| --- | --- | --- | --- | --- |
| ![Card with battery levels](docs/images/case-card.png) | ![Listening mode and Adaptive level](docs/images/home.png) | ![Battery, find and listening mode](docs/images/airpods.png) | ![One month of heart rate](docs/images/heart-rate.png) | ![Live Listen, Voice Isolation and background sounds](docs/images/sounds.png) |

*Taken in the Android emulator with simulated AirPods and sample data.*

> [!IMPORTANT]
> This is a beta, tested on one phone and one pair: a Samsung Galaxy S23 with Android 17 and AirPods
> Pro 3. Check the table below before you install it.

**Tried Podstem?** [Share your results](https://github.com/Harshit-sehgal/Podstem/issues/new?template=compatibility.yml) even if everything worked. [Check device reports and the two-minute test](COMPATIBILITY.md).

Podstem is open to contributors. The most useful thing you can do is try it and
[report](https://github.com/Harshit-sehgal/Podstem/issues/new/choose) what works on your phone and AirPods.
Code changes are welcome too; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Will it work on my phone?

These are expected capabilities. For observed results see [device reports](COMPATIBILITY.md).

| Phone | What you get |
| --- | --- |
| Android 17, any maker | Everything not marked "root" |
| Google Pixel with Android 16 and a build ID starting with CP1A | Everything not marked "root" |
| OnePlus, Oppo or Realme with Android 16 | Everything not marked "root" |
| Any other phone with Android 13 or later | Basics only: battery, ear detection, popups, alerts, announcements, finding |
| Rooted phone with Xposed | Everything |

Only the Galaxy S23 has been tested for this fork. The other rows follow from which Android versions
allow the Bluetooth connection the AirPods need. What you see also depends on your AirPods model:
heart rate, for example, needs AirPods Pro 3.

## Features

**Everyday**
- Card with battery levels when the case opens, widgets, quick settings tiles and app icon shortcuts
- Noise Cancellation, Transparency and Adaptive, with a slider for how much noise Adaptive lets in
- Ear detection that pauses and resumes, automatic connection, listening time left
- Conversation Awareness, Personalized Volume, press and hold for each AirPod
- Find AirPods: play a sound, follow the signal, last place seen, left-behind alert

**Calls and messages**
- Nod to answer, shake your head to decline
- Callers, messages and reminders read aloud
- Mute and hang up from the stem

**Sound**
- Live Listen: your phone's microphone in your AirPods, with optional Voice Isolation
- Background sounds with a sleep timer
- Voice recorder using the AirPods' microphones, with optional Voice Isolation
- Equalizer

**Health**
- Heart rate with a chart for up to a month, alerts and Health Connect (AirPods Pro 3)
- Posture alert

**And** renaming, charge limit, press and swipe timing, microphone side, charging case sounds, camera
remote, and a Material or an Apple look.

**Root only:** hearing aid, Transparency tuning, loud sound reduction, switching with Apple devices.

Heart rate and hearing features are for information only. They are not medical advice.

### Not confirmed yet

These work in tests with simulated calls or have not been tried on real hardware. Reports are welcome:

- Declining a real phone call by shaking your head
- Answering a real WhatsApp call by nodding
- Answering and hanging up with the stem
- Camera remote

### What it can't do

- Voice Isolation in phone or WhatsApp calls. It works only in Live Listen and the voice recorder
- Head-tracked spatial audio, the ear tip fit test and the hearing test
- Apple's Find My network and AirPods firmware updates

## What Podstem adds to LibrePods

Podstem starts from LibrePods' `android/rewrite` branch, which already had listening modes, battery, ear
detection, head gestures and heart rate. This fork adds:

- Live Listen, and Voice Isolation for Live Listen and the voice recorder
- Background sounds with a sleep timer
- Heart rate charts for up to a month
- Left-behind alert
- Fixes from daily use on a Galaxy S23, such as recognizing a nod while a call rings and keeping the case
  card moving on One UI

An AI coding tool, Claude Code, wrote much of the code this fork adds.

## Install

1. Download the APK from [Releases](https://github.com/Harshit-sehgal/Podstem/releases) and open it.
   Allow installing from that source when Android asks.
2. Pair the AirPods in the phone's Bluetooth settings: open the lid and hold the button on the case
   until the light flashes white. AirPods 4 and AirPods Pro 3 have no button: double-tap the front of the case instead.
3. Open Podstem and allow Bluetooth. Other permissions are optional. On Android 17, choose **Allow** when it asks to access the
   AirPods.

To check the download, compare `sha256sum Podstem-*.apk` with the checksum in the release notes.

## If something does not work

- **Settings do not appear:** your phone may be in the basics group above.
- **It stops in the background:** exempt Podstem from battery optimization.
- **Connecting hangs:** put the AirPods in the case, close the lid for a few seconds and try again.
- **A listening mode doesn't change:** AirPods ignore it unless you wear at least one.
- **"Off" is missing:** newer AirPods hide it until you turn on Off Listening Mode on their page.
- **Nodding does nothing in WhatsApp calls:** allow notification access; Podstem needs it to see the call.

## Privacy

Everything Podstem reads or stores stays on your phone. It has no internet permission, no analytics
and no ads. Location, microphone, notification access and accessibility are optional and each is used
only for the feature that asks for it. In builds with Help & feedback, copying a snapshot puts it on the system clipboard. You choose what to paste into a public issue.

## Build

You need JDK 21 and the Android SDK.

```sh
cd android
./gradlew :app:assembleFossRelease   # app/build/outputs/apk/foss/release/app-foss-release.apk
./gradlew :core:testDebugUnitTest :app:testFossDebugUnitTest
```

Without your own signing key the build is signed with your computer's debug key. Android won't
install it over the released app, so uninstall that first.

You can develop without AirPods: see [CONTRIBUTING.md](CONTRIBUTING.md).

## Credits

Podstem is made by [Harshit Sehgal](https://github.com/Harshit-sehgal). It is a fork of
[LibrePods](https://github.com/kavishdevar/librepods) by Kavish Devar and contributors, who worked out
how AirPods talk and built the app this one starts from. Their full history is kept in this
repository. It also includes work from LibrePods pull requests by
[mteam88](https://github.com/mteam88), [t1llo](https://github.com/t1llo), Jevon Lipsey and SAGIRIxr.

Voice Isolation uses [RNNoise](https://github.com/xiph/rnnoise). The nature sounds are public domain
recordings from radio aporee; the recordists are named in the app under Open Source Licenses.

Licensed under the [GNU GPL v3](LICENSE).

Podstem is not affiliated with or endorsed by Apple or the LibrePods project. AirPods, iPhone and Find
My are trademarks of Apple Inc.
