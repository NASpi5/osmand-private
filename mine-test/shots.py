"""Drives the app in an emulator and takes screenshots. Usage: shots.py APK MAPS_DIR OUT_DIR"""
import re, subprocess, sys, time, pathlib
import xml.etree.ElementTree as ET

APK, MAPS, OUT = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
PKG = "net.osmand.mapsand"
count = 0

def adb(*args, check=False, **kw):
    return subprocess.run(["adb", *args], capture_output=True, check=check, timeout=240, **kw).stdout

def sh(cmd):
    return adb("shell", cmd).decode(errors="replace")

def shot(name):
    global count
    # Not a shot of Android's "isn't responding" dialog: nodes() answers it
    if re.search(r"not responding|isn.t responding", sh("dumpsys window windows | grep -iE 'responding' | head -3"), re.I):
        nodes()
    count += 1
    (OUT / f"{count:02d}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    print("shot", name, flush=True)

ANR = re.compile(r".*(isn.t responding|not responding).*", re.I)

def nodes(answer=True):
    # A dump that fails ("could not get idle state") leaves the last one in place, which shows an old screen
    for _ in range(3):
        out = sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml 2>&1")
        if "dumped to" in out:
            break
        time.sleep(2)
    else:
        print("no ui dump:", out.strip()[-120:], flush=True)
        return []
    text = adb("exec-out", "cat", "/sdcard/ui.xml").decode(errors="replace")
    try:
        found = list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except Exception as e:
        print("no ui dump", e)
        return []
    # Android's "isn't responding" dialog. On a slow emulator the app is busy, not stuck: wait, as a person
    # would. Logcat still records the ANR
    if answer and any(ANR.fullmatch(n.get("text", "")) for n in found):
        for n in found:
            if n.get("text", "").lower() == "wait":
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                print("ANR dialog answered with Wait", flush=True)
                time.sleep(3)
                return nodes(False)
    return found

def find(pattern, text_only=False):
    """text_only: a button that shows the words, not an icon described by them (the map's own Directions)."""
    rx = re.compile(pattern, re.I)
    for n in nodes():
        if rx.fullmatch(n.get("text", "")) or not text_only and rx.fullmatch(n.get("content-desc", "")):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            if x2 > x1 and y2 > y1:
                return (x1 + x2) // 2, (y1 + y2) // 2

def tap(pattern, wait=2.0, tries=3, text_only=False):
    for _ in range(tries):
        p = find(pattern, text_only)
        if p:
            sh(f"input tap {p[0]} {p[1]}")
            time.sleep(wait)
            return True
        time.sleep(1.5)
    print("NOT FOUND:", pattern, flush=True)
    return False

def back(wait=1.5):
    sh("input keyevent 4"); time.sleep(wait)

def field_text():
    for n in nodes():
        if n.get("class") == "android.widget.EditText":
            return n.get("text", "")
    return None

def plain(t):
    return re.sub(r"[^a-z0-9]", "", (t or "").lower())

def type_text(t, tries=3):
    """Types t a word at a time and checks the field. Keys reach the app through the keyboard app, which can be
    busy for seconds on the emulator: Android then drops the keys still waiting (stale after 10 s)."""
    for attempt in range(tries):
        words = t.split(" ")
        for i, word in enumerate(words):
            sh("input text '" + ("%s" if i else "") + word + "'")
            want = " ".join(words[:i + 1])
            end = time.time() + 15
            while time.time() < end and plain(field_text()) != plain(want):
                time.sleep(1)
        got = field_text()
        if plain(got) == plain(t):
            time.sleep(1)
            return
        print(f"typed {t!r}, field has {got!r}", flush=True)
        # Empty the field and start again
        sh("input keyevent " + " ".join(["67"] * (len(got or "") + 2)))
        time.sleep(2)

def dump(name):
    (OUT / f"{name}.txt").write_text("\n".join(
        f'{n.get("class")} | {n.get("text")} | {n.get("content-desc")} | {n.get("bounds")}'
        for n in nodes() if n.get("text") or n.get("content-desc")))

def step(name):
    def deco(f):
        try:
            f()
        except Exception as e:
            print("STEP FAILED", name, repr(e), flush=True)
            shot("failed-" + name)
        return f
    return deco

def settle(limit=300, load=4.0):
    """Waits until the system has finished its work after boot and install, or until limit seconds."""
    start, avg = time.time(), -1.0
    while time.time() - start < limit:
        try:
            avg = float(sh("cat /proc/loadavg").split()[0])
        except (ValueError, IndexError):
            pass
        if 0 <= avg < load:
            break
        time.sleep(10)
    print(f"load {avg} after {int(time.time() - start)} s", flush=True)

def launch(wait=8):
    sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1"); time.sleep(wait)

# adb prints a failed install on stderr only; without the app every shot would be of the home screen
installed = subprocess.run(["adb", "install", "-g", APK], capture_output=True, timeout=240)
print((installed.stdout + installed.stderr).decode(errors="replace"), flush=True)
if b"Success" not in installed.stdout + installed.stderr:
    sys.exit("install failed")
sh("settings put global window_animation_scale 1; settings put secure show_ime_with_hard_keyboard 0")
# No keyboard app: keys from "input text" go straight to the field, and no keyboard covers the results.
# Without Gboard, Google's voice typing took its place and filled half the screen
for ime in sh("ime list -s").split():
    sh(f"ime disable {ime}")
print("keyboards left:", sh("ime list -s").strip() or "none", flush=True)
adb("emu", "geo", "fix", "-0.1276", "51.5072")
settle()
launch(15)
shot("first-run"); dump("first-run")
sh(f"am force-stop {PKG}")
data = sh(f"ls -d /sdcard/Android/data/{PKG}/files /sdcard/Android/obb/{PKG} 2>/dev/null").split()
print("data dirs", data)
dest = f"/sdcard/Android/data/{PKG}/files"
for m in MAPS.glob("*.obf"):
    adb("push", str(m), f"{dest}/{m.name}")
uid = sh(f"stat -c %u /data/data/{PKG}").strip()
real = f"/data/media/0/Android/data/{PKG}/files"
sh(f"chown {uid}:1078 {real}/*.obf; chmod 660 {real}/*.obf; ls -l {real}")
launch(20)
shot("second-run"); dump("second-run")
for label in ("Skip( download)?", "Not now|Close|Skip", "Got it|OK|Allow.*|Later"):
    tap(label, tries=1)
sh(f"am start -a android.intent.action.VIEW -d 'geo:51.5072,-0.1276?z=15' {PKG}")
time.sleep(25)
shot("geo"); dump("geo")
exec((pathlib.Path(__file__).parent / "steps.py").read_text())
