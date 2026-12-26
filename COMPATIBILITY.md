# Podstem device reports

[Share a result](https://github.com/Harshit-sehgal/Podstem/issues/new?template=compatibility.yml) · [Browse all compatibility reports](https://github.com/Harshit-sehgal/Podstem/issues?q=is%3Aissue%20%22%5BCompatibility%5D%22%20in%3Atitle) · [Report a bug](https://github.com/Harshit-sehgal/Podstem/issues/new?template=bug.yml)

## Two-minute check

1. Note your phone, Android release, AirPods model and Podstem version. In builds with **Settings → Help & feedback**, you can review and copy these details. You can also type them.
2. Open the case and check the battery levels. Play something and remove one earbud. Does playback pause and resume when you put it back?
3. Return both buds to the case, close it until they disconnect, then reopen it. Does the phone reconnect without opening Podstem?
4. If your model supports noise control, wear the buds and change modes. Check what you hear. Report gesture results only if you have already tried them safely.
5. Submit the results above. Skip anything you did not try. GitHub issues are public. Keep addresses, serial numbers, location and raw logs private.

## Observed results

Podstem was developed on a Galaxy S23 running Android 17 with AirPods Pro 3. The [README](README.md#will-it-work-on-my-phone) describes expected support. A phone can support a feature that an individual AirPods model lacks.

| Phone / Android | AirPods | Podstem | Battery | Ear detection | Reconnect | Noise | Gestures | Evidence |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Galaxy S23 / 17 | Pro 3 | Unspecified | — | — | — | — | Partial¹ | [Developer notes](README.md#not-confirmed-yet) |

A dash means no separate result recorded. ¹ The developer reports fixes for nod recognition while ringing. Real call rejection and WhatsApp answering still need confirmation.

Maintainers can add a row per tested combination and version, linking the report under Evidence. Record Works, Intermittent, Failed or Unavailable. Keep conflicting reports linked and mark mixed results Intermittent. Leave untested cells blank. Keep simulator results separate from physical devices.
