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
