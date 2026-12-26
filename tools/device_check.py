"""Exercise fresh setup and an upgrade on a disposable, English-language CI emulator."""
import re
import subprocess
import time
from xml.etree import ElementTree

PACKAGE = "app.podstem"
ACTIVITY = PACKAGE + "/me.kavishdevar.librepods.presentation.activities.MainActivity"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=90).strip()


def shell(*args):
    return adb("shell", *args)


def find(*labels, tap=False, scroll=False):
    time.sleep(1)
    visible = []
    for attempt in range(12):
        try:
            shell("uiautomator", "dump", "/sdcard/device-check.xml")
            root = ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/device-check.xml"))
        except (subprocess.CalledProcessError, ElementTree.ParseError):
            time.sleep(1)
            continue
        visible = []
        for node in root.iter("node"):
            values = [node.get(key, "") for key in ("text", "content-desc")]
            visible.extend(filter(None, values))
            for label in labels:
                if label not in values:
                    continue
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                if x2 <= x1 or y2 <= y1:
                    continue
                if tap:
                    shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                print("Tapped" if tap else "Found", label, flush=True)
                return label
        if scroll and attempt >= 1:
            shell("input", "swipe", "540", "1640", "540", "810", "350")
        time.sleep(0.6)
    raise AssertionError(f"Missing {labels}. Visible labels: {visible}")


def launch():
    shell("am", "start", "-W", "-n", ACTIVITY)


def setup(previous=False):
    launch()
    find("forward", tap=True)
    find("I agree", tap=True, scroll=True)
    if previous:
        page = find("Continue with basic features", "Permissions")
        if page != "Permissions":
            find(page, tap=True)
    else:
        find("Continue to permissions", tap=True, scroll=True)
        find("Permissions")
        shell("input", "keyevent", "BACK")
        find("Continue to permissions", tap=True, scroll=True)
        find("Allow Bluetooth", tap=True, scroll=True)
        find("Allow", "ALLOW", tap=True)
        find("Bluetooth allowed", scroll=True)
    find("forward", tap=True, scroll=True)
    find("settings", "Settings")


def feedback():
    find("settings", "Settings", tap=True)
    find("Help & feedback", tap=True, scroll=True)
    find("Copy diagnostics", tap=True)
    find("Share compatibility results")
    find("Close", tap=True)
    permissions = shell("dumpsys", "package", PACKAGE)
    for name in ("READ_PHONE_STATE", "ANSWER_PHONE_CALLS", "RECORD_AUDIO", "ACCESS_FINE_LOCATION"):
        assert f"android.permission.{name}: granted=true" not in permissions, name


def main():
    assert shell("getprop", "ro.kernel.qemu") == "1", "Use a fresh emulator"
    api = int(shell("getprop", "ro.build.version.sdk"))
    assert PACKAGE not in shell("pm", "list", "packages", PACKAGE)
    print(adb("install", "test-apks/current.apk"))
    setup()
    feedback()
    shell("am", "force-stop", PACKAGE)
    launch()
    find("settings", "Settings")
    print("Fresh setup and restart passed", api, flush=True)
    if api == 36:
        print(adb("uninstall", PACKAGE))
        print(adb("install", "test-apks/previous.apk"))
        for perm in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE"):
            shell("pm", "grant", PACKAGE, "android.permission." + perm)
        setup(previous=True)
        shell("am", "force-stop", PACKAGE)
        print(adb("install", "-r", "test-apks/current.apk"))
        launch()
        feedback()
        print("Upgrade preserved setup", flush=True)


if __name__ == "__main__":
    try:
        main()
    except Exception:
        print(shell("logcat", "-d", "-b", "crash")[-3500:])
        raise
