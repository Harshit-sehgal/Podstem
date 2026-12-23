# AirPods on Android: design

Status: approved by the agent under an autonomous goal run (2026-12-23). The owner has not reviewed it.

## Intent

The owner wants AirPods Pro to feel on an Android phone the way they feel on an iPhone:
the same settings, the same automatic behaviour, the same small conveniences.

Success: pair once, and after that battery, ear detection, listening modes, gestures, calls,
announcements and "where did I leave them" work without opening the app.

## Assumptions (nobody was asked)

- Phone model, Android version and root state are unknown. The app must be useful on every
  Android 13+ phone, and say plainly when the phone is what blocks a feature.
- Personal use, sideloaded APK. No Play Store release, no billing.
- AirPods Pro 2 or 3; other models work as far as upstream supports them.

## Approaches

1. **Write a new app.** Full control. Repeats years of protocol reverse engineering and starts with
   none of the field testing. Rejected.
2. **Tell the owner to install LibrePods.** Free and good. Its v2 has settings that do nothing,
   and it lacks several iPhone behaviours. Not what was asked.
3. **Fork LibrePods v2 (`android/rewrite`), fix it, add the missing iPhone features.** Picked.
   GPL-3.0 allows it; the name and logo may not be reused, so the fork has its own.

## Hard limits (no app can remove these)

| Limit | Why |
| --- | --- |
| Settings need Android 17, ColorOS/OxygenOS 16, or a Pixel on 16 QPR3+; otherwise root | Bluetooth stack bug rejects the AirPods control channel |
| Hearing aid, transparency tuning, loud sound reduction, Apple handoff need root | AirPods only allow them to a host with Apple's vendor ID |
| Find My network, firmware updates, Audio Sharing | Need Apple servers or keys |
| Personalized Spatial Audio | Rendered by iOS; Android phones have their own version |
| Ear tip fit test, hearing test | Protocol unknown / needs clinical calibration |

## Scope

**Repair:** settings that have a switch but no effect, lost state events, first-pairing keys,
scanner lifecycle and battery drain, unbounded packet log, popup toggles.

**Add:**
- Basic mode for phones where the control channel is blocked: battery, case popup and ear
  detection from the Bluetooth LE broadcast alone.
- Find AirPods: last seen place and time, left-behind alert, play a sound, signal strength.
- Announce notifications and callers in the AirPods, only while worn.
- Low battery and fully charged alerts.
- Camera remote and assistant from the stem.

**Non-goals:** accounts, cloud, ads, analytics, internet permission.

## Verification

- JVM tests for parsing and for each decision rule.
- A fake AirPods peer (Bumble) connected to the Android emulator's virtual Bluetooth radio,
  so the real app talks to a real Bluetooth stack.
- Not verifiable here: real AirPods and the owner's phone. The final report must say so.
