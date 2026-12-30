"""The emulator over adb: what its screen shows, taps, typing, the app's log, and a finger on its touch screen."""
import json, math, re, shlex, struct, subprocess, time, urllib.request
import xml.etree.ElementTree as ET
from contextlib import contextmanager

PKG = "net.osmand.mapsand"

def adb(*args, **kw):
    return subprocess.run(["adb", *args], capture_output=True, timeout=240, **kw).stdout

def sh(cmd):
    return adb("shell", cmd).decode(errors="replace")

def carried_to(latitude, longitude, knots, course):
    """A fix of a phone that is carried along: it has the speed and the way of travel in it, which "geo fix" leaves out."""
    def angle(value, digits):
        return f"{int(abs(value)):0{digits}d}{abs(value) % 1 * 60:07.4f}"
    at = time.gmtime()
    said = ",".join(("GPRMC", time.strftime("%H%M%S", at), "A", angle(latitude, 2), "NS"[latitude < 0], angle(longitude, 3), "EW"[longitude < 0],
                     f"{knots:.1f}", f"{course:.1f}", time.strftime("%d%m%y", at), "0.0", "E"))
    total = 0
    for byte in said.encode():
        total ^= byte
    adb("emu", "geo", "nmea", f"${said}*{total:02X}")

@contextmanager
def offline():
    """The phone has no network meanwhile."""
    sh("svc wifi disable; svc data disable")
    time.sleep(4)
    try:
        yield
    finally:
        sh("svc wifi enable; svc data enable")

def say(*text):
    print(*text, flush=True)

last_wait = float("inf")

def no_waiting_after(moment):
    """From then on until() asks only once: the steps that are left still take their screenshots in time."""
    global last_wait
    last_wait = moment

def until(test, seconds, every=1.0):
    """Asks test() until it gives something, for so many seconds at most, and returns the last answer."""
    end = min(time.time() + seconds, last_wait)
    while True:
        got = test()
        if got or time.time() >= end:
            return got
        time.sleep(every)

# What the screen says

ANR = re.compile(r".*(isn.t responding|not responding).*", re.I)

# How often that was on the screen since the app was started last
unanswered = 0

def is_stuck():
    """Android says again and again that the app does not respond: it waits for a window that is there no more, puts the dialog up anew every five seconds,
    and the taps of a step go there. Only a new start ends that."""
    return unanswered > 3

def nodes(answer=True):
    global unanswered
    # A dump fails ("null root node", "could not get idle state") while the app's UI thread is busy, which says
    # nothing about the screen. It then leaves the last dump in place, which shows an old screen
    for _ in range(6):
        out = sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml 2>&1")
        if "dumped to" in out:
            break
        time.sleep(1)
    else:
        say("no ui dump:", out.strip()[-120:])
        return []
    text = adb("exec-out", "cat", "/sdcard/ui.xml").decode(errors="replace")
    try:
        found = list(ET.fromstring(text[text.index("<?xml"):]).iter("node"))
    except Exception as e:
        say("no ui dump", e)
        return []
    # Android's "isn't responding" dialog. On a slow emulator the app is busy, not stuck: wait, as a person
    # would. Logcat still records the ANR
    if answer and any(ANR.fullmatch(n.get("text", "")) for n in found):
        for n in found:
            if n.get("text", "").lower() == "wait":
                x, y = middle(n)
                sh(f"input tap {x} {y}")
                unanswered += 1
                say("ANR dialog answered with Wait")
                time.sleep(3)
                return nodes(False)
    return found

def bounds(node):
    return tuple(map(int, re.findall(r"\d+", node.get("bounds"))))

def middle(node):
    x1, y1, x2, y2 = bounds(node)
    return (x1 + x2) // 2, (y1 + y2) // 2

# The buttons under the first place on the search page. Everywhere else these words mean that the sheet of a place or of the directions
# is open: on that page they are only seen by who asks for them just like this
WAY_THERE, START_THERE = "(?:Directions)", "(?:Start)"

def shown(found, pattern, text_only=False):
    """The nodes on the screen whose text or description is the pattern. text_only: a button that shows the
    words, not an icon described by them (the map's own Directions)."""
    rx = re.compile(pattern, re.I)
    result = []
    others = () if pattern in (WAY_THERE, START_THERE) or not any(n.get("class") == "android.widget.EditText" for n in found) else ("Directions", "Start")
    for n in found:
        if n.get("text") in others:
            continue
        if rx.fullmatch(n.get("text", "")) or not text_only and rx.fullmatch(n.get("content-desc", "")):
            x1, y1, x2, y2 = bounds(n)
            if x2 > x1 and y2 > y1:
                result.append(n)
    return result

