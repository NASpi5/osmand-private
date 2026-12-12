"""Drives the app in an emulator, takes screenshots and checks what they should show.
Usage: shots.py APK MAPS_DIR OUT_DIR

Each step of steps.py takes its screenshots and notes with check() whether the app did what the step is about. A
step that failed is done once more if there is time: the emulator draws in software, at about a frame a second, and
Android drops input that an app is too slow for. The run fails if a check still fails or a screenshot is missing."""
import os, pathlib, sys, time, traceback

from device import *
from screen import *

START = time.time()
# The job may take 50 minutes: about 5 go to the emulator's start and 1 to the logs and the upload
BUDGET = 42 * 60
no_waiting_after(START + BUDGET)

# The screenshots every run must have
SHOTS = """first-run second-run geo map map-night after-fling after-fling-settled back-to-location dropped-pin zoomed-in
zoomed-out double-tap search-empty search-typo search-pins search-pins-later search-moved search-area-busy search-area
search-again search-cleared address-results address-place home chip chip-place place place-full directions
directions-full navigation navigation-later navigation-stopped google-link google-short-link station-results
station-sheet departures transit transit-time transit-arrive transit-legs transit-full transit-on-map menu menu-all
layers layers-transit transit-map configure-map""".split()

APK, MAPS, OUT = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
# Only these steps, to try them out
ONLY = [name.strip() for name in os.environ.get("STEPS", "").split(",") if name.strip()]

steps, results, numbers = [], [], {}
# A step is being done once more
again = False

def screen():
    for _ in range(3):
        try:
            return Screen(adb("exec-out", "screencap"))
        except Exception as e:
            say("no screen capture:", e)
            time.sleep(2)
    raise RuntimeError("no screen capture")

def shot(name):
    # Not a shot of Android's "isn't responding" dialog: nodes() answers it
    if ANR.search(sh("dumpsys window windows | grep -iE 'responding' | head -3")):
        nodes()
    number = numbers.setdefault(name, len(numbers) + 1)
    (OUT / f"{number:02d}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    say("shot", name)

def dump(name):
    """Writes down what the screen says, and returns it."""
    found = nodes()
    (OUT / f"{name}.txt").write_text("\n".join(
        f'{n.get("class")} | {n.get("text")} | {n.get("content-desc")} | {n.get("bounds")}'
        for n in found if n.get("text") or n.get("content-desc")))
    return found

def check(name, ok, detail=""):
    """Notes whether the app did what it should. The step goes on either way, for its other shots."""
    results.append((name, bool(ok), str(detail)))
    say("PASS" if ok else "FAIL", name, f"({detail})" if detail != "" else "")
    return bool(ok)

def step(name, seconds, extra=False):
    """A step and about how long it takes, which decides whether an earlier one can be done again. extra: only
    when asked for by name."""
    def register(f):
        if name in ONLY or not ONLY and not extra:
            steps.append((name, seconds, f))
        return f
    return register

def settle(limit=240, idle=0.5):
    """Waits until the system has finished its work after boot and install, or until limit seconds."""
    def cpu():
        times = [int(t) for t in sh("head -1 /proc/stat").split()[1:]]
        return times[3] + times[4], sum(times)
    start, calm, share = time.time(), 0, 0.0
    while calm < 2 and time.time() - start < limit:
        try:
            free, total = cpu()
            time.sleep(5)
            free, total = [after - before for after, before in zip(cpu(), (free, total))]
            share = free / total
        except (ValueError, IndexError, ZeroDivisionError):
            pass
        calm = calm + 1 if share >= idle else 0
    say(f"processor {share:.0%} idle after {int(time.time() - start)} s")

def install():
    # adb prints a failed install on stderr only; without the app every shot would be of the home screen
    installed = subprocess.run(["adb", "install", "-g", APK], capture_output=True, timeout=240)
    say((installed.stdout + installed.stderr).decode(errors="replace"))
    if b"Success" not in installed.stdout + installed.stderr:
        sys.exit("install failed")
    sh("settings put global window_animation_scale 1; settings put secure show_ime_with_hard_keyboard 0")
    # The checks read the app's log of the whole run
    sh("logcat -G 16M")
    # No keyboard app: keys from "input text" go straight to the field, and no keyboard covers the results.
    # Without Gboard, Google's voice typing took its place and filled half the screen
    for ime in sh("ime list -s").split():
        sh(f"ime disable {ime}")
    say("keyboards left:", sh("ime list -s").strip() or "none")
    adb("emu", "geo", "fix", "-0.1276", "51.5072")
    settle()

def copy_maps():
    stop()
    say("data dirs", sh(f"ls -d /sdcard/Android/data/{PKG}/files /sdcard/Android/obb/{PKG} 2>/dev/null").split())
    for m in MAPS.glob("*.obf"):
        adb("push", str(m), f"/sdcard/Android/data/{PKG}/files/{m.name}")
    uid = sh(f"stat -c %u /data/data/{PKG}").strip()
    real = f"/data/media/0/Android/data/{PKG}/files"
    sh(f"chown {uid}:1078 {real}/*.obf; chmod 660 {real}/*.obf; ls -l {real}")

def run(name, seconds, f, later):
    """Does a step, and once more if it failed and the later steps leave the time. Returns its checks."""
    global again
    for attempt in (1, 2):
        again = attempt == 2
        results.clear()
        began = time.time()
        sh("cmd uimode night no")
        try:
            f()
        except Exception as e:
            traceback.print_exc(file=sys.stdout)
            check("no error in the step", False, repr(e))
        took = int(time.time() - began)
        failed = [check_name for check_name, ok, _ in results if not ok]
        say(f"step {name}: {took} s, {len(results) - len(failed)} of {len(results)} checks passed")
        if not failed:
            break
        (OUT / f"failed-{name.replace(' ', '-')}-{attempt}.png").write_bytes(adb("exec-out", "screencap", "-p"))
        if attempt == 1:
            if time.time() - START + took + later > BUDGET:
                say("no time to do it again")
                break
            say("once more:", name)
    return list(results)

exec((pathlib.Path(__file__).parent / "steps.py").read_text())

install()
finger = Finger()
report = []
for i, (name, seconds, f) in enumerate(steps):
    for check_name, ok, detail in run(name, seconds, f, sum(s[1] for s in steps[i + 1:])):
        report.append((f"{name}: {check_name}", ok, detail))
if ONLY:
    report.append(("every step", False, "only " + ", ".join(s[0] for s in steps)))
missing = [name for name in SHOTS if name not in numbers]
report.append(("all screenshots taken", not missing, " ".join(missing) or f"{len(numbers)}"))
crashes = [line for line in sh("logcat -b crash -d").splitlines() if f"Process: {PKG}" in line]
report.append(("no crash of the app", not crashes, " ".join(crashes)))

lines = [f'{"PASS" if ok else "FAIL"}  {name}' + (f"  ({detail})" if detail else "") for name, ok, detail in report]
(OUT / "checks.txt").write_text("\n".join(lines) + "\n")
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        summary.write("```\n" + "\n".join(lines) + "\n```\n")
say(f"\nChecks after {int((time.time() - START) / 60)} min\n" + "\n".join(lines))
failed = [name for name, ok, _ in report if not ok]
if failed:
    sys.exit(f"{len(failed)} of {len(report)} checks failed: " + "; ".join(failed))
