#!/usr/bin/env bash
# Runs on a CI emulator with the real Shizuku: opens an app in a floating window and touches it.
set -u
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }
shot() { adb exec-out screencap -p > "shot-$1.png"; }
displays() { adb shell dumpsys activity activities | grep -E "Display #|mResumedActivity|topResumedActivity" ; }
# true when the package has a task on a display other than the phone screen
on_window() { adb shell dumpsys activity activities | awk -v p="$1" '/^Display #/{d=$2} d!="#0" && d!="" && index($0,p){f=1} END{exit !f}'; }
crashed() { adb logcat -d | grep -E "FATAL EXCEPTION" -A8 | grep -q com.appswork; }

adb wait-for-device
adb install -g shizuku.apk
adb install -g app/build/outputs/apk/debug/app-debug.apk
lib=$(adb shell pm path moe.shizuku.privileged.api | head -1 | sed 's/^package://; s/base.apk.*//' | tr -d '\r')
adb shell "$lib/lib/x86_64/libshizuku.so"
sleep 5
adb shell pm grant com.appswork moe.shizuku.manager.permission.API_V23
adb shell appops set com.appswork SYSTEM_ALERT_WINDOW allow
adb shell am start -W -n com.appswork/.MainActivity
sleep 4
shot 1-main
check "main screen says ready" 'adb shell uiautomator dump /sdcard/u.xml >/dev/null && adb shell cat /sdcard/u.xml | grep -q "Siap"'

adb shell su 0 am start-foreground-service -n com.appswork/.FloatService -a open --es component com.android.settings/.Settings --es title Setelan
adb shell input keyevent HOME
sleep 8
shot 2-window
check "Settings runs inside the window" 'on_window com.android.settings'

# the window is 60% of the width, starting 2/15 from the left and 1/8 from the top
read -r W H < <(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | tr x ' ')
cx=$(( (W - W*6/10)/3 + W*3/10 )); top=$(( H/8 ))
before=$(displays)
adb exec-out screencap -p > a.png
adb shell input swipe $cx $(( top + H*35/100 )) $cx $(( top + H*10/100 )) 300
sleep 2
adb exec-out screencap -p > b.png
check "swiping inside the window scrolls it" '! cmp -s a.png b.png'
adb shell input tap $cx $(( top + H*20/100 ))
sleep 4
shot 3-after-tap

adb shell su 0 am start-foreground-service -n com.appswork/.FloatService -a open --es component com.android.deskclock/com.android.deskclock.DeskClock --es title Jam
sleep 8
shot 4-two-windows
check "a second app gets its own window" 'on_window deskclock'
check "the first app is still there" 'on_window com.android.settings'

adb shell su 0 am start-foreground-service -n com.appswork/.FloatService -a stop
sleep 3
shot 5-closed
check "closing removes the windows" '! on_window deskclock'
check "no crash" '! crashed'
[ $fail = 0 ] || { echo ---; displays; adb logcat -d | grep -iE "appswork|shizuku|AndroidRuntime" | tail -80; }
# small screenshots in the log, so they can be reviewed without downloading anything
python3 - <<'PY'
import base64, glob, io
from PIL import Image
for f in sorted(glob.glob("shot-*.png")):
    b = io.BytesIO(); Image.open(f).convert("RGB").resize((270, 600)).save(b, "JPEG", quality=55)
    print("SHOT", f, base64.b64encode(b.getvalue()).decode())
PY
exit $fail