def find(pattern, text_only=False):
    found = shown(nodes(), pattern, text_only)
    return middle(found[0]) if found else None

def wait_for(pattern, seconds=15, text_only=False):
    if until(lambda: find(pattern, text_only), seconds):
        return True
    say("NOT SEEN:", pattern)
    return False

def wait_gone(pattern, seconds=60):
    """Waits until a screen without pattern shows."""
    def gone():
        found = nodes()
        return found and not shown(found, pattern)
    if until(gone, seconds):
        return True
    say("STILL SEEN:", pattern)
    return False

# Input

# Where the system's own bar begins, with the phone upright. What a page has below it is in the dump, and nobody can see or tap it
SCREEN_FOOT = 2337

def tap(pattern, wait=2.0, tries=3, text_only=False):
    for _ in range(tries):
        p = find(pattern, text_only)
        if p and p[1] >= SCREEN_FOOT:
            say("OUT OF VIEW:", pattern, p)
        elif p:
            sh(f"input tap {p[0]} {p[1]}")
            time.sleep(wait)
            return True
        time.sleep(1.5)
    say("NOT FOUND:", pattern)
    return False

def tap_for(pattern, expected, seconds=20, tries=3, text_only=False):
    """Taps until what should come of it shows: a tap can get lost while the app's UI thread is busy."""
    for _ in range(tries):
        if not tap(pattern, 1, text_only=text_only):
            # Gone with the first tap, which may only have been slow
            return bool(find(expected))
        if until(lambda: find(expected), seconds):
            return True
        say("no", expected, "after a tap on", pattern)
    return False

@contextmanager
def time_to_act(seconds):
    """Android's own setting for who needs more time: what goes by itself after some seconds stays as long as that. A look at the screen takes most of them here."""
    names = ("accessibility_interactive_ui_timeout_ms", "accessibility_non_interactive_ui_timeout_ms")
    for name in names:
        sh(f"settings put secure {name} {seconds * 1000}")
    try:
        yield
    finally:
        for name in names:
            sh(f"settings delete secure {name}")

def back(wait=1.5):
    sh("input keyevent 4")
    time.sleep(wait)

def enter():
    sh("input keyevent 66")

def field_text():
    """What the text field holds, or None when there is none, or when the screen could not be read."""
    for n in nodes():
        if n.get("class") == "android.widget.EditText":
            return n.get("text", "")
    return None

def read_field(seconds=60):
    """Looks again while the screen cannot be read, which says nothing about the field."""
    read = until(lambda: [text for text in [field_text()] if text is not None], seconds)
    return read[0] if read else None

def plain(t):
    return re.sub(r"[^a-z0-9]", "", (t or "").lower())

def type_text(t, tries=3):
    """Types t a word at a time and checks the field. Keys reach the app through Android's input queue, which
    drops those still waiting after 10 s, and the app can be busy for seconds on the emulator."""
    for _ in range(tries):
        words = t.split(" ")
        for i, word in enumerate(words):
            sh("input text " + shlex.quote(("%s" if i else "") + word))
            until(lambda: plain(field_text()) == plain(" ".join(words[:i + 1])), 15)
        got = read_field()
        if got is None:
            return False
        if plain(got) == plain(t):
            return True
        say(f"typed {t!r}, field has {got!r}")
        # Empty the field and start again
        for _ in range(4):
            if not got:
                break
            sh("input keyevent " + " ".join(["67"] * (len(got) + 2)))
            time.sleep(2)
            got = read_field()
    return False

