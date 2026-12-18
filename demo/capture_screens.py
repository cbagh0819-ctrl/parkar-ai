"""Capture crisp live screenshots from emulator-5554 and Municipal Dashboard."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk", "platform-tools", "adb.exe")
APK = r"c:\Users\HP\OneDrive\Desktop\junction 2027\android\app\build\outputs\apk\debug\app-debug.apk"
OUT = r"c:\Users\HP\OneDrive\Desktop\junction 2027\demo\raw"
SERIAL = "emulator-5554"


def run_adb(*args, check=True):
    return subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True, text=True, check=check)


def cap(name: str):
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, name)
    with open(path, "wb") as f:
        subprocess.run([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"], stdout=f, check=True)
    print(f"[CAP] {name} ({os.path.getsize(path)} bytes)")
    return path


def dump_nodes():
    for _ in range(3):
        run_adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
        res = subprocess.run([ADB, "-s", SERIAL, "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True)
        try:
            root = ET.fromstring(res.stdout)
            nodes = []
            for n in root.iter("node"):
                t = n.attrib.get("text", "") or n.attrib.get("content-desc", "")
                b = n.attrib.get("bounds", "")
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", b)
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    nodes.append({
                        "text": t,
                        "cx": (x1 + x2) // 2,
                        "cy": (y1 + y2) // 2,
                        "bounds": (x1, y1, x2, y2),
                        "clickable": n.attrib.get("clickable") == "true",
                    })
            if nodes:
                return nodes
        except Exception:
            time.sleep(0.8)
    return []


def tap_matching(substring: str, exact: bool = False, min_y: int = 0, max_y: int = 2400, delay: float = 2.0) -> bool:
    nodes = dump_nodes()
    for n in nodes:
        t = n["text"]
        if not t:
            continue
        if not (min_y <= n["cy"] <= max_y):
            continue
        hit = (t == substring) if exact else (substring.lower() in t.lower())
        if hit:
            print(f"[TAP] '{t}' @ ({n['cx']}, {n['cy']})")
            run_adb("shell", "input", "tap", str(n["cx"]), str(n["cy"]))
            time.sleep(delay)
            return True
    print(f"[MISS] No node matching '{substring}' in y=[{min_y},{max_y}]. Visible:", [n["text"] for n in nodes if n["text"]][:15])
    return False


def main():
    os.makedirs(OUT, exist_ok=True)
    # 1. Reverse port + GPS Sitabuldi BEFORE launching fresh install
    run_adb("reverse", "tcp:8000", "tcp:8000")
    run_adb("emu", "geo", "fix", "79.0796", "21.1424")
    if os.path.exists(APK):
        print("[INSTALL]", APK)
        subprocess.run([ADB, "-s", SERIAL, "install", "-r", APK], check=True)
    run_adb("shell", "pm", "clear", "com.parkar.ai")
    run_adb("emu", "geo", "fix", "79.0796", "21.1424")

    # Launch fresh app (Splash -> Onboarding)
    run_adb("shell", "am", "start", "-W", "-n", "com.parkar.ai/.MainActivity")
    time.sleep(3.2)

    # Dismiss any 16KB dialog if shown
    tap_matching("OK", exact=True, delay=1.2)
    cap("01_onboarding.png")

    # Advance to Permissions
    tap_matching("Skip", exact=True, delay=1.8)
    cap("02_permissions.png")

    # Pre-grant runtime permissions and keep Sitabuldi GPS locked
    for p in [
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.CAMERA",
        "android.permission.POST_NOTIFICATIONS",
    ]:
        run_adb("shell", "pm", "grant", "com.parkar.ai", p, check=False)
    run_adb("emu", "geo", "fix", "79.0796", "21.1424")

    # Proceed into Home
    if not tap_matching("Allow & Continue", exact=False, delay=2.5):
        tap_matching("Continue with Manual Pin", exact=False, delay=2.5)
    # Handle any Android dialog button if still popped
    tap_matching("While using the app", exact=False, delay=1.0)
    tap_matching("Allow", exact=True, delay=1.0)

    # Wait for OpenFreeMap vector tiles + backend nearby + route polyline
    run_adb("emu", "geo", "fix", "79.0796", "21.1424")
    time.sleep(6.0)
    cap("03_map_home_car.png")

    # Switch Vehicle -> Bike -> capture instant re-ranking
    tap_matching("Bike", exact=True, min_y=200, max_y=450, delay=2.8)
    cap("04_map_home_bike.png")

    # Switch back -> Car
    tap_matching("Car", exact=True, min_y=200, max_y=450, delay=2.0)

    # Open Map tab (Side-Lane Discovery Map with filters & legend)
    tap_matching("Map", exact=True, min_y=2150, delay=3.5)
    cap("05_side_lane_map.png")

    # Go back Home and click sheet's Navigate CTA -> Live Navigation screen
    tap_matching("Home", exact=True, min_y=2150, delay=2.5)
    if not tap_matching("Navigate", exact=True, min_y=1900, max_y=2120, delay=3.5):
        tap_matching("Navigate", exact=True, min_y=2150, delay=3.5)
    cap("06_live_navigation.png")

    # Also capture AR mode or AI Scanner / Activity Hub / Community / Shopkeeper
    # Check AR toggle or Exit Nav first
    if tap_matching("AR", exact=False, min_y=100, max_y=600, delay=2.5):
        cap("07_ar_guidance.png")

    # Navigate to Activity Hub tab -> AI Vision / Community / Shopkeeper
    tap_matching("Activity", exact=True, min_y=2150, delay=2.0)
    cap("08_activity_hub.png")

    if tap_matching("AI Parking", exact=False, min_y=200, max_y=1900, delay=2.0):
        cap("09_ai_vision_sign.png")
        run_adb("shell", "input", "keyevent", "4")
        time.sleep(1.2)

    if tap_matching("Community", exact=False, min_y=200, max_y=1900, delay=2.0):
        cap("10_community_updates.png")
        run_adb("shell", "input", "keyevent", "4")
        time.sleep(1.2)

    if tap_matching("Shopkeeper", exact=False, min_y=200, max_y=1900, delay=2.0):
        cap("11_shopkeeper_mode.png")
        run_adb("shell", "input", "keyevent", "4")
        time.sleep(1.2)

    print("[DONE] All emulator screenshots captured in", OUT)


if __name__ == "__main__":
    main()
