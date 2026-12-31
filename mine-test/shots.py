"""Drives the app in an emulator, takes screenshots and checks what they should show.
Usage: shots.py APK MAPS_DIR OUT_DIR

Each step of steps.py takes its screenshots and notes with check() whether the app did what the step is about. A
step that failed is done once more if there is time: the emulator draws in software, at about a frame a second, and
Android drops input that an app is too slow for. The run fails if a check still fails or a screenshot is missing."""
import base64, collections, os, pathlib, sys, threading, time, traceback
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

from boards import BoardServer, at_clapham_junction, to_liverpool
from device import *
from far import DRIVEN, FORT, FarServer, metres, road
from photon import PhotonServer
from journeys import SENT, STAMP, STEP_FREE, STEP_FREE_WALKS, JourneyServer, is_trip, spots_along, way
from screen import *
from tor import SocksServer
from traffic import TrafficServer, lengths, together
from vpn import TestVpn

START = time.time()
# The job may take 70 minutes: about 5 go to the emulator's start and 1 to the logs and the upload
BUDGET = 62 * 60
no_waiting_after(START + BUDGET)

APK, MAPS, OUT = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
# Only these steps, to try them out
ONLY = [name.strip() for name in os.environ.get("STEPS", "").split(",") if name.strip()]
# Emulators that share the steps: "1/2" does the first half of them, "2/2" the second
PART, PARTS = map(int, (os.environ.get("PART") or "1/1").split("/"))

# The steps, the screenshots they must take, what the step at hand has found, and the screenshots there are
steps, results, taken = [], [], set()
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

def shot(name, seen=None):
    """seen: a screen that was read already, where there is no time to read it twice."""
    # Not a shot of Android's "isn't responding" dialog: nodes() answers it
    if not seen and ANR.search(sh("dumpsys window windows | grep -iE 'responding' | head -3")):
        nodes()
    wanted = [s for each in steps for s in each.shots]
    number = f"{wanted.index(name) + 1:02d}-" if name in wanted else ""
    (OUT / f"{number}{name}.png").write_bytes(seen.png() if seen else adb("exec-out", "screencap", "-p"))
    taken.add(name)
    say("shot", name)

def dump(name):
    """Writes down what the screen says, and returns it."""
    found = nodes()
    (OUT / f"{name}.txt").write_text("\n".join(
        f'{n.get("class")} | {n.get("text")} | {n.get("content-desc")} | {n.get("bounds")}'
        + "".join(f" {state}" for state in ("selected", "checked") if n.get(state) == "true")
        for n in found if n.get("text") or n.get("content-desc") or n.get("selected") == "true" or n.get("checked") == "true"))
    return found

def check(name, ok, detail=""):
    """Notes whether the app did what it should. The step goes on either way, for its other shots."""
    results.append((name, bool(ok), str(detail)))
    say("PASS" if ok else "FAIL", name, f"({detail})" if detail != "" else "")
    return bool(ok)

Step = collections.namedtuple("Step", "name seconds shots do always extra")

def step(name, seconds, shots, always=False, extra=False):
    """A step: about how long it takes (measured in run 48969763466), which decides whether an earlier one can be done
    again, and the screenshots it must take. always: each emulator needs it. extra: only when asked for by name."""
    def register(f):
        # The later one would write over the pictures of the earlier
        twice = {s for each in steps for s in each.shots} & set(shots.split())
        if twice:
            sys.exit(f"step {name} has pictures of another step: " + ", ".join(sorted(twice)))
        steps.append(Step(name, seconds, shots.split(), f, always, extra))
        return f
    return register

def to_do():
    """The steps that were asked for, after those each emulator needs, or this emulator's share of them all."""
    unknown = set(ONLY) - {s.name for s in steps}
    if unknown:
        sys.exit("no such step: " + ", ".join(sorted(unknown)))
    if ONLY:
        return [s for s in steps if s.always or s.name in ONLY]
    shared = [s for s in steps if not s.always and not s.extra]
    total, before, share = sum(s.seconds for s in shared), 0, []
    for s in shared:
        if before * PARTS // total == PART - 1:
            share.append(s)
        before += s.seconds
    return [s for s in steps if s.always] + share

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
        # Named as by the app's own download, which knows by the name which parts of the world it has
        name = m.name if m.name.startswith("World") else m.name.replace("_2.obf", ".obf")
        adb("push", str(m), f"/sdcard/Android/data/{PKG}/files/{name}")
    uid = sh(f"stat -c %u /data/data/{PKG}").strip()
    real = f"/data/media/0/Android/data/{PKG}/files"
    sh(f"chown {uid}:1078 {real}/*.obf; chmod 660 {real}/*.obf; ls -l {real}")