class Finger:
    """Fingers on the emulator's touch screen itself. "input swipe" waits until the app has handled each event and
    leaves out the moves it is late for: with a busy app, a swipe arrived as a tap (v5.5.0-23)."""

    HZ = 60
    # Between the taps of a double tap, in seconds: Android takes a second touch 40 to 300 ms after the first has
    # left, and what a busy emulator does to the time between them goes both ways
    AGAIN = 0.16
    SYN, KEY, ABS = 0, 1, 3
    SLOT, MAJOR, X, Y, ID, PRESSURE, TOUCH = 0x2f, 0x30, 0x35, 0x36, 0x39, 0x3a, 0x14a

    def __init__(self, width=1080, height=2400):
        self.size = width, height
        self.path, self.axes, self.contacts = None, {}, 0
        for block in re.split(r"(?m)^add device \d+: ", sh("getevent -lp"))[1:]:
            name = re.search(r'name:\s+"([^"]*)"', block)
            axes = {m[1]: int(m[2]) for m in re.finditer(r"(ABS_MT_\w+)\s*:.*?\bmax (\d+)", block)}
            # The emulator has one for each display it could have; the first is the phone's
            if {"ABS_MT_POSITION_X", "ABS_MT_POSITION_Y"} <= axes.keys() \
                    and (self.path is None or name and name[1] == "virtio_input_multi_touch_1"):
                self.path, self.axes = block.split()[0], axes
                say("touch screen:", self.path, name and name[1], axes)
        if self.path is None:
            say("no touch screen found: swipes by input")
        # One event (24 bytes) at a time: the screen refuses half an event, and cat broke a gesture off when more
        # than the 4096 bytes it reads were waiting
        self.feed = "dd ibs=24 obs=24 2>/dev/null"
        if sh(f"head -c 4800 /dev/zero | {self.feed} | wc -c").strip() != "4800":
            say("no dd for the touch screen")
            self.feed = "cat"
        # Ahead of the app's own work: while the app draws and reads tiles on all of the emulator's processors,
        # what the screen was sent waited, and a finger's lifting and its next touch came in the same
        # millisecond, which is no double tap (run 51733706960, three of six)
        if sh("nice -n -20 true && echo fine").strip() == "fine":
            self.feed = "nice -n -20 " + self.feed
        else:
            say("no nice for the touch screen")

    @staticmethod
    def event(kind, code, value):
        return struct.pack("<qqHHi", 0, 0, kind, code, value)

    def move(self, *paths, ms=300, hold=0):
        """Each finger goes from (x1, y1) to (x2, y2) in ms, stays there for hold ms and lifts: after a hold of
        100 ms the finger has stopped, so nothing glides on."""
        if self.path is None:
            x1, y1, x2, y2 = paths[0]
            sh(f"input swipe {x1} {y1} {x2} {y2} {ms + hold}")
            return
        finger = self._reach()
        self._stroke(finger, paths, ms, hold)
        self._leave(finger)

    def double_tap(self, x, y, slide=0):
        """slide: the second tap lifts so many pixels below where it came down, as a real finger's does."""
        if self.path is None:
            sh(f"input tap {x} {y}; input tap {x} {y}")
            return
        finger = self._reach()
        self._stroke(finger, [(x, y, x, y)], 40, 0)
        time.sleep(self.AGAIN)
        self._stroke(finger, [(x, y, x, y + slide)], 60 if slide else 40, 0)
        self._leave(finger)

    def tap_drag(self, x, y, x2, y2, ms=700, hold=150):
        """A tap, then at once a touch that stays down and goes on to (x2, y2): the zoom with one finger."""
        if self.path is None:
            say("no touch screen: no tap and drag")
            return
        finger = self._reach()
        self._stroke(finger, [(x, y, x, y)], 40, 0)
        time.sleep(self.AGAIN)
        self._stroke(finger, [(x, y, x2, y2)], ms, hold)
        self._leave(finger)

    def tap_together(self, *points):
        """All the fingers come down and leave together."""
        if self.path is None:
            say("no touch screen: no tap with more fingers than one")
            return
        finger = self._reach()
        self._stroke(finger, [(x, y, x, y) for x, y in points], 40, 0)
        self._leave(finger)

    def turn(self, x, y, radius, degrees, ms=600, hold=150):
        """Two fingers, left and right of (x, y), go round it by so many degrees, the way a clock's hands go."""
        if self.path is None:
            say("no touch screen: no turn")
            return
        def arc(start):
            def at(share):
                angle = math.radians(start + degrees * share)
                return x + radius * math.cos(angle), y + radius * math.sin(angle)
            return at
        finger = self._reach()
        self._stroke(finger, [arc(180), arc(0)], ms, hold)
        self._leave(finger)

    def _reach(self):
        finger = subprocess.Popen(["adb", "shell", "-T", f"echo ready; exec {self.feed} > {self.path}"],
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        finger.stdout.readline()
        time.sleep(0.3)
        return finger

    @staticmethod
    def _leave(finger):
        finger.stdin.close()
        if finger.wait(timeout=60):
            say("the screen did not get the whole gesture")

    def _stroke(self, finger, paths, ms, hold):
        start = time.monotonic()
        share = 0.0
        self._send(finger, paths, share, down=True)
        while share < 1:
            time.sleep(1 / self.HZ)
            share = min(1.0, (time.monotonic() - start) * 1000 / ms)
            self._send(finger, paths, share)
        time.sleep(hold / 1000)
        lift = b"".join(self.event(self.ABS, self.SLOT, i) + self.event(self.ABS, self.ID, -1)
                        for i in range(len(paths)))
        self._write(finger, lift + self.event(self.KEY, self.TOUCH, 0))

    def _send(self, finger, paths, share, down=False):
        width, height = self.size
        data = b""
        for i, path in enumerate(paths):
            data += self.event(self.ABS, self.SLOT, i)
            if down:
                self.contacts = self.contacts % 1000 + 1
                data += self.event(self.ABS, self.ID, self.contacts)
                # Without pressure Android takes the finger to hover
                data += self.event(self.ABS, self.PRESSURE, max(1, self.axes.get("ABS_MT_PRESSURE", 2) // 2))
                data += self.event(self.ABS, self.MAJOR, max(1, min(50, self.axes.get("ABS_MT_TOUCH_MAJOR", 50))))
            if callable(path):
                # A way that is not straight: where the finger is at that share of it
                x, y = path(share)
            else:
                x1, y1, x2, y2 = path
                x, y = x1 + (x2 - x1) * share, y1 + (y2 - y1) * share
            data += self.event(self.ABS, self.X, round(x * (self.axes["ABS_MT_POSITION_X"] + 1) / width))
            data += self.event(self.ABS, self.Y, round(y * (self.axes["ABS_MT_POSITION_Y"] + 1) / height))
        if down:
            data += self.event(self.KEY, self.TOUCH, 1)
        self._write(finger, data)

    def _write(self, finger, data):
        finger.stdin.write(data + self.event(self.SYN, 0, 0))
        finger.stdin.flush()

# The app's log

def now():
    """The emulator's clock, as logcat -T takes it."""
    return sh("date +'%m-%d %H:%M:%S.000'").strip()

def logged(pattern, since):
    """What the app has logged that matches the pattern, from the moment since on."""
    text = sh(f"logcat -d -v brief -T '{since}' 'net.osmand:V' '*:S'")
    return [m for m in (re.search(pattern, line) for line in text.splitlines()) if m]

# The app

def tfl_lists(stop):
    """How many arrivals TfL itself lists for a stop right now, or None when it cannot be asked from here. In the
    last minutes of a night and on Christmas Day there are a few or none, whatever the app does."""
    request = urllib.request.Request(f"https://api.tfl.gov.uk/StopPoint/{stop}/Arrivals",
                                     headers={"User-Agent": "curl/8.5.0", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=20) as answer:
            return len(json.load(answer))
    except (OSError, ValueError):
        return None

# When the app was last asked to come to the front: if that started it, its log from there on tells how. And when
# it was first asked at all
asked = None
first = None

def launch(wait=8):
    global asked, first
    asked = now()
    first = first or asked
    sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
    time.sleep(wait)

def stop():
    """Ends the app at once. Not in the first seconds of a start with the new map engine, though: up to v5.5.0-246 a
    start that was cut off there counted against the engine, and the app drew OsmAnd's own map from then on. The
    engine says when it has got through its start, five seconds after its first frame, and writes it down then."""
    def through():
        said = logged(r"\(\s*(\d+)\): .*Map engine: (attached|started well|off the screen in good order|turned off)",
                      asked)
        if not said or said[-1][2] != "attached":
            return True
        # An engine that got through its start once is not on trial again while its app lives: a new screen of
        # the same app attaches, and says no more
        return bool(logged(rf"\(\s*{said[-1][1]}\): .*Map engine: started well", first))
    global unanswered
    unanswered = 0
    if asked and not until(through, 25):
        say("the new map engine has not said that it started well")
    time.sleep(1)
    sh(f"am force-stop {PKG}")

def view(link):
    """Opens a link with the app, as a tap on it in another app does."""
    global asked, first
    asked = now()
    first = first or asked
    sh(f"am start -a android.intent.action.VIEW -d '{link}' {PKG}")
