"""Runs on a CI emulator with the real Shizuku and drives the floating windows like a user would."""
import base64, glob, io, re, subprocess, sys, time
from PIL import Image, ImageChops

failed = []

def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True).stdout

def sh(command):
    return adb("shell", command).decode(errors="replace")

def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name, flush=True)
    if not ok:
        failed.append(name)

def screen(name=None):
    image = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB")
    if name:
        image.save(f"shot-{name}.png")
    return image

def differs(a, b, box):
    """Share of pixels that changed inside box."""
    diff = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 24 else 0)
    return diff.histogram()[255] / (diff.width * diff.height)

def overlays():
    """(windows, bubbles) of our app as screen rectangles; minimised windows are left out."""
    windows, bubbles = [], []
    for block in re.split(r"\n(?=  Window #)", sh("dumpsys window windows")):
        head = block.split("\n", 1)[0]
        frame = re.search(r"\b[mM]?[fF]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", block)
        if "com.appswork}" not in head or "APPLICATION_OVERLAY" not in block or not frame:
            continue
        box = tuple(map(int, frame.groups()))
        width, height = box[2] - box[0], box[3] - box[1]
        if width == height:
            bubbles.append(box)
        elif " alpha=0.0" not in block:
            windows.append(box)
    return windows, sorted(bubbles, key=lambda b: b[1])

def center(box):
    return (box[0] + box[2]) // 2, (box[1] + box[3]) // 2

def tap(point):
    sh("input tap %d %d" % point)

def on_window(package):
    """True when the package has a task on a display other than the phone screen."""
    display = ""
    for line in sh("dumpsys activity activities").splitlines():
        if line.startswith("Display #"):
            display = line.split()[1]
        elif display not in ("", "#0") and package in line:
            return True
    return False

def component(package):
    return sh("cmd package resolve-activity --brief -a android.intent.action.MAIN "
              f"-c android.intent.category.LAUNCHER {package}").split()[-1]

def open_window(name):
    sh(f"su 0 am start-foreground-service -n com.appswork/.FloatService -a open --es component {name} --es title Uji")
    time.sleep(8)

adb("wait-for-device")
adb("install", "-g", "shizuku.apk")
adb("install", "-g", "app/build/outputs/apk/debug/app-debug.apk")
base = sh("pm path moe.shizuku.privileged.api").splitlines()[0].removeprefix("package:").removesuffix("base.apk")
print(sh(f"{base}lib/x86_64/libshizuku.so")[-200:])
time.sleep(5)
sh("pm grant com.appswork moe.shizuku.manager.permission.API_V23")
sh("appops set com.appswork SYSTEM_ALERT_WINDOW allow")
sh("am start -W -n com.appswork/.MainActivity")
time.sleep(4)
screen("1-main")
sh("uiautomator dump /sdcard/u.xml")
check("main screen says ready", "Siap" in sh("cat /sdcard/u.xml"))

sh("input keyevent HOME")
time.sleep(3)
home = screen()
clock = component("com.google.android.deskclock")
open_window(clock)
shot = screen("2-window")
windows, bubbles = overlays()
print("windows", windows, "bubbles", bubbles)
check("app runs on its own display", on_window("deskclock"))
check("one window and two bubbles exist", len(windows) == 1 and len(bubbles) == 2)

if windows and bubbles:
    window = windows[0]
    check("window is visible on screen", differs(home, shot, window) > 0.15)
    left, top, right, bottom = window
    # the middle item of the clock app's bottom bar
    # just above the window's own bottom strip (28dp at density 2.75)
    tap(((left + right) // 2, bottom - 77 - (bottom - top) // 30))
    time.sleep(3)
    after = screen("3-tapped")
    check("a tap inside the window reaches the app", differs(shot, after, window) > 0.02)

    tap(center(bubbles[0]))
    time.sleep(2)
    check("tapping the bubble hides the window", differs(home, screen("4-minimised"), window) < 0.05)
    check("no keyboard is left behind", "mInputShown=true" not in sh("dumpsys input_method"))
    check("the hidden app keeps running", on_window("deskclock"))
    tap(center(overlays()[1][0]))
    time.sleep(3)
    check("tapping it again brings the window back", differs(home, screen(), window) > 0.15)

    contacts = re.search(r"package:(com(\.google)?\.android\.contacts)\s", sh("pm list packages")).group(1)
    open_window(component(contacts))
    screen("5-two")
    windows, bubbles = overlays()
    check("a second app gets its own window", on_window("contacts") and len(windows) == 2 and len(bubbles) == 3)
    check("the first app is still there", on_window("deskclock"))

    # bring the first window to the front: the path that re-attaches its picture
    tap(center(bubbles[0]))
    time.sleep(3)
    shot = screen("6-raised")
    shown = overlays()[0]
    check("a raised window still shows its app",
          len(shown) == 2 and all(shot.crop(w).convert("L").getextrema()[1] > 100 for w in shown))

    width, height = home.size
    def panel_open():
        return any(w[2] - w[0] >= width for w in overlays()[0])
    for way in ("back", "tap outside"):
        tap(center(overlays()[1][-1]))
        time.sleep(3)
        screen("7-panel")
        check("+ opens the app panel", panel_open())
        if way == "back":
            # a real back gesture starts with a touch on the phone screen, which moves the focus there
            tap((width // 2, int(height * 0.19)))
            time.sleep(1)
            sh("input keyevent BACK")
        else:
            tap((20, height // 2))
        time.sleep(2)
        check(f"{way} closes the panel", not panel_open())

    bubbles = overlays()[1]
    x, y = center(bubbles[0])
    sh(f"input swipe {x} {y} {width // 2} {height - 300} 800")
    time.sleep(3)
    screen("8-dragged")
    check("dragging a bubble to X closes that app", len(overlays()[1]) == len(bubbles) - 1)

sh("su 0 am start-foreground-service -n com.appswork/.FloatService -a stop")
time.sleep(3)
check("stop removes every window", overlays() == ([], []) and not on_window("deskclock"))

# a message card, sent the way the notification listener sends it
sh("su 0 am start-foreground-service -n com.appswork/.FloatService -a message "
   f"--es package {contacts} --es title Rizal --es text Halo")
time.sleep(3)
screen("9-card")
cards = overlays()[0]
check("a message card appears", len(cards) == 1)
if cards:
    tap(center(cards[0]))
    time.sleep(8)
    check("tapping the card opens that app in a window", on_window("contacts"))
sh("su 0 am start-foreground-service -n com.appswork/.FloatService -a stop")
time.sleep(3)

sh("am start -W -n com.appswork/.MainActivity")
time.sleep(4)
sh("input swipe 164 940 164 940 1500")
time.sleep(3)
screen("A-menu")
sh("uiautomator dump /sdcard/u.xml")
check("long press shows the menu", "Buat pintasan di layar utama" in sh("cat /sdcard/u.xml"))
crashes = [b for b in sh("logcat -d -b crash").split("FATAL EXCEPTION") if "com.appswork" in b]
check("no crash", not crashes)

if failed:
    print("\n".join(crashes)[-3000:])
    print("\n".join(l for l in sh("logcat -d").splitlines() if re.search("AppsWork|AndroidRuntime", l))[-4000:])
# small screenshots in the log, so they can be reviewed without downloading anything
for name in sorted(glob.glob("shot-*.png")):
    small = io.BytesIO()
    Image.open(name).resize((270, 585)).save(small, "JPEG", quality=55)
    print("SHOT", name, base64.b64encode(small.getvalue()).decode())
sys.exit(1 if failed else 0)
