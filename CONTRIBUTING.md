# Contributing

Bug reports from other phones and AirPods models are the most useful help right now. Open an
[issue](https://github.com/Harshit-sehgal/Podstem/issues/new/choose) and name both.

## Code

1. Build with JDK 21 and the Android SDK. All Gradle commands run in `android/`.
2. Before a pull request, run:

   ```sh
   ./gradlew :app:testFossDebugUnitTest :core:testDebugUnitTest :app:lintVitalFossRelease
   ```

3. Keep one topic per pull request and say which phone and AirPods you tested with.

`core` holds the AirPods protocol and has no user interface. `app` holds the service, screens,
widgets and overlays. The protocol is described in [docs](docs/opcodes.md).

## Test without AirPods

`tools/fake_airpods.py` pretends to be a pair on the Android emulator. Start an emulator, then:

```sh
pip install "bumble[android]"
python tools/fake_airpods.py android-netsim A3063    # the model number to imitate
echo "lid open" | nc -q1 localhost 7777              # also: ear in in, battery left 15, press left long, nod
```

It checks the app and Android's Bluetooth stack, not Apple's firmware. Try changes to noise control,
gestures or audio on real AirPods as well.

## License

Contributions are accepted under the [GPL-3.0](LICENSE), the license of the project.

## Check the community beta

Run `python tools/test_fake_airpods.py` from the repository root after installing Bumble. This exercises case, ear and battery changes across all simulated models without an emulator. The core test suite parses the same battery fixture. Keep changes to the fixture and parser expectations in sync.

Start a **new** Android device check from main instead of rerunning historical jobs, which can still fetch release assets. The workflow checks the cached beta 1 APK against its pinned SHA-256. On a miss it reads the original APK from a pinned commit on `ci-fixtures/beta-1`. Keep this branch available. Select `cache_only` to warm or check the cache without starting emulators. If verification fails, inspect the fixture and remove the bad Actions cache before retrying.

For a UI check, start fresh on Android 13–17 emulators. Verify that Privacy → Compatibility → Permissions works in both directions, and that a Bluetooth grant alone lets you continue. Confirm that Phone, Health Connect and overlays stay optional. Open Settings → Help & feedback with and without a connection. Compare the copied text to the preview and verify that GitHub opens without including the snapshot in the URL.

For physical tests, follow [the device checklist](COMPATIBILITY.md). Link reproducible failures to a bug and include the first affected version if known.

## Publish beta 2

### GitHub Actions

From **Actions → Android → Run workflow**, select main and enable the beta 2 publish checkbox. A normal push or pull request cannot start this job. The maintainer must configure these GitHub Actions repository secrets from the original beta 1 signing machine.

- RELEASE_KEYSTORE_FILE holds the base64-encoded original keystore.
- RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS and RELEASE_KEY_PASSWORD match the original release configuration.

Never paste these into issues, logs or chat. The workflow runs the tests, builds the optimized APK, signs it separately and checks the signing certificate against the verified beta 1 APK before publishing a prerelease. It stops if main moves or the tag already exists.

### Local signing

On the original signing machine, use a clean, up-to-date main checkout, GitHub CLI, JDK 21 and Android SDK build tools. Set ANDROID_HOME. Keep RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS and RELEASE_KEY_PASSWORD in the ignored android/local.properties file. The store path is absolute or relative to android/app.

Run `bash tools/release-beta.sh` to test, build and verify the APK against the certificate of the published beta 1. Check that exact APK on a phone, then run `bash tools/release-beta.sh --publish` to recheck its checksum, commit and signing certificate and publish it without rebuilding. Never commit the signing files.
