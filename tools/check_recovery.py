"""One-off release candidate checks on disposable CI Android images."""
import re
import time
from xml.etree import ElementTree
from device_check import PACKAGE, adb, shell, launch, find


def bluetooth_grant():
    for p in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE"):
        shell("pm", "grant", PACKAGE, "android.permission." + p)


def main():
    assert shell("getprop", "ro.kernel.qemu") == "1"
    api = int(shell("getprop", "ro.build.version.sdk"))
    time.sleep(10)
    print(adb("install", "test-apks/current.apk"))
    manifest = shell("dumpsys", "package", PACKAGE)
    assert "versionName=1.0.0-beta.2" in manifest
    assert "android.permission.INTERNET" not in manifest
    print("Verified version and no INTERNET permission", flush=True)
    launch()
    find("forward", tap=True)
    find("I agree", tap=True, scroll=True)
    find("Continue to permissions", tap=True, scroll=True)
    for _ in range(2):
        find("Allow Bluetooth", tap=True, scroll=True)
        find("Don’t allow", "Don't allow", "Deny", "DON’T ALLOW", tap=True)
    find("Settings", tap=True)
    time.sleep(2)
    assert "com.android.settings" in shell("dumpsys", "activity", "top").split("ACTIVITY ")[-1]
    bluetooth_grant()
    shell("input", "keyevent", "BACK")
    find("Bluetooth allowed")
    find("forward", tap=True)
    find("settings", "Settings")
    print("Repeated denial and recovery passed", api, flush=True)
    shell("svc", "bluetooth", "disable")
    find("Bluetooth is off")
    shell("svc", "bluetooth", "enable")
    find("No AirPods paired")
    print("Bluetooth off/on passed", api, flush=True)
    for perm in ("BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT"):
        shell("pm", "revoke", PACKAGE, "android.permission." + perm)
    print([l.strip() for l in shell("dumpsys","package",PACKAGE).splitlines() if "BLUETOOTH" in l and "granted" in l],flush=True)
    time.sleep(2)
    launch()
    state = find("Bluetooth permission needed", "No AirPods paired", "Bluetooth is off")
    print("Revoked state", state, flush=True)
    find("settings", "Settings", tap=True)
    find("Help & feedback", tap=True, scroll=True)
    find("Copy diagnostics")
    root = ElementTree.fromstring(adb("exec-out","cat","/sdcard/device-check.xml"))
    preview = next(n.get("text") for n in root.iter("node") if "Podstem 1.0.0-beta.2" in n.get("text",""))
    print("Preview", preview, flush=True)
    assert "Bluetooth connect granted: false" in preview
    assert "Connected models: none detected" in preview
    assert not re.search(r"(?i)([a-f0-9]{2}:){5}[a-f0-9]{2}|serial|@|https?://", preview)
    print("Revocation and disconnected preview passed", api, flush=True)
    shell("am","force-stop",PACKAGE)
    bluetooth_grant()
    launch()
    find("No AirPods paired")
    perms = shell("dumpsys","package",PACKAGE)
    for p in ("POST_NOTIFICATIONS","READ_PHONE_STATE","ANSWER_PHONE_CALLS","RECORD_AUDIO","ACCESS_FINE_LOCATION","ACCESS_COARSE_LOCATION","health.WRITE_HEART_RATE"):
        assert f"android.permission.{p}: granted=true" not in perms, p
    print("Recovery and optional permissions passed", api, flush=True)
    assert state == "Bluetooth permission needed"


if __name__ == "__main__":
    try:
        main()
    except Exception:
        print(shell("logcat","-d","-b","crash")[-1800:])
        raise