def drive_again():
    """Directions begin with the way of travelling that the last ones had. For a step that is by car, whatever the one before it was about."""
    kept = f"/data/data/{PKG}/shared_prefs/net.osmand.settings.xml"
    last = re.search(r'name="last_route_application_mode_backup_string">(\w+)<', sh(f"cat {kept} 2>/dev/null"))
    if last and last[1] not in ("car", "default"):
        say("the last directions were by", last[1])
        stop()
        # Into the same file: a new one would not be the app's
        sh(f"""sed 's/\\(last_route_application_mode_backup_string">\\)[a-z_]*</\\1car</' {kept} > /data/local/tmp/kept.xml; cat /data/local/tmp/kept.xml > {kept}""")
        launch(8)

def run(step, later):
    """Does a step, and once more, from a cold start, if it failed and the later steps leave the time. Returns its
    checks."""
    global again, started
    for attempt in (1, 2):
        again = attempt == 2
        results.clear()
        began = time.time()
        if again:
            stop()
            started = None
        sh("cmd uimode night no")
        drive_again()
        try:
            step.do()
        except Exception as e:
            traceback.print_exc(file=sys.stdout)
            check("no error in the step", False, repr(e))
        took = int(time.time() - began)
        failed = [name for name, ok, _ in results if not ok]
        say(f"step {step.name}: {took} s, {len(results) - len(failed)} of {len(results)} checks passed")
        if not failed:
            break
        (OUT / f"failed-{step.name.replace(' ', '-')}-{attempt}.png").write_bytes(adb("exec-out", "screencap", "-p"))
        if attempt == 1:
            if time.time() - START + took + later > BUDGET:
                say("no time to do it again")
                break
            # What this attempt showed: the next one takes the same pictures again
            wanted = [s for each in steps for s in each.shots]
            for name in step.shots:
                picture = OUT / f"{wanted.index(name) + 1:02d}-{name}.png"
                if name in taken and picture.exists():
                    (OUT / f"failed-{step.name.replace(' ', '-')}-1-{name}.png").write_bytes(picture.read_bytes())
            say("once more:", step.name)
    return list(results)

# Of what nobody here knows the search asks this one, and not komoot's
photon = PhotonServer()

exec((pathlib.Path(__file__).parent / "steps.py").read_text())

def keep_system():
    """The service behind the emulator's GPS can hang when the location is switched off. A minute later Android ends all of its system for that, and every app with it (3 of 17 runs
    of 31 Dec 2026). Half way it says that it waits: that service is started anew then, and the rest goes on."""
    with subprocess.Popen(["adb", "logcat", "-T", "1", "-s", "Watchdog:I"], stdout=subprocess.PIPE, text=True, errors="replace") as log:
        for line in log.stdout:
            if "WAITED_HALF" in line:
                say("the emulator's system hangs, its GPS is started anew:", sh("pkill -9 -f '[g]nss-service'").strip())

# First, so that a wrong name ends the run at once
todo = to_do()
install()
threading.Thread(target=keep_system, daemon=True).start()
finger = Finger()
report = []
say("steps:", ", ".join(s.name for s in todo))
for i, at_hand in enumerate(todo):
    for name, ok, detail in run(at_hand, sum(s.seconds for s in todo[i + 1:])):
        report.append((f"{at_hand.name}: {name}", ok, detail))
if ONLY:
    report.append(("every step", False, "only " + ", ".join(s.name for s in todo)))
missing = [name for s in todo for name in s.shots if name not in taken]
report.append(("all screenshots taken", not missing, " ".join(missing) or f"{len(taken)}"))
# The second one is how a crash in a library is told. Where the emulator's own system has died each app ends with that
said = sh("logcat -b crash -d").splitlines()
crashes = [line for i, line in enumerate(said) if (f"Process: {PKG}" in line or f">>> {PKG} <<<" in line) and "DeadSystemException" not in "".join(said[i + 1:i + 2])]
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
