# The steps, run by shots.py once the app is installed. Each starts from the bare map or from a link, and from a
# cold start when it is done again.

SEARCH_BAR = "Search here"
# The arrow of the page behind it. What stands at the end of its list is under the keyboard once there are places looked at before
SEARCH_PAGE = "Back"
# So many red pixels are at least two pins
PINS = 6000
# A place's name, kind and buttons, the map's search bar: what shows that a screen has come
SHEET = "Directions"
# The new engine's houses by day, seen from above
HOUSE = (0xE6, 0xE8, 0xEC)
# And those where the shops are, under the warm ground of such a street
BUSY_HOUSE = (0xEB, 0xE8, 0xE0)
# The signs of the new engine's map for sights, places to eat, parks and public buildings: a disc on a tip that stands on the place
# (mine-style/make_style.py, KINDS). Not those in a blue: the location and the lines of a journey have one
SIGNS = ((0x12, 0xB5, 0xCB), (0xF2, 0x9D, 0x38), (0x34, 0xA8, 0x53), (0x7C, 0x8D, 0xD9))
# The blue of the sign for home. The rim of the location's dot is all but the same
HOME_SIGN = (0x1B, 0x6F, 0xE4)
# The purple a list of saved places can have: the signs of its places have it too
LIST_PURPLE = (0x8A, 0x4F, 0xD3)
LIST_GREEN = (0x23, 0x89, 0x3F)
# Ours, and OsmAnd's in builds before it, which is named after what turns the map
COMPASS = "Compass|North is up|Movement direction|Compass direction|Manually rotated"
# How long something takes, as the tabs of the directions and the rows of ways tell it: "32 min", "1 hr 18"
TIME = r"(\d+ d )?\d+ (min|hr)( \d+)?( min)?"
# The line of the directions sheet that tells when the chosen way is there: its route is known then
# Late in the evening the day stands before the time
ROUTE = r"Arrive (?:\w+ )?\d.*"
# The button on their headline, which no other sheet has: the directions are open
WAYS = "Route options"
JOURNEY = r".*\d:\d{2}.* – .*\d:\d{2}.*"
# A line of the list of a route's steps
STEP = r"(Head|Turn|Slight|Sharp|Keep|Continue|At the roundabout|Make a U-turn|Arrive at) ?.*"
LEG = r"Walk \d+ min.*|towards .*|\d+ stops? · .*"
# The button beside the start and the destination, and how far down the screen their card reaches
SWAP = "Swap start and destination"
CARD_FOOT = 400
# The map between that card and the low sheet of the directions
ABOVE_WAYS = (0, CARD_FOOT, 1080, 1640)
# The map while the steps of a way are gone through one by one: under the bar with their words, over the phone's own bar
STEP_MAP = (0, 518, 1080, 2337)
METRIC = r"(≈ ?)?[\d.,]+ ?(m|km)"
# Where the location's dot can be seen: not under the search bar, nor beside the buttons, which are blue too
DOT_BOX = (0, 480, 900, 2330)
# The lines of mapsand.render.xml's public transport overlay around King's Cross and Trafalgar Square
OVERLAY = [(0xff, 0, 0), (0x4e, 0x4e, 0xff), (0x2e, 0xc6, 0xff), (0xff, 0x72, 0), (0xa2, 0x41, 0x41)]
# More of the colours OsmAnd's style has for lines: green, brown and purple. And the square of a single stop,
# as it shows on a pale map
LINES = OVERLAY + [(0x00, 0x84, 0x2b), (0xba, 0x70, 0x07), (0xa7, 0x1d, 0xe1)]
STOP = (0x72, 0x86, 0xfc)
# TflColors' lines and buses. Not the greys
TFL = [(0xB3, 0x63, 0x05), (0xE3, 0x20, 0x17), (0xFF, 0xD3, 0x00), (0x00, 0x78, 0x2A), (0xF3, 0xA9, 0xBB),
       (0x9B, 0x00, 0x56), (0x00, 0x00, 0x00), (0x00, 0x36, 0x88), (0x00, 0x98, 0xD4), (0x69, 0x50, 0xA1),
       (0xDC, 0x24, 0x1F), (0x00, 0x19, 0xA8)]
# The Circle line, which has no rails of its own: other lines run over all of them
CIRCLE = (0xFF, 0xD3, 0x00)
# OtherRoutesLayer's lines
OTHER_ROUTE = [(0xb4, 0xcb, 0xf5)]
# The dots of the other ways on foot
OTHER_WALK = [(0x9b, 0xa0, 0xa6)]
# The dot where the phone was last, by day
LOCATION_GREY = [(0xa6, 0xa6, 0xa6)]
ROUTE_LINE = [(0x2f, 0x78, 0xed), (0x6e, 0xa4, 0xf6)]
# The switch of the new map engine in the layers sheet
ENGINE = "New map engine"
# The colour of the map's own signs of stations and stops, and of the dots of single stops
TRANSIT_SIGN = (0x3F, 0x7E, 0xE8)
# Where the chosen kinds of places are looked for: clear of the bars and buttons, and of the location's dot in
# the middle of the screen, which is in a blue like theirs
# Above the list of the places found, which covers two thirds of the screen, where its rows begin, and the line that says how many there are
ABOVE_LIST = (0, 380, 1080, 810)
LIST_ROWS = 1090
PLACES = r"\d+ places?"
CHOSEN_BOXES = [(x, y, x + 290, y + 230) for y in (620, 850, 1260, 1490) for x in (40, 330, 620)]

# When the app last started: its log from there on tells about the map that shows
started, launched = None, 0.0
# The start of the app at which the new map engine was seen to draw its map
engine_at = None

def locate(on):
    """The phone's location service. It tells the app where it is once a second, and the app then draws some frames,
    each a second or two of work for the emulator: with it on, the app never came to rest (v5.5.0-26). So it is off
    while the steps look at other things; the app keeps the last location."""
    sh(f"cmd location set-location-enabled {'true' if on else 'false'}")

def fresh():
    """The app from a cold start, up to its search bar."""
    global started, launched
    stop()
    locate(True)
    started, launched = now(), time.time()
    launch(6)
    return wait_for(SEARCH_BAR, 60)

def at_map():
    """The map with nothing open on it, where the step before left it. From a cold start when that is not to be had, or
    when the step is done again: each start costs the emulator half a minute (it compiles the map's shaders anew)."""
    def bare():
        # A page of ours over the map leaves the map's own bar and chips in the dump. It has a way back, which the
        # bare map has not
        found = nodes()
        return shown(found, SEARCH_BAR) and shown(found, "Restaurants") and not shown(found, "Back")
    # A screen that cannot be read says nothing about what is open: no Back on it
    if not again and not is_stuck() and until(nodes, 20):
        if bare():
            return True
        for _ in range(3):
            back()
            # A sheet takes the emulator some seconds to close, and Back on the bare map would leave the app
            if until(bare, 8):
                return True
    return fresh()

def follow(link):
    """Opens a link with the app. Where the app has not been started yet, the link starts it."""
    global started, launched
    locate(True)
    if not started:
        started, launched = now(), time.time()
    view(link)

def over(latitude, longitude, zoom):
    """The bare map with that spot in its middle, as near to it as a link says. The sheet that the link opens is closed again: it comes half up, and the map moves up with it. So another kind of link,
    which only moves the map, takes it back."""
    follow(f"geo:{latitude},{longitude}?z={zoom}")
    wait_for(SHEET, 30, text_only=True)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR) and not shown(nodes(), SHEET, text_only=True), 15)
    view(f"https://osmand.net/map#{zoom}/{latitude}/{longitude}")
    time.sleep(2)
    return wait_map()

def names_load():
    """Whether names and icons are still on their way, by the app's log."""
    lines = logged(r"Map symbols (loaded|load)\b", started) if started else []
    return bool(lines) and lines[-1][1] == "load"

def on_engine():
    """Whether the new map engine draws the map of the app as it runs now."""
    global engine_at
    if started and engine_at != started:
        # Its switch in the layers sheet takes the map from it while the app runs
        said = logged("Map engine: (attached|turned off)", started)
        if said and said[-1][1] == "attached":
            engine_at = started
    return bool(started) and engine_at == started

def wait_map(box=MAP, seconds=75, dark=None, located=False):
    """Waits until the map is drawn with its names and stands still. True if it is drawn."""
    if not located:
        # An app that has just started needs its first location: the dot is there with the map's first frames
        until(lambda: screen().dot_of(LOCATION_BLUES, DOT_BOX, middle=LOCATION_MIDDLES),
              launched + 45 - time.time())
        locate(False)
    last, drawn = None, False
    def rests():
        nonlocal last, drawn
        seen = screen()
        good = seen.is_drawn(box, on_engine()) and (dark is None or (seen.brightness(box) < 90) == dark)
        drawn = drawn or good
        # The location's cone and a name here and there may change
        still = good and last and seen.change(last, box) < 0.01
        last = seen
        return still and not names_load()
    until(rests, seconds, every=3)
    return drawn

def dot():
    """Where the dot of the phone's location is on the screen. Two minutes after the last fix it turns grey."""
    def seen():
        return screen().dot_of(LOCATION_BLUES, DOT_BOX, middle=LOCATION_MIDDLES)
    at = seen()
    if not at:
        locate(True)
        at = until(seen, 30)
    return at

def moved(before, after):
    return before and after and (after[0] - before[0], after[1] - before[1])

def pins_moved(before, after, top=330):
    """By how much most of the red pins have moved between two captures of the screen."""
    were, are = (spots(seen, [PIN_RED], (0, top, 1080, 2000)) for seen in (before, after))
    ways_ = Counter((b[0] - a[0], b[1] - a[1]) for a in were for b in are)
    return ways_.most_common(1)[0][0] if ways_ else None

def list_glide(speed):
    """How far an Android list goes on after a finger that left it at this speed, in pixels: OverScroller's
    way of 0.015 friction on this screen."""
    density = re.search(r"(\d+)\s*$", sh("wm density").strip())
    drag = 0.015 * 9.80665 * 39.37 * (int(density[1]) if density else 420) * 0.84
    return drag * (0.35 * speed / drag) ** 1.7363

def near(a, b, limit):
    return bool(a and b) and abs(a[0] - b[0]) <= limit and abs(a[1] - b[1]) <= limit

def pins(since):
    """What SearchPinsLayer last logged: how many pins with names, without, dots, of how many places."""
    lines = logged(r"Search pins: (\d+) with names, (\d+) without, (\d+) dots, of (\d+) places", since)
    return tuple(map(int, lines[-1].groups())) if lines else None

def red():
    return screen().count(PIN_RED, (0, 330, 1080, 2300))

def list_half():
    """Whether the list of the places found stands where it comes up to."""
    return 800 <= (top_of(nodes(), PLACES) or 0) <= 1000

def chip_on(found, name, text_only=True):
    """Whether the button of that name is on: its words lie on it, or its picture."""
    words = shown(found, name, text_only=text_only)
    if not words:
        return False
    x, y = middle(words[0])
    return any(n.get("checked") == "true" and b[0] <= x <= b[2] and b[1] <= y <= b[3] for n in found for b in [bounds(n)])

def pins_drawn(since):
    """What the layer last logged, once the emulator has drawn it: that can take it some seconds."""
    locate(False)
    until(lambda: pins(since), 60)
    until(lambda: red() >= PINS, 60)
    # On the new engine's map the layer tells again as the map comes to the places and more of them show
    return pins(since)

def closed():
    """The search page has gone: no text field on the screen."""
    found = nodes()
    return found and not any(n.get("class") == "android.widget.EditText" for n in found)

def coloured(colours, box=MAP, near=6):
    seen = screen()
    return sum(seen.count(c, box, near) for c in colours)

def by_night(colour):
    """A line's colour on the engine's dark map, as EngineTransit.byNight has it: the dark ones lighter."""
    light = (0.299 * colour[0] + 0.587 * colour[1] + 0.114 * colour[2]) / 255
    share = 1.0 if light < 0.08 else 0.35 if light < 0.35 else 0.0
    return tuple(round(v + (255 - v) * share) for v in colour)

def night_lines(day, night, box=MAP, near=8, step=6):
    """Of the places where the light map shows one of TfL's lines, how many show that line's night colour on
    the dark map, and how many there are. Not the black line: names are black too, and turn white as it does."""
    was, there = day.sample(box, step), night.sample(box, step)
    kept = places = 0
    for colour in TFL:
        if colour == (0, 0, 0):
            continue
        wanted = by_night(colour)
        for a, b in zip(was, there):
            if all(abs(x - y) <= 6 for x, y in zip(a, colour)):
                places += 1
                kept += all(abs(x - y) <= near for x, y in zip(b, wanted))
    return kept, places

def spots(seen, colours, box, near=6, step=6):
    """Where the box has one of the colours."""
    x1, y1, x2, _ = box
    width = (x2 - x1 + step - 1) // step
    return [(x1 + i % width * step, y1 + i // width * step) for i, p in enumerate(seen.sample(box, step))
            if any(all(abs(a - b) <= near for a, b in zip(p, c)) for c in colours)]

def off_route(box):
    """How many pixels the nearest bit of the route is from the middle of that part of the map; None where there is none within a finger's width or two."""
    x, y = (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
    line = spots(screen(), ROUTE_LINE, (x - 200, y - 200, x + 200, y + 200))
    return min((round(math.hypot(a - x, b - y)) for a, b in line), default=None)

def card(found=None):
    """The points of a trip as the card over the map has them, read from above: the start, its stops, and where it ends. A single stop has its own name there, more of them are one row."""
    texts = shown(found or nodes(), "(?!Add stop$|Done$).+", text_only=True)
    return [text for _, text in sorted((middle(n)[1], n.get("text")) for n in texts if 100 <= middle(n)[1] <= 1100 and bounds(n)[0] < 400)]

def top_of(found, pattern, text_only=False):
    """How far down the screen the first of them is."""
    hits = shown(found, pattern, text_only)
    return bounds(hits[0])[1] if hits else None

def bubbles(seen, box, step=3):
    """The middle of each white bubble with a way's time on the map: a line in the colour of its edge that is as long
    as a bubble is wide, and right under it nothing but white. Roads have the edge's colour in places, not that."""
    x1, y1, x2, _ = box
    width = (x2 - x1 + step - 1) // step
    seen_there = seen.sample(box, step)
    rows_ = [seen_there[i:i + width] for i in range(0, len(seen_there), width)]
    is_edge = lambda p: all(abs(a - b) <= 14 for a, b in zip(p, (0xBD, 0xC1, 0xC6)))
    found = []
    for r in range(len(rows_) - 4):
        run = 0
        for i in range(width + 1):
            if i < width and is_edge(rows_[r][i]):
                run += 1
                continue
            if 28 <= run <= 90:
                # The corners are round: white from a little further in
                under = [p for below in (r + 2, r + 3) for p in rows_[below][i - run + 3:i - 3]]
                if sum(min(p) >= 250 for p in under) >= 0.95 * len(under):
                    middle_ = x1 + (i - run + run // 2) * step, y1 + r * step + 30
                    if not any(abs(middle_[0] - x) < 60 and abs(middle_[1] - y) < 60 for x, y in found):
                        found.append(middle_)
            run = 0
    return found

def tab_times(found):
    """How long the trip takes, as the tabs of the directions sheet tell it, by the mode of each."""
    says = {}
    for mode in ("Driving", "Cycling", "Walking", "Public transport"):
        # The headline over the tabs may say the same
        tab = [n for n in shown(found, mode) if n.get("content-desc")]
        if tab:
            left, top, right, bottom = bounds(tab[0])
            for n in shown(found, TIME, text_only=True):
                x, y = middle(n)
                if left <= x <= right and top <= y <= bottom:
                    says[mode] = n.get("text")
    return says

def ways(found):
    """The other ways to go, as the directions list them once their sheet is pulled up: where each row is, and what it says,
    from the left and the top: the time, by which roads, and in a third line what holds one up. The way that is chosen stands on the sheet itself."""
    listed = []
    for n in shown(found, r"\([\d.,]+ (mi|yd|ft)\)", text_only=True):
        y = middle(n)[1]
        row_ = sorted((bounds(t)[0] // 400, bounds(t)[1], bounds(t)[0], t.get("text")) for t in found
                      if t.get("text") and -70 <= middle(t)[1] - y <= 125)
        listed.append(((540, y), [text for *_, text in row_]))
    return listed

def pull_up(path, pattern, text_only=False):
    """A finger on the path pulls the sheet up: how far down the screen the first of the pattern was and is."""
    before = top_of(nodes(), pattern, text_only)
    finger.move(path, ms=400, hold=150)
    def above():
        found = nodes()
        top = top_of(found, pattern, text_only)
        return found and before and (top is None or top < before - 400)
    up = until(above, 25)
    time.sleep(1)
    return up, f"{before} to {top_of(nodes(), pattern, text_only)}"

def whole_sheet():
    """The open sheet of a place all the way up, from wherever it stands: its buttons are near the top of the screen then."""
    for _ in range(4):
        top = top_of(nodes(), SHEET, text_only=True)
        if top is not None and top < 600:
            return True
        finger.move((540, 1950, 540, 950), ms=400, hold=150)
        time.sleep(2)
    return False

def half_sheet():
    """The open sheet of a place half up again, from all the way up."""
    for _ in range(4):
        top = top_of(nodes(), SHEET, text_only=True)
        if top is not None and top >= 600:
            return True
        finger.move((540, 800, 540, 1500), ms=400, hold=150)
        time.sleep(2)
    return False

def tap_beside(text):
    """A tap on the map above the sheet with that text, somewhere with nothing on it: the sheet goes, and leaves the whole map to the way. Gives the spot."""
    for spot in ((60, 800), (60, 900), (60, 640), (200, 640), (60, 1120)):
        sh("input tap {} {}".format(*spot))
        if not wait_gone(text, 20):
            continue
        time.sleep(1)
        # On the name of a place or of a part of the town it opens that: the search bar has it then, with a cross
        if not find("Clear"):
            return spot
        back(1)
        wait_for(text, 20)
    return None

def sheet_top(found, name):
    """How far down the screen the name of the open place stands on its sheet. The search bar has it too."""
    return max((bounds(n)[1] for n in shown(found, name, text_only=True) if bounds(n)[1] > 320), default=None)

def rows(found, pattern):
    return len(shown(found, pattern))

def recents(found):
    """The names under "Recent" on the search page: each has what and where it is right under it, if anything."""
    top = top_of(found, "Recent", text_only=True)
    if top is None:
        return []
    texts = sorted((bounds(n)[1], n.get("text")) for n in shown(found, ".+", text_only=True)
                   if 190 <= bounds(n)[0] <= 210 and bounds(n)[1] > top and n.get("text") != "More search options")
    return [text for i, (y, text) in enumerate(texts) if i == 0 or y - texts[i - 1][0] > 75]

def metric(found):
    """Distances in metres on the screen, where the phone's are in miles and yards."""
    return [n.get("text") for n in shown(found, METRIC, text_only=True)]

def minutes(clock):
    """"6:20 AM", or "18:20", as minutes of the day. "1:55 AM (Wed)" says of which day it is."""
    hour, minute, half = re.fullmatch(r"(\d+):(\d\d)(?:\s?([AP]M))?(?: \(\w+\))?", clock).groups()
    return (int(hour) % 12 + (12 if half == "PM" else 0) if half else int(hour)) * 60 + int(minute)

def bars():
    """The map's bars and buttons, if a tap on a spot of the map with nothing on it has cleared them away: a busy
    emulator makes two things of a gesture now and then, and one of them is such a tap. The next tap on such a
    spot brings them back, and so does a place that the tap opens, which is shut again."""
    for x, y in ((540, 1500), (300, 1750), (800, 1350)):
        if find("My location"):
            return True
        say("no location button: a tap for the map's bars")
        sh(f"input tap {x} {y}")
        time.sleep(2)
        if find("Close"):
            back()
            time.sleep(1)
    return bool(find("My location"))

def close_up():
    """Sets the map on the location at the zoom its button gives, wherever it was and however close: the
    button brings a map that was moved away back, close up if it was further off, and leaves one that is
    closer as it is. So the map is first moved, and taken well further off: a map that is half a level
    short of that zoom counts as there already."""
    bars()
    if find("Close"):
        # A slow runner can take a finger that goes up and down for one that is held: then there is a pin, and its sheet
        back(2)
    finger.move((540, 1500, 540, 1350), ms=300, hold=150)
    time.sleep(2)
    # More goes than the levels there are to cross: on a slow runner the moves of the fingers come in one
    # bunch, and such a go takes the map no further off. Six of them once left it half a level short
    for _ in range(10):
        far = scale()
        if far and far >= 800:
            break
        # Two fingers that halve their way apart: one zoom level
        finger.move((540, 870, 540, 1020), (540, 1470, 540, 1320), ms=500, hold=150)
        time.sleep(3)
    locate(True)
    tap("My location", 4)
    return wait_map()

def scale_is_there():
    """The new engine's, by both systems: in feet or miles, and in metres or kilometres. It fades to next to nothing and can be read all the time, so whether it is to be seen is told by its line, by day: that
    goes on in the dark for as far as no letter does."""
    return bool(shown(nodes(), r"Scale: [\d.,]+ (?:ft|mi), [\d.,]+ k?m")) and screen().bars(((0x1F, 0x1F, 0x1F),), (640, 2200, 890, 2290), near=40, least=100) > 0

def scale():
    """The distance on the map's scale, in metres: of the new engine's the one that it tells in those. OsmAnd's bar is on the sheet of a place as well, and stands higher there."""
    found = nodes()
    ours = shown(found, r"Scale: .*, \d+ k?m")
    if ours:
        number, unit = ours[0].get("content-desc").split(", ")[-1].split()
        return float(number) * {"km": 1000, "m": 1}[unit]
    for n in shown(found, r"[\d.,]+ ?(mi|yd|ft|km|m)", text_only=True):
        if bounds(n)[1] < 2150:
            continue
        number, unit = re.fullmatch(r"([\d.,]+) ?(\w+)", n.get("text")).groups()
        return float(number.replace(",", "")) * {"mi": 1609, "yd": 0.914, "ft": 0.305, "km": 1000, "m": 1}[unit]

@step("first run", 35, "first-run", always=True)
def _():
    global started, launched
    started, launched = now(), time.time()
    launch(15)
    shot("first-run")
    dump("first-run")
    check("the app is in front", PKG in sh("dumpsys window | grep mCurrentFocus"))
    # No switch has been turned: the new engine's map lies under the app's welcome
    check("the new map engine has the map from the first start",
          until(lambda: logged("Map engine: attached", started), 30))

@step("maps", 35, "second-run", always=True)
def _():
    # The maps could only be copied once the app had made its folder
    copy_maps()
    preset("mapsand_search", {"photon": photon.address})
    launch(20)
    shot("second-run")
    for label in ("Skip( download)?", "Not now|Close|Skip", "Got it|OK|Allow.*|Later"):
        if find(SEARCH_BAR):
            break
        tap(label, tries=1)
    found = dump("second-run")
    check("the map's search bar", shown(found, SEARCH_BAR))

def engine_said(pattern, since):
    """What the new map engine has logged from the moment since on."""
    return logged("Map engine: " + pattern, since)

def engine_switch(found):
    """Whether the new engine's switch in the open layers sheet is on. None where the screen does not tell."""
    return switch(found, ENGINE)

def switch(found, name):
    """Whether the switch of that name is on. None where the screen does not tell."""
    label = shown(found, name)
    if not label:
        return None
    x, y = middle(label[0])
    for n in found:
        if n.get("checkable") == "true":
            left, top, right, bottom = bounds(n)
            if left <= x <= right and top <= y <= bottom:
                return n.get("checked") == "true"
    return None

@step("engine", 215, "engine-map engine-switch engine-move")
def _():
    """The new map engine (MapLibre) draws the map from the first start on, with no switch turned: the one in the
    layers sheet shows it on. The steps after this one run on its map."""
    fresh()
    since = started
    drawn = wait_map()
    shot("engine-map")
    dump("engine-map")
    style = engine_said(r"style loaded, (light|dark), (\d+) layers, (\d+) of places", since)
    check("the engine starts with the app", engine_said("attached", since) and style, style and style[-1][0])
    # A cold start: the engine's map is made while OsmAnd still reads its own maps, and fingers can move it
    early = engine_said(r"OsmAnd's layers are over the map after (\d+) ms, the app still starts", since)
    check("the engine's map does not wait for the app's start",
          engine_said("attached, the app still starts", since) and early, early and early[-1][0])
    # The app has lived through its start for some seconds: only then does the engine stay on at the next start
    check("the engine gets through its start", until(lambda: engine_said("started well", since), 120))
    opened = tap_for("Map layers", ENGINE)
    shot("engine-switch")
    on = engine_switch(dump("engine-switch"))
    check("its switch in the layers sheet shows it on", opened and on, on)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    full = until(lambda: engine_said(r"drawn in full after (\d+) ms, (\d+) frames", since), 60)
    check("its map is drawn", drawn and full, full and full[-1][0])
    camera = engine_said(r"camera check at zoom ([\d.]+) turned (-?\d+): centre off by ([\d.]+) px, "
                         r"\d+ px beside it off by ([\d.]+) px", since)
    check("its map is where OsmAnd has the map",
          camera and float(camera[-1][3]) <= 3 and float(camera[-1][4]) <= 3, camera and camera[-1][0])
    trouble = engine_said(r"(did not start|the map did not load|no picture|off[^,]*, the app did not|could not|does not).*",
                          since)
    check("no trouble in its log", not trouble, trouble and trouble[-1][0])
    # The dot is the engine's own: OsmAnd tells it where the phone is
    start = dot()
    check("the engine draws the location", start and engine_said("draws the location", since), start)
    # A slow runner can hand over all of a finger's way in one go, right before it lifts: that is a throw. Then once more
    for _ in range(3):
        since = now()
        finger.move((540, 1400, 540, 1000), ms=400, hold=150)
        time.sleep(4)
        if not engine_said("glides on from", since):
            break
        tap("My location", 4)
        wait_map(located=True)
        start = dot()
    way = moved(start, dot())
    check("the location stays on the engine's map", near(way, (0, -400), 60), way)
    by_hand = until(lambda: engine_said(r"moved by hand, (\d+) frames in (\d+) ms.*", since), 20)
    check("the engine moves the map under the finger", by_hand, by_hand and by_hand[-1][0])
    # Where the main thread's time went in that move: what is slow there holds the next move up
    costs = by_hand and until(lambda: engine_said(r"a frame of that took ms: .*", since), 5)
    check("the engine tells what the move cost", costs, costs and costs[-1][0])
    # OsmAnd's widgets are views: while the finger moves the map they are set ten times a second at most (and
    # some more for the pause after which the map counts as at rest)
    asked = engine_said(r"a frame of that took ms: .* in each of (\d+) rounds, "
                        r"its widgets asked in (\d+) of them", since)
    check("OsmAnd's widgets are asked ten times a second at most",
          by_hand and asked and int(asked[-1][2]) <= int(by_hand[-1][2]) / 100 + 3,
          asked and by_hand and f"{asked[-1][0]}, in {by_hand[-1][2]} ms")
    # How smooth the map is on this phone, in numbers: the layers sheet tells of the last move in which the engine
    # drew a frame (the emulator may take longer for one than a move lasts)
    drew = engine_said(r"moved by hand, [1-9]\d* frames in \d+ ms.*; while it moved (\d+) frames a second of (\d+), "
                       r"a move waited (\d+) ms", started)
    opened = tap_for("Map layers", ENGINE)
    shot("engine-move")
    told = shown(dump("engine-move"), "Last move: .*")
    check("the layers sheet tells how the last move went", opened and bool(told) == bool(drew),
          told[0].get("text") if told else f"nothing, and {len(drew)} moves with a frame")
    # And in full, for whoever tunes the engine: a line below copies what the phone, its graphics chip, its screen
    # and the last moves were
    asked_at = now()
    copied = opened and tap("Copy details", 3)
    report = copied and until(
        lambda: engine_said(r"report made, (\d+) moves, (\d+) characters; graphics: (.+)", asked_at), 15)
    check("the layers sheet copies the engine's numbers",
          report and int(report[-1][1]) >= 1 and report[-1][3].strip() != "not told", report and report[-1][0])
    if copied:
        # Android shows what was copied for some seconds, in a corner of its own over the sheet
        time.sleep(7)
    back()
    # The steps that follow find the map on the location, as after a start
    locate(True)
    tap("My location", 4)
    wait_map()

@step("cut short", 420, "cut-short", extra=True)
def _():
    """A start of the app that is ended from outside is not held against the new map engine: it draws the map at the next one. A start in which the app dies
    leaves the map to OsmAnd's renderer for one run, and then the engine is tried again. Only the second death in a row turns it off."""
    def cut(end):
        """Starts the app, and ends it in that way while the engine still starts. True if that was in time."""
        sh(f"am force-stop {PKG}")
        since = now()
        launch(0)
        begun = until(lambda: engine_said("attached", since), 60, every=0.3)
        sh(end.format(sh(f"pidof {PKG}").strip()))
        return bool(begun) and not engine_said("started well", since)
    def start():
        """What the engine says of the start after that."""
        global started, launched
        started, launched = now(), time.time()
        launch(6)
        wait_for(SEARCH_BAR, 60)
        said = until(lambda: engine_said("(attached|off for this run|off,)", started), 30)
        return said and said[-1][1]
    dies = "kill -9 {}"
    try:
        fresh()
        until(lambda: engine_said("started well", started), 60)
        check("a start that is ended from outside is not held against the engine", cut(f"am force-stop {PKG}") and start() == "attached")
        until(lambda: engine_said("started well", started), 60)
        time.sleep(2)
        check("one that the app does not live through leaves the map to OsmAnd's for a run", cut(dies) and start() == "off for this run")
        wait_map(seconds=120)
        shot("cut-short")
        sh(f"am force-stop {PKG}")
        check("and then the engine is tried again", start() == "attached" and until(lambda: engine_said("started well", started), 60))
        time.sleep(2)
        check("a second one in a row turns it off", cut(dies) and start() == "off for this run" and cut(dies) and start() == "off,")
    finally:
        sh(f"am force-stop {PKG}")
        sh(f"rm -f /data/data/{PKG}/shared_prefs/mapsand_engine.xml")
        fresh()

@step("old engine", 150, "old-engine-switch old-engine-map", extra=True)
def _():
    """The switch in the layers sheet goes back to OsmAnd's own renderer: at once, and for the starts after. Asked
    for by name, and before the steps that are to run on the old map: the switch stays off."""
    global engine_at
    fresh()
    wait_map()
    opened = tap_for("Map layers", ENGINE)
    # Not a second time when the step is done again: that would turn it on
    was_on = bool(engine_said("attached", started))
    if was_on:
        tap(ENGINE, 2)
    off = not was_on or until(lambda: engine_said("turned off", started), 30)
    # What was seen of the engine at this start no longer holds
    engine_at = None
    time.sleep(2)
    shot("old-engine-switch")
    shows = engine_switch(dump("old-engine-switch"))
    check("the switch in the layers sheet turns the new engine off", opened and off and shows is False, shows)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    # OsmAnd's renderer has the map without a new start: it reads its maps first
    drawn = wait_map(seconds=120)
    check("the map changes hands at once", drawn and not on_engine())
    fresh()
    drawn = wait_map()
    shot("old-engine-map")
    dump("old-engine-map")
    said = engine_said("(attached|off[^,]*, the app did not).*", started)
    check("OsmAnd's own map is drawn after a new start, and the new engine stays off", drawn and not said,
          said and said[-1][0])

@step("geo link", 70, "geo")
def _():
    follow("geo:51.5072,-0.1276?z=15")
    time.sleep(5)
    drawn = wait_map()
    shot("geo")
    dump("geo")
    check("the map of the link", drawn)
    # Of what the sheet of a spot leaves of it. A link that starts the app brings the map there too
    check("the location's dot in the middle of the map above the sheet", near(dot(), (540, 775), 60), dot())

@step("map", 225, "map map-bare map-night")
def _():
    since = now()
    bar = fresh()
    drawn = wait_map()
    shot("map")
    found = dump("map")
    check("search bar", bar)
    check("category chips", all(shown(found, p) for p in ("Restaurants", "Coffee", "Groceries")))
    check("buttons for layers, location, directions and menu",
          all(shown(found, p) for p in ("Map layers", "My location", "Directions", "Menu")))
    check("map drawn", drawn)
    if not on_engine():
        # OsmAnd's own renderer says so; the new engine places its names by itself
        check("labels placed while tiles still load", logged("Map symbols are placed as they load", since))
    # A tap on a spot of the map with nothing on it clears the bars away, and the next brings them back, as in
    # Google Maps. A spot may hold a sign after all: then its sheet is shut and another spot is tried
    bare = back_again = False
    for x, y in ((540, 1500), (300, 1750), (800, 1350)):
        sh(f"input tap {x} {y}")
        time.sleep(2)
        found = nodes()
        if shown(found, "Close"):
            back()
            time.sleep(1)
        elif not shown(found, SEARCH_BAR):
            bare = True
            shot("map-bare")
            for _ in range(2):
                sh(f"input tap {x} {y}")
                back_again = bool(until(lambda: find(SEARCH_BAR), 8))
                if back_again:
                    break
            break
    check("a tap on an empty spot of the map clears the bars away", bare)
    check("and the next tap brings them back", back_again)
    began = now()
    sh("cmd uimode night yes")
    if on_engine():
        # The location is off by now, and nothing refreshes the map: the engine has to see the phone go dark itself
        check("the engine's map goes dark with the phone at once",
              until(lambda: engine_said("style loaded, dark", began), 12))
    dark = wait_map(dark=True)
    shot("map-night")
    check("dark with the phone", dark)
    x1, y1, x2, y2 = next((bounds(n) for n in shown(nodes(), SEARCH_BAR)), (0, 0, 0, 0))
    box = (x1, y1, min(x2, 900), y2)
    lighter = screen().count((0x2E, 0x30, 0x34), box, near=4, step=3) if x2 else 0
    check("on the dark map what lies on it is lighter than a sheet", lighter > 0.6 * (box[2] - x1) * (y2 - y1) > 0, (lighter, box))
    sh("cmd uimode night no")
    check("light again", wait_map(dark=False))

@step("drag", 110, "after-fling after-fling-settled back-to-location")
def _():
    at_map()
    wait_map()
    start = dot()
    finger.move((540, 1400, 540, 1000), ms=400, hold=150)
    time.sleep(4)
    dragged = dot()
    check("the map stays under the finger", near(moved(start, dragged), (0, -400), 60), moved(start, dragged))
    # 300 pixels in 0.15 s, which is 2000 a second: an Android list would go on for about 300 more. Several goes: at five frames a second the
    # whole swipe is one of them, and its speed is told as 0 (run 52453155118, three of three)
    for _ in range(8):
        since = now()
        finger.move((540, 1000, 540, 1300), ms=150)
        if not on_engine():
            break
        time.sleep(1)
        left = engine_said(r"glides on from (\d+) px a second", since)
        speed = int(left[-1][1]) if left else None
        if speed is not None and speed >= 8000:
            # The emulator stamped the whole swipe with one moment, and Android's measure of its speed is the most
            # there is: the map flies 20000 pixels off (runs 52058860424, 52068506799 and 52076087550, on builds
            # with and without the change of the day). A phone stamps each move as it happens. Back to the
            # location, and the finger takes the map as at first
            say(f"a swipe told as {speed} px a second, once more from the location")
            time.sleep(6)
            locate(True)
            tap("My location", 4)
            wait_map()
            locate(False)
            finger.move((540, 1400, 540, 1000), ms=400, hold=150)
            time.sleep(4)
            dragged = dot()
            continue
        if not engine_said("does not glide on", since) and not (speed is not None and speed < 1000):
            break
        # The emulator handed the swipe over in a bunch or with its end late. By the engine's own word the finger
        # then left against its way, or at rest, or at a crawl: no swipe of 2000 pixels a second to tell a glide
        # by. The finger takes the map back and swipes once more
        say("a swipe out of step, once more")
        time.sleep(2)
        finger.move((540, 1300, 540, 1000), ms=400, hold=150)
        time.sleep(3)
        dragged = dot()
    shot("after-fling")
    drawn = wait_map()
    shot("after-fling-settled")
    way = moved(dragged, dot())
    # The finger takes the map 300 pixels at most. The swipe leaves the emulator's screen at one speed or
    # another: on the new engine, which tells that speed, the way after it is told against it below
    check("the map glides on after the finger has left", way and way[1] > (330 if on_engine() else 390), way)
    if on_engine():
        glide = engine_said(r"glides on from (\d+) px a second, for (\d+) px", since)
        like = glide and list_glide(int(glide[-1][1]))
        check("the engine's map glides as a list does", glide and like * 0.9 <= int(glide[-1][2]) <= like * 1.6,
              glide and f"{glide[-1][0]}; a list {like:.0f} px")
        # An emulator's display has 60 frames a second and no more: the asking is what shows here
        pace = engine_said(r"asks the display for (\d+) frames a second while the map moves", started)
        check("the map asks the display for its most frames a second while it moves",
              pace and int(pace[-1][1]) >= 60 and not engine_said("could not ask the display.*", started),
              pace and pace[-1][0])
        # What a frame takes of the graphics chip: the engine counts its drawings. The middle of a town was two
        # thousand and more of them a frame from here, and far more closer up, while the places of each rank of
        # each tile were drawn by themselves; it is some dozens a tile. A slow drag, so that the emulator draws
        # some frames of it
        since = now()
        finger.move((540, 1300, 540, 1100), ms=2000, hold=150)
        drawings = until(lambda: engine_said(
            r"moved by hand, [1-9]\d* frames in \d+ ms.*?, (\d+) drawings a frame, (\d+) at most", since), 15)
        check("a frame of a town's map is some hundred drawings",
              drawings and 0 < int(drawings[-1][2]) <= 1000, drawings and drawings[-1][0])
    check("map drawn where it came to rest", drawn)
    locate(True)
    since = now()
    tap("My location", 4)
    wait_map()
    shot("back-to-location")
    check("the location button brings the map back", near(dot(), start, 60), f"{start}, now {dot()}")
    if engine_said("attached", started):
        # With the new map engine on, OsmAnd's own moves of the map go a step for each frame
        back = engine_said(r"moved by OsmAnd, (\w+), (\d+) frames in (\d+) ms", since)
        check("the engine moves the map back, a step a frame", back, back and back[-1][0])
        # OsmAnd's widgets are views: while OsmAnd moves the map they are set ten times a second at most
        asked = engine_said(r"OsmAnd moved the map for (\d+) ms, (\d+) rounds of its layers, "
                            r"its widgets asked in (\d+) of them", since)
        check("OsmAnd's widgets are asked ten times a second at most on the way back",
              asked and all(int(m[3]) <= int(m[1]) / 100 + 3 for m in asked), asked and asked[-1][0])

@step("leave", 170, "left-and-back kept-place", extra=True)
def _():
    """The app is left for the home screen and opened again, then stopped and started: the map is as it was. On
    the new engine's map the first is what the life cycle of its view is for, the second what OsmAnd keeps of its
    map when it is left. After the step "drag", which leaves the map close up on the location."""
    at_map()
    wait_map()
    before = screen()
    since = now()
    sh("input keyevent KEYCODE_HOME")
    time.sleep(4)
    launch(4)
    bar = wait_for(SEARCH_BAR, 30)
    drawn = wait_map(located=True)
    shot("left-and-back")
    way = screen().change(before)
    check("the app comes back with its map", bar and drawn)
    check("the map is as it was left", way < 0.05, round(way, 3))
    if on_engine():
        trouble = engine_said(r"(did not start|the map did not load|no picture|could not|does not).*", since)
        check("no trouble in the engine's log", not trouble, trouble and trouble[-1][0])
    # Left in the ordinary way, the app has kept where its map was: a start shows that place again
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)
    fresh()
    drawn = wait_map()
    shot("kept-place")
    way = screen().change(before)
    check("a start shows the map where it was left", drawn and way < 0.1, round(way, 3))
    if on_engine():
        # The signs of places and roads that the map asked for in its earlier life are drawn for it on a thread of
        # their own, before its tiles ask: asked for one by one, they hold the main thread up in a zoom
        ahead = until(lambda: engine_said(r"(\d+) signs of the map drawn ahead of need.*", started), 30)
        check("a start draws the map's signs ahead of need", ahead and int(ahead[-1][1]) > 0,
              ahead and ahead[-1][0])

# Of what a Plus Code is made. The four letters of the region are not there where the town says it
PLUS_LETTERS = "23456789CFGHJMPQRVWX"
PLUS_CODE = rf"(?:[{PLUS_LETTERS}]{{4}})?[{PLUS_LETTERS}]{{4}}\+[{PLUS_LETTERS}]{{2}}(?: .+)?"
COORDINATES = r"(-?\d+\.\d{5}), (-?\d+\.\d{5})"
LONDON_CODES = "9C3X"

def code_at(code, region=LONDON_CODES):
    """The middle of the field that a Plus Code stands for, an eighth of a thousandth of a degree wide and high."""
    letters = code.split(" ")[0].replace("+", "")
    letters = letters if len(letters) == 10 else region + letters
    down = across = 0
    for i in range(0, 10, 2):
        down, across = down * 20 + PLUS_LETTERS.index(letters[i]), across * 20 + PLUS_LETTERS.index(letters[i + 1])
    return (down + 0.5) / 8000 - 90, (across + 0.5) / 8000 - 180

def spot_said(found):
    """What the sheet of a dropped pin says of where that is: its code, its coordinates, and whether the two are one spot."""
    code, at = ([n.get("text") for n in shown(found, p, text_only=True)] for p in (PLUS_CODE, COORDINATES))
    if not (code and at):
        return None, None, False
    at = tuple(float(part) for part in re.fullmatch(COORDINATES, at[0]).groups())
    # The coordinates are rounded to a hundred-thousandth, and the code is not made from the rounded ones
    return code[0], at, all(abs(a - b) <= 1 / 16000 + 0.00001 for a, b in zip(code_at(code[0]), at))

def length_of(text):
    number, unit = re.fullmatch(r"([\d.,]+)\s?(\w+)", text).groups()
    return float(number.replace(",", "")) * {"mi": 1609.34, "yd": 0.9144, "ft": 0.3048, "km": 1000, "m": 1}[unit]

def pin_dropped(x=400, y=900):
    """A long press there on the map, and what the sheet that comes says of the spot."""
    finger.move((x, y, x, y), ms=100, hold=2000)
    wait_for("Dropped pin", 30, text_only=True)
    # The town comes with the address, some seconds after the sheet
    until(lambda: (spot_said(nodes())[0] or "").endswith(" London"), 20)
    return spot_said(nodes())

@step("dropped pin", 35, "dropped-pin")
def _():
    at_map()
    wait_map()
    since = now()
    finger.move((400, 900, 400, 900), ms=100, hold=2000)
    opened = wait_for(SHEET, 30, text_only=True)
    # The emulator can draw it some seconds after the sheet
    pin = until(lambda: near(screen().middle_of(PIN_RED, (0, 330, 1080, 1800)), (400, 860), 80), 40)
    shot("dropped-pin")
    dump("dropped-pin")
    check("a long press opens the sheet of that spot", opened)
    check("a red pin where the finger was", pin, screen().middle_of(PIN_RED, (0, 330, 1080, 1800)))
    if on_engine():
        # The new engine draws the pin with its map; OsmAnd does not paint it over the map
        marks = engine_said(r"marks on the map: (.*the pin of a place.*?)(?: \{|$)", since)
        check("the pin is the engine's", marks, marks and marks[-1][1])
    found = nodes()
    check("half up, with its Plus Code and its coordinates", all(shown(found, p, text_only=True) for p in ("Dropped pin", PLUS_CODE, COORDINATES)),
          [n.get("text") for n in found if n.get("text")][:10])

@step("pin card", 900, "pin-card pin-what pin-pasted pin-found pin-measure pin-measure-way pin-measure-more pin-measure-turned pin-measure-back pin-parked pin-far pin-far-off", extra=True)
def _():
    """What the sheet of a dropped pin has, which is no place of its own: its address, its Plus Code and its coordinates, each to be passed on with a tap, the car that is to be kept
    there, and how far it is from there to wherever the map is moved, as the crow flies. Where the phone has no map its address comes from online."""
    over(51.5081, -0.1281, 17)
    code, at, is_one = pin_dropped()
    time.sleep(2)
    shot("pin-card")
    found = dump("pin-card")
    title = shown(found, r".*\w.*, .*London.*", text_only=True)
    check("a dropped pin has its address, its Plus Code with the town and its coordinates", title and code and code.endswith(" London") and is_one, (code, at, bool(title)))
    check("and what one can do from there is in view under them", all(0 < (top_of(found, p, text_only=True) or 0) < SCREEN_FOOT - 100 for p in ("Measure distance", "Save parking")))
    stands = top_of(found, "Dropped pin", text_only=True)
    def comes_back():
        """As high as it came at first, and not all the way up over the map."""
        top = top_of(nodes(), "Dropped pin", text_only=True)
        return top is not None and stands is not None and abs(top - stands) < 80
    led = tap_for("Directions", ROUTE, 90, text_only=True)
    time.sleep(1)
    back()
    check("Back from the directions leads to it as it was", led and until(comes_back, 20), (bool(led), top_of(nodes(), "Dropped pin", text_only=True), stands))
    asked = tap_for("What is a Plus Code\\?", "A short code for a spot.*", 10)
    shot("pin-what")
    tap("OK", 2, text_only=True)
    check("a word tells what such a code is", asked and wait_gone("A short code for a spot.*", 10))

    # It is copied by a tap, and whoever gets it finds the spot by it
    tap(re.escape(code or "no code"), 2, text_only=True)
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    sh("input keyevent 279")
    pasted = until(lambda: field_text() == code, 10)
    time.sleep(4)
    shot("pin-pasted")
    dump("pin-pasted")
    enter()
    opened = wait_for("Dropped pin", 40, text_only=True)
    again_, there, _ = spot_said(nodes())
    shot("pin-found")
    dump("pin-found")
    check("a tap on it copies it, and the search opens that spot", pasted and opened and there and at and all(abs(a - b) < 0.0002 for a, b in zip(there, at)), (field_text(), again_, there))

    # Measured by the way of a finger. On the map of a link with z=17 a tile is 256 dp wide, and a throw is no measure
    over(51.5081, -0.1281, 17)
    pin_dropped()
    PIXEL = 40_075_017 * math.cos(math.radians(51.508)) / 2 ** 17 / (256 * 2.625)
    LONG = r"[\d.,]+\s?(?:mi|yd|ft)"
    def length():
        text = [n.get("text") for n in shown(nodes(), LONG, text_only=True)]
        return length_of(text[0]) if text else None
    def pull(x, y):
        """The map goes with a finger by that many pixels. False if it went on by itself then."""
        since = now()
        finger.move((540 - x // 2, 1150 - y // 2, 540 + x // 2, 1150 + y // 2), ms=1200, hold=500)
        time.sleep(3)
        return not engine_said("glides on from", since)
    def close_to(value, wanted):
        return value is not None and abs(value - wanted) <= wanted * 0.1 + 1
    begun = tap_for("Measure distance", "Move the map to see how far it is", 20, text_only=True)
    time.sleep(2)
    shot("pin-measure")
    found = dump("pin-measure")
    check("it can be measured from there, with nothing else on the map", begun and close_to(length(), 0) and shown(found, "Add point", text_only=True)
          and not shown(found, "Restaurants", text_only=True) and shown(found, "Scale: .*"), length())
    calm = pull(0, -400)
    south = length()
    shot("pin-measure-way")
    dump("pin-measure-way")
    # A dark line with a light edge from the middle up to where it began
    line = screen().count((0x22, 0x27, 0x2E), (530, 830, 550, 1130), near=24)
    check("how far it is goes with the map", close_to(south, 400 * PIXEL) or not calm, f"{south} m for {400 * PIXEL:.0f} m")
    check("a line leads from where it began to the ring in the middle", line > 300, line)
    tap("Add point", 2, text_only=True)
    calm = pull(-400, 0) and calm
    both = length()
    last = [n.get("text") for n in shown(nodes(), LONG + " from the last point", text_only=True)]
    shot("pin-measure-more")
    dump("pin-measure-more")
    check("a point there, and it goes on from that", (close_to(both, 800 * PIXEL) and last and close_to(length_of(last[0].split(" from")[0]), 400 * PIXEL)) or not calm,
          (both, last, f"{800 * PIXEL:.0f} m"))
    try:
        sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
        time.sleep(8)
        turned = length()
        shot("pin-measure-turned")
    finally:
        sh("settings put system user_rotation 0")
        time.sleep(6)
    check("it stays while the phone is turned, and back", close_to(turned, both or 0) and close_to(length(), both or 0), (turned, length()))
    tap("Take the last point away", 2)
    straight = length()
    check("the last point can be taken away", close_to(straight, 400 * 2 ** 0.5 * PIXEL) or not calm, f"{straight} m for {400 * 2 ** 0.5 * PIXEL:.0f} m")
    tap("Clear", 2)
    empty = wait_for("Move the map until the ring is where it begins", 10, text_only=True) and find("Start here", text_only=True)
    back()
    left = wait_for("Dropped pin", 20, text_only=True) and until(comes_back, 10)
    shot("pin-measure-back")
    found = dump("pin-measure-back")
    check("all of it goes at once as well, and Back leads to the pin again as it was", empty and left and not shown(found, "Start here", text_only=True),
          (bool(empty), top_of(found, "Dropped pin", text_only=True), stands))

    parked = tap_for("Save parking", "Parked car", 30, text_only=True)
    time.sleep(2)
    shot("pin-parked")
    check("the car can be kept there", parked and find(r"Since \d+:\d\d.*", text_only=True))
    tap_for("Clear", "Parking spot cleared", 15, text_only=True)

    # Where the phone has no map: the Louvre's court
    def far():
        over(48.8611, 2.3364, 17)
        since = now()
        finger.move((400, 900, 400, 900), ms=100, hold=2000)
        wait_for("Dropped pin", 30, text_only=True)
        asked = until(lambda: logged("Place: (an|no) address of a pin from online", since), 20)
        time.sleep(2)
        return asked[-1][1] if asked else None, nodes()
    said, found = far()
    shot("pin-far")
    dump("pin-far")
    where = shown(found, ".*Paris.*", text_only=True)
    code, at, is_one = spot_said(found)
    check("where the phone has no map its address comes from online", said == "an" and where and is_one and len(code) == 11, (said, [n.get("text") for n in where][:2], code))
    off = set_online(False)
    said, found = far()
    shot("pin-far-off")
    dump("pin-far-off")
    code, at, is_one = spot_said(found)
    check("and nobody is asked with the search online switched off", off and said is None and is_one and not shown(found, ".*Paris.*", text_only=True), (said, code))
    set_online(True)
    at_map()
    tap("My location", 4)

@step("zoom", 165, "zoomed-in zoomed-out double-tap")
def _():
    at_map()
    wait_map()
    start = scale()
    # Three goes each: a busy emulator hands the screen the whole way of two fingers in one bunch now and then,
    # which the app gets as a single move with nothing to zoom by (both goes of run 51757871864, where the
    # swipes of the step before came in bunches as well)
    for _ in range(3):
        finger.move((540, 1100, 540, 800), (540, 1300, 540, 1600), ms=500, hold=150)
        time.sleep(3)
        drawn = wait_map()
        close = scale()
        if not (start and close) or close < start:
            break
        say("two fingers apart in a bunch, once more")
    shot("zoomed-in")
    check("two fingers apart zoom in", start and close and close <= start / 2, f"{start} to {close} m")
    check("map drawn close up", drawn)
    for _ in range(3):
        finger.move((540, 800, 540, 1150), (540, 1600, 540, 1250), ms=500, hold=150)
        time.sleep(3)
        drawn = wait_map()
        far = scale()
        if not (close and far) or far > close:
            break
        say("two fingers together in a bunch, once more")
    shot("zoomed-out")
    check("two fingers together zoom out", close and far and far >= close * 2, f"{close} to {far} m")
    check("map drawn from further off", drawn)
    # From a whole zoom level: the scale bar tells round distances, and between two of them (500 and 200
    # yards) there is more than the one level of a double tap. Where two fingers leave the map is up to the
    # emulator, and a double tap from there left the scale bar as it was in one run of four
    close_up()
    far = scale()
    # Above the location's dot, which a tap opens. A busy emulator can tear the two taps apart (run 52219095228)
    for _ in range(3):
        finger.double_tap(540, 900)
        time.sleep(3)
        wait_map()
        tapped = scale()
        if not (far and tapped) or tapped < far:
            break
        say("a double tap in pieces, once more")
    shot("double-tap")
    check("a double tap zooms in", far and tapped and tapped <= far / 1.5, f"{far} to {tapped} m")

@step("tilt", 380, "tilted tilted-pin tilted-level with-phone", extra=True)
def _():
    """Two fingers side by side lean the new engine's map back when they go up, and set it level when they go
    down, as does a tap on the compass, which shows while the map leans. A long press on the map that leans
    drops its pin under the finger: OsmAnd's own picture of the map is flat, and the place has to be asked of
    the engine. From the zoom the location's button gives: what a long press finds under the finger depends
    on how much the map shows."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    close_up()
    since = now()
    finger.move((400, 1800, 400, 1250), (700, 1800, 700, 1250), ms=700, hold=150)
    leant = until(lambda: engine_said(r"leant by hand to (\d+) degrees", since), 20)
    wait_map(located=True)
    shot("tilted")
    check("two fingers lean the map back", leant and int(leant[-1][1]) >= 20, leant and leant[-1][0])
    # Up and to the right of the middle, where a map that leans is furthest from a flat one
    finger.move((800, 750, 800, 750), ms=100, hold=2000)
    opened = wait_for(SHEET, 30, text_only=True)
    # Not where the compass is, which shows while the map leans and has red in it
    beside = (300, 330, 925, 1800)
    pin = until(lambda: near(screen().middle_of(PIN_RED, beside), (800, 690), 80), 40)
    shot("tilted-pin")
    check("a long press on the leaning map opens the sheet of that spot", opened)
    # Where the finger was on the name of a place, the pin is on that place, which can be some way off
    place = engine_said("tap on a place of the map", since)
    check("its pin is where the finger was", pin or place,
          f"{screen().middle_of(PIN_RED, beside)}{', on a place of the map' if place else ''}")
    # The engine draws the pin upright on a map that leans, and its head is far from its foot in OsmAnd's flat
    # picture of that map. A tap on the head is still a tap on the pin, which changes nothing. Taken for a tap
    # on the map beside the pin, the sheet would close or show what lies there
    def says():
        return sorted({n.get("text") for n in nodes() if n.get("text")})
    head, before, since = screen().middle_of(PIN_RED, beside), says(), now()
    if head:
        sh(f"input tap {head[0]} {head[1]}")
        time.sleep(4)
    after, told = says(), engine_said("a touch at .* the foot of a pin at [-0-9, ]*", since)
    check("a tap on the head of its pin is a tap on the pin", head and before and after == before,
          f"{head}; gone {sorted(set(before) - set(after))}, new {sorted(set(after) - set(before))}; "
          f"{told[-1][0] if told else 'no word of the touch'}")
    if shown(nodes(), SHEET, text_only=True):
        back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    # A slow runner can hand over a finger's way in one go, and the map leans by a part of it only
    for _ in range(3):
        since = now()
        finger.move((400, 1100, 400, 1900), (700, 1100, 700, 1900), ms=700, hold=150)
        level = until(lambda: engine_said(r"leant by hand to (\d+) degrees", since), 20)
        if level and int(level[-1][1]) == 0:
            break
    check("and set it level again", level and int(level[-1][1]) == 0, level and level[-1][0])
    wait_map(located=True)
    # As the level map looks now: the sheet of a place may have moved the map
    level_map = screen()
    # Leant once more: the compass is there now, and a tap on it sets the map level
    finger.move((400, 1800, 400, 1250), (700, 1800, 700, 1250), ms=700, hold=150)
    time.sleep(2)
    leaning = screen()
    since = now()
    compass = tap(COMPASS, 2)
    said = until(lambda: engine_said("set level by the compass", since), 15)
    came = until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 15)
    wait_map(located=True)
    shot("tilted-level")
    # Two fingers take the map along a few pixels before they lean it: the level map is near what it was
    # before, and far from the leaning one
    seen = screen()
    way, off = seen.change(level_map), seen.change(leaning)
    check("a tap on the compass sets it level", compass and said and came and int(came[-1][1]) == 0
          and way < off, f"{came and came[-1][0]}; {way:.3f} from the level map, {off:.3f} from the leaning one")
    # The location button, as in Google Maps: on a map that is at the location already, a tap turns the map
    # with the phone and leans it back, and one more sets it north up and level again
    close_up()
    since = now()
    tap("My location", 4)
    turns = until(lambda: logged("Map screen: the map turns with the phone(?! no longer)", since), 15)
    leans = until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 20)
    wait_map(located=True)
    shot("with-phone")
    check("a tap on the location button of a map at the location turns it with the phone",
          turns and leans and int(leans[-1][1]) >= 40, leans and leans[-1][0])
    since = now()
    tap("My location", 4)
    north = until(lambda: logged("Map screen: the map turns with the phone no longer, and is north up again", since), 15)
    level = until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 20)
    check("one more tap sets it north up and level", north and level and int(level[-1][1]) == 0,
          level and level[-1][0])
    # A finger that takes the map away ends it and leaves the map as it is: the compass sets that right
    since = now()
    tap("My location", 4)
    until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 20)
    since = now()
    finger.move((540, 1500, 540, 1250), ms=400, hold=150)
    stays = until(lambda: logged("Map screen: the map turns with the phone no longer, and stays as it is", since), 15)
    time.sleep(2)
    compass = tap(COMPASS, 2)
    level = until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 20)
    check("a drag ends the turning with the phone and leaves the map as it is", stays and compass and level
          and int(level[-1][1]) == 0, f"{stays and stays[-1][0]}; {level and level[-1][0]}")
    # How near the map is then: the first tap brings it near only from afar, the second nearer, the third back a little
    zooms = []
    for zoom in (8, 14):
        over(51.4700, -0.0600, zoom)
        since = now()
        tap("My location", 4)
        said = until(lambda: logged(r"Map screen: at the location, zoom ([\d.]+)", since), 15)
        zooms.append(float(said[-1][1]) if said else None)
    check("the location button brings the map near from afar, and leaves it as near as it is from near by", zooms[0] == 15 and zooms[1] == 14, zooms)
    here = until(lambda: (lambda at: at and near(at, (540, 1184), 60) and at)(dot()), 15)
    zooms = []
    for _ in range(2):
        since = now()
        tap("My location", 4)
        said = until(lambda: logged(r"Map screen: at the location, zoom ([\d.]+)", since), 15)
        zooms.append(float(said[-1][1]) if said else None)
    time.sleep(2)
    after = dot()
    check("a tap more brings it nearer, and one more back a little, with the location in the middle", here and zooms == [17, 16]
          and after and near(after, here, 40), (zooms, here, after))

@step("gestures", 480, "one-finger turned turned-north zoomed-and-turned", extra=True)
def _():
    """What else fingers do in Google Maps, on the new engine's map: a tap and a drag with one finger zoom in
    (down) and out (up), by a level for each 75 dp of the way (197 px here), a tap with two fingers zooms out
    by a level, and two fingers that go round each other turn the map. The compass shows then, and a tap on
    it sets north up again."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    # A map that an earlier step left turned or leaning
    if shown(nodes(), COMPASS):
        tap(COMPASS, 3)
    said = r"one finger zoomed by ([+-][\d.]+) levels"
    def one_finger(y1, y2):
        """A tap and a drag from y1 to y2, and what the engine tells of it. Once more if a busy emulator took
        them for two things, and the map went along with the finger."""
        for _ in range(2):
            close_up()
            before = scale()
            since = now()
            finger.tap_drag(540, y1, 540, y2)
            zoomed = until(lambda: engine_said(said, since), 8)
            if zoomed:
                break
        time.sleep(2)
        wait_map(located=True)
        return before, scale(), zoomed and float(zoomed[-1][1]), zoomed and zoomed[-1][0]
    start, close, levels, told = one_finger(1000, 1500)
    shot("one-finger")
    # This close the one-way streets round the square carry their arrows, as in Google Maps
    check("one-way streets carry their arrows close up",
          until(lambda: engine_said("draws the arrows of one-way streets", started), 10))
    check("a tap and a drag down with one finger zoom in, a level for each 75 dp", levels and 2.0 <= levels <= 3.1
          and start and close and close < start, f"{told}; {start} to {close} m")
    start, far, levels, told = one_finger(1500, 1000)
    check("and a drag up zooms out as far", levels and -3.1 <= levels <= -2.0 and start and far and far > start,
          f"{told}; {start} to {far} m")
    close_up()
    far = further = scale()
    # A tap of two fingers that the emulator stretches or tears apart is none: three goes
    for _ in range(3):
        finger.tap_together((390, 1100), (690, 1100))
        time.sleep(3)
        wait_map(located=True)
        further = scale()
        if further != far:
            break
    check("a tap with two fingers zooms out by a level", far and further and 1.6 <= further / far <= 2.5,
          f"{far} to {further} m")
    north = screen()
    bare = not shown(nodes(), COMPASS)
    since = now()
    finger.turn(540, 1100, 300, 60)
    time.sleep(2)
    wait_map(located=True)
    turned = screen()
    shot("turned")
    compass = until(lambda: shown(nodes(), COMPASS), 10)
    off = turned.change(north)
    check("two fingers that go round each other turn the map", off > 0.1, f"{off:.3f} of the map changed")
    # By how much, as the engine tells at the end of a move by hand
    def turned_by(since):
        said = until(lambda: engine_said(r"moved by hand.*the map is turned by (-?[\d.]+)", since), 10)
        return float(said[-1][1]) if said else None
    clockwise = turned_by(since)
    # Slowly as well: 25 degrees a second, where the engine's own least speed of a turn was 40
    slow_since = now()
    finger.turn(540, 1100, 300, 30, ms=1200)
    time.sleep(2)
    slowly = turned_by(slow_since)
    check("two fingers that go round each other slowly turn it too",
          bool(clockwise and slowly and abs(slowly - clockwise) >= 12), f"{clockwise} degrees, then {slowly}")
    check("and the compass shows, which it does not while north is up", bare and compass)
    tap(COMPASS, 2)
    gone = wait_gone(COMPASS, 20)
    wait_map(located=True)
    shot("turned-north")
    seen = screen()
    way, off = seen.change(north), seen.change(turned)
    back_north = engine_said(r"moved by OsmAnd, (\w+), (\d+) frames in (\d+) ms", since)
    check("a tap on the compass sets north up again", gone and way < off,
          f"{way:.3f} from the map before, {off:.3f} from the turned one; {back_north and back_north[-1][0]}")
    # The other way round: OsmAnd's picture of the map holds that angle as 300 and not -60, and the engine undid
    # every second step of such a turn. A turn that the emulator gives in one bunch shows nothing: three goes
    other = None
    for _ in range(3):
        since = now()
        finger.turn(540, 1100, 300, -60)
        time.sleep(2)
        wait_map(located=True)
        other = turned_by(since)
        if until(lambda: shown(nodes(), COMPASS), 10):
            tap(COMPASS, 2)
            wait_gone(COMPASS, 20)
            wait_map(located=True)
        if clockwise and other and other * clockwise < 0 and abs(other) >= 0.8 * abs(clockwise):
            break
    check("and turn it as far the other way round", bool(clockwise and other and other * clockwise < 0
          and abs(other) >= 0.8 * abs(clockwise)), f"{clockwise} degrees one way, {other} the other")
    # A real finger does not lift on the pixel it came down on. One that slides by less than Android allows a
    # tap (8 dp, 21 px here) has tapped: the map is not dragged, where the engine's own measure was half that
    close_up()
    since = now()
    finger.move((540, 900, 540, 915), ms=60)
    time.sleep(4)
    dragged = engine_said("moved by hand.*", since)
    check("a tap that slides a little does not drag the map", not dragged, dragged and dragged[-1][0])
    found = nodes()
    # The sheet of a place that the tap has opened
    if found and shown(found, SHEET, text_only=True):
        back()
        time.sleep(3)
    # And a second tap that slides by 12 px (under 5 dp) is still a double tap: three goes, as for all taps in
    # a row on this emulator
    close_up()
    far = closer = scale()
    for _ in range(3):
        finger.double_tap(540, 900, slide=12)
        time.sleep(3)
        wait_map(located=True)
        closer = scale()
        if closer != far:
            break
    check("a double tap whose second tap slides a little zooms in all the same",
          far and closer and closer <= far / 1.5, f"{far} to {closer} m")
    # Two fingers that go apart slowly, 57 dp a second here: the engine's own measure was some 300 dp a second
    # in one frame at least, and a slower pinch zoomed nothing. From 200 to 800 px apart, less the 12 dp (32 px)
    # after which a pinch begins: 1.8 levels. Three goes, as a bunch of moves is no slow pinch
    pinched = r"two fingers zoomed by ([+-][\d.]+) levels"
    slow = None
    for _ in range(3):
        close_up()
        since = now()
        finger.move((540, 1100, 540, 800), (540, 1300, 540, 1600), ms=4000, hold=150)
        slow = until(lambda: engine_said(pinched, since), 10)
        if slow and float(slow[-1][1]) >= 1.2:
            break
    check("two fingers that go apart slowly zoom the map", bool(slow) and 1.2 <= float(slow[-1][1]) <= 2.2,
          slow and slow[-1][0])
    # And two fingers that go apart and then round each other as they go on: the map is zoomed and turned in
    # one go, as in Google Maps. The engine let a pinch that had begun keep the turn out until the fingers
    # lifted. The pinch begins first here (the fingers only spread for the first third of their way), and the
    # turn joins it once the fingers have gone 15 degrees round: 45 of their 60 degrees turn the map
    def apart_and_round(start):
        def at(share):
            apart = 150 + 250 * share
            angle = math.radians(start + 60 * max(0.0, share - 0.3) / 0.7)
            return 540 + apart * math.cos(angle), 1100 + apart * math.sin(angle)
        return at
    both = turned = None
    for _ in range(3):
        close_up()
        if shown(nodes(), COMPASS):
            tap(COMPASS, 2)
            wait_gone(COMPASS, 20)
        since = now()
        finger.move(apart_and_round(180), apart_and_round(0), ms=1200, hold=150)
        both = until(lambda: engine_said(pinched, since), 10)
        turned = turned_by(since)
        if both and turned and float(both[-1][1]) >= 0.8 and abs(turned) >= 25:
            break
    wait_map(located=True)
    shot("zoomed-and-turned")
    check("two fingers zoom and turn the map in one go", bool(both and turned) and float(both[-1][1]) >= 0.8
          and 25 <= abs(turned) <= 60, f"{both and both[-1][0]}; turned by {turned} degrees")
    if until(lambda: shown(nodes(), COMPASS), 5):
        tap(COMPASS, 2)
        wait_gone(COMPASS, 20)

@step("poi", 70, "poi", extra=True)
def _():
    """A tap on a place that the new engine's map shows opens that place. OsmAnd finds what is under a tap in
    what its own renderer drew, which is nothing here: the engine tells what its map shows there, and
    OsmAnd's maps, or the tiles alone, tell of the place (EnginePlacesLayer)."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    close_up()
    # A sign of a place, clear of the buttons: the first kind that the map shows here
    seen = screen()
    sign = None
    for colour in SIGNS:
        sign = seen.dot_of((colour,), (40, 620, 900, 1700), radius=24)
        if sign:
            break
    since = now()
    if sign:
        sh(f"input tap {sign[0]} {sign[1]}")
    opened = sign and wait_for(SHEET, 30, text_only=True)
    said = until(lambda: engine_said(r"tap on a place of the map, known (to OsmAnd|from the map alone)", since), 15)
    time.sleep(3)
    shot("poi")
    found = dump("poi")
    check("the map shows the sign of a place", sign, sign)
    check("a tap on it opens that place", opened and said, said and said[-1][0])
    # A spot that is no place has no name: its sheet says so
    check("the sheet has the place's name", opened and not shown(found, "No address determined"))
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)

# Three of the places of London that all the world knows: a sight that the map's tiles have after the clinics around it, a museum, and one that
# is a relation of OpenStreetMap's
KNOWN_PLACES = (("Tower of London", "tower", 51.50817, -0.07578, 14), ("British Museum", "museum", 51.51937, -0.12697, 14),
                ("Buckingham Palace", "palace", 51.50033, -0.14243, 14))
SIGHT = SIGNS[0]

def on_map(latitude, longitude, middle_, zoom):
    """Where on the screen a spot is while the map has another in its middle: the zoom as a link has it."""
    world = 256 * 2.625 * 2 ** zoom
    def flat(lat, lon):
        return (lon + 180) / 360 * world, (1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * world
    (x, y), (mx, my) = flat(latitude, longitude), flat(*middle_)
    return round(540 + x - mx), round(1184 + y - my)

@step("known places", 480, "known-wide known-town known-near known-close known-tower known-museum known-palace known-dark", extra=True)
def _():
    """The best-known places of the maps on the phone come first on the map, as in Google Maps: the search has read how
    well known they are (KnownSigns), and the next start has them from a file with its first picture."""
    # A start before this one has read them, or an earlier one has, and this one has them from its file
    until(lambda: logged(r"Known places: ([4-9]\d{3}|\d{5}) (with map|from the last time)", started), 90)
    time.sleep(5)
    # How many of them have found room is told only to who asks for it
    sh("setprop log.tag.net.osmand VERBOSE")
    fresh()
    said = until(lambda: engine_said(r"(\d+) of the best-known places come first on the map(, up to zoom \d+)?", started), 40)
    check("the best-known places are on the map from the start, and once each", said and int(said[0][1]) >= 400 and not said[0][2],
          said and said[0][0])
    wait_map()
    shown_ = until(lambda: engine_said(r"(\d+) of the best-known places are on the screen", started), 20)
    sh("setprop log.tag.net.osmand ''")
    check("some of them are on the screen", shown_ and int(shown_[-1][1]) >= 3, shown_ and shown_[-1][0])
    kept = until(lambda: logged(r"Known places: (\d+) from the last time, in (\d+) ms", started), 20)
    check("the search has them from the start as well", kept and int(kept[0][1]) >= 4000, kept and kept[0][0])

    for name, zoom in (("wide", 13), ("town", 14), ("near", 15), ("close", 17)):
        over(51.5101, -0.1246, zoom)
        shot("known-" + name)
    for name, short, latitude, longitude, zoom in KNOWN_PLACES:
        # Beside the middle, where the link has had its pin
        middle_ = latitude + 0.004, longitude - 0.006
        over(*middle_, zoom)
        x, y = on_map(latitude, longitude, middle_, zoom)
        wait_map(seconds=40)
        # Its disc is over the place
        sign = until(lambda: screen().dot_of((SIGHT,), (x - 60, y - 110, x + 60, y + 60), radius=24), 25)
        since = now()
        if sign:
            sh(f"input tap {sign[0]} {sign[1]}")
        opened = sign and wait_for(name, 25, text_only=True)
        told = engine_said(r"tap on a place of the map, known (to OsmAnd|from the map alone)", since)
        shot("known-" + short)
        if not opened:
            dump("known-" + short)
        check(f"{name} has a sign, and a tap on it opens it", opened and told, (x, y, sign, told and told[-1][1]))
        back()
        until(lambda: shown(nodes(), SEARCH_BAR), 15)
    sh("cmd uimode night yes")
    over(51.5101, -0.1246, 15)
    shot("known-dark")
    sh("cmd uimode night no")
    # What reading them leaves in the app's memory
    say(sh(f"dumpsys meminfo {PKG} | grep -E 'Java Heap|Native Heap|TOTAL PSS'"))

@step("areas", 430, "areas areas-saved areas-offline areas-missing", extra=True)
def _():
    """A part of the new engine's map is saved from the menu, and shows down to its houses with no connection
    where the map had never been close up. The part lies some miles south of the location, and the map goes
    there from far off: at that zoom it asks for tiles that hold no houses yet, so those it shows later,
    without a connection, can only be the saved ones. Past the saved part the map has nothing to show
    close up, and says why."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    far = None
    for _ in range(3):
        close_up()
        # Two zoom levels further off, half a mile on the scale, a level for each time two fingers halve their
        # way apart. Then some four miles south: past all the tiles with houses in them that the map has shown
        far = scale()
        for _ in range(5):
            if far and far >= 800:
                break
            finger.move((540, 870, 540, 1020), (540, 1470, 540, 1320), ms=500, hold=150)
            time.sleep(3)
            far = scale()
        swiped = now()
        for _ in range(2):
            finger.move((540, 1650, 540, 750), ms=700, hold=150)
            time.sleep(2)
        glided = engine_said(r"glides on from \d+ px a second, for (\d+) px", swiped)
        if not glided:
            break
        # A busy emulator gives the screen a finger's whole way in one bunch with its lifting. That is a fling:
        # the map glided on twice as far as a fling can take it, and the area that was saved lay in the sea
        # (run 51749858995)
        say(f"a swipe in a bunch, the map glided on for {glided[-1][1]} px: once more from the location")
    wait_map(located=True)
    since = now()
    tap_for("Menu", "All tools")
    opened = tap_for("Save map area", "Save the area on the screen")
    shot("areas")
    check("the menu opens the saved areas", opened)
    tap("Save the area on the screen", 2)
    saved = until(lambda: engine_said(
        r"saved an area( in part)?, (\d+) tiles and (\d+) files of letters, ([\d.]+) MB", since), 300)
    said = wait_for(r"Area saved\.", 20)
    # The list is asked of the engine's store once the area is there
    listed = until(lambda: find(r".* · [\d.,]+\s?(B|kB|MB|GB)"), 15)
    shot("areas-saved")
    dump("areas-saved")
    check("the area on the screen is saved", saved and not saved[-1][1] and int(saved[-1][2]) > 10 and said,
          f"{saved and saved[-1][0]}; the scale at {far} m")
    # Nine scripts of each of the map's three fonts, but where they are made from the phone's own font these are on the phone already
    own_ = int(sh(f"find /data/data/{PKG}/no_backup/map-letters -type f 2>/dev/null | wc -l").strip() or 0)
    check("with the letters of its names", saved and (int(saved[-1][3]) >= 27 or own_ >= 27 and int(saved[-1][3]) == 0), (saved and saved[-1][3], own_))
    check("and is in the list", listed)
    back()
    at_map()
    # The app is left in the ordinary way, so that it keeps where its map is, and starts with no connection
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)
    sh("svc wifi disable; svc data disable")
    time.sleep(5)
    try:
        offline = "1 received" not in sh("ping -c 1 -W 3 1.1.1.1 2>&1")
        fresh()
        wait_map(located=True)
        # Close up on the middle of the saved part, to where the houses show at their full colour
        close = scale()
        for _ in range(10):
            if close and close <= 50:
                break
            # Beside the location's dot: a busy emulator takes a double tap for two taps now and then (three
            # of six in run 51733706960), and a tap on the dot opens its sheet
            finger.double_tap(540, 900)
            time.sleep(2)
            # The emulator draws the closer map for seconds, and takes fingers badly meanwhile
            wait_map(seconds=30, located=True)
            found = nodes()
            # The sheet of a place that a stray tap opened. Only where the screen can be read and shows one:
            # Back on the bare map would leave the app
            if found and shown(found, SHEET, text_only=True):
                back()
                time.sleep(3)
            close = scale()
        drawn = wait_map(seconds=60, located=True)
        houses = screen().count(HOUSE, MAP, near=3)
        shot("areas-offline")
        check("the phone has no connection", offline)
        check("the saved area shows its houses without a connection", drawn and close and close <= 50
              and houses > 40000, f"{houses} at {close} m")
        # Up to two levels further off, and then well past the saved part and the tiles at its edge, some three
        # miles: this close the map has never been there, and no connection brings its tiles. A busy emulator
        # does not take in every move of two fingers, so the scale says how far a swipe goes: about six times
        # what it shows
        since = now()
        for _ in range(2):
            finger.move((540, 870, 540, 1020), (540, 1470, 540, 1320), ms=500, hold=150)
            time.sleep(3)
        wide = scale() or close or 45
        swipes = min(24, max(6, round(1000 / wide)))
        for _ in range(swipes):
            finger.move((1000, 1500, 80, 1500), ms=500, hold=150)
            time.sleep(1.5)
        say(f"the scale at {wide} m, {swipes} swipes")
        told = wait_for("No connection.*", 25, text_only=True)
        shot("areas-missing")
        said = engine_said("a part of the map is missing, and the phone has no connection", since)
        check("the map says that a part of it is missing without a connection", told and said)
        # The words have 16 dp of their dark strip around them, and the button for the layers is beside it
        found = nodes()
        words, layers = shown(found, "No connection.*", True), shown(found, "Map layers")
        check("and leaves the button for the layers free", words and layers
              and bounds(words[0])[2] + 42 <= bounds(layers[0])[0],
              f"{words and bounds(words[0])} beside {layers and bounds(layers[0])}")
    finally:
        sh("svc wifi enable; svc data enable")
        time.sleep(8)
    # With the connection the tiles come, and the map says no more of it
    check("and no longer once the connection is back", wait_gone("No connection.*", 60))
    # The steps that follow find the map close up on the location, and so does a start of the app: it shows
    # the map as it was when the app was last left, which was over the saved part
    close_up()
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)
    launch(4)
    wait_for(SEARCH_BAR, 30)

@step("retry", 170, "retry-shut retry-through", extra=True)
def _():
    """What the new engine fetches is asked for again when the connection fails under it. MapLibre gives a tile
    up at its first failure, and the tile's place on the map stays blank until the map has moved away and come
    back; on a phone requests fail now and then. Here the way to the tiles is shut for a while, with the phone
    still on its network, and the map opens on a part that it has never shown: that has no houses, the map says
    why, and the houses come by themselves once the way is open again, with no move of the map."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    def houses():
        seen = screen()
        return sum(seen.count(colour, MAP, near=3) for colour in (HOUSE, BUSY_HOUSE))
    shut = "-p tcp --dport 443 -j REJECT --reject-with tcp-reset"
    since = now()
    sh(f"iptables -I OUTPUT {shut}; ip6tables -I OUTPUT {shut}")
    try:
        closed = "REJECT" in sh("iptables -S OUTPUT")
        # Greenwich Market, miles east of all that the steps before have shown close up
        follow("geo:51.4816,-0.0090?z=19")
        again = until(lambda: engine_said(r"a request failed \(\w+\), and is made again", since), 40)
        said = until(lambda: engine_said("a part of the map is missing, and the phone has no connection",
                                         since), 30)
        time.sleep(5)
        blank = houses()
        shot("retry-shut")
    finally:
        sh(f"iptables -D OUTPUT {shut}; ip6tables -D OUTPUT {shut}")
    through = until(lambda: engine_said(r"a request went through at go (\d+), after (\d+) ms", since), 60)
    drawn = wait_map(seconds=60, located=True)
    there = houses()
    shot("retry-through")
    check("the way to the tiles is shut, with the phone on its network", closed)
    check("a request that fails is made again", again, again and again[-1][0])
    check("the map says that a part of it is missing meanwhile", said)
    check("which has no houses", blank < 3000, blank)
    # With more than one request waiting, the first that goes through takes the others with it
    early = engine_said("the connection works again, a request that waited is made at once", since)
    check("and gets them by itself once requests go through", through and drawn and there > 20000,
          f"{there} of the houses' colours; {through and through[-1][0]}"
          f"{'; the others followed at once' if early else ''}")
    # As after the step before: the steps that follow find the map close up on the location, and so does a
    # start of the app
    at_map()
    close_up()
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)
    launch(4)
    wait_for(SEARCH_BAR, 30)

@step("search", 240, "search-empty search-typo search-pins search-pins-later search-moved "
      "search-area-busy search-area search-again search-cleared")
def _():
    # From the start: a sheet that a swipe opened would stay over the results
    fresh()
    opened = tap_for(SEARCH_BAR, SEARCH_PAGE)
    shot("search-empty")
    found = dump("search-empty")
    check("search page", opened)
    check("places looked at before", shown(found, "Recent"))
    typed = type_text("starbuks")
    until(lambda: rows(nodes(), "starbucks.*") >= 3, 60)
    shot("search-typo")
    found = dump("search-typo")
    check("a misspelt name finds the places", typed and rows(found, "starbucks.*") >= 3, rows(found, "starbucks.*"))
    # The search key puts the places found on the map and closes the page
    since = now()
    enter()
    until(closed, 90)
    count = pins_drawn(since)
    shot("search-pins")
    dump("search-pins")
    check("pins with names on the map", count and count[0] >= 3 and red() >= PINS, count)
    # The quiet map (bike parking and stations only) once the emulator has drawn it
    wait_map(ABOVE_LIST)
    shot("search-pins-later")
    check("pins still there with the map's labels", red() >= PINS, red())
    start, before = dot(), screen()
    # Not so far that the dot is at the edge of the screen after it. And the finger rests well before it lifts:
    # a busy emulator hears of its last moves late, takes the finger for one that left at speed, and the map
    # glides on with the dot
    finger.move((800, 480, 400, 780), ms=400, hold=500)
    time.sleep(3)
    shot("search-moved")
    found = dump("search-moved")
    # The dot can lie under the name of a pin, which goes with the map as well
    way = moved(start, dot()) or pins_moved(before, screen())
    check("the map moves with the finger under the pins", near(way, (-400, 300), 60), way)
    check("the list of the places makes room for a map that is moved", (top_of(found, PLACES) or 0) > 1900)
    check("offer to search this area", shown(found, "Search this area"))
    since = now()
    tap("Search this area", 0.5)
    shot("search-area-busy")
    wait_gone("Searching.*", 90)
    count = pins_drawn(since)
    wait_map(seconds=40)
    shot("search-area")
    check("pins of this area", count and count[0] + count[1] >= 3 and red() >= PINS, count)
    # Back to the list, back to the map, then the pins cleared
    tap_for("Back", "See all on the map")
    shot("search-again")
    found = dump("search-again")
    check("back to the list of results as it was", rows(found, "starbucks.*") >= 4, rows(found, "starbucks.*"))
    back(3)
    check("back to the pins", closed() and red() >= PINS)
    tap_for("Clear", SEARCH_BAR)
    time.sleep(2)
    cleared = until(lambda: red() < 1000, 10)
    shot("search-cleared")
    check("pins cleared", cleared, red())

@step("address", 135, "address-results address-place address-recent")
def _():
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    type_text("10 downing street")
    # The field says it once
    until(lambda: rows(nodes(), "10 downing street") >= 2, 60)
    shot("address-results")
    found = dump("address-results")
    check("the address is found", rows(found, "10 downing street") >= 2)
    enter()
    opened = wait_for(SHEET, 90, text_only=True)
    wait_map(ABOVE_SHEET)
    shot("address-place")
    found = dump("address-place")
    check("its place opens at once", opened and shown(found, "10 downing street", text_only=True))
    check("a red pin on it", screen().count(PIN_RED, (0, 330, 1080, 1800)) >= 1500)
    # OsmAnd keeps a house by its number alone, "10"
    tap_for("Clear", SEARCH_BAR)
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    time.sleep(1)
    shot("address-recent")
    before = recents(dump("address-recent"))
    check("the last searches have it by its street and number", before and before[0].lower().startswith("10 downing street"), before[:3])
    # With nothing in the field
    if before:
        tap(re.escape(before[0]), 1, text_only=True)
    check("and it opens from there", before and wait_for(SHEET, 60, text_only=True))
    tap_for("Clear", SEARCH_BAR)

def under(found, name):
    """The second line of a card with that name: what it says, and where it is."""
    for n in shown(found, name, text_only=True):
        left, _, _, foot = bounds(n)
        for m in found:
            if m is not n and m.get("text") and abs(bounds(m)[0] - left) <= 6 and -6 <= bounds(m)[1] - foot <= 30:
                return m.get("text"), bounds(m)
    return None, None

def home_card():
    """The search page with a home, 10 Downing Street, which is a drive of a few minutes from where the test stands. What it says there."""
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    found = nodes()
    # Home stays set when the step is done again
    if rows(found, "Set location") == 2:
        # The page then asks for the address: a hint in the field, which the dump leaves out
        for _ in range(3):
            # A tap can get lost, and the address would then be searched for, not made home
            if not tap("Home", 1, tries=1, text_only=True) or wait_gone("Set location", 15):
                break
        shot("home-choose")
        type_text("10 downing street")
        # The field says it once, then the house
        houses = until(lambda: [found[1] for found in [shown(nodes(), "10 downing street")] if len(found) > 1], 60)
        if houses:
            sh("input tap {} {}".format(*middle(houses[0])))
        wait_for("Set location", 30)
    return nodes()

@step("home", 240, "home-card home-way home home-sign home-chip")
def _():
    at_map()
    found = home_card()
    check("home and work on the search page", all(shown(found, p, text_only=True) for p in ("Home", "Work")))
    check("the place chosen is home", rows(found, "Set location") == 1)
    # The drive is from where the phone is, which the app knows for two minutes after the last fix
    locate(True)
    told = until(lambda: [t for t in [under(nodes(), "Home")[0]] if re.fullmatch(TIME, t or "")], 60)
    shot("home-card")
    dump("home-card")
    check("its card says how long the drive there takes", told, told)
    led = tap_for("Home", ROUTE, 60, text_only=True)
    time.sleep(2)
    shot("home-way")
    found = dump("home-way")
    number, _ = big_time(found)
    check("a tap on it leads straight to the directions, by car, which say the same", led and shown(found, "Drive", text_only=True)
          and told and number and abs(number - lasts(told[0])) <= 1, (told, number))
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    card = wait_for("Home", 20, text_only=True) and find("Home", text_only=True)
    if card:
        sh(f"input swipe {card[0]} {card[1]} {card[0]} {card[1]} 900")
    opened = wait_for(SHEET, 60, text_only=True)
    # The address is looked up once the sheet is there
    until(lambda: find("10 downing street.*", text_only=True), 20)
    time.sleep(3)
    shot("home")
    found = dump("home")
    check("a long press on it opens its place", opened)
    # OsmAnd puts the word for its kind before the name: "Tourist attraction 10 Downing Street"
    check("the sheet of it has the address alone", shown(found, "10 downing street.*", text_only=True)
          and not shown(found, ".+ 10 downing street.*", text_only=True),
          [n.get("text") for n in shown(found, ".*downing.*", text_only=True)])
    if on_engine():
        # The new engine draws the signs of saved places with its map, so they stay on their places while
        # fingers move it. Under the pin of the open place there is none
        told = until(lambda: engine_said(r"saved places on the map, ([1-9]\d*)", started), 20)
        back(2)
        until(lambda: shown(nodes(), SEARCH_BAR), 20)
        wait_map(seconds=40)
        sign = until(lambda: screen().dot_of((HOME_SIGN,), (100, 500, 900, 1900), near=4, radius=24), 20)
        shot("home-sign")
        check("the engine draws the sign of the saved place", told and sign, f"{told and told[-1][0]}; {sign}")
    else:
        # With OsmAnd's engine there is nothing of ours to be seen
        taken.add("home-sign")

    # The first of the chips over the map
    at_map()
    locate(True)
    def chip():
        """What stands behind the name of home in the row of chips, if it is the first of them."""
        found = nodes()
        own, others = (shown(found, name, text_only=True) for name in ("Home", "Restaurants"))
        if not own or not others or bounds(own[0])[0] >= bounds(others[0])[0]:
            return None
        return [n.get("text") for n in shown(found, TIME, text_only=True) if abs(middle(n)[1] - middle(own[0])[1]) < 25] or None
    told = until(chip, 60)
    shot("home-chip")
    dump("home-chip")
    led = told and tap_for("Home", ROUTE, 60, text_only=True)
    time.sleep(2)
    number, _ = big_time(nodes()) if led else (None, None)
    check("the first chip over the map is the way home, with how long it takes, and leads to the directions there",
          told and led and number and abs(number - lasts(told[0])) <= 1, (told, number))
    at_map()

@step("first way", 300, "way-first way-none way-led way-begun", extra=True)
def _():
    """Under the first place that is found there are buttons for the way there and for setting out at once, as in Google Maps, if it is one that one travels to: one round the
    corner has none, and no street has."""
    def first(text, name):
        """The row on top if it is that place, and whether the buttons are right under it."""
        typed(text)
        top = row(name, 40, first=1)
        time.sleep(3)
        found = nodes()
        rows_ = sorted(bounds(n)[1] for n in shown(found, name, text_only=True) if n.get("class") != "android.widget.EditText")
        at = [top_of(found, p, text_only=True) for p in (WAY_THERE, START_THERE)]
        return top, all(at) and rows_ and at[0] == at[1] and 0 < at[0] - rows_[0] < 260, at
    far = "royal observatory greenwich", ".*Royal Observatory.*"
    there, has, at = first(*far)
    shot("way-first")
    dump("way-first")
    check("the first place has the way there under it, and one can set out from there", there and has, (there, at))
    near_, has, at = first("national gallery", ".*National Gallery.*")
    shot("way-none")
    dump("way-none")
    check("a place round the corner has not", near_ and not any(at), (near_, at))
    street, has, at = first("baker street", "Baker Street")
    check("nor has a street, without the number of a house", street and (not any(at) or street[1:2] and "station" in street[1].lower()), (street, at))

    first(*far)
    since = now()
    tap(WAY_THERE, 1, text_only=True)
    led = until(lambda: closed() and find("Driving"), 40) and wait_for(ROUTE, 90)
    shot("way-led")
    found = dump("way-led")
    check("a tap leads to the directions, without the sheet of the place", led and logged("Search page: the way to the first place is asked for", since)
          and shown(found, ".*Royal Observatory.*", text_only=True), led)
    at_map()
    locate(True)
    first(*far)
    since = now()
    tap(START_THERE, 1, text_only=True)
    going = wait_for("Stop navigation", 120)
    shot("way-begun")
    dump("way-begun")
    check("the other sets out at once", going and logged("Search page: the trip to the first place begins", since), going)
    if going:
        end_trip()
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    before = until(lambda: [r for r in result_rows(nodes()) if re.fullmatch(far[1], r[0])], 20)
    check("it is among the places before then, with what it is", before and len(before[0]) > 1 and re.match("[A-Z][a-z ]+", before[0][1]), before)
    at_map()

@step("search page", 620, "page-kinds page-instead page-typed page-street page-place page-turned page-recent page-history page-forgotten", extra=True)
def _():
    """What the search page has before anything is typed and beside what is found, as in Google Maps: kinds of places as long as little was looked for, a page with all that was,
    what is spelled just as it was typed, and arrows that put the words of a row into the field."""
    kinds_ = ("Restaurants", "Hotels", "Petrol stations", "Doctors", "Attractions")
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    offered = until(lambda: all(shown(nodes(), name, text_only=True) for name in kinds_), 15)
    shot("page-kinds")
    found = dump("page-kinds")
    before = recents(found)
    # An app that has been in use has other rows there
    check("as long as little was looked for the page has kinds of places", offered or len(before) > 3, (before, [name for name in kinds_ if shown(found, name, text_only=True)]))

    typed("starbuks")
    corrected = wait_for("Showing results for .*", 40, text_only=True)
    time.sleep(1)
    shot("page-instead")
    found = dump("page-instead")
    instead = shown(found, "Search for .*starbuks.* instead", text_only=True)
    if instead:
        sh("input tap {} {}".format(*middle(instead[0])))
    gone = wait_gone("Showing results for .*", 20)
    time.sleep(3)
    shot("page-typed")
    found = dump("page-typed")
    # Of what the map has that word is one more suggestion at most, and no place
    check("a word that was corrected can be looked for as it was typed", corrected and instead and gone and field_text() == "starbuks" and rows(found, "starbucks.*") <= 1,
          (len(instead), result_rows(found)[:3]))

    typed("baker street")
    street = until(lambda: next((r for r in result_rows(nodes())[:8] if r[0] == "Baker Street" and shown(nodes(), "Put .Baker Street. into the search bar")), None), 40)
    arrows = [n for n in shown(nodes(), "Put .Baker Street. into the search bar")]
    # The station of that name has one as well
    given = None
    for arrow in arrows:
        sh("input tap {} {}".format(*middle(arrow)))
        time.sleep(1.5)
        given = field_text()
        if given and given.startswith(" "):
            break
        typed("baker street")
        until(lambda: shown(nodes(), "Put .Baker Street. into the search bar"), 30)
    sh("input text 221b")
    time.sleep(2)
    written = field_text()
    shot("page-street")
    dump("page-street")
    check("the arrow of a street puts its name into the field with the cursor before it, where the number of a house goes",
          street and given == " Baker Street" and written == "221b Baker Street", (given, written))

    typed("british mus")
    row("(The )?British Museum", 40)
    tap("Put .(The )?British Museum. into the search bar", 1)
    given = field_text()
    sh("input text shop")
    time.sleep(1)
    written = field_text()
    shot("page-place")
    check("that of a place has the typing go on after it", given and re.fullmatch("(The )?British Museum ", given) and written == given + "shop", (given, written))

    # Android ends the screen and makes another when the phone is turned
    name = (result_rows(nodes()) or [("no row",)])[0][0]
    sh("settings put system accelerometer_rotation 0")
    kept = []
    for turn in (1, 0):
        sh(f"settings put system user_rotation {turn}")
        time.sleep(4)
        kept.append(until(lambda: field_text() == written.strip(), 40) and until(lambda: len(shown(nodes(), re.escape(name), text_only=True)), 20))
        if turn:
            shot("page-turned")
    check("the page stays with what was typed when the phone is turned, and when it is turned back", written and all(kept), (name, kept))

    # Enough of them for more than ten rows
    for text in ("pizza", "parks", "banks", "libraries", "pharmacies", "cinemas", "theatres", "museums", "bakeries", "supermarkets", "florists"):
        typed(text)
        enter()
        until(lambda: closed(), 40)
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    wait_for("Recent", 20, text_only=True)
    shot("page-recent")
    first = recents(dump("page-recent"))
    check("the last search is the first of them", first and first[0].lower() == "florists", first[:3])
    all_ = "All recent places and searches"
    for _ in range(4):
        if find(all_, text_only=True):
            break
        finger.move((540, 1200, 540, 500), ms=400, hold=150)
        time.sleep(1)
    opened = tap_for(all_, "Recent places and searches", text_only=True)
    time.sleep(1)
    shot("page-history")
    found = dump("page-history")
    names = [r[0] for r in result_rows(found)]
    check("after ten of them a page has all, by day", opened and shown(found, "Today", text_only=True) and len(names) >= 11 and names[0].lower() == "florists", names)
    # A long press asks whether one is to be forgotten
    at = shown(found, "bakeries", text_only=True)
    if at:
        x, y = middle(at[0])
        sh(f"input swipe {x} {y} {x} {y} 900")
    asked = wait_for("Remove", 10, text_only=True)
    if asked:
        tap("Remove", 1, text_only=True)
    time.sleep(1)
    shot("page-forgotten")
    left_ = [r[0].lower() for r in result_rows(dump("page-forgotten"))]
    check("one of them is forgotten at a long press", at and asked and "bakeries" not in left_ and "supermarkets" in left_, left_)
    back(1)
    check("Back leads to the page before", wait_for("Recent", 10, text_only=True) and find(SEARCH_PAGE))
    at_map()

@step("tidy", 330, "named-place named-cleared place-again directions-left")
def _():
    """What was only looked at leaves the map with its sheet, as in Google Maps. OsmAnd leaves the route there when
    Back closes the directions, and the pin at its end for every start of the app from then on."""
    at_map()
    def bare():
        found = nodes()
        return shown(found, SEARCH_BAR) and shown(found, "Restaurants")
    def pin():
        return screen().count(PIN_RED, (0, 330, 1080, 1800))
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    type_text("national gallery")
    # The field says it once, then the place
    places = until(lambda: [found[1] for found in [shown(nodes(), "national gallery")] if len(found) > 1], 60)
    if places:
        sh("input tap {} {}".format(*middle(places[0])))
    opened = places and wait_for(SHEET, 60, text_only=True)
    wait_map(ABOVE_SHEET)
    shot("named-place")
    found, there = dump("named-place"), pin()
    check("the search bar has the name of the place that was found, and a cross",
          opened and shown(found, "Clear") and not shown(found, SEARCH_BAR) and rows(found, "national gallery") >= 2
          and there >= 1500, there)
    tap("Clear", 2)
    gone = until(bare, 20) and until(lambda: pin() < there / 3, 30)
    shot("named-cleared")
    check("the cross closes the place, and its pin leaves the map", gone, pin())
    def directions():
        open_gallery()
        tap_for(SHEET, WAYS, 30, text_only=True)
        wait_for(ROUTE, 90)
        until(lambda: coloured(ROUTE_LINE, ABOVE_WAYS) >= 1000, 40)
        return coloured(ROUTE_LINE, ABOVE_WAYS)
    line = directions()
    back()
    again = wait_for("Art gallery.*", 30)
    gone = until(lambda: coloured(ROUTE_LINE, ABOVE_WAYS) < line / 10, 30)
    wait_map(ABOVE_SHEET, 30)
    shot("place-again")
    dump("place-again")
    check("Back from the directions takes the route off the map, and the sheet of the place is there again",
          line >= 1000 and again and gone, f"{line} and {coloured(ROUTE_LINE, ABOVE_WAYS)}")
    back()
    gone = until(bare, 20) and until(lambda: pin() < there / 3, 30)
    check("Back once more leaves nothing of it on the map", gone, pin())
    # The app ends while the directions are open: swiped away, or the phone was short of memory
    directions()
    since = now()
    fresh()
    told = until(lambda: logged("Tidy map: a destination without a route goes", since), 60)
    gone = until(lambda: pin() < there / 3, 40)
    wait_map()
    shot("directions-left")
    check("a start of the app has no pin of where a route was to go", told and gone, pin())

@step("chip", 150, "chip chip-place")
def _():
    fresh()
    wait_map()
    # From the location and close up, wherever the steps before left the map: how many cafes are found depends
    # on the place. (An app stopped by force has not kept where its map was, and starts far out; only a map
    # that was moved away comes back close up.)
    finger.move((540, 1500, 540, 1350), ms=300, hold=150)
    time.sleep(2)
    tap("My location", 4)
    wait_map()
    since = now()
    tap("Coffee", 1)
    count = pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    shot("chip")
    found = dump("chip")
    check("pins on the cafes in view", count and count[0] + count[1] >= 3 and red() >= PINS, count)
    check("the chips make way for what was looked for", shown(found, "Coffee") and not shown(found, "Groceries"))
    here = dot()
    check("the map makes room for the list: the location is in the middle of what is left of it",
          here and 440 <= here[1] <= 700, here)
    if on_engine():
        # The map follows the location here. A tap with two fingers shows a level more of the town: a move by
        # hand that is no drag, of which OsmAnd's listeners of the map's place hear nothing. The new area is
        # offered all the same. A tap that the emulator tears apart is none: three goes
        before, offered = find("Search this area"), None
        for _ in range(3):
            finger.tap_together((390, 600), (690, 600))
            offered = wait_for("Search this area", 8)
            if offered:
                break
        check("a zoom by hand offers to search the new area", not before and offered)
        wait_map(seconds=40)
    # The topmost one below the search bar, away from the button of the layers
    pin = topmost_pin((100, 440, 850, 1900))
    if pin:
        sh("input tap {} {}".format(*pin))
    opened = wait_for(SHEET, 30, text_only=True)
    time.sleep(2)
    shot("chip-place")
    dump("chip-place")
    check("a tap on a pin opens its place", opened)
    back(3)
    tap_for("Clear", SEARCH_BAR)

def topmost_pin(box):
    """The middle of the head of the topmost of a search's pins with all of its head in the box: a tip alone hangs into it as well."""
    x1, y1, x2, _ = box
    wide = (x2 - x1 + 2) // 3
    reds = {(i % wide, i // wide) for i, p in enumerate(screen().sample(box, 3)) if all(abs(a - b) <= 6 for a, b in zip(p, PIN_RED))}
    # A head is 64 wide, and red beside its picture at its widest
    head = next(((x, y) for y, x in sorted((y, x) for x, y in reds) if {(x - 9, y + 10), (x + 9, y + 10)} <= reds), None)
    return head and (x1 + head[0] * 3, y1 + head[1] * 3 + 31)

@step("list", 360, "list list-later list-open-now list-full list-low list-place list-back list-way")
def _():
    """The places that a search has put on the map, as a list in a sheet over most of it: what each is, how far, and until when it is open, the nearest
    first. "Open now" and what some of the places have narrow the list down, and the pins with it: those that may have it, or not, come after the others."""
    fresh()
    wait_map()
    finger.move((540, 1500, 540, 1350), ms=300, hold=150)
    time.sleep(2)
    tap("My location", 4)
    wait_map()
    since = now()
    tap("Coffee", 1)
    pins_drawn(since)
    count = lambda found: next((int(re.sub(r"\D", "", n.get("text"))) for n in shown(found, PLACES)), None)
    says = re.compile(r"(Open|Closed)( · .*)?|Open 24 hours")
    shot("list")
    until(lambda: len([n for n in nodes() if says.fullmatch(n.get("text") or "") and "·" in n.get("text")]) >= 2, 20)
    shot("list-later")
    found = dump("list")
    top, before = top_of(found, PLACES), count(found)
    near_ = row_distances(found, (600, LIST_ROWS, 1080, 2330))
    check("the places found are listed over two thirds of the screen", top and 800 <= top <= 1000 and before and before >= 5, (top, before))
    check("the round buttons make way for the list, that of the layers does not", not shown(found, "My location") and shown(found, "Map layers"))
    check("the nearest first, with how far each is", len(near_) >= 3 and near_ == sorted(near_), near_)
    hours = [n.get("text") for n in found if says.fullmatch(n.get("text") or "")]
    check("each says whether it is open, and until when", len(hours) >= 2 and any("·" in h for h in hours), hours)
    # Narrowed down to those that are open, on the map as in the list
    since = now()
    tap("Open now", 2, text_only=True)
    fewer = until(lambda: [c for c in [count(nodes())] if c is not None and c != before], 20)
    pinned = until(lambda: pins(since), 30)
    time.sleep(1)
    shot("list-open-now")
    found = dump("list-open-now")
    shut = [n.get("text") for n in found if re.match("Closed", n.get("text") or "")]
    check("Open now leaves those that are open, in the list and on the map",
          fewer and fewer[0] < before and not shut and pinned and pinned[3] == fewer[0], (before, fewer, pinned, shut))
    tap("Open now", 2, text_only=True)
    check("and gives the others back", until(lambda: count(nodes()) == before, 20))
    # Up to the search bar with the finger: the list moves by itself from there on
    finger.move((540, 1900, 540, 600), ms=400, hold=150)
    up = until(lambda: (top_of(nodes(), PLACES) or 9999) < 400, 20)
    time.sleep(1)
    shot("list-full")
    found = dump("list-full")
    check("a finger pulls the list up to the search bar", up and not shown(found, "Restaurants"), top_of(found, PLACES))
    back(2)
    check("Back takes it down to where it was", until(list_half, 20))
    # Up once more, and down to its first lines by the button that lies over it
    finger.move((540, 1900, 540, 600), ms=400, hold=150)
    until(lambda: (top_of(nodes(), PLACES) or 9999) < 400, 20)
    tap("Map", 1, text_only=True)
    low = until(lambda: (top_of(nodes(), PLACES) or 0) > 1900, 20)
    time.sleep(1)
    shot("list-low")
    found = dump("list-low")
    check("the button over the full list brings the map back, with the filters at its foot", low and shown(found, "Open now", text_only=True)
          and shown(found, "My location") and not shown(found, "Map", text_only=True), (low, top_of(found, PLACES)))
    tap(PLACES, 1, text_only=True)
    until(list_half, 20)
    first = first_row(nodes()) or (None, "no row", (540, 1300))
    sh("input tap {} {}".format(*first[2]))
    opened = wait_for(SHEET, 30, text_only=True)
    time.sleep(2)
    shot("list-place")
    found = dump("list-place")
    check("a tap on a row opens its place", opened and shown(found, re.escape(first[1])) and not shown(found, PLACES), first[1])
    check("and nothing over it offers to search that part of the map", opened and not shown(found, "Search this area"))
    back(3)
    again = until(list_half, 20)
    shot("list-back")
    check("Back from the place shows the list again, where it was", again)
    # The round button at the end of a row leads there without its sheet
    way = tap_for("Directions to " + re.escape(first[1]), "Driving.*", 30)
    wait_for(ROUTE, 60)
    time.sleep(1)
    shot("list-way")
    found = dump("list-way")
    named = shown(found, ".*" + re.escape(first[1]) + ".*", text_only=True)
    back(2)
    again = until(list_half, 30)
    check("the button of a row opens the directions to its place, and Back shows the list again", way and named and again,
          (way, len(named), again))
    tap_for("Clear", SEARCH_BAR)
    check("the cross takes the list away with the pins", not find(PLACES) and until(lambda: red() < 1000, 20))

@step("kinds", 480, "kinds-typed kinds-near kinds-open kinds-again kinds-recent kinds-way kinds-sheet", extra=True)
def _():
    """Kinds of places in plain words, as in Google Maps: by any name they have, near to another place, open now. Their
    rows are there with the keys that are typed, and a tap or the search key puts the places on the map and in the list.
    The words stand among what was looked for before. "Directions to" leads to the directions."""
    since = typed("chemis")
    known = row("Pharmacies")
    shot("kinds-typed")
    dump("kinds-typed")
    check("a kind of places is there by a name that OsmAnd does not know, before it is typed to its end", known,
          result_rows(nodes())[:3])
    since = typed("pubs near kings cross")
    near_ = row("Pubs near .*King.s Cross.*", 40)
    tapped = near_ and tap_row("Pubs near .*King.s Cross.*")
    got = tapped and until(brought, 40)
    pinned = pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    shot("kinds-near")
    found = dump("kinds-near")
    far = row_distances(found, (600, 1200, 1080, 2330))
    # King's Cross is some three kilometres from the phone, which says how far each of them is from there
    check("pubs near King's Cross are looked for around that station", got and got[0] == "list" and pinned and pinned[3] >= 5
          and far and min(far) > 1500, (near_, got, pinned, far[:4]))
    typed("coffee open now")
    listed = row("Coffee open now")
    enter()
    got = until(brought, 40)
    time.sleep(2)
    shot("kinds-open")
    found = dump("kinds-open")
    says = [n.get("text") for n in found if re.match("(Open|Closed)( ·|$| 24)", n.get("text") or "")]
    check("coffee open now lists those that are open", listed and got and got[0] == "list" and says
          and not [s for s in says if s.startswith("Closed")], (got, says[:5]))
    # What is typed next can begin with words of before
    typed("pub")
    again_ = row("Pubs near .*King.s Cross.*", 20, 5)
    shot("kinds-again")
    dump("kinds-again")
    check("words searched before come up again as they are typed", again_, result_rows(nodes())[:5])
    since = typed("cof")
    tap("Put .Coffee. into the search bar", 2)
    check("the arrow of a row puts its words into the search bar", until(lambda: plain(field_text()) == "coffee", 20), field_text())
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    listed = until(lambda: [r for r in recents(nodes()) if r == "Coffee open now"], 20)
    spot_ = [middle(n) for n in shown(nodes(), "Coffee open now", text_only=True)]
    if spot_:
        x, y = spot_[0]
        sh(f"input swipe {x} {y} {x} {y} 900")
    asks = wait_for("Remove this from your search history.*", 10)
    shot("kinds-recent")
    dump("kinds-recent")
    tap("Remove", 2, text_only=True)
    check("the words are among the recent searches, and a long press takes them out", listed and asks
          and until(lambda: (lambda r: r and "Coffee open now" not in r)(recents(nodes())), 20), recents(nodes())[:4])
    typed("directions to british museum")
    enter()
    way = wait_for("Driving.*", 60) and wait_for(ROUTE, 60)
    time.sleep(1)
    shot("kinds-way")
    found = dump("kinds-way")
    check("directions to a place leads to its directions", way and shown(found, "(The )?British Museum", text_only=True))
    # The last of the chips
    at_map()
    # A slow emulator takes a part of each swipe only
    for _ in range(9):
        if shown(nodes(), "More", text_only=True):
            break
        sh("input swipe 950 372 150 372 250")
        time.sleep(1)
    opened = tap_for("More", "Food and drink", text_only=True)
    time.sleep(1)
    shot("kinds-sheet")
    dump("kinds-sheet")
    got = opened and tap("Bakeries", 1, text_only=True) and until(brought, 40)
    check("More at the end of the chips has all kinds of places, and a tap finds those of one", got and got[0] == "list"
          and got[2] == ["Bakeries"], got)
    tap_for("Clear", SEARCH_BAR)

@step("things", 720, "things-typed things-meat things-full things-carne things-with things-said things-guessed", extra=True)
def _():
    """What somebody wants to eat or to buy, as in Google Maps: "meat" brings the butchers and the steakhouses around, in whichever language it is
    typed. Its row is there with the keys and tells where one gets that. Where only what the map says of a place in words speaks for it, the list has
    these words."""
    def rows_of(found):
        """What each of the rows says that its place is, from the top."""
        return [text for _, text in sorted((bounds(n)[1], n.get("text").split(" · ")[0]) for n in found
                                           if " · " in (n.get("text") or "") and bounds(n)[0] == 42 and not re.match("(Open|Closed)", n.get("text")))]
    def names_of(found):
        return [n.get("text") for n in sorted(found, key=lambda n: bounds(n)[1]) if n.get("text") and bounds(n)[0] == 42 and " · " not in n.get("text")
                and not re.fullmatch(PLACES, n.get("text"))]
    def looked_for(text, title):
        since = typed(text)
        there = row(title, 30)
        enter()
        got = until(brought, 60)
        pinned = pins_drawn(since)
        wait_map(ABOVE_LIST, 40)
        time.sleep(1)
        return there, got, pinned
    since = typed("meat")
    known = row("Meat")
    shot("things-typed")
    found = dump("things-typed")
    check("what one can buy has a row with the keys, and it tells where one gets that",
          known and shown(found, "Butchers, steakhouses and more", text_only=True), result_rows(found)[:3])
    enter()
    got = until(brought, 60)
    pinned = pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    time.sleep(1)
    shot("things-meat")
    first = names_of(dump("things-meat"))
    check("the search key puts the places that have it on the map and in the list", got and got[0] == "list" and got[2] == ["Meat"] and pinned and pinned[3] >= 8,
          (got, pinned, first[:5]))
    finger.move((540, 1900, 540, 600), ms=400, hold=150)
    until(lambda: (top_of(nodes(), PLACES) or 9999) < 400, 20)
    time.sleep(1)
    shot("things-full")
    found = dump("things-full")
    are = rows_of(found)
    check("there are butchers and places to eat among the first of them", any("utcher" in a for a in are) and any(re.match("Restaurant|Bar|Pub", a) for a in are), are)
    there, got, pinned = looked_for("carne", "Meat")
    shot("things-carne")
    again_ = names_of(dump("things-carne"))
    check("the same places by its name in another language", there and got and got[2] == ["Meat"] and first and again_[:3] == first[:3], (there, got, again_[:4], first[:4]))
    there, got, pinned = looked_for("restaurants with meat", "Restaurants with meat")
    shot("things-with")
    are = rows_of(dump("things-with"))
    check("restaurants that have it are no butchers", there and got and got[2] == ["Restaurants with meat"] and are and all("utcher" not in a for a in are), (there, got, are))
    # Among those near by is a restaurant that nothing but its description speaks for: Dehesa in Soho, behind the delis on the way there
    there, got, pinned = looked_for("charcuterie", "Charcuterie")
    said, found = [], []
    for _ in range(10):
        found = nodes()
        said = [n.get("text") for n in shown(found, "“.*”", text_only=True)]
        if said:
            break
        finger.move((540, 2000, 540, 900), ms=500, hold=200)
        time.sleep(1.5)
    shot("things-said")
    dump("things-said")
    check("what the map says of a place in words is quoted where nothing else tells that it has it", there and got and got[0] == "list"
          and any("charcuterie" in text.lower() for text in said), (there, got, said, names_of(found)))
    there, got, pinned = looked_for("cargo pants", "Cargo pants")
    shot("things-guessed")
    dump("things-guessed")
    check("what the lists do not have is looked for where such things are sold", there and got and got[0] == "list" and pinned and pinned[3] >= 5, (there, got, pinned))
    tap_for("Clear", SEARCH_BAR)

@step("wishes", 420, "wishes-dogs wishes-dogs-off wishes-all-night wishes-near wishes-begun", extra=True)
def _():
    """What the places are to have can be said along with their kind, ahead of it or behind it. The list begins with the
    filter for that turned on, and a tap turns it off like any other. Words on their way to it are offered some."""
    count = lambda found: next((int(re.sub(r"\D", "", n.get("text"))) for n in shown(found, PLACES)), 0)
    def ask(words, title, name, picture):
        since = typed(words)
        listed = row(title)
        enter()
        got = until(brought, 40)
        pinned = pins_drawn(since)
        wait_map(ABOVE_LIST, 40)
        shot(picture)
        found = dump(picture)
        good = listed and got and got[0] == "list" and re.fullmatch(title, (got[2] or [""])[0]) and chip_on(found, name) and pinned
        return good and pinned[3] == count(found), (listed, got, count(found), chip_on(found, name), pinned and pinned[3]), found
    good, told, found = ask("dog friendly pubs", "Pubs where dogs are allowed", "Dogs allowed", "wishes-dogs")
    check("dog friendly pubs are the pubs with that filter on, in the list and on the map", good, told)
    few = count(found)
    tap("Dogs allowed", 2, text_only=True)
    more = until(lambda: [c for c in [count(nodes())] if c > few], 20)
    shot("wishes-dogs-off")
    check("a tap on the filter gives the others back", few and more, (few, more))
    good, told, found = ask("24 hour gym near me", "Gyms near me open 24 hours", "Open 24 hours", "wishes-all-night")
    says = [n.get("text") for n in found if re.match("(Open|Closed)( ·|$| 24)", n.get("text") or "") and bounds(n)[1] > LIST_ROWS]
    check("a 24 hour gym is one that is open all day and night", good and says and all(s == "Open 24 hours" for s in says), (told, says))
    good, told, found = ask("pubs with a garden near kings cross", "Pubs near .*King.s Cross.* with outdoor seating", "Outdoor seating", "wishes-near")
    check("pubs with a garden near a station are looked for around that", good and min(row_distances(found, (600, 1200, 1080, 2330)) or [0]) > 1500, told)
    typed("pubs with")
    offered = row("Pubs with outdoor seating", 20, 4)
    shot("wishes-begun")
    dump("wishes-begun")
    check("words on their way to it are offered some", offered, result_rows(nodes())[:5])
    back(2)
    at_map()

@step("filters", 420, "filters-page filters-few filters-list filters-doubtful filters-time filters-later filters-ramp filters-none", extra=True)
def _():
    """The page with all of the filters behind the first button of their row: each kind of them under its heading, nothing counts before the button at its
    foot, and that tells how many places are left. What the map does not tell of a place is no reason to leave it out: such places come after the others,
    under a line that says so, and have dots on the map."""
    told = r"Found list: (\d+) of (\d+) places pass (\d+) filters, (\d+) may"
    button = r"Show (\d+) (places?|that may fit)|No place fits"
    count = lambda found: next((int(re.sub(r"\D", "", n.get("text"))) for n in shown(found, PLACES)), 0)
    def offers(found):
        """How many places the button at the foot of the page says are left."""
        text = next((n.get("text") for n in shown(found, button, text_only=True)), "")
        return int((re.findall(r"\d+", text) or ["0"])[0]), text
    def settle(before=None):
        """The number is worked out aside."""
        until(lambda: (lambda says: says and says != before)(offers(nodes())[1]), 10)
        time.sleep(1)
        return nodes()
    def leave():
        since = now()
        tap(button, 1, text_only=True)
        lines = until(lambda: logged(told, since), 15)
        wait_gone(button, 15)
        until(list_half, 15)
        time.sleep(1)
        return tuple(map(int, lines[-1].groups())) if lines else None
    since = typed("restaurants")
    enter()
    until(brought, 60)
    pins_drawn(since)
    every = count(nodes())
    opened = tap_for("Filters", button)
    time.sleep(1)
    shot("filters-page")
    found = dump("filters-page")
    heads = [name for name in ("Opening hours", "Cuisine", "Good to know", "Diet") if shown(found, name, text_only=True)]
    check("the page has the filters under their headings, and none is on", opened and len(heads) >= 3 and chip_on(found, "Any time") and chip_on(found, "Any cuisine"), heads)
    check("its button tells how many places there are", offers(found)[0] == every >= 20, (offers(found), every))
    before = offers(found)[1]
    tap("Italian", 1, text_only=True)
    found = settle(before)
    few, before = offers(found)
    tap("Open now", 1, text_only=True)
    found = settle(before)
    fewer = offers(found)[0]
    shot("filters-few")
    dump("filters-few")
    # At night none may be open for certain: the button tells then of those that may
    check("each filter leaves fewer", chip_on(found, "Italian") and chip_on(found, "Open now") and every > few >= 2
          and (fewer < few or "may fit" in offers(found)[1]), (every, few, offers(found)[1]))
    got = leave()
    found = nodes()
    shot("filters-list")
    dump("filters-list")
    check("they count once the button is tapped", got and got[2] == 2 and (got[0] or got[3]) == fewer == count(found)
          and chip_on(found, "Italian") and shown(found, "Filters, 2 are on"), (got, fewer, count(found)))
    # Down to where those begin of which it is not known
    unknown = "Not known whether they have all of that"
    for _ in range(8):
        if find(unknown, text_only=True):
            break
        finger.move((540, 1900, 540, 900), ms=300, hold=150)
        time.sleep(0.5)
    shot("filters-doubtful")
    found = dump("filters-doubtful")
    check("those of which it is not known come after them, under a line that says so", got and (got[3] > 0) == bool(shown(found, unknown, text_only=True)), got)
    if not list_half():
        back(2)
        until(list_half, 15)
    # An hour of another day
    tap_for("Filters.*", button)
    tap("Clear", 1, text_only=True)
    tap("Choose a time", 1, text_only=True)
    tap("Tomorrow", 1, text_only=True)
    found = settle()
    # The blank between the two is a narrow one
    hours = [n.get("text") for n in shown(found, r"\d+\s[AP]M", text_only=True)]
    shot("filters-time")
    dump("filters-time")
    tap(hours[-1] if hours else "Hour", 1, text_only=True)
    settle()
    got = leave()
    found = nodes()
    shot("filters-later")
    dump("filters-later")
    named = [n.get("text") for n in shown(found, r"Open \w+,? \d+\s[AP]M", text_only=True)]
    check("a day and an hour of one's own can be chosen", hours and named and named[0].endswith(hours[-1]) and got and got[2] == 1 and 0 < got[0] < every
          and chip_on(found, re.escape(named[0])), (hours, named, got))
    # Where a wheelchair gets in, each row says so
    tap_for("Filters.*", button)
    tap("Clear", 1, text_only=True)
    for _ in range(4):
        if find("Wheelchair accessible", text_only=True):
            break
        finger.move((540, 1700, 540, 900), ms=300, hold=150)
        time.sleep(0.5)
    tap("Wheelchair accessible", 1, text_only=True)
    settle()
    got = leave()
    shot("filters-ramp")
    found = dump("filters-ramp")
    signs = [n for n in found if n.get("content-desc") == "Wheelchair accessible" and bounds(n)[1] > LIST_ROWS]
    check("the rows of places where a wheelchair gets in have a sign for it", got and got[0] >= 3 and len(signs) >= 3, (got, len(signs)))
    # All of them back
    tap_for("Filters.*", button)
    tap("Clear", 1, text_only=True)
    found = settle()
    all_ = offers(found)[0]
    got = leave()
    found = nodes()
    shot("filters-none")
    check("Clear and its button give all of them back", all_ == every and got and got[0] == every == count(found) and shown(found, "Filters"), (every, all_, got))
    tap_for("Clear", SEARCH_BAR)

# What the app's log says once OpenStreetMap was asked for more on the open place
TOLD = r"Search page: (no )?details of a place from online"

@step("abroad", 540, "abroad-typed abroad-list abroad-place abroad-name abroad-name-place abroad-chain abroad-sign abroad-off", extra=True)
def _():
    """Where the phone has no map, places come from the tiles that the new engine's map is drawn from: by their kind and
    by their name, as anywhere else. Their address and their hours come from OpenStreetMap once one of them is open. With
    the search online switched off nothing of that goes out. Asked for by name: it needs the services to answer."""
    TILES = r"Tile places: (\d+) in (\d+) tiles after (\d+) ms"
    CENTRE = "geo:48.8566,2.3522?z=15"
    def address():
        """What the open sheet tells of where the place is and when it is open, once it is pulled up."""
        whole_sheet()
        until(lambda: find(".*Paris, France"), 20)
        found = nodes()
        return [p for p in (".*Paris, France", "Opening hours") if shown(found, p, text_only=True)]
    # From the map of London
    since = typed("restaurants in paris")
    there = row("Restaurants in Paris", 40)
    shot("abroad-typed")
    dump("abroad-typed")
    got = there and tap_row("Restaurants in Paris") and until(brought, 60)
    told = until(lambda: logged(TILES, since), 20)
    pinned = pins_drawn(since)
    wait_map(ABOVE_LIST, 60)
    shot("abroad-list")
    found = dump("abroad-list")
    many = got and got[0] == "list" and int(re.sub(r"\D", "", got[1]))
    check("restaurants in Paris are found there, where the phone has no map", many and many >= 20 and pinned and pinned[3] >= 20
          and not row_distances(found, (600, 1200, 1080, 2330)), (there, got, told and told[-1][0], pinned))
    first = first_row(found)
    since = now()
    if first:
        sh("input tap {} {}".format(*first[2]))
    opened = first and wait_for(SHEET, 30, text_only=True)
    more = until(lambda: logged(TOLD, since), 30)
    rows_ = opened and address()
    shot("abroad-place")
    dump("abroad-place")
    check("a place there has its address once it is open", more and not more[-1][1] and rows_, (first and first[1], rows_))
    # By its name, with the map there
    follow(CENTRE)
    wait_map()
    since = typed("cafe de flore")
    there = row("Caf. de Flore", 40)
    shot("abroad-name")
    dump("abroad-name")
    enter()
    opened = wait_for(SHEET, 90, text_only=True) and wait_for("Caf. de Flore", 20)
    more = until(lambda: logged(TOLD, since), 30)
    rows_ = opened and address()
    shot("abroad-name-place")
    dump("abroad-name-place")
    check("a café there is found by its name, and has its address and its hours", there and more and not more[-1][1]
          and rows_ and len(rows_) == 2, (there, rows_))
    follow(CENTRE)
    wait_map()
    since = typed("monoprix")
    listed = wait_for("See all on the map", 40, text_only=True)
    got = listed and tap("See all on the map", 1, text_only=True) and until(brought, 40)
    wait_map(ABOVE_LIST, 40)
    shot("abroad-chain")
    dump("abroad-chain")
    check("all shops of a chain there are shown on the map", got and got[0] == "list" and int(re.sub(r"\D", "", got[1])) >= 3, got)
    # A sign of the map
    at_map()
    over(48.85826, 2.2945, 17)
    since = now()
    for x, y in ((540, 1200), (540, 1160), (540, 1240)):
        sh(f"input tap {x} {y}")
        opened = wait_for(SHEET, 15, text_only=True)
        if opened:
            break
    more = opened and until(lambda: logged(TOLD, since), 30)
    rows_ = opened and address()
    shot("abroad-sign")
    found = dump("abroad-sign")
    check("a sign of the map there opens with its address", more and not more[-1][1] and rows_,
          (rows_, [n.get("text") for n in found if n.get("text")][:3]))
    off = set_online(False)
    follow(CENTRE)
    wait_map()
    # Not the café from before, which is among the recent searches now
    since = typed("les deux magots")
    until(lambda: logged(r"Search page: \d+ letters searched in", since), 60)
    time.sleep(4)
    shot("abroad-off")
    dump("abroad-off")
    quiet = not row("Les Deux Magots", 2)
    at_map()
    tap("Coffee", 8)
    quiet = quiet and not find(PLACES) and not logged(TILES, since) and not logged(r"Search page: (online search|world places)", since)
    check("with the search online switched off nothing of that is asked for", off and quiet)
    tap_for("Clear", SEARCH_BAR)
    set_online(True)
    back()
    at_map()

def open_gallery():
    follow("geo:51.5081,-0.1281?q=51.5081,-0.1281(National Gallery)")
    return wait_for("National Gallery.*", 60) and wait_for(SHEET, 20, text_only=True)

def save_to(*lists):
    """The place whose sheet is open is in those lists from now on, and in no other: each has a box, and they count with "Done"."""
    offered = wait_for(SHEET, 40, text_only=True) and tap_for("Save|Saved", "Save to list|Saved in")
    found, there = nodes() if offered else [], set()
    for box in (n for n in found if n.get("checkable") == "true"):
        _, top, _, foot = bounds(box)
        name = next((n.get("text") for n in found if n.get("text") and top <= middle(n)[1] <= foot), "")
        there.add(name)
        if (box.get("checked") == "true") != (name in lists):
            sh("input tap {} {}".format(*middle(box)))
            time.sleep(1)
    return tap("Done", 2, text_only=True) and wait_gone("Save to list|Saved in", 30) and there.issuperset(lists)

@step("place", 330, "place place-share place-behind place-located place-full place-week place-photo place-more")
def _():
    since = now()
    opened = open_gallery()
    wait_map(ABOVE_SHEET)
    shot("place")
    found = dump("place")
    check("a shared place opens as the map's own place", opened and shown(found, "Art gallery.*"))
    check("its opening hours", shown(found, r"(Open|Closed|Opens|Closes|24/7).*"))
    pills = (find("Directions", text_only=True) or (0, 2110))[1]
    sh(f"input swipe 900 {pills} 200 {pills} 300")
    time.sleep(1)
    more = nodes()
    check("buttons for directions, the start of a trip and the website",
          all(shown(found, p, text_only=True) for p in ("Directions", "Start")) and shown(more, "Website", text_only=True))
    beside = [bounds(n) for n in (shown(found, p) for p in ("Save|Saved", "Share", "Close")) for n in n[:1]]
    # The search bar has it too
    title = max((bounds(n) for n in shown(found, "National Gallery.*", text_only=True)), key=lambda box: box[1], default=None)
    check("round ones to save it, to share it and to close the sheet, beside its name", title and len(beside) == 3 and beside == sorted(beside)
          and all(box[0] >= title[2] and abs((box[1] + box[3]) / 2 - (title[1] + title[3]) / 2) < 60 for box in beside), (title, beside))
    # What goes to somebody else: Android's own window for sharing shows it at its top
    told = tap("Share", 1) and until(lambda: [n.get("text") for n in nodes() if "openstreetmap.org" in n.get("text", "")], 20)
    shot("place-share")
    dump("place-share")
    check("it is shared as a short text with one link", told and re.search(r"National Gallery", told[0]) and "osmand.net" not in told[0] and told[0].count("http") == 1, told)
    back(2)
    wait_for("National Gallery.*", 15)
    # What else OsmAnd can do there is a sheet of its own behind the last one
    if tap("More", 2, text_only=True):
        shot("place-behind")
        behind = dump("place-behind")
        what = [n.get("text") for n in behind if n.get("text")]
        check("and the last one leads to what else there is to do there", shown(behind, "Directions from.*|Search near.*|Plan a route.*|Avoid road.*|Measure distance.*", text_only=True), what[:12])
        back()
        wait_for("National Gallery.*", 15)
    for _ in range(4):
        sh(f"input swipe 200 {pills} 900 {pills} 300")
        time.sleep(1)
        # A slow emulator can take a swipe for a tap that goes nowhere, and the row stays at its end
        if find(SHEET, text_only=True):
            break
    check("distance in yards or miles", shown(found, r"[\d.,]+ (yd|mi)") and not metric(found), metric(found))
    takes = until(lambda: shown(nodes(), r"\d+ min, (Driving|Cycling|Walking)"), 40)
    check("how long it takes to get there", takes, takes and takes[0].get("content-desc"))
    if on_engine():
        # The engine's, in the red of the pin. OsmAnd painted it over the map in blue, a frame late
        gallery = (380, 1000, 780, 1320)
        outline, painted = coloured([OUTLINE], gallery, near=8), coloured([CHOSEN], gallery)
        check("the outline of the place is part of the engine's map", outline >= 800 and painted < 200,
              f"{outline}, and {painted} painted by OsmAnd")
    # The location button stands on the sheet's top edge, as in Google Maps, and takes the map to the location
    # with the sheet still open: OsmAnd has no such button while a sheet is open. The map's middle is where the
    # location's dot comes to lie, some pixels higher on the new engine's map than on OsmAnd's
    button, name = find("My location"), find("National Gallery.*")
    check("the location button stands on a place's sheet", button and name and button[1] < name[1] - 60,
          f"the button at {button}, the place's name at {name}")
    centre = (540, 1184)
    away = dot()
    tap("My location", 4)
    wait_map(ABOVE_SHEET)
    shot("place-located")
    there = dot()
    check("and takes the map to the location with the sheet still open",
          near(there, centre, 60) and not near(away, centre, 60) and find("National Gallery.*"),
          f"the location at {away}, then at {there}")
    # A sheet that shows its title only asks nobody for photos
    article = r"Place: Wikipedia has (\d+) letters and (\d+) photos"
    early = logged(article, since)
    # From the title: lower down the swipe can start on the map above a short sheet
    up = pull_up((540, 2050, 540, 700), SHEET, text_only=True)
    # Half way is one of the sheet's places too, and a slow finger leaves it there
    whole_sheet()
    told = until(lambda: logged(article, since), 40) or []
    wait_for("Photo 1", 20)
    time.sleep(3)
    shot("place-full")
    found = dump("place-full")
    check("the sheet comes up with the finger", *up)
    bar = [n for p in ("Save|Saved", "Share", "Close") for n in shown(found, p) if bounds(n)[3] < 350]
    check("the bar over the full sheet has the round buttons too", len(bar) == 3, [bounds(n) for n in bar])
    check("photos of the place and what it is, from Wikipedia, once the sheet is pulled up",
          not early and told and int(told[-1][1]) >= 100 and int(told[-1][2]) >= 3 and shown(found, "Photo 1")
          and shown(found, ".*art museum.*") and shown(found, "From Wikipedia.*"), told and told[-1])
    check("its address, its hours, its website and what it offers",
          all(shown(found, p, text_only=True) for p in (r"Trafalgar Square.*", r"(Open|Closed)( · .*)?",
              r"nationalgallery\.org\.uk.*", "Free entry")))
    tap(r"Trafalgar Square.*", 2, text_only=True)
    lower = until(lambda: (top_of(nodes(), SHEET, text_only=True) or 0) >= 700, 15)
    check("a tap on the address brings the map back into sight", lower, top_of(nodes(), SHEET, text_only=True))
    whole_sheet()
    # The head of the sheet says the same, and is under the bar by now
    row_ = shown(nodes(), r"(Open|Closed)( · .*)?", text_only=True)
    if row_:
        sh("input tap {} {}".format(*middle(row_[-1])))
    time.sleep(2)
    shot("place-week")
    found = dump("place-week")
    days = [d for d in ("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday") if shown(found, d)]
    check("the hours open to the week", len(days) >= 5 and shown(found, r"\d+(:\d\d)? ?[ap]m – \d+(:\d\d)? ?[ap]m"), days)
    if row_:
        sh("input tap {} {}".format(*middle(row_[-1])))
    time.sleep(1)
    tap("Photo 1", 4)
    shot("place-photo")
    found = dump("place-photo")
    check("a tap on a photo fills the screen with it, and says who took it",
          shown(found, r"1 / \d+") and shown(found, ".*Wikimedia Commons"))
    back()
    # OsmAnd's rows, one for each fact that the map knows. They come under the edge of the screen
    tap("More details", 3)
    for _ in range(3):
        finger.move((540, 1900, 540, 700), ms=400, hold=150)
        time.sleep(2)
        if find("Leisure"):
            break
    shot("place-more")
    found = dump("place-more")
    check("all that the map knows of the place is behind More details", shown(found, "Leisure"))
    at_map()

@step("directions", 300, "directions directions-here directions-full navigation navigation-later navigation-stopped")
def _():
    since = now()
    if not find("Art gallery.*"):
        open_gallery()
    locate(True)
    tap_for(SHEET, "Driving.*", text_only=True)
    # The route's card (distance, time and arrival) once the emulator has found the route
    found_route = wait_for(ROUTE, 90)
    wait_map(ABOVE_WAYS, 40)
    shot("directions")
    found = dump("directions")
    check("modes: driving, cycling, walking, public transport",
          all(shown(found, p) for p in ("Driving", "Cycling", "Walking", "Public transport")))
    check("the route's time and distance", found_route and shown(found, r"[\d.,]+ (mi|yd)( · .*)?", text_only=True))
    high = top_of(found, "Drive", text_only=True)
    check("the sheet is low, with most of the screen left to the map, and has the buttons to set off, for the steps and for stops",
          high and 1650 <= high <= 1900 and all(shown(found, p, text_only=True) for p in ("Start", "Steps", "Add stops")), high)
    check("the route on the map", coloured(ROUTE_LINE, ABOVE_WAYS) >= 1000, coloured(ROUTE_LINE, ABOVE_WAYS))
    if engine_said("attached", started):
        # With the new map engine on, the route is the engine's, not painted over its map
        route = engine_said(r"draws the route, (\d+) points", since)
        check("the engine draws the route", route, route and route[-1][0])
        marks = engine_said(r"marks on the map: (.*the end of a route.*?)(?: \{|$)", since)
        check("the engine draws where the route ends", marks, marks and marks[-1][1])
    # As in Google Maps, the layers and the search under the card, the location on the edge of the sheet
    layers, search, location = (find(name) for name in ("Map layers", "Search along the route", "My location"))
    check("round buttons beside the directions: layers, search, location", layers and search and location
          and CARD_FOOT < layers[1] < search[1] < location[1] < (high or 0), (layers, search, location))
    if location:
        locate(True)
        dot()
        sh("input tap {} {}".format(*location))
        time.sleep(3)
        wait_map(ABOVE_WAYS, 30)
        at, middle_ = dot(), (540, (CARD_FOOT + (high or 1760)) // 2)
        shot("directions-here")
        check("the location button shows where the phone is, in the map above the sheet",
              at and near(at, middle_, 90), f"{at}, the middle is {middle_}")
    pull_up((540, 1830, 540, 830), "Driving")
    shot("directions-full")
    dump("directions-full")
    # Start stays at the bottom
    locate(True)
    going = tap_for("Start|Go", "Stop navigation", 30)
    wait_map(seconds=40, located=True)
    shot("navigation")
    found = dump("navigation")
    check("navigation starts", going)
    check("next turn and its street, time left and arrival",
          shown(found, r"[\d.,]+ (yd|mi|ft)") and shown(found, r"\d+ (h|min).*") and shown(found, r".* · \d+:\d\d.*"))
    check("speed in miles an hour", shown(found, "mph"))
    check("distances in yards and miles", not metric(found), metric(found))
    miles = [far for n in found for far in re.findall(r"[\d.,]+ mi\b", n.get("text") or "")]
    check("miles have one digit behind the point at most", miles and not [far for far in miles if re.search(r"\.\d\d", far)], miles)
    check("the route ahead on the map", coloured(ROUTE_LINE, (0, 480, 1080, 1950)) >= 5000)
    if on_engine():
        # On the way and not before, as in Google Maps
        turns = engine_said(r"draws the arrows at the route's turns, (\d+) in view", since)
        check("the engine draws the arrows at the turns", turns, turns and turns[-1][0])
        # The new engine's map leans back while it follows a trip, and is level again afterwards
        check("the engine's map leans back to follow the trip", engine_said("leans back to follow the trip", since))
    time.sleep(6)
    shot("navigation-later")
    stopped = tap_for("Stop navigation", SEARCH_BAR, 30)
    shot("navigation-stopped")
    check("navigation stops, the search bar is back", stopped)
    if on_engine():
        check("the engine's map is level again", until(lambda: engine_said("level again", since), 20))

def speed_shown(found):
    """The speed in the trip's panel, as a number. None where it shows none."""
    unit = shown(found, "mph|km/h")
    if not unit:
        return None
    left, top, right, _ = bounds(unit[0])
    for n in found:
        if re.fullmatch(r"\d+", n.get("text", "")):
            x1, _, x2, y2 = bounds(n)
            # The number stands on its unit
            if x1 < right and x2 > left and abs(y2 - top) <= 30:
                return int(n.get("text"))
    return None

@step("trip", 400, "trip trip-later trip-over", extra=True)
def _():
    """A trip, driven along its route as a trial: nothing else moves the location in an emulator. The engine's map
    goes after the location from fix to fix and turns with the way of travel, and tells in its log what it did
    on the way."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    # A trial is asked for in the layers sheet, for the next trip that starts
    opened = tap_for("Map layers", ENGINE)
    armed = opened and tap_for("Trial drive at the next Start", "Trial drive at the next Start: on")
    check("the layers sheet takes a trial drive for the next trip", armed)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    open_gallery()
    locate(True)
    tap_for(SHEET, "Driving.*", text_only=True)
    found_route = wait_for(ROUTE, 90)
    since = now()
    going = tap_for("Start|Go", "Stop navigation", 30)
    check("navigation starts", found_route and going)
    begun = until(lambda: engine_said(r"trial drive begins, (\d+) fixes", since), 30)
    check("the trial drive begins with the trip", begun, begun and begun[-1][0])
    # Under way: the panel tells the speed of the drive, and the map goes on under the location
    road = (0, 420, 1080, 1900)
    time.sleep(10)
    before = screen()
    shot("trip")
    speed = speed_shown(dump("trip"))
    check("the trip's panel shows the speed of the drive", speed, speed)
    # The emulator draws a frame of the leaning map in some seconds, and the first of a trip, for which the tiles
    # of the far end of the view are read, in up to half a minute (runs 51897724970 and 51921762615: nothing
    # had changed after five seconds, and the step passed when it was done again)
    changes = until(lambda: [c for c in [screen().change(before, road)] if c >= 0.05], 45, every=5)
    change = changes[0] if changes else screen().change(before, road)
    shot("trip-later")
    check("the map goes on with the drive", change >= 0.05, f"{change:.0%} of the map changed in some seconds")
    check("the engine's map leans back to follow the trip", engine_said("leans back to follow the trip", since))
    # The drive ends at the end of the route, and the map tells how it went after the location
    over = until(lambda: engine_said("trial drive over", since), 300, every=5)
    check("the trial drive ends by itself", over)
    # Its stretches: one every sixty fixes, and the last as the drive ends
    time.sleep(4)
    went = until(lambda: engine_said(
        r"went after the location for (\d+) ms, (\d+) fixes, (\d+) of them at once; a step at ([\d.]+) to "
        r"([\d.]+) times the speed of travel; at rest before the next fix (\d+) times, (\d+) ms in all; "
        r"turned by (\d+) degrees, zoomed by ([\d.]+) levels; (\d+) frames, (\d+) of them moved the map.*",
        since), 20)
    shot("trip-over")
    dump("trip-over")
    fixes = sum(int(m[2]) for m in went)
    check("the map went after the location fix by fix", fixes >= 20 and sum(int(m[3]) for m in went) <= 2,
          " | ".join(m[0] for m in went))
    # Making up for a way it is behind, the map goes at 1.6 times the speed of travel at most; where a step
    # would take too long for that, somewhat faster
    fastest = max((float(m[5]) for m in went), default=0.0)
    check("no step of the map sprints", went and 0 < fastest <= 2.6, fastest)
    turned = sum(int(m[8]) for m in went)
    check("the map turns with the way of travel", turned >= 60, f"{turned} degrees")
    check("frames move the map on the way", sum(int(m[11]) for m in went) > 0, sum(int(m[10]) for m in went))
    # What the engine's frames cost on the way and which of the app's threads were busy, for whoever tunes it:
    # an emulator's numbers say little, but they have to be there
    costs = [re.search(r"the engine drew (no frame|\d+ frames, [\d.]+ ms each, [\d.]+ of that to hand the frame "
                       r"over, [\d.]+ ms at most, \d+ of them took longer than the screen's [\d.]+ ms)", m[0])
             for m in went]
    loads = [re.search(r"the app's threads took \d+% of one processor, most: [^,;]+ \d+%", m[0]) for m in went]
    check("a trip tells what its frames cost and which threads were busy", went and all(costs) and all(loads),
          " | ".join(re.sub(r"^.*?; the engine drew", "the engine drew", m[0]) for m in went))
    # Whatever the end of the route has left on the screen
    if find("Stop navigation"):
        tap_for("Stop navigation", SEARCH_BAR, 30)
    else:
        back()

CARD = (30, 150, 1050, 400)
NEXT_TURN, LATER_TURN = (0x0F, 0x7A, 0x4A), (0x56, 0x5D, 0x63)
FOLLOW = "Follow again"
FAR = r"[\d.,]+ (mi|yd|ft)"

def yards(text):
    """A distance of the app's in yards."""
    number, unit = re.fullmatch(r"([\d.,]+) (mi|yd|ft)", text).groups()
    return float(number.replace(",", "")) * {"mi": 1760, "yd": 1, "ft": 1 / 3}[unit]

def card_says(found):
    """The card at the top of a trip: how far ahead its turn is in yards, None without that, and what else it says."""
    texts = [n.get("text") for n in shown(found, ".+", text_only=True) if bounds(n)[1] < CARD_FOOT]
    far = [text for text in texts if re.fullmatch(FAR, text)]
    return yards(far[0]) if far else None, [text for text in texts if text not in far]

def turns_listed(found):
    """The turns in the list of a trip from the top: where each row is, what it says, and how far ahead it is in yards."""
    listed = []
    for n in shown(found, FAR, text_only=True):
        x, y = middle(n)
        words = [m.get("text") for m in shown(found, ".+", text_only=True) if 120 <= bounds(m)[0] <= 220 and abs(middle(m)[1] - y) <= 45]
        if x > 800 and y > 1000 and words:
            listed.append((y, words[0], yards(n.get("text"))))
    return sorted(listed)

def end_trip():
    """The cross of a trip. With a stop ahead it asks whether only that is meant."""
    tap("Stop navigation", 1)
    if find("End the trip"):
        tap("End the trip", 1)
    return wait_for(SEARCH_BAR, 30)

@step("trip screen", 760, "trip-card trip-fast trip-turn trip-moved trip-whole trip-raised trip-options trip-voice trip-lost trip-ask trip-left-out", extra=True)
def _():
    """What there is to see and to do on a trip, as in Google Maps: the card with the next turn has those after it beside it, and the map goes to each. A map that
    was moved has a button that brings it back, another shows all of the way. The sheet at the foot has the rest when it is pulled up, with all turns in a list.
    The voice has three ways, a phone without a location says so, and the cross asks what is meant when a stop is ahead."""
    moved_to = r"Trip: the map shows a turn, (\d+) m before the end"
    def card(colour):
        return screen().count(colour, CARD, 8) >= 60000
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    ready = wait_for(r".*King.s Cross.*", 60) and wait_for("Start", 20, text_only=True)
    locate(True)
    going = tap("Start", 1, text_only=True) and wait_for("Stop navigation", 90)
    green = until(lambda: card(NEXT_TURN), 20)
    # The map comes to rest behind the location
    time.sleep(6)
    shot("trip-card")
    found = dump("trip-card")
    far, words = card_says(found)
    check("the next turn is on a green card at the top, with how far it is and where", ready and going and green and far is not None and words, (far, words))
    ahead = until(lambda: (lambda on: len(on) >= 8 and on)(spots(screen(), ROUTE_LINE, (440, 1860, 760, 1960))), 40, every=3)
    check("the map is turned so that the route goes up from the arrow at the phone's place", ahead and shown(found, "Compass"), ahead and len(ahead))
    check("the map is with the phone, and no button is there for that", not shown(found, "My location") and not shown(found, FOLLOW) and shown(found, "Whole route")
          and shown(found, "Search along the route"))
    hangs = shown(found, "And then", text_only=True)

    # The speed comes with the location: a phone that tells one and stays where it is does for what the badge makes of it, and the screen is at rest
    fills = [[(0x2B, 0x2F, 0x33), (0x3A, 0x3F, 0x44)], [(0xF2, 0xAC, 0x20)], [(0xC5, 0x28, 0x1C)]]
    seen_as = []
    for knots in (8, 19.6, 30, 0):
        adb("emu", "geo", "fix", "-0.1276", "51.5072", "0", "10", str(knots))
        time.sleep(4)
        says_ = nodes()
        seen, speed, unit = screen(), speed_shown(says_), shown(says_, "mph")
        if speed is None or not unit:
            continue
        left, top, right, bottom = bounds(unit[0])
        limit = [int(n.get("text")) for n in shown(says_, r"\d+", text_only=True) if right <= bounds(n)[0] < right + 200 and abs(middle(n)[1] - top) <= 60]
        shares = [sum(seen.count(colour, (left - 12, top - 70, right + 6, bottom + 4), 12) for colour in colours) for colours in fills]
        if limit:
            meant = 0 if speed <= limit[0] else 1 if speed < limit[0] + 5 else 2
            seen_as.append((speed, limit[0], meant, shares.index(max(shares)) if max(shares) else None))
        if knots == 30:
            shot("trip-fast")
    check("the badge has the speed and the limit, dark, amber or red", len(seen_as) == 4 and len({s[2] for s in seen_as}) == 3 and all(s[2] == s[3] for s in seen_as), seen_as)

    # A finger on the card takes it to the turn after that
    before, since = screen(), now()
    finger.move((900, 270, 200, 270), ms=250)
    told = until(lambda: logged(moved_to, since), 15)
    grey = until(lambda: card(LATER_TURN), 15)
    # The emulator takes its time over the map
    changed = until(lambda: screen().change(before) >= 0.2, 45, every=3)
    shot("trip-turn")
    found = dump("trip-turn")
    second, says = card_says(found)
    check("a swipe over the card brings the turn after it, in grey", told and grey and second is not None and says and (far is None or second > far - 60), (second, says))
    check("and the map goes there, with a button for the way back", changed and shown(found, FOLLOW), changed)
    if far is not None and second is not None and not 450 < second - far < 800:
        check("a turn that follows soon after the next one hangs under it, and no other does", bool(hangs) == (second - far <= 450), (far, second, len(hangs)))
    tap(FOLLOW, 1)
    check("which brings back the next turn", until(lambda: card(NEXT_TURN), 20) and wait_gone(FOLLOW, 20))

    # The map moved by a finger. OsmAnd takes it back by itself after fifteen seconds
    finger.move((540, 1350, 540, 950), ms=400, hold=150)
    away = wait_for(FOLLOW, 12)
    shot("trip-moved")
    tap(FOLLOW, 1)
    check("a map that a finger moved has that button too", away and wait_gone(FOLLOW, 20), away)

    since = now()
    tap("Whole route", 1)
    whole = until(lambda: logged("Trip: the map shows all of the way that is left", since), 10)
    line = until(lambda: (lambda on: len(on) >= 25 and max(y for _, y in on) - min(y for _, y in on) >= 500 and on)(spots(screen(), ROUTE_LINE, (0, 480, 1080, 1900))), 60, every=3)
    shot("trip-whole")
    found = dump("trip-whole")
    # The pin comes with the names of the map, and those are the last that is drawn
    pins = until(red, 60, every=3)
    check("another button shows all of the way that is left, with its end", whole and line and pins and shown(found, FOLLOW), (line and len(line), pins))
    tap("Whole route", 1)
    check("and takes the map back", wait_gone(FOLLOW, 20))

    def head(found):
        """The time that is left, in the head of the sheet."""
        return next((n for n in shown(found, TIME, text_only=True) if bounds(n)[1] > 1900), None)
    def pull():
        at = head(nodes())
        # A node without children counts as false
        if at is None:
            return False
        sh("input tap {} {}".format(*middle(at)))
        return wait_for("Share trip", 15, text_only=True)
    raised = pull()
    time.sleep(2)
    shot("trip-raised")
    found = dump("trip-raised")
    turns = turns_listed(found)
    check("the sheet at the foot goes up at a tap, and has what else there is to do", raised and shown(found, "Search along the route", text_only=True)
          and not shown(found, "Leave out the next stop"), [n.get("text") for n in found if n.get("text")][:16])
    # What is rounded to a tenth of a mile can come out of order by half of that
    check("with all turns in a list, each with how far ahead it is", len(turns) >= 4 and all(b[2] >= a[2] - 100 for a, b in zip(turns, turns[1:])), turns)
    since = now()
    if len(turns) >= 3:
        sh(f"input tap 540 {turns[2][0]}")
    there = until(lambda: logged(moved_to, since), 15) and until(lambda: card(LATER_TURN), 20)
    time.sleep(2)
    third, says = card_says(nodes())
    check("a tap on one of them shows it", there and third is not None and abs(third - turns[2][2]) <= 150, (third, says, turns[2:3]))
    back(2)
    check("and Back goes back to the trip", until(lambda: card(NEXT_TURN), 20) and find("Stop navigation") and not find(FOLLOW))
    # A tap on public transport would leave this trip without a way. The last of the pills is beyond the edge of the screen
    opened = pull()
    pills = find("Share trip", text_only=True)
    if pills:
        finger.move((950, pills[1], 150, pills[1]), ms=400, hold=150)
        time.sleep(1)
    opened = opened and tap("Route options", 1, text_only=True) and until(lambda: shown(nodes(), "(Walking|Cycling).*"), 20)
    time.sleep(2)
    shot("trip-options")
    found = dump("trip-options")
    check("the directions of a trip have the ways to go along a road, and no journeys", opened and shown(found, "Driving.*") and not shown(found, "Public transport.*"),
          [n.get("text") or n.get("content-desc") for n in found if n.get("text") or n.get("content-desc")][:14])
    tap("Close", 2)
    wait_for("Stop navigation", 20)

    # The three signs are there for eight seconds, and a look at the screen takes some of them
    voice = find("Voice")
    def choices():
        if voice:
            sh("input tap {} {}".format(*voice))
        time.sleep(1)
        return nodes()
    def chosen(found):
        return [name for name in ("Say every turn", "Only warn", "Say nothing") if chip_on(found, name, text_only=False)]
    found = choices()
    first, signs = chosen(found), {n.get("content-desc"): middle(n) for n in shown(found, "Say every turn|Only warn|Say nothing")}
    shot("trip-voice")
    wait_gone("Only warn", 12)
    if len(signs) == 3:
        choices()
        sh("input tap {} {}".format(*signs["Only warn"]))
    gone = wait_gone("Only warn", 6)
    then = chosen(choices())
    wait_gone("Only warn", 12)
    if len(signs) == 3:
        choices()
        sh("input tap {} {}".format(*signs["Say every turn"]))
    check("the voice says every turn, warns only, or says nothing", len(signs) == 3 and first == ["Say every turn"] and gone and then == ["Only warn"], (first, then, sorted(signs)))
    wait_gone("Only warn", 12)

    locate(False)
    lost = wait_for("Waiting for your location", 45, text_only=True)
    shot("trip-lost")
    dump("trip-lost")
    locate(True)
    check("without a location the card says that it waits for one", lost and wait_gone("Waiting for your location", 40), lost)

    tap_for("Search along the route", "On the way")
    tap("Coffee", 1, text_only=True)
    listed = wait_for(AHEAD, 60)
    since = now()
    tap("Add a stop at .*", 1)
    added = until(lambda: logged(r"a stop is added to the trip, number (\d+)", since), 30)
    wait_for("Stop navigation", 30)
    time.sleep(4)
    tap("Stop navigation", 1)
    asks = wait_for("End the trip", 10, text_only=True)
    time.sleep(1)
    shot("trip-ask")
    found = dump("trip-ask")
    check("with a stop ahead the cross asks whether only that is meant", listed and added and asks and shown(found, "Leave out .+", text_only=True) and shown(found, "Stop navigation"),
          [n.get("text") for n in shown(found, "Leave out .+", text_only=True)])
    since = now()
    tap("Leave out .+", 1, text_only=True)
    left_out = until(lambda: logged("Trip: the next stop is left out", since), 10)
    time.sleep(6)
    shot("trip-left-out")
    found = dump("trip-left-out")
    check("the stop is left out, and the trip goes on", left_out and shown(found, "Stop navigation") and not shown(found, "End the trip"))
    tap("Stop navigation", 1)
    check("then the cross ends the trip at once", wait_for(SEARCH_BAR, 30) and not find("Stop navigation"))
    at_map()

@step("arrival", 660, "arrival-way arrival-there arrival-parked arrival-car-parks", extra=True)
def _():
    """The end of a trip by car, on a page of our own: where one is, how long it took, how far and how fast it was. The parking spot is kept at a tap, and car parks
    around there are a tap away. A trial drive moves the location."""
    at_map()
    opened = tap_for("Map layers", ENGINE)
    armed = opened and tap_for("Trial drive at the next Start", "Trial drive at the next Start: on")
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    open_gallery()
    locate(True)
    tap_for(SHEET, "Driving.*", text_only=True)
    wait_for(ROUTE, 90)
    since = now()
    going = tap_for("Start|Go", "Stop navigation", 30)
    tap("Whole route", 20)
    shot("arrival-way")
    tap("Follow again", 1)
    there = until(lambda: logged("Trip: the page at its end is there", since), 300, every=3)
    time.sleep(3)
    edge = (top_of(nodes(), "You have arrived", text_only=True) or 1750) - 80
    shows = there and until(lambda: screen().count(PIN_RED, (0, 150, 1080, edge)) > 900, 40)
    shot("arrival-there")
    found = dump("arrival-there")
    check("where the trip ends a page says so, with the name of the place", armed and going and there and shown(found, "You have arrived", text_only=True) and shown(found, "National Gallery.*", text_only=True)
          and shown(found, "Done", text_only=True), [n.get("text") for n in found if n.get("text")][:12])
    check("with the time, the distance and the speed of the trip", all(shown(found, name, text_only=True) for name in ("on the way", "in all", "on average"))
          and shown(found, TIME, text_only=True) and shown(found, FAR, text_only=True) and shown(found, r"[\d.,]+ mph", text_only=True))
    check("the map above the page shows the place, with its pin", shows, edge)
    check("nothing else of the trip is left, and nothing of the map without one is there yet", not shown(found, "Stop navigation") and not shown(found, SEARCH_BAR)
          and not shown(found, "Zoom (in|out)|Configure map|Map layers|My location"), [n.get("content-desc") for n in found if n.get("content-desc")])
    tap("I parked here", 1, text_only=True)
    kept = wait_for("Kept as your parking spot", 10, text_only=True)
    shot("arrival-parked")
    check("the place of the car is kept at a tap, and how long it may stay can be said", kept and logged("Trip: the place of the car is kept", since)
          and wait_for("Time limit or note", 5, text_only=True), kept)
    since = now()
    # "Time limit or note" has come before it
    pills = shown(nodes(), "Done", text_only=True)
    if pills:
        y = middle(pills[0])[1]
        finger.move((950, y, 250, y), ms=400, hold=150)
        time.sleep(1)
    tap("Car parks nearby", 1, text_only=True)
    listed = wait_for(PLACES, 60)
    pinned = pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    shot("arrival-car-parks")
    found = dump("arrival-car-parks")
    check("and the car parks around there are listed, with the trip over", listed and pinned and pinned[0] + pinned[1] >= 2 and shown(found, "Car parks") and not find("Stop navigation"),
          (pinned, [n.get("text") for n in shown(found, PLACES)]))
    at_map()

@step("parked car", 240, "car-card car-way car-sheet", extra=True)
def _():
    """The car that was left somewhere is the first card of the search page: a tap leads back to it on foot, and its pen opens its sheet. The step before this
    one has left it there ("arrival")."""
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    card = wait_for("Parked car", 20, text_only=True)
    says, _ = under(nodes(), "Parked car")
    time.sleep(1)
    shot("car-card")
    found = dump("car-card")
    check("the parked car is the first card of the page, with since when it is there", card and re.match(r"Since \d+:\d\d.*", says or "")
          and (top_of(found, "Parked car") or 9999) < (top_of(found, "Home", text_only=True) or 0), says)
    locate(True)
    led = tap_for("Parked car", ROUTE, 60, text_only=True)
    time.sleep(2)
    shot("car-way")
    found = dump("car-way")
    check("a tap on it leads back on foot", led and shown(found, "Walk", text_only=True), [n.get("text") for n in found if n.get("text")][:8])
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    wait_for("Parked car", 20, text_only=True)
    opened = tap_for("Change where the car is", SHEET, 30)
    time.sleep(2)
    shot("car-sheet")
    dump("car-sheet")
    check("its pen opens its sheet", opened)
    back()
    at_map()

@step("parking", 1080, "parking-here parking-car parking-limit parking-until parking-note parking-noted parking-notice parking-tapped parking-again parking-cleared parking-back parking-moved parking-stays", extra=True)
def _():
    """A tap on the dot of the location says where one is, and keeps the car there. Its sheet takes a time limit and a note, the phone tells when that time is nearly over, and "Clear" can be taken
    back, as can another place for the car. For its time to come the phone's clock goes ahead."""
    at_map()
    # Away from the car that an earlier step has left right at the dot, and which would be under the finger
    adb("emu", "geo", "fix", "-0.1265", "51.5055")
    locate(True)
    time.sleep(5)
    def alarms():
        """How many of Android's are set to wake it for that."""
        return len(re.findall(r"(?m)^\s+tag=\S*ParkingReceiver", sh("dumpsys alarm")))
    def at_dot():
        close_up()
        # A sign over the dot can hide it. It is in the middle then
        spot = dot() or (540, 1184)
        sh("input tap {} {}".format(*map(int, spot[:2])))
        return wait_for("Your location", 12, text_only=True)
    here = at_dot() or at_dot()
    time.sleep(3)
    shot("parking-here")
    found = dump("parking-here")
    check("a tap on the dot of the location opens its sheet, with no way there", here and shown(found, "Save parking", text_only=True) and not shown(found, WAY_THERE) and not shown(found, START_THERE),
          [n.get("text") for n in found if n.get("text")][:10])
    kept = tap_for("Save parking", "Parked car", 30, text_only=True)
    time.sleep(3)
    shot("parking-car")
    found = dump("parking-car")
    limit, note = "Set a time limit", "Level, bay, or what is near"
    check("the car is kept there, and its sheet comes half up, with what there is to note down", kept and shown(found, r"Since \d+:\d\d.*", text_only=True)
          and all(0 < (top_of(found, name, text_only=True) or 0) < SCREEN_FOOT - 100 for name in (limit, note)), [n.get("text") for n in found if n.get("text")][:12])
    check("it has the way there and \"Clear\", and neither a start nor a list to save it to", shown(found, WAY_THERE) and shown(found, "Clear", text_only=True) and not shown(found, START_THERE)
          and not shown(found, "Save|Saved"))

    # Two hours, as the wheels stand at first
    asked = tap_for(limit, "How long can it stay here\\?", 15, text_only=True)
    time.sleep(1)
    shot("parking-limit")
    found = dump("parking-limit")
    wheels = [wheel(found, name)[0] for name in ("Days", "Hours", "Minutes")]
    check("a time limit is set by three wheels", asked and wheels == ["0", "2", "00"] and shown(found, r"Until \d+:\d\d.*", text_only=True), wheels)
    tap("Set", 2, text_only=True)
    ends = wait_for(r"Until \d+:\d\d.*", 10, text_only=True)
    shot("parking-until")
    found = dump("parking-until")
    waking = alarms()
    check("then it says until when, and how long that is", ends and shown(found, r"(2 hr|1 hr 5\d min) left", text_only=True), [n.get("text") for n in shown(found, "(Until|.* left).*")])
    check("and Android is asked to wake the app before that", waking >= 2, waking)
    asked = tap_for(note, "Parking note", 15, text_only=True)
    time.sleep(1)
    type_text("level 3 bay 12")
    shot("parking-note")
    # The phone is turned, and back, before that is saved
    sh("settings put system accelerometer_rotation 0")
    for turn in (1, 0):
        sh(f"settings put system user_rotation {turn}")
        time.sleep(6)
    still = until(lambda: (field_text() or "").lower() == "level 3 bay 12", 15)
    check("what is being typed about the car outlives a turn of the phone", asked and still, field_text())
    if not still:
        tap_for(note, "Parking note", 15, text_only=True)
        type_text("level 3 bay 12")
    tap("Save", 2, text_only=True)
    noted = wait_for("(?i)level 3 bay 12", 10, text_only=True)
    shot("parking-noted")
    dump("parking-noted")
    check("a note is written down", asked and noted)

    # Its time has come: the clock goes to a quarter of an hour before the end. A phone that is awake hands an alarm over within a minute or so.
    # The car's sheet is closed before that, or a tap that leads nowhere would not be seen, and OsmAnd's own search is open, which is a window over the map
    theirs = their_search()
    sh("input keyevent HOME")
    time.sleep(3)
    with later(hours=1.75):
        there = until(lambda: notices("mapsand_parking"), 150, every=5) or []
        title = said_by(there[0], "title") if there else None
        sh("cmd statusbar expand-notifications")
        time.sleep(5)
        shot("parking-notice")
        # The notice counts down by the second, and uiautomator has no list of a screen that never rests: the blue disc of its sign tells where it is
        seen = screen().middle_of((26, 111, 227), (40, 500, 220, 2200))
        if seen:
            sh(f"input tap {seen[0] + 300} {seen[1] + 60}")
        opened = seen and wait_for("(?i)level 3 bay 12", 40)
        sh("cmd statusbar collapse")
        time.sleep(2)
        shot("parking-tapped")
        dump("parking-tapped")
        told = [m[1] for m in logged(r"Parking: notice (\w+, \d+ min before the end)", "01-01 00:00:00.000")]
        gone = not notices("mapsand_parking")
        # Its sheet is open when the next one is tapped, and somebody has moved the map meanwhile
        was = screen()
        finger.move((540, 700, 540, 1000), ms=500, hold=300)
        time.sleep(3)
        away = screen()
        sh("input keyevent HOME")
        time.sleep(3)
        sh(f"am start -n {PKG}/net.osmand.plus.activities.MapActivity -a net.osmand.plus.mine.PARKED_CAR")
        time.sleep(8)
        shot("parking-again")
        back_at = screen()
        apart, same = was.change(away, ABOVE_SHEET), was.change(back_at, ABOVE_SHEET)
    check("the phone tells before the time is over", len(there) == 1 and re.match(r"Parking until \d+:\d\d", title or "") and seen and len(told) == 1, (title, told))
    check("a tap on that leads to the car, with its note, over OsmAnd's own search as well", theirs and opened and find("Parked car") and gone, (bool(theirs), bool(opened)))
    check("and the map goes back to the car where its sheet is open already", same < apart / 3, (round(apart, 2), round(same, 2)))

    def kept_as_it_was():
        """What the search page says of the car, and whether its sheet still has the note and the time."""
        tap_for(SEARCH_BAR, SEARCH_PAGE)
        card = wait_for("Parked car", 20, text_only=True)
        says, _ = under(nodes(), "Parked car")
        tap_for("Change where the car is", SHEET, 30)
        same = wait_for("(?i)level 3 bay 12", 10, text_only=True) and find(r"Until \d+:\d\d.*")
        return card and re.match(r"Until \d+:\d\d.*", says or "") and same, says
    cleared = tap_for("Clear", "Parking spot cleared", 15, text_only=True)
    shot("parking-cleared")
    back_again = cleared and tap_for("Undo", SEARCH_BAR, 5)
    time.sleep(1)
    there, says = kept_as_it_was()
    shot("parking-back")
    dump("parking-back")
    check("\"Clear\" takes the car away, and \"Undo\" has it back with its time and its note", cleared and back_again and there, says)

    # The car is parked somewhere else, or it was only a slip
    at_map()
    adb("emu", "geo", "fix", "-0.1240", "51.5065")
    time.sleep(5)
    here = at_dot() or at_dot()
    with time_to_act(60):
        moved_ = tap_for("Save parking", "Parking spot moved here", 30, text_only=True)
        time.sleep(3)
        shot("parking-moved")
        found = dump("parking-moved")
        bare = shown(found, limit, text_only=True) and shown(found, note, text_only=True) and not shown(found, r"Until \d+:\d\d.*")
        undone = tap("Undo", 3, text_only=True) and wait_gone("Save parking|Parked car", 15)
    there, says = kept_as_it_was()
    shot("parking-stays")
    dump("parking-stays")
    check("a car that is parked elsewhere has no time limit and no note there, and \"Undo\" has the place before back with both", here and moved_ and bare and undone and there,
          (here, moved_, bool(bare), undone, says))
    tap_for("Clear", "Parking spot cleared", 15, text_only=True)
    time.sleep(1)
    left = alarms()
    check("and nobody is told of a car that is gone", left == 0, left)
    adb("emu", "geo", "fix", "-0.1276", "51.5072")
    at_map()

def notices(channel):
    """The app's notifications of that channel as the phone has them now: what it says of each, up to the next one."""
    parts = re.split(r"(?=NotificationRecord\()", sh("dumpsys notification --noredact").split("mArchive=")[0])
    return [part for part in parts if f"pkg={PKG} " in part and f"channel={channel} " in part]

def said_by(notice, what):
    """Its title, or its text."""
    found = re.search(rf"android\.{what}=\w*String \((.*)\)", notice)
    return found[1] if found else None

@step("trip notice", 600, "notice-status notice-shade notice-lock notice-away notice-there notice-end", extra=True)
def _():
    """The next turn without the app on the screen: in the status bar, above all other notifications and on the lock screen. Android has a place for such
    ones since its version 16, and there the notification is one of our own. A trial drive moves the location."""
    newer = float(sh("getprop ro.build.version.sdk").strip() or 0) >= 36
    title = r"[\d.,]+ (yd|mi|ft|m|km) · .+"
    def begin(trial):
        at_map()
        if trial:
            tap_for("Map layers", ENGINE) and tap_for("Trial drive at the next Start", "Trial drive at the next Start: on")
            back()
            until(lambda: shown(nodes(), SEARCH_BAR), 15)
        open_gallery()
        locate(True)
        tap_for(SHEET, "Driving.*", text_only=True)
        return wait_for(ROUTE, 90) and tap_for("Start|Go", "Stop navigation", 30)
    begun = begin(True)
    since = now()
    if not newer:
        there = until(lambda: notices("osmand_background_service"), 20)
        for name in ("notice-status", "notice-shade", "notice-lock", "notice-away", "notice-there", "notice-end"):
            shot(name)
        check("before Android 16 OsmAnd's own notification stays", begun and there and not notices("mapsand_trip"), len(there or []))
        tap_for("Stop navigation", SEARCH_BAR, 30)
        return
    there = until(lambda: [n for n in notices("mapsand_trip") if re.fullmatch(title, said_by(n, "title") or "")], 30)
    check("a trip has a notification that says how far it is to the next turn", begun and there and len(there) == 1, there and [said_by(there[0], "title"), said_by(there[0], "text")])
    say("what the phone knows of it", there and there[0][:3000])
    sh("input keyevent 3")
    time.sleep(6)
    shot("notice-status")
    now_there = notices("mapsand_trip")
    check("the phone gives it the place of those that go on", now_there and re.search("PROMOTED_ONGOING|flags=0x[0-9a-f]*4[0-9a-f]{4}\\b", now_there[0]),
          now_there and re.findall(r"flags=\S+", now_there[0])[:1])
    sh("cmd statusbar expand-notifications")
    time.sleep(4)
    shot("notice-shade")
    found = dump("notice-shade")
    check("above the others it has the turn, when one is there, and End", shown(found, title) and shown(found, "Arrive .*") and shown(found, "End"),
          [n.get("text") for n in found if n.get("text")][:20])
    first = notices("mapsand_trip")
    later = until(lambda: [n for n in notices("mapsand_trip") if first and said_by(n, "title") != said_by(first[0], "title")], 60)
    check("it goes on with the drive", later, [said_by(n, "title") for n in (first + (later or []))])
    sh("cmd statusbar collapse; input keyevent 223")
    time.sleep(3)
    sh("input keyevent 224")
    time.sleep(4)
    shot("notice-lock")
    dump("notice-lock")
    sh("wm dismiss-keyguard; input keyevent 82")
    time.sleep(3)
    # Swiped away it stays away as long as the trip goes on
    sh("cmd statusbar expand-notifications")
    time.sleep(4)
    at = find(title)
    if at:
        finger.move((250, at[1], 1060, at[1]), ms=250)
    gone = until(lambda: not notices("mapsand_trip"), 15)
    time.sleep(12)
    shot("notice-away")
    dump("notice-away")
    check("swiped away it does not come back", at and gone and not notices("mapsand_trip"), at)
    sh("cmd statusbar collapse")
    arrived = until(lambda: [n for n in notices("mapsand_trip") if said_by(n, "title") == "You have arrived"], 300, every=5)
    sh("cmd statusbar expand-notifications")
    time.sleep(4)
    shot("notice-there")
    dump("notice-there")
    check("at the end it says so", arrived, arrived and said_by(arrived[0], "text"))
    sh("cmd statusbar collapse")
    launch(4)
    if find("Stop navigation"):
        tap_for("Stop navigation", SEARCH_BAR, 30)
    # The next trip has it again, and its button ends that
    begun = begin(False)
    there = until(lambda: [n for n in notices("mapsand_trip") if re.fullmatch(title, said_by(n, "title") or "")], 30)
    sh("input keyevent 3; cmd statusbar expand-notifications")
    time.sleep(5)
    shot("notice-end")
    dump("notice-end")
    ended = tap("End", 3, text_only=True) and until(lambda: not notices("mapsand_trip"), 20)
    sh("cmd statusbar collapse")
    launch(4)
    check("End ends the trip", begun and there and ended and wait_for(SEARCH_BAR, 30) and not find("Stop navigation"), (bool(there), bool(ended)))

# "0.6 mi ahead · 200 yd off your route", and once it is known what a stop there costs "+4 min · 0.6 mi ahead"
AHEAD = (r"(?:(?P<cost>\+(?:\d+ hr ?)?(?:\d+ min)?|On your way) · )?(?P<far>[\d.,]+) (?P<unit>yd|mi) ahead"
         r"(?: · (?:on your route|[\d.,]+ (?:yd|mi) off your route))?")

def ahead(found):
    """How far ahead the rows tell that their places are, in yards, from the top."""
    lines = [re.fullmatch(AHEAD, n.get("text") or "") for n in found]
    return [float(m["far"].replace(",", "")) * (1760 if m["unit"] == "mi" else 1) for m in lines if m]

def costs(found):
    """How many minutes more the rows tell that the trip takes with a stop there, None for a row that does not tell it yet, and where each of them is."""
    lines = [(re.fullmatch(AHEAD, n.get("text") or ""), middle(n)) for n in found]
    return [(lasts(m["cost"]) if m["cost"] else None, at) for m, at in lines if m]

def costs_told(seconds=60):
    """All rows on the screen tell it. The emulator works out one after the other."""
    def told():
        rows_ = costs(nodes())
        return rows_ and all(cost is not None for cost, _ in rows_)
    return until(told, seconds, every=2)

def left(found):
    """How long the trip still takes, in minutes, and how far it is, in yards: by the head of the sheet at its foot."""
    time_ = next((n.get("text") for n in shown(found, TIME, text_only=True) if bounds(n)[1] > 1900), None)
    far = next((m for m in (re.match(r"([\d.,]+) (yd|mi) · ", n.get("text") or "") for n in found) if m), None)
    return lasts(time_) if time_ else None, far and float(far[1].replace(",", "")) * (1760 if far[2] == "mi" else 1)

def in_order(far):
    """What is rounded to a tenth of a mile can come out of order by half of that."""
    return len(far) >= 3 and all(b >= a - 100 for a, b in zip(far, far[1:]))

@step("along route", 480, "along-button along-kinds along-list along-stop along-typed along-place along-over", extra=True)
def _():
    """What Google Maps has behind the magnifier of a trip: places along what is left of the route, in the order in which
    the trip comes by them, each with how far ahead it is and how far off the route, and a button that makes it a stop."""
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    # The trip begins from the sheet of the place, as soon as the route is there
    ready = wait_for(r".*King.s Cross.*", 60) and wait_for("Start", 20, text_only=True)
    locate(True)
    going = tap("Start", 1, text_only=True) and wait_for("Stop navigation", 90)
    there = wait_for("Search along the route", 30)
    time.sleep(2)
    shot("along-button")
    before, _ = left(dump("along-button"))
    check("Start on the sheet of a place begins the trip there", ready and going, (ready, going))
    check("a trip has a button for the search along its route", there)
    opened = tap_for("Search along the route", "On the way")
    time.sleep(1)
    shot("along-kinds")
    found = dump("along-kinds")
    check("it begins with what one stops for on the way", opened and shown(found, "Petrol stations") and shown(found, "Coffee"))
    since = now()
    tap("Coffee", 1, text_only=True)
    listed = wait_for(AHEAD, 60)
    pinned = pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    told = costs_told()
    shot("along-list")
    found = dump("along-list")
    far = ahead(found)
    check("places along the route are listed in the order in which the trip comes by them",
          listed and in_order(far) and pinned and pinned[3] >= 3, (far, pinned))
    check("over the map with the route, below the next turn", coloured(ROUTE_LINE, ABOVE_LIST) >= 300
          and not shown(found, "Stop navigation") and shown(found, "Coffee", text_only=True), coloured(ROUTE_LINE, ABOVE_LIST))
    longer = costs(found)
    check("each says how much longer the trip takes with a stop there", told and len(longer) >= 3 and all(cost <= 20 for cost, _ in longer), [cost for cost, _ in longer])
    # The one that costs the most becomes a stop, and the map is that of the trip again
    cost, at = max(longer, key=lambda row: row[0] or 0) if longer else (None, (540, 1500))
    since = now()
    button = min(shown(found, "Add a stop at .*"), key=lambda n: abs(middle(n)[1] - at[1]), default=None)
    if button is not None:
        sh("input tap {} {}".format(*middle(button)))
    added = until(lambda: logged(r"a stop is added to the trip, number (\d+)", since), 30)
    again = wait_for("Stop navigation", 30)
    time.sleep(8)
    shot("along-stop")
    after, _ = left(dump("along-stop"))
    check("a place of the list becomes a stop, and the trip goes on", added and added[-1][1] == "1" and again
          and not find(AHEAD), (added and added[-1][0], again))
    check("which takes as much longer as the list said", None not in (cost, before, after) and abs(after - before - cost) <= 1, (before, cost, after))
    # By a name that several have
    tap_for("Search along the route", "On the way")
    page = tap_for("Search along the route", "More search options", text_only=True)
    written = type_text("tesco")
    enter()
    listed = wait_for(AHEAD, 60)
    time.sleep(2)
    shot("along-typed")
    found = dump("along-typed")
    names_ = [n.get("text") for n in found if n.get("text") and bounds(n)[0] == 42 and re.search("Tesco", n.get("text"))]
    check("a name finds those that go by it along the route", page and written and listed and len(names_) >= 2, names_[:4])
    # One of them, as a sheet: a stop before all else
    spot_ = [middle(n) for n in found if n.get("text") in names_[1:2]]
    if spot_:
        sh("input tap {} {}".format(*spot_[-1]))
    pill = wait_for("Add stop", 30, text_only=True) and wait_for(SHEET, 10, text_only=True)
    time.sleep(2)
    shot("along-place")
    found = dump("along-place")
    pills = sorted((bounds(n)[0], n.get("text")) for n in shown(found, "Add stop|Directions", text_only=True))
    check("the sheet of a place offers it as a stop first", pill and [text for _, text in pills][:2] == ["Add stop", "Directions"], pills)
    back(3)
    listed = wait_for(AHEAD, 20)
    back(2)
    over = wait_for("Stop navigation", 30)
    time.sleep(6)
    shot("along-over")
    dump("along-over")
    check("Back leaves the place, then the list, and the trip goes on", listed and over and not find(AHEAD), (listed, over))
    if not find("Stop navigation"):
        # One Back too many leaves the app, and a trip that goes on is in the way of all that follows
        launch(4)
    end_trip()

@step("along parts", 400, "parts-list parts-end parts-soon", extra=True)
def _():
    """On a longer trip the list of the places along the route has chips for its beginning, its middle and its end. One of them at a time is on, and the map goes
    to that part of the way."""
    follow("geo:51.4713,-0.4524?q=51.4713,-0.4524(Heathrow)")
    ready = wait_for("Heathrow", 60) and wait_for("Start", 30, text_only=True)
    locate(True)
    going = tap("Start", 1, text_only=True) and wait_for("Stop navigation", 120)
    time.sleep(4)
    lasts_, whole = left(nodes())
    tap_for("Search along the route", "On the way")
    since = now()
    tap("Petrol stations", 1, text_only=True)
    listed = wait_for(AHEAD, 60)
    offered = wait_for("Near the end", 10, text_only=True)
    pins_drawn(since)
    wait_map(ABOVE_LIST, 40)
    shot("parts-list")
    found = dump("parts-list")
    chips = [n.get("text") for n in shown(found, "Soon|Halfway|Near the end", text_only=True)]
    check("a longer trip has chips for its parts", ready and going and whole and lasts_ >= 30 and listed and offered and chips == ["Soon", "Halfway", "Near the end"],
          (lasts_, whole, chips))
    whole = whole or 1
    before = screen()
    tap("Near the end", 1, text_only=True)
    far = until(lambda: (lambda all_: all_ and min(all_) >= whole * 0.62 and all_)(ahead(nodes())), 15)
    moved = until(lambda: screen().change(before, ABOVE_LIST) >= 0.2, 45, every=3)
    shot("parts-end")
    dump("parts-end")
    check("one of them leaves the places in that part, and the map goes there", far and moved, (far, moved))
    before = screen()
    tap("Soon", 1, text_only=True)
    near = until(lambda: (lambda all_: all_ and max(all_) <= whole * 0.38 and all_)(ahead(nodes())), 15)
    moved = until(lambda: screen().change(before, ABOVE_LIST) >= 0.2, 45, every=3)
    told = costs_told()
    shot("parts-soon")
    dump("parts-soon")
    check("another takes its place", near and moved and told, (near, moved, told))
    tap("Soon", 1, text_only=True)
    again = until(lambda: len(ahead(nodes())) >= 3, 15)
    check("a second tap brings all of them back", again)
    back(2)
    wait_for("Stop navigation", 30)
    if not find("Stop navigation"):
        launch(4)
    end_trip()

@step("planned stop", 400, "stop-kinds stop-list stop-added stop-second", extra=True)
def _():
    """A stop of a trip that is only planned: what one stops for is offered, its places are those along the route in the order
    in which the trip comes by them, and each stop takes its place among those that are there."""
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    def add(kind, shots):
        """Adds a stop from the list for the kind: the last of those in view, or the first."""
        since = now()
        before, _ = big_time(nodes())
        page = tap_for("Add stops", "Choose on map", 20)
        time.sleep(1)
        if shots:
            shot("stop-kinds")
        offered = dump("stop-kinds")
        def take():
            # They stand in one row, and the last ones past the screen's edge
            for _ in range(6):
                chips = find("Petrol stations|EV charging|Car parks|Toilets|Coffee|Takeaways", text_only=True)
                if find(kind, text_only=True) or not chips:
                    break
                sh(f"input swipe 950 {chips[1]} 350 {chips[1]} 250")
                time.sleep(1)
            tap(kind, 1, text_only=True)
            return wait_for(AHEAD, 60)
        listed = take()
        time.sleep(2)
        back(1)
        if not find(AHEAD):
            # There was no keyboard to put away
            tap_for("Add stops", "Choose on map", 20)
            take()
        costs_told()
        found = dump("stop-list")
        if shots:
            shot("stop-list")
        rows_ = costs(found)
        cost, at = rows_[-1 if shots else 0] if rows_ else (None, None)
        if at:
            sh("input tap {} {}".format(*at))
        chosen = until(lambda: logged(r"a place is chosen as a point of the route, INTERMEDIATE, number (\d+)", since), 20)
        until(closed, 20)
        wait_for(ROUTE, 90)
        time.sleep(3)
        after, _ = big_time(nodes())
        said.append((before, cost, after))
        return page, offered, ahead(found) if listed else [], chosen[-1][1] if chosen else None
    said = []
    page, offered, far, number = add("Coffee", True)
    wait_map(ABOVE_SHEET, 40)
    shot("stop-added")
    found = dump("stop-added")
    check("a stop is asked for with what one stops for on the way", page and shown(offered, "Petrol stations")
          and shown(offered, "EV charging"))
    check("its places are those along the planned route, in the order in which the trip comes by them", in_order(far), far)
    points = card(found)
    check("the one that is tapped becomes a stop of the route", number == "1" and len(points) == 3 and not re.match(r"\d+ stops?: ", points[1]), (number, points))
    # One before it goes before it: OsmAnd puts each behind the others
    _, _, far, number = add("Toilets", False)
    wait_map(ABOVE_SHEET, 40)
    shot("stop-second")
    points = card(dump("stop-second"))
    check("a stop that the trip comes by earlier goes before the first", far and number == "1" and len(points) == 3 and points[1].startswith("2 stops: "), (far, number, points))
    check("each makes the trip as much longer as its row said", len(said) == 2 and all(None not in told and abs(told[2] - told[0] - told[1]) <= 1 for told in said), said)
    # Directions to another place are directions to that alone: OsmAnd asks whether these stops are to stay
    follow("geo:51.5194,-0.1270?q=51.5194,-0.1270(British Museum)")
    wait_for("British Museum.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    there = wait_for(ROUTE, 90)
    time.sleep(2)
    found = dump("stop-left")
    check("new directions leave the stops of the ones before behind", there and len(card(found)) == 2 and not shown(found, ".*intermediate.*"), card(found))
    tap("Close", 3)
    at_map()

@step("other routes", 430, "other-routes other-route-taken time-taken ways-listed way-taken whole-route route-steps route-step other-walks")
def _():
    # Trafalgar Square to King's Cross: far enough for more than one way to go
    since = now()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    # The app looks for them once the route is there
    count = until(lambda: logged(r"Other routes: (\d+) in (\d+) ms", since), 60)
    # OsmAnd's own renderer brings them, and the arrows on the route, once the tabs' times are worked out (run 52177532178)
    until(lambda: coloured(OTHER_ROUTE, ABOVE_WAYS) >= 1000, 40 if on_engine() else 110)
    shot("other-routes")
    seen, found = screen(), dump("other-routes")
    # Between the card with the start and the destination and the sheet, whose shadow turns a road into a grey route
    map_above = (0, CARD_FOOT, 1080, (top_of(found, "Drive", text_only=True) or 1760) - 110)
    grey, blue = spots(seen, OTHER_ROUTE, map_above), spots(seen, ROUTE_LINE, map_above)
    check("grey routes beside the best one", count and int(count[-1][1]) >= 1 and len(grey) >= 30 and blue,
          f"{count[-1][0] if count else 'none logged'}, {len(grey)} spots")
    # The sheet, as Google Maps has it: a time on each tab, worked out once the route is there, and what there is to know of
    # the way that is chosen. The others are on the map with their times, and in the list once the sheet is pulled up
    times = until(lambda: [t for t in [tab_times(nodes())] if set(t) >= set(MODES[:3])], 120, every=3)
    times = times[0] if times else tab_times(nodes())
    check("the tabs tell how long the trip takes by car, on foot and by bicycle", set(times) >= set(MODES[:3]), times)
    if on_engine():
        said = engine_said(r"times of ways on the map, (\d+)", since)
        bubble = coloured([CHOSEN], map_above)
        check("each way has its time on the map", said and count and int(said[-1][1]) == int(count[-1][1]) + 1 and bubble >= 1500,
              f"{said[-1][0] if said else 'not logged'}, {bubble} of the route's own")
    taken = False
    # The line of a route is thick: a road or a sign of the map that has its colour somewhere is not
    all_grey = set(grey)
    # The round buttons lie over the map at its right side
    thick = [(x, y) for x, y in grey if x < 860
             and sum((x + dx, y + dy) in all_grey for dx in range(-12, 13, 6) for dy in range(-12, 13, 6)) >= 10]
    if thick and blue:
        # Where it is furthest from the route
        x, y = max(thick[::3], key=lambda g: min((g[0] - b[0]) ** 2 + (g[1] - b[1]) ** 2 for b in blue[::3]))
        sh(f"input tap {x} {y}")
        taken = until(lambda: logged("Other route chosen", since), 20) and until(
            lambda: any(abs(a - x) <= 12 and abs(b - y) <= 12 for a, b in spots(screen(), ROUTE_LINE, map_above)), 40)
    shot("other-route-taken")
    dump("other-route-taken")
    check("a tap on a grey route takes it", taken)
    if on_engine():
        # And one on the time of another way on the map: a white bubble, the way that is taken has a blue one
        time.sleep(3)
        white = until(lambda: bubbles(screen(), map_above), 20)
        taken, asked, at = False, now(), white[0] if white else None
        if at:
            sh("input tap {} {}".format(*at))
            taken = until(lambda: logged("Other route chosen", asked), 20)
        time.sleep(3)
        check("a tap on the time of another way takes it", taken, at)
    shot("time-taken")
    # The list under them. A tap on a row takes that way, and the one that was chosen before is in the list then
    pull_up((540, 1830, 540, 830), "Driving")
    time.sleep(2)
    found = dump("ways-listed")
    shot("ways-listed")
    listed, before = ways(found), [n.get("text") for n in shown(found, ROUTE, text_only=True)]
    check("the other ways to go are listed with their times", count and len(listed) == int(count[-1][1])
          and all(any(re.fullmatch(TIME, text) for text in says) for _, says in listed), [says for _, says in listed])
    taken, asked = False, now()
    if listed:
        sh("input tap {} {}".format(*listed[0][0]))
        taken = until(lambda: logged("Other route chosen", asked), 20) and until(
            lambda: [n.get("text") for n in shown(nodes(), ROUTE, text_only=True)] not in ([], before), 20)
    time.sleep(2)
    shot("way-taken")
    found = dump("way-taken")
    check("a tap on a way in the list takes it, and the sheet tells of that one", taken and ways(found) != listed,
          f"{before} to {[n.get('text') for n in shown(found, ROUTE, text_only=True)]}")
    # Down again, by its handle
    for _ in range(3):
        if (top_of(nodes(), "Drive", text_only=True) or 0) >= 1650:
            break
        at = find("Drive", text_only=True)
        if at:
            finger.move((at[0] + 250, at[1], at[0] + 250, at[1] + 900), ms=400, hold=150)
        time.sleep(2)
    # A tap on the map that is on none of them leaves the whole of it to the route, and the next one brings the sheet
    # back; so does Back. On the name of a place or of a part of the town it opens that: then beside it
    beside, whole = tap_beside(WAYS), []
    if beside:
        back(1)
        wait_for(WAYS, 20)
    else:
        beside = (60, 900)
    for bring in (lambda: sh("input tap {} {}".format(*beside)), lambda: back(1)):
        sh("input tap {} {}".format(*beside))
        gone = wait_gone(WAYS, 20)
        time.sleep(2)
        found = dump("whole-route")
        shot("whole-route")
        bare = (not any(shown(found, name) for name in (SEARCH_BAR, SWAP, "Zoom in", "Zoom out"))
                and coloured(ROUTE_LINE, (0, 330, 1080, 2200)) >= 300)
        bring()
        whole.append(bool(gone and bare and wait_for(WAYS, 20)))
        wait_map(ABOVE_WAYS, 20)
    check("a tap beside the sheet leaves the whole map to the route, the next tap or Back brings the sheet back",
          all(whole), whole)
    # The steps under them. A tap on one shows its turn on the map, and Back leads to the list again
    opened = tap_for("Steps", "Head (north|south|east|west).*", 20)
    time.sleep(3)
    shot("route-steps")
    found = dump("route-steps")
    turns = shown(found, STEP, text_only=True)
    check("the steps of the route are listed, the way to set off first",
          opened and len(turns) >= 4 and turns[0].get("text").startswith("Head "), [n.get("text") for n in turns[:6]])
    if len(turns) >= 3:
        words, high = turns[2].get("text"), bounds(turns[2])[1]
        sh("input tap {} {}".format(*middle(turns[2])))
        one = wait_for(r"Step 3 of \d+", 20, text_only=True)
        wait_map(STEP_MAP, 40)
        shot("route-step")
        found = dump("route-step")
        away = off_route(STEP_MAP)
        check("a tap on a step shows its turn on the map", one and shown(found, re.escape(words), text_only=True) and not shown(found, WAYS) and away is not None and away <= 60, (bool(one), away))
        back(1)
        again_ = until(lambda: [y for y in [top_of(nodes(), re.escape(words), text_only=True)] if y and abs(y - high) <= 12], 20)
        check("Back leads to the list, where it was", again_ and find(WAYS), (high, again_))
    if on_engine():
        # On foot the ways are rows of dots, the others too: their dots were not drawn at all, for a mistake in the style
        since = now()
        tap_for("Walking.*", "Walk", 30)
        count = until(lambda: logged(r"Other routes: (\d+) in (\d+) ms", since), 60)
        until(lambda: coloured(OTHER_WALK, ABOVE_WAYS) >= 60, 40)
        shot("other-walks")
        grey = coloured(OTHER_WALK, ABOVE_WAYS)
        check("the other ways on foot are rows of grey dots", count and (int(count[-1][1]) == 0 or grey >= 60), (count and count[-1][0], grey))
    else:
        shot("other-walks")
    # An open directions sheet would stay over the next link's place
    tap("Close", 3)
    at_map()

# What one rides on by bicycle, in a line and in the key of its bar; and where there is a lane or a path in the colours of the map, by day and by night
ON_ROADS = r"(Stairs · )?(No cycle lanes|\d+% (cycle lanes|lanes and paths))( · [\d.,]+ (mi|yd|ft) main roads)?"
OF_ROADS = r"(Cycle lanes|Paths|Smaller streets|Main roads) (\d+)%"
MARKS = "More cycle lanes|Fewer main roads|Flatter|No stairs"
LANES, LANES_DARK = [(0x18, 0x80, 0x38)], [(0x1f, 0x8f, 0x45)]

@step("step by step", 960, "step-first step-next step-swiped step-moved step-turned step-dark step-walk step-heights step-list", extra=True)
def _():
    """Whoever sets off from somewhere else can go through the way beforehand: one turn after the other from close by, with an arrow through it, by two buttons or by a finger on the words. On foot and
    by bicycle the heights are at the foot, and a finger along them takes the map along the way."""
    def at(number):
        return wait_for(rf"Step {number} of \d+", 20, text_only=True)
    def number():
        told = [re.fullmatch(r"Step (\d+) of (\d+)", n.get("text", "")) for n in nodes()]
        return next(((int(m[1]), int(m[2])) for m in told if m), None)
    def can(name):
        """The name of a button is on a node of its own, which is never off: the button around it is."""
        found = nodes()
        hits = shown(found, name)
        if not hits:
            return False
        x, y = middle(hits[0])
        return not any(left <= x <= right and top <= y <= foot for left, top, right, foot in (bounds(n) for n in found if n.get("enabled") == "false"))
    # King's Cross to the British Museum
    follow("https://www.google.com/maps/dir/?api=1&origin=51.5308,-0.1238&destination=51.5194,-0.1270&travelmode=driving")
    opened = wait_for(ROUTE, 120)
    until(lambda: find("Preview", text_only=True), 20)
    since = now()
    first = tap_for("Preview", r"Step 1 of \d+", 20, text_only=True)
    wait_map(STEP_MAP, 40)
    shot("step-first")
    found = dump("step-first")
    away = off_route(STEP_MAP)
    alone = not any(shown(found, name) for name in (WAYS, SWAP, "Map layers", "Back to menu"))
    # The ring of the start is in the middle there, and the line begins under it
    check("from elsewhere the way can be looked at step by step", opened and first and shown(found, "Head .*", text_only=True) and alone and away is not None and away <= 250, (bool(opened), bool(first), alone, away))
    check("before the first step there is none", not can("Previous step") and can("Next step"))
    tap("Next step", 1)
    second = at(2)
    wait_map(STEP_MAP, 40)
    shot("step-next")
    dump("step-next")
    away = off_route(STEP_MAP)
    check("a button leads to the next turn, in the middle of the map", second and away is not None and away <= 60, (bool(second), away))
    if on_engine():
        check("an arrow goes through it", until(lambda: engine_said("draws the arrows at the route's turns, 1 in view", since), 10))
    finger.move((900, 430, 200, 430), ms=180)
    third = at(3)
    wait_map(STEP_MAP, 40)
    shot("step-swiped")
    dump("step-swiped")
    away = off_route(STEP_MAP)
    check("a finger on the words does so too", third and away is not None and away <= 60, (bool(third), away))
    # A tap beside the way does nothing, a finger moves the map, and a tap on the words brings it back
    sh("input tap 200 1000")
    time.sleep(2)
    still = at(3)
    finger.move((540, 1500, 540, 900), ms=500, hold=200)
    # The emulator draws the first picture of a map that a finger has moved some seconds late
    until(lambda: off_route(STEP_MAP) in (None, *range(61, 400)), 12)
    time.sleep(2)
    gone = off_route(STEP_MAP)
    shot("step-moved")
    sh("input tap 540 430")
    time.sleep(4)
    away = off_route(STEP_MAP)
    check("a tap on the map does nothing, and one on the words brings the turn back", still and (gone is None or gone > 60) and away is not None and away <= 60, (bool(still), gone, away))
    # Another app comes for a moment. And the phone is turned while the map is on its way to the next one
    sh("input keyevent 3")
    time.sleep(4)
    launch(3)
    stayed = at(3)
    sh("settings put system accelerometer_rotation 0")
    tap("Next step", 0)
    sh("settings put system user_rotation 1")
    time.sleep(6)
    wide = at(4)
    shot("step-turned")
    dump("step-turned")
    sh("settings put system user_rotation 0")
    time.sleep(6)
    upright = at(4)
    check("the page is still there after a look at another app, and on a phone that was turned", stayed and wide and upright, (bool(stayed), bool(wide), bool(upright)))
    tap("Previous step", 1)
    at(3)
    tap("Previous step", 1)
    before = at(2)
    whole = (number() or (0, 0))[1]
    for _ in range(whole):
        if not can("Next step"):
            break
        tap("Next step", 0.5)
    last = number()
    end = shown(nodes(), "Arrive at.*", text_only=True)
    check("the last one is where one arrives", before and last and last[0] == last[1] and end and not can("Next step"), last)
    back(1)
    check("Back leads to the directions", wait_for(WAYS, 20) and find("Preview", text_only=True) and find(ROUTE))
    tap("Close", 3)
    # From Kentish Town up to Highgate on foot
    follow("https://www.google.com/maps/dir/?api=1&origin=51.5504,-0.1406&destination=51.5713,-0.1491&travelmode=walking")
    wait_for(ROUTE, 120)
    until(lambda: shown(nodes(), ".*(Hilly|Some hills).*", text_only=True), 40)
    tap_for("Preview", r"Step 1 of \d+", 20, text_only=True)
    tap("Next step", 1)
    heights = wait_for(".*(Hilly|Some hills) · .*", 20, text_only=True)
    wait_map((0, 520, 1080, 1950), 40)
    shot("step-walk")
    found = dump("step-walk")
    foot = top_of(found, ".*(Hilly|Some hills) · .*", text_only=True) or 2100
    check("on foot the heights of the way are at the foot", heights and foot > 1900, foot)
    chart = foot + 160
    finger.move((120, chart, 760, chart), ms=1500, hold=300)
    along = number()
    middle_ = (540, (518 + foot - 40) // 2)
    dot = screen().middle_of(HOME_SIGN, (middle_[0] - 60, middle_[1] - 60, middle_[0] + 60, middle_[1] + 60))
    time.sleep(2)
    shot("step-heights")
    dump("step-heights")
    check("a finger along them takes the map along the way", along and along[0] > 3 and dot and math.hypot(dot[0] - middle_[0], dot[1] - middle_[1]) <= 30, (along, dot, middle_))
    sh("cmd uimode night yes")
    time.sleep(3)
    dark = screen().brightness((0, 180, 1080, 500)) < 90
    shot("step-dark")
    sh("cmd uimode night no")
    check("by night it is dark", dark)
    back(1)
    wait_for(WAYS, 20)
    # One in the list that one has to pull for
    tap_for("Steps", "Head .*", 20)
    finger.move((540, 1900, 540, 1100), ms=500, hold=300)
    time.sleep(1)
    turns = shown(dump("step-list"), STEP, text_only=True)
    shot("step-list")
    one = next((n for n in turns if bounds(n)[1] > 900), None)
    if one is not None:
        words, high = one.get("text"), bounds(one)[1]
        sh("input tap {} {}".format(*middle(one)))
        there = until(lambda: number() and shown(nodes(), re.escape(words), text_only=True) and not find(WAYS), 20)
        back(1)
        again_ = until(lambda: [y for y in [top_of(nodes(), re.escape(words), text_only=True)] if y and abs(y - high) <= 12], 20)
        check("so does a tap on a step in the list, which is where it was after Back", there and again_, (words, bool(there), high, again_))
    else:
        check("so does a tap on a step in the list, which is where it was after Back", False, [n.get("text") for n in turns])
    back(1)
    tap("Close", 3)
    at_map()

@step("trip points", 1100, "points-way points-menu points-list points-held points-moved points-changed points-dark points-added points-share points-phone points-folded points-offer points-icon points-set-off",
      extra=True)
def _():
    """The card of a trip's points, as in Google Maps: a menu for what else there is to do with the trip, and the points in a list in which a finger puts them in order. A trip is handed on in words with
    a link, and goes on the home screen, from where it begins with one tap."""
    global started, launched
    def points(*wanted, seconds=30):
        """Waits until the card has these."""
        return until(lambda: (lambda now_: len(now_) == len(wanted) and all(re.fullmatch(name, text, re.I) for name, text in zip(wanted, now_)) and now_)(card()), seconds)
    def choices():
        found = nodes()
        return [name for name in ("Route options", "Edit stops", "Time to leave or arrive", "Add to home screen", "Share directions") if shown(found, name, text_only=True)]
    phone, museum, tower, cross = "Your location", "British Museum", "Tower of London", "Kings Cross"
    # One of our own links: it has the names of all points
    follow("osmand.navigation:q=51.5309%2C-0.1233+%28Kings+Cross%29&profile=car&waypoints=51.5194%2C-0.1270+%28British+Museum%29%7C51.5081%2C-0.0759+%28Tower+of+London%29")
    opened = points(phone, f"2 stops: {museum}, {tower}", cross, seconds=120)
    routed = wait_for(ROUTE, 90, text_only=True)
    wait_map(ABOVE_WAYS, 40)
    shot("points-way")
    found = dump("points-way")
    check("a trip with two stops has both ends and the stops on its card, and nothing to turn it round", opened and routed and not shown(found, SWAP), card(found))
    tap("Trip menu", 1)
    offered = choices()
    shot("points-menu")
    dump("points-menu")
    check("the menu beside them has what there is to do with it", len(offered) >= 4 and offered[:3] == ["Route options", "Edit stops", "Time to leave or arrive"] and offered[-1] == "Share directions", offered)
    since = now()
    tap("Edit stops", 1, text_only=True)
    listed = points(phone, museum, tower, cross)
    time.sleep(2)
    shot("points-list")
    found = dump("points-list")
    whole = all(shown(found, f"{what} {name}") for what in ("Move", "Remove") for name in (phone, museum, tower, cross)) and shown(found, "Add stop", text_only=True) and shown(found, "Done", text_only=True)
    check("its points come in a list, each with something to take it by and a cross", listed and whole and logged(r"the points of the trip can be put in order, 4 of them", since), card(found))

    # The Tower before the museum, with a look at it while the finger has it
    since = now()
    grip = find(f"Move {tower}")
    if grip:
        x, y = grip
        moving = threading.Thread(target=lambda: finger.move((x, y, x, y - 140), ms=700, hold=5000), daemon=True)
        moving.start()
        time.sleep(3)
        shot("points-held")
        moving.join()
    moved = points(phone, tower, museum, cross)
    time.sleep(1)
    again_ = wait_for(ROUTE, 90, text_only=True)
    wait_map((0, 950, 1080, 1640), 40)
    shot("points-moved")
    dump("points-moved")
    check("a finger takes one before another, and the way goes by them so", grip and moved and again_ and logged("point 3 of the trip becomes number 2", since), (moved or card(), bool(again_)))
    since = now()
    tap(f"Remove {museum}", 1)
    check("a cross takes one out", points(phone, tower, cross) and logged("point 3 of the trip is taken out", since), card())
    # Another place for the stop that is left
    since = now()
    asked_ = tap_for(tower, "Choose a stop", 20, text_only=True)
    type_text("covent garden")
    first = row(".*Covent Garden.*", 40)
    if first:
        tap_row(re.escape(first[0]))
    changed = points(phone, ".*Covent Garden.*", cross)
    shot("points-changed")
    dump("points-changed")
    check("a tap on a stop asks for another place in its stead", asked_ and first and changed and logged("a place is chosen as point 2 of the trip$", since), changed or card())
    sh("cmd uimode night yes")
    time.sleep(3)
    shot("points-dark")
    dark = screen().brightness((60, 170, 1020, 500)) < 110
    sh("cmd uimode night no")
    check("by night it is dark", dark)
    # One more, from under the pin on the map
    since = now()
    tap_for("Add stop", "Choose on map", 20, text_only=True)
    pinned = tap_for("Choose on map", "Select", 30, text_only=True)
    time.sleep(2)
    tap("Select", 1, text_only=True)
    added = points(phone, ".*Covent Garden.*", cross, "(?!Looking up).+", seconds=60)
    again_ = wait_for(ROUTE, 90, text_only=True)
    shot("points-added")
    dump("points-added")
    check("a further one is where the trip ends from then on", pinned and added and again_ and logged("a place is chosen as point 4 of the trip, behind the others", since), added or card())

    # In words, with a link. Where the phone is stays with the phone
    def shared():
        return until(lambda: [n.get("text") for n in nodes() if "openstreetmap.org/directions" in n.get("text", "")], 25)
    tap("Trip menu", 1) or tap("Done", 1, text_only=True) and tap("Trip menu", 1)
    tap("Share directions", 2, text_only=True)
    told = shared()
    shot("points-share")
    dump("points-share")
    text = told[0] if told else ""
    check("it can be handed on in words with each of its steps and one link, which does not tell where the phone is",
          text.startswith("Directions to ") and "Covent Garden" in text and re.search(r"(?m)^1\. ", text) and text.count("http") == 1 and "route=;" in text and "51.5072" not in text,
          (text[:160], text[-200:]))
    back(2)
    wait_for(WAYS, 20)

    # The phone's place as a stop: then there is nothing to set off on from here
    since = now()
    tap_for("Trip menu", "Edit stops")
    tap("Edit stops", 1, text_only=True)
    grip = until(lambda: find(f"Move {phone}"), 20)
    if grip:
        x, y = grip
        finger.move((x, y, x, y + 140), ms=700, hold=300)
    down = points(".*Covent Garden.*", phone, cross, ".+")
    elsewhere = until(lambda: find("Preview", text_only=True), 60)
    shot("points-phone")
    found = dump("points-phone")
    check("where the phone is can be a stop too, and the trip begins somewhere else", grip and down and elsewhere and not shown(found, "Start", text_only=True), (down or card(), bool(elsewhere)))
    tap("Done", 1, text_only=True)
    folded = points(".*Covent Garden.*", f"2 stops: {phone}, {cross}", ".+")
    shot("points-folded")
    dump("points-folded")
    tap_row(f"2 stops: {phone}, {cross}")
    unfolded = wait_for("Done", 20, text_only=True)
    back(1)
    left = until(lambda: (lambda found: found and not shown(found, "Done", text_only=True) and shown(found, WAYS))(nodes()), 20)
    check("Done leads back to the card, a tap on its stops to the list, and Back out of that", folded and unfolded and left, (folded or card(), bool(unfolded), bool(left)))
    tap("Public transport.*", 3)
    tap("Trip menu", 1)
    none = choices()
    back(1)
    check("by public transport there are no stops to put in order", none and "Edit stops" not in none, none)
    tap_for("Driving.*", ROUTE, 60)
    tap("Close", 3)
    at_map()

    # On the home screen. The app is not there when somebody taps on it, and the trip begins all the same
    since = now()
    follow("osmand.navigation:q=51.5309%2C-0.1233+%28Kings+Cross%29&profile=car")
    points(phone, cross, seconds=90)
    wait_for(ROUTE, 90, text_only=True)
    tap("Trip menu", 1)
    tap("Add to home screen", 2, text_only=True)
    # The home screen's own window. Its headline can have the words of its button, which is further down
    asked_ = until(lambda: (lambda found: shown(found, "Cancel", text_only=True) and shown(found, "(Add|Place)( to home screen| automatically)?", text_only=True))(nodes()), 20)
    shot("points-offer")
    dump("points-offer")
    offered = logged(r"the trip is offered to the home screen, by car, to begin at once", since)
    if asked_:
        sh("input tap {} {}".format(*max((middle(n) for n in asked_), key=lambda at: at[1])))
    time.sleep(4)
    at_map()
    stop()
    sh("input keyevent HOME")
    time.sleep(3)
    def icon():
        """The home screen may have put it on its next page."""
        for _ in range(3):
            at = until(lambda: find(cross, text_only=True), 6)
            if at:
                return at
            sh("input swipe 950 1000 150 1000 200")
            time.sleep(2)
        return None
    at = icon()
    shot("points-icon")
    dump("points-icon")
    check("the home screen takes the trip as an icon", asked_ and offered and at, (bool(asked_), offered and offered[-1][0], at))
    started, launched, since = now(), time.time(), now()
    if at:
        sh("input tap {} {}".format(*at))
    on = at and wait_for("Stop navigation", 90)
    took = time.time() - launched
    time.sleep(4)
    shot("points-set-off")
    dump("points-set-off")
    check("a tap on it starts the app and the trip", on and logged("a link asks for a way", since), f"{took:.0f} s")
    if on:
        end_trip()
    at_map()

@step("by bicycle", 600, "bike-ways bike-list bike-dark bike-trip bike-whole bike-hill bike-walk", extra=True)
def _():
    """What one rides on, by the phone's own maps: a line in the summary and in each row of the list, a bar with its key, and the route in green where there is a lane or a path."""
    def on_roads():
        found = shown(nodes(), ON_ROADS, text_only=True)
        return [n.get("text") for n in found]
    def percent(text):
        told = re.search(r"(\d+)%", text)
        return int(told[1]) if told else 0
    # Trafalgar Square to the Tower: along the Embankment there is a track of its own nearly all the way
    follow("https://www.google.com/maps/dir/?api=1&destination=51.5096,-0.0765&travelmode=bicycling")
    opened = wait_for(ROUTE, 120)
    told = until(on_roads, 60)
    until(lambda: coloured(LANES, ABOVE_WAYS) >= 300, 40)
    time.sleep(6)
    shot("bike-ways")
    green, blue = coloured(LANES, ABOVE_WAYS), coloured(ROUTE_LINE, ABOVE_WAYS)
    dump("bike-ways")
    check("the summary says how much of a way by bicycle is on lanes", opened and told and percent(told[0]) >= 40, told)
    check("the route is green on the map where there is a lane or a path, and blue elsewhere", green >= 300 and blue >= 60, (green, blue))
    pull_up((540, 1830, 540, 830), "Cycling")
    time.sleep(2)
    shot("bike-list")
    found = dump("bike-list")
    key = [(m[1], int(m[2])) for m in (re.fullmatch(OF_ROADS, n.get("text", "")) for n in found) if m]
    check("a bar has the kinds of road with their parts", len(key) >= 2 and 90 <= sum(part for _, part in key) <= 110, key)
    listed = ways(found)
    check("each of the other ways has its line on the roads too", all(any(re.fullmatch(ON_ROADS, text) for text in says) for _, says in listed), [says for _, says in listed])
    marks = [text for n in found for text in n.get("text", "").split(" · ") if re.fullmatch(MARKS, text)]
    check("one word at most for what speaks for a way", len(marks) == len(set(marks)) or set(marks) == {"No stairs"}, marks)
    back(1)
    check("Back takes the sheet down again before it leaves the directions", until(lambda: (top_of(nodes(), "Cycling") or 0) > 1650, 20) and find(ROUTE), top_of(nodes(), "Cycling"))
    sh("cmd uimode night yes")
    dark = until(lambda: coloured(LANES_DARK, ABOVE_WAYS) >= 200, 60)
    time.sleep(3)
    shot("bike-dark")
    sh("cmd uimode night no")
    check("by night as well", dark)
    until(lambda: coloured(LANES, ABOVE_WAYS) >= 300, 60)
    going = tap_for("Start|Go", "Stop navigation", 30)
    time.sleep(8)
    shot("bike-trip")
    whole = tap("Whole route", 6)
    green = until(lambda: [n for n in [coloured(LANES, ABOVE_WAYS)] if n >= 200], 30)
    shot("bike-whole")
    check("and on the trip", going and whole and green, (bool(going), bool(whole), green))
    end_trip()
    at_map()
    # Up a hill without a lane
    follow("https://www.google.com/maps/dir/?api=1&origin=51.5504,-0.1406&destination=51.5713,-0.1491&travelmode=bicycling")
    opened = wait_for(ROUTE, 120)
    told = until(on_roads, 60)
    time.sleep(4)
    shot("bike-hill")
    found = dump("bike-hill")
    hilly = shown(found, ".*(Hilly|Some hills).*", text_only=True)
    check("up to Highgate there are hardly any lanes, and it is hilly", opened and told and percent(told[0]) <= 30 and hilly, (told, [n.get("text") for n in hilly]))
    high = top_of(found, "Cycling")
    tap("Walking.*", 2)
    walks = wait_for(ROUTE, 90)
    time.sleep(3)
    shot("bike-walk")
    found = dump("bike-walk")
    low = top_of(found, "Walking")
    check("on foot nothing is said of lanes, and the sheet has no room left for it", walks and not on_roads() and high and low and low >= high + 30, (bool(walks), high, low))
    tap("Close", 3)
    at_map()

@step("route options", 1000, "options-way options-page options-avoided options-none options-bike options-bike-ways options-dark options-online", extra=True)
def _():
    """What the ways are to keep away from, and how one rides, is chosen on a page of our own, which has only what is of use for that way of travelling. It counts once the page is closed. The directions say so as
    long as it is on, and a tap there takes it off again. Where no way is left the sheet says what may be the reason, and a way that was found online says which of the wishes nobody there knows of."""
    tolls, motorways, zones, tunnels = "Avoid tolls", "Avoid motorways", "Avoid low emission zones", "Avoid tunnels"
    fast = r".*\bM4\b.*"
    def is_set(mode, wish):
        """What OsmAnd's own preferences for that way of travelling say."""
        return "true" in sh(f"grep {wish} /data/data/{PKG}/shared_prefs/net.osmand.settings.{mode}.xml")
    def page(whose):
        return tap_for(WAYS, whose, 20)
    def turned(name, on=True):
        """The switch of that name, which may be further down on the page, as asked for."""
        to_row(name, 5)
        if switch(nodes(), name) != on:
            tap(name, 1, text_only=True)
        return until(lambda: switch(nodes(), name) == on, 8)
    def minutes(found):
        told = re.fullmatch(r"(?:(\d+) hr)? ?(\d+)?(?: min)?", tab_times(found).get("Driving") or "-")
        return int(told[1] or 0) * 60 + int(told[2] or 0) if told else 0
    # Chiswick House to Heathrow, by the motorway at the end of the street
    follow("https://www.google.com/maps/dir/?api=1&origin=51.4837,-0.2586&destination=51.4718,-0.4887&travelmode=driving")
    opened = wait_for(ROUTE, 120)
    # A first try may have been stopped in between
    for name in (motorways, zones):
        if find(name, text_only=True):
            tap(name, 1, text_only=True)
            wait_gone(name, 30)
            wait_for(ROUTE, 60)
    wait_map(ABOVE_WAYS, 40)
    shot("options-way")
    found = dump("options-way")
    before, high = minutes(found), top_of(found, "Driving")
    by_motorway = shown(found, fast, text_only=True)
    there = page("For all trips by car")
    found = nodes()
    own = all(shown(found, name, text_only=True) for name in (tolls, motorways, "Avoid ferries", "Allow private roads"))
    others = [name for name in ("Riding style", "Avoid stairs", "Hills") if shown(found, name, text_only=True)]
    was = switch(found, motorways)
    on = turned(motorways)
    shot("options-page")
    dump("options-page")
    waits = is_set("car", "avoid_motorway")
    tap("Close", 1)
    changed = until(lambda: shown(nodes(), motorways, text_only=True) and shown(nodes(), ROUTE) and not shown(nodes(), fast, text_only=True), 90)
    wait_map(ABOVE_WAYS, 40)
    shot("options-avoided")
    found = dump("options-avoided")
    after, now_high = minutes(found), top_of(found, "Driving")
    check("a page has what a car can keep away from, and nothing that is of use to others", opened and there and own and not others and was is False and on and waits, (bool(there), own, others, was, on, waits))
    check("once it is closed the way goes round what is to be avoided, and takes longer", by_motorway and changed and after > before > 0, (bool(by_motorway), bool(changed), before, after))
    check("the sheet says what is avoided, in a line of its own", shown(found, motorways, text_only=True) and high and now_high and now_high <= high - 80, (high, now_high))
    tap(motorways, 1, text_only=True)
    back_again = until(lambda: shown(nodes(), fast, text_only=True) and not shown(nodes(), motorways, text_only=True), 90)
    check("a tap on it there takes it off, and the way is the fast one again", back_again and not is_set("car", "avoid_motorway"))

    # All of London is such a zone. Nobody online can be asked meanwhile, who would know of no such wish
    page("For all trips by car")
    on = turned(zones)
    with offline():
        tap("Close", 1)
        why = wait_for("There may be one with less to avoid:", 150, text_only=True)
        time.sleep(1)
        shot("options-none")
        found = dump("options-none")
        named = shown(found, zones, text_only=True)
        tap(zones, 1, text_only=True)
        helped = until(lambda: shown(nodes(), fast, text_only=True), 90)
    check("where no way is left the sheet says what may be the reason, and a tap there brings the way back", on and why and named and helped, (on, why, bool(named), bool(helped)))

    # By bicycle
    tap("Cycling.*", 2)
    rides = wait_for(ROUTE, 120)
    there = page("For all trips by bicycle")
    found = nodes()
    own = [name for name in ("Riding style", "Hills", "Avoid stairs") if shown(found, name, text_only=True)]
    usual = chip_on(found, "Fewer")
    tap("As few as can be", 2, text_only=True)
    found = nodes()
    flat = chip_on(found, "As few as can be") and not chip_on(found, "Fewer")
    turned("Avoid stairs")
    shot("options-bike")
    dump("options-bike")
    tap("Close", 1)
    told = wait_for("Avoid stairs", 60, text_only=True) and wait_for(ROUTE, 60)
    time.sleep(3)
    shot("options-bike-ways")
    dump("options-bike-ways")
    kept = is_set("bicycle", "relief_smoothness_factor_more_plains"), is_set("bicycle", "avoid_stairs"), is_set("car", "avoid_stairs")
    check("by bicycle it has the riding style, the hills and the stairs", rides and there and len(own) == 3 and usual and flat and told, (own, usual, flat, bool(told)))
    check("which count for that way of travelling only", kept == (True, True, False), kept)
    page("For all trips by bicycle")
    tap("Fewer", 1, text_only=True)
    turned("Avoid stairs", False)
    tap("Close", 1)
    wait_for(ROUTE, 60)

    # On foot, by night
    tap("Walking.*", 2)
    walks = wait_for(ROUTE, 120)
    sh("cmd uimode night yes")
    time.sleep(3)
    there = page("For all trips on foot")
    shot("options-dark")
    found = dump("options-dark")
    dark = screen().brightness((0, 300, 1080, 2300)) < 90
    check("on foot it has the stairs and no tolls, and the page is dark by night", walks and there and shown(found, "Avoid stairs", text_only=True) and not shown(found, tolls, text_only=True) and dark,
          (bool(there), dark))
    # The row at its end is OsmAnd's own
    to_row("More options", 5)
    theirs = tap_for("More options", "Voice guidance|Follow track|Simulate navigation", 20, text_only=True)
    check("its last row leads to all that OsmAnd has to choose", theirs)
    back(2)
    sh("cmd uimode night no")
    at_map()

    # Across the country, beyond the phone's maps
    server, files = FarServer(), []
    try:
        stop()
        files.append(preset("mapsand_ways", {"address": server.way_address}))
        fresh()
        follow("geo:{0},{1}?q={0},{1}({2})".format(*FORT, "Housesteads Roman Fort"))
        wait_for("Housesteads Roman Fort", 60)
        tap_for(SHEET, "Driving.*", 30, text_only=True)
        tap("Driving.*", 2)
        came = wait_for(ROUTE, 60)
        page("For all trips by car")
        on = turned(motorways) and turned(tunnels)
        tap("Close", 1)
        both = until(lambda: all(shown(nodes(), name, text_only=True) for name in (motorways, tunnels)) and shown(nodes(), "Not kept to"), 90)
        pull_up((540, 1900, 540, 900), WAYS)
        time.sleep(1)
        shot("options-online")
        found = dump("options-online")
        says = shown(found, "This way was found online, where these wishes are not known or could not be met: Avoid tunnels", text_only=True)
        costs = server.ways[-1][1]["costing_options"]["auto"] if server.ways else {}
        check("a way found online says which wishes nobody there knows of, and the service is told the others", came and on and both and says and costs.get("use_highways") == 0,
              (bool(came), on, bool(both), bool(says), costs))
        back(1)
        for name in (motorways, tunnels):
            if tap(name, 1, text_only=True):
                wait_gone(name, 30)
        check("a tap on each takes it off again", not is_set("car", "avoid_motorway") and not is_set("car", "avoid_tunnels"))
        tap("Close", 3)
    finally:
        stop()
        for file in files:
            sh(f"rm -f {file}")
        fresh()
        at_map()

@step("route points", 240, "route-point route-point-typed route-point-chosen route-turned")
def _():
    """Where a route ends or starts is asked for on the directions sheet, and found on the search page of the map
    screen, as in Google Maps: OsmAnd has a sheet of choices for that, which leads to its own search page."""
    since = now()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    # The two ends stand in a card over the top of the map, as in Google Maps: OsmAnd has rows of the sheet for them
    found = nodes()
    start, end = (top_of(found, name, text_only=True) for name in ("Your location", r"King.s Cross"))
    tabs = top_of(found, "Driving")
    check("the start and the destination stand in a card over the top of the map",
          start and end and tabs and start < end < CARD_FOOT and end + 300 < tabs,
          f"{start} and {end}, the sheet's tabs at {tabs}")
    # The route's end on it
    opened = tap_for(r"King.s Cross", "Choose on map", 20, text_only=True)
    shot("route-point")
    before = recents(dump("route-point"))
    told = logged("Search page: opened for a point of a route, TARGET", since)
    check("the end of a route is asked for on the map screen's search page", opened and told)
    # OsmAnd's history has a place once for each way that led to it, with the word for its kind before its name
    check("a place looked for before is listed once, by its name",
          before and len(before) == len(set(before)) and not any(n.startswith(("Art gallery ", "Suburb ")) for n in before),
          before)
    type_text("british museum")
    # The field says it once, then the place
    places = until(lambda: [found[1] for found in [shown(nodes(), "british museum")] if len(found) > 1], 60)
    shot("route-point-typed")
    dump("route-point-typed")
    if places:
        sh("input tap {} {}".format(*middle(places[0])))
    chosen = until(lambda: logged("Search page: a place is chosen as a point of the route, TARGET", since), 20)
    until(closed, 20)
    # The directions sheet names the route's end, and has the way there
    named = wait_for("British Museum.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    wait_map(ABOVE_WAYS, 40)
    shot("route-point-chosen")
    dump("route-point-chosen")
    check("the place tapped there is where the route ends", places and chosen and named)
    # The button beside them turns the trip round. OsmAnd looks up a street for the phone's location then
    def order():
        found = nodes()
        here, there = (top_of(found, name, text_only=True) for name in ("Your location", "British Museum.*"))
        return here and there and ("there and back" if there < here else "from here")
    tap(SWAP, 3)
    turned = until(lambda: order() == "there and back" and find(ROUTE), 60)
    wait_map(ABOVE_SHEET, 40)
    shot("route-turned")
    dump("route-turned")
    tap(SWAP, 3)
    again = until(lambda: order() == "from here" and find(ROUTE), 60)
    check("the button beside them swaps the start and the destination, and swaps them back", turned and again, order())
    # The route's start. Back leaves the page, and the directions are as they were
    since = now()
    opened = tap_for("Your location", "Choose on map", 20, text_only=True)
    told = logged("Search page: opened for a point of a route, START", since)
    back(3)
    left = until(lambda: not find("Choose on map") and find("Start", text_only=True), 20)
    check("the start of a route is asked for there too, and Back leaves the directions as they were",
          opened and told and left)
    # An open directions sheet would stay over the next link's place
    tap("Close", 3)
    at_map()

# The second one while the map is away from where the phone is
THEIR_SEARCH = "Type to search all|Search .+ away"

def their_search():
    """OsmAnd's own page for a search, which is a window over the map. Its row is the last one of our page, under all that was looked for before."""
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    for _ in range(5):
        if find("More search options", text_only=True):
            break
        finger.move((540, 1900, 540, 900), ms=400, hold=150)
        time.sleep(1)
    return tap_for("More search options", THEIR_SEARCH, 30, text_only=True)

def way_open(head, *ends):
    """The directions, by that way of travelling, once they have a route. The bar at the top has both ends, and no other words."""
    def there():
        found = nodes()
        bar = [text for _, text in sorted((middle(n)[1], n.get("text")) for n in shown(found, ".+", text_only=True) if 100 <= middle(n)[1] <= 480)]
        return shown(found, WAYS) and shown(found, head, text_only=True) and shown(found, ROUTE, text_only=True) and len(bar) >= len(ends) \
            and all(re.fullmatch(end, text, re.I) for end, text in zip(ends, bar))
    return until(there, 90)

@step("where to", 900, "where-to where-to-typed where-to-way where-turned where-home where-home-way where-from where-from-way where-pin where-pin-way where-pin-turned where-shortcut", extra=True)
def _():
    """The round button of the directions, with no trip planned: a page with both ends of the way, the ways to travel and the places
    that may be meant, as in Google Maps. OsmAnd opens its sheet of directions with nothing in it."""
    at_map()
    travels = ("Driving", "Public transport", "Walking", "Cycling")
    def ends(found):
        """What stands in the two fields: the texts beside the button that turns them round, one under the other. The bar and the chips of the map
        that the page covers are in the same dump."""
        turn = shown(found, "Swap start and destination")
        if not turn:
            return None
        left, top, _, foot = bounds(turn[0])
        beside = sorted((bounds(n)[1], bounds(n)[0], n.get("text")) for n in found if n.get("text") and top - 90 < middle(n)[1] < foot + 90 and middle(n)[0] < left)
        return next(([a[2], b[2]] for a in beside for b in beside if a[0] + 90 < b[0] and abs(a[1] - b[1]) <= 3), [n[2] for n in beside])
    def marked(found):
        return [name for name in travels if switch(found, name)]
    def asks(first, second):
        """Both fields, with nothing being typed."""
        return until(lambda: ends(nodes()) == [first, second], 20)
    since = now()
    tap_for("Directions", "Choose destination")
    opened = asks("Your location", "Choose destination")
    time.sleep(1)
    shot("where-to")
    found = dump("where-to")
    check("the round button asks where the way is to lead, with the location as its start and no keyboard yet", opened, ends(found))
    spots_ = [bounds(n) for name in travels for n in shown(found, name)[:1]]
    check("the ways to travel stand under the ends, side by side, with one of them marked", len(spots_) == 4 and len(marked(found)) == 1
          and spots_ == sorted(spots_) and len({top for _, top, _, _ in spots_}) == 1 and spots_[0][1] > (top_of(found, "Choose destination") or 9999),
          (marked(found), spots_))
    tap("Walking", 1)
    check("another one is marked by a tap", until(lambda: marked(nodes()) == ["Walking"], 15))
    tap_for("Choose destination", "Choose on map")
    offered = [r[0] for r in result_rows(nodes())]
    typing = field_text()
    check("a tap on the destination asks for it in a field, and does not offer where the way begins",
          typing is not None and "Choose on map" in offered and "Your location" not in offered, (typing, offered[:4]))
    back(2)
    # The first Back can put the keyboard away only
    if not ends(nodes()):
        back(2)
    check("Back leads to the page with both ends", asks("Your location", "Choose destination"))
    tap_for("Choose destination", "Choose on map")
    type_text("british museum")
    there = row("(The )?British Museum", 40)
    shot("where-to-typed")
    dump("where-to-typed")
    tapped = there and tap_row("(The )?British Museum")
    said = until(lambda: logged(r"Search page: directions to a place that was asked for, by pedestrian", since), 20)
    route = wait_for(ROUTE, 90)
    wait_map(ABOVE_WAYS, 40)
    shot("where-to-way")
    found = dump("where-to-way")
    check("the place that is tapped is where the way goes, on foot as it was marked", tapped and said and route and shown(found, "Walk", text_only=True)
          and top_of(found, "Your location", text_only=True) and shown(found, "(The )?British Museum.*", text_only=True))
    # Not gone with the destination: Back leaves the bare map
    back(3)
    bare = until(lambda: shown(nodes(), SEARCH_BAR), 20)
    check("Back leaves the map as it was", bare)
    # The other way round: the location is where it leads, and its start is asked for
    tap_for("Directions", "Choose destination")
    asks("Your location", "Choose destination")
    tap("Swap start and destination", 1)
    turned = asks("Choose start point", "Your location")
    shot("where-turned")
    dump("where-turned")
    tap("Swap start and destination", 1)
    check("the button beside the ends turns them round, and back again", turned and asks("Your location", "Choose destination"))
    # Home has no place yet: a tap on it asks for that, and then the page is there again
    found = nodes()
    if rows(found, "Set location") == 2:
        tap("Home", 1, text_only=True)
        asked = until(lambda: not ends(nodes()), 20)
        type_text("10 downing street")
        houses = until(lambda: [hits[1] for hits in [shown(nodes(), "10 downing street")] if len(hits) > 1], 60)
        if houses:
            sh("input tap {} {}".format(*middle(houses[0])))
        again_ = asks("Your location", "Choose destination")
        shot("where-home")
        found = dump("where-home")
        check("home gets its place from there", asked and houses and again_ and rows(found, "Set location") == 1)
    led = tap_for("Home", ROUTE, 60, text_only=True)
    wait_map(ABOVE_WAYS, 40)
    shot("where-home-way")
    found = dump("where-home-way")
    check("a tap on home leads there, on foot as it was the last time", led and shown(found, "Walk", text_only=True)
          and shown(found, "Home.*", text_only=True))
    back(3)
    until(lambda: shown(nodes(), SEARCH_BAR), 20)
    # From somewhere else: the start first, then a place that was looked for before
    since = now()
    tap_for("Directions", "Choose destination")
    other = tap_for("Your location", "Choose on map", 20, text_only=True)
    type_text("kings cross")
    first = row(".*King.s Cross.*", 40)
    if first:
        tap_row(re.escape(first[0]))
    named = until(lambda: [e for e in [ends(nodes())] if e and re.fullmatch(".*King.s Cross.*", e[0]) and e[1] == "Choose destination"], 20)
    shot("where-from")
    dump("where-from")
    there = tap_row("(The )?British Museum")
    said = until(lambda: logged("Search page: directions to a place that was asked for, from another", since), 20)
    route = wait_for(ROUTE, 90)
    wait_map(ABOVE_WAYS, 40)
    shot("where-from-way")
    found = dump("where-from-way")
    first, last = (top_of(found, name, text_only=True) for name in (".*King.s Cross.*", "(The )?British Museum.*"))
    check("a start is chosen first, then a place that was looked for before, and the way leads from the one to the other",
          other and named and there and said and route and first and last and first < last < CARD_FOOT, (first, last))
    check("there is nothing to set off on from there, but the way can be looked at",
          all(shown(found, name, text_only=True) for name in ("Preview", "Steps")) and not shown(found, "Start", text_only=True))
    tap("Close", 3)
    # A spot of the map under a pin. The other end is known, so the directions come right after OsmAnd's screen for that, and the app ended there. A phone that is
    # turned meanwhile has made another screen of the map, and the spot is for that one
    sh("settings put system accelerometer_rotation 0")
    for name, what in (("where-pin-way", "a spot chosen on the map is where the way goes"), ("where-pin-turned", "also when the phone was turned until it was chosen")):
        over(51.5194, -0.1270, 16)
        tap_for("Directions", "Choose destination")
        asks("Your location", "Choose destination")
        tap_for("Choose destination", "Choose on map")
        asked = tap_for("Choose on map", "Select", 30, text_only=True)
        time.sleep(2)
        if name == "where-pin-way":
            shot("where-pin")
            dump("where-pin")
        else:
            for turn in (1, 0):
                sh(f"settings put system user_rotation {turn}")
                time.sleep(6)
            asked = wait_for("Select", 30, text_only=True)
        led = asked and tap("Select", 1, text_only=True) and way_open("Walk|Drive|Cycle", "Your location", ".+")
        # On foot it is a row of dots
        drawn = until(lambda: [n for n in [coloured(ROUTE_LINE, ABOVE_WAYS)] if n >= 100], 60, every=3) if on_engine() else [None]
        shot(name)
        found = dump(name)
        check(what, led and drawn, (bool(asked), drawn, [n.get("text") for n in found if n.get("text")][:8]))
        tap("Close", 3)
    # Home has its place by now, and the app's own icon has a way there. The page that was open when the app was left lay over the trip
    at_map()
    page = tap_for(SEARCH_BAR, SEARCH_PAGE)
    sh("input keyevent HOME")
    time.sleep(3)
    since = now()
    sh(f"am start -n {PKG}/net.osmand.plus.activities.MapActivity -a android.intent.action.VIEW -d 'osmand.shortcuts://shortcut?id=navigate_to_home'")
    on = wait_for("Stop navigation", 60)
    time.sleep(4)
    shot("where-shortcut")
    found = dump("where-shortcut")
    check("the launcher's shortcut for home begins the trip, with no page over it", page and on and not any(n.get("class") == "android.widget.EditText" for n in found),
          [n.get("text") for n in found if n.get("text")][:8])
    # The map was somewhere else when the app was left
    check("and the map goes with it", on and not shown(found, "Follow again") and until(lambda: engine_said("the location is an arrow", since), 10))
    if on:
        end_trip()
    at_map()

def film(name, act, seconds=12):
    """What the screen shows from act() on, as a film beside the screenshots: what moves and when, for whoever tunes it."""
    there = f"/sdcard/{name}.mp4"
    recorder = subprocess.Popen(["adb", "shell", f"screenrecord --size 540x1200 --bit-rate 8000000 --time-limit {seconds} {there}"],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(2)
    act()
    try:
        recorder.wait(timeout=seconds + 40)
    except subprocess.TimeoutExpired:
        recorder.kill()
    time.sleep(1)
    adb("pull", there, str(OUT / f"{name}.mp4"))
    sh(f"rm -f {there}")

MODES = ("Driving", "Cycling", "Walking", "Public transport")

@step("way opens", 420, "way-far", extra=True)
def _():
    """Films of the directions as they open, as another mode is taken and as they are left; then the tabs of a long trip."""
    open_gallery()
    locate(True)
    wait_map(ABOVE_SHEET)
    # Meanwhile the sheet of the place has found out how long it takes to go there
    time.sleep(8)
    at = find(SHEET, text_only=True)
    if at:
        film("way-opens", lambda: sh("input tap {} {}".format(*at)), 14)
    wait_for(ROUTE, 90)
    until(lambda: len(tab_times(nodes())) >= 3, 90, every=3)
    for mode in ("Cycling", "Walking", "Driving"):
        at = find(mode)
        if at:
            film(f"way-{mode.lower()}", lambda: sh("input tap {} {}".format(*at)), 10)
    film("way-left", lambda: back(0), 6)
    at_map()
    # Hours by bicycle and on foot: with those the tabs were wider than the screen, and the last of them was off it
    follow("geo:51.4036,-0.3378?q=51.4036,-0.3378(Hampton Court)")
    wait_for("Hampton Court.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    times = until(lambda: [t for t in [tab_times(nodes())] if len(t) >= 3], 150, every=3)
    shot("way-far")
    found = dump("way-far")
    tabs = {mode: bounds(shown(found, mode)[0]) for mode in MODES if shown(found, mode)}
    check("each way to go has its tab on the screen, also with the times of a long trip",
          times and len(tabs) == len(MODES) and all(x2 - x1 >= 100 and x2 <= 1080 for x1, _, x2, _ in tabs.values()),
          (times and times[0], tabs))
    tap("Close", 3)
    at_map()

def row_distances(found, box=(0, 0, 1080, 1400)):
    """How far the places on the search page are, by their rows from the top, in metres. Not the map's scale
    bar, which stays in the screen's dump under the page."""
    rows_ = []
    for n in found:
        told = re.fullmatch(r"([\d.,]+) ?(mi|yd|ft)", n.get("text", ""))
        if told and box[0] <= bounds(n)[0] < box[2] and box[1] <= bounds(n)[1] < box[3]:
            rows_.append((bounds(n)[1], float(told.group(1).replace(",", "")) * {"mi": 1609, "yd": 0.914, "ft": 0.305}[
                told.group(2)]))
    return [round(metres) for _, metres in sorted(rows_)]

@step("nearby", 110, "nearby")
def _():
    """What is typed is looked for around the phone first, as in Google Maps, and not around the middle of a map
    that was moved away from it: OsmAnd's own search goes by the middle of the map."""
    # Heathrow, 14 miles from the location, which that map no longer shows. It has cafes of the name as well
    follow("geo:51.4700,-0.4543?z=15")
    time.sleep(5)
    wait_map()
    # The search bar has the name of the place that the link opened
    tap_for("Clear", SEARCH_BAR)
    opened = tap_for(SEARCH_BAR, SEARCH_PAGE)
    type_text("starbucks")
    until(lambda: rows(nodes(), "starbucks.*") >= 3, 60)
    time.sleep(3)
    shot("nearby")
    found = dump("nearby")
    far = row_distances(found)
    check("places near the phone come first on a map that was moved away", opened and far and far[0] < 1609, far[:4])
    back(3)
    # The steps after this one find the map on the location again
    tap("My location", 4)
    at_map()

@step("indoors", 480, "indoors-by-network indoors-by-gps indoors-notice indoors-grey", extra=True)
def _():
    """A phone that GPS does not reach finds itself by its network location, and where that is off as well it is where it was last:
    a blue dot, and a grey one, as in Google Maps. The emulator has no such location, so providers for tests take the place of both."""
    at_map()
    stop()
    uid = sh("id -u").strip()
    sh(f"appops set {uid} android:mock_location allow")
    def provider(name, what, more=""):
        return sh(f"cmd location providers {what} {name} {more} 2>&1").strip()
    def fix(name, at, wide):
        provider(name, "set-test-provider-location", f"--location {at[0]},{at[1]} --accuracy {wide}")
    def grey():
        return screen().dot_of(LOCATION_GREY, DOT_BOX)
    piccadilly, trafalgar = (51.5101, -0.1340), (51.5080, -0.1281)
    try:
        said = [provider(name, what, more) for name in ("gps", "network")
                for what, more in (("add-test-provider", ""), ("set-test-provider-enabled", "true"))]
        say(f"providers for tests: {said}")
        locate(True)
        since = now()
        launch(6)
        wait_for(SEARCH_BAR, 60)
        def by_network():
            fix("network", piccadilly, 20)
            time.sleep(1)
            return logged(r"Location: by network now, (\d+) m wide", since)
        found = until(by_network, 60)
        # The emulator's own GPS may have told it something before that
        time.sleep(1)
        since_found = now()
        # GPS under a roof: a fix now and then, and that a hundred metres off
        for _ in range(4):
            fix("gps", trafalgar, 150)
            fix("network", piccadilly, 20)
            time.sleep(1)
        tap("My location", 2)
        for _ in range(3):
            fix("gps", trafalgar, 150)
            fix("network", piccadilly, 20)
            time.sleep(1)
        wait_map(seconds=40, located=True)
        at, by_gps = dot(), logged("Location: by gps now", since_found)
        shot("indoors-by-network")
        check("indoors the place is that of the network location, also with wide fixes of GPS in between",
              found and at and near(at, (540, 1184), 60) and not by_gps, (at, len(by_gps)))
        # Out in the street
        def by_good_gps():
            fix("gps", trafalgar, 8)
            time.sleep(1)
            return logged(r"Location: by gps now, (\d+) m wide", since)
        there = until(by_good_gps, 40)
        fix("gps", trafalgar, 8)
        last = time.time()
        wait_map(seconds=30, located=True)
        shot("indoors-by-gps")
        check("GPS takes over once it is good", there, there and there[-1][0])
        # Two minutes without a fix
        provider("network", "set-test-provider-enabled", "false")
        time.sleep(max(0, last + 123 - time.time()))
        old = until(grey, 40)
        tap("My location", 1)
        told = wait_for("GPS alone is not enough indoors.*", 8)
        shot("indoors-notice")
        found = dump("indoors-notice")
        check("two minutes after the last fix the dot is grey", old, old)
        check("the location button tells of the setting that finds the phone indoors", told and shown(found, "Settings", text_only=True))
        stop()
        launch(6)
        wait_for(SEARCH_BAR, 60)
        tap("My location", 4)
        old = until(grey, 40)
        shot("indoors-grey")
        check("a start without any fix has a grey dot where the phone was last", old and near(old, (540, 1184), 60), old)
        if old:
            sh("input tap {} {}".format(*map(int, old[:2])))
        found = nodes() if wait_for("Save parking", 15, text_only=True) else []
        check("a tap on that opens the sheet of the place as well, and does not make it home", shown(found, "Your location", text_only=True) and not shown(found, "Set as home", text_only=True))
    finally:
        for name in ("gps", "network"):
            provider(name, "remove-test-provider")
        sh(f"appops set {uid} android:mock_location default")
        fresh()
    at_map()

def beam(across=False):
    """Where the dot of the location is, and by how much the map is bluer above it than below it: the beam of a phone that points north, as the emulator's does. [across]: bluer to the right
    of it than to the left, for one that points east. Both from one picture, since the dot of somebody in a bus is elsewhere in the next."""
    dot()
    seen = screen()
    at = seen.dot_of(LOCATION_BLUES, DOT_BOX, middle=LOCATION_MIDDLES)
    if not at:
        return None, None
    def blue(right, down):
        x, y = at[0] + right, at[1] + down
        some = seen.sample((x - 8, y - 8, x + 8, y + 8), 2)
        return sum(b - r for r, _, b in some) / len(some)
    return at, round(blue(45, 0) - blue(-45, 0) if across else blue(0, -45) - blue(0, 45))

def looking(way, turning=0):
    """The phone stands upright, as the emulator's does, and is pointed so many degrees to the east of the north. [turning]: by how many a second it is being turned."""
    a = math.radians(way)
    adb("emu", "sensor", "set", "gyroscope", f"0:{-math.radians(turning):.4f}:0")
    adb("emu", "sensor", "set", "magnetic-field", f"{-20 * math.sin(a):.2f}:-44:{-20 * math.cos(a):.2f}")

def turned_round(from_, to, seconds):
    """The phone is turned from one way to another, evenly."""
    for second in range(seconds):
        began = time.time()
        looking(from_ + (to - from_) * second / seconds, (to - from_) / seconds)
        time.sleep(max(0, began + 1 - time.time()))
    looking(to)

@contextmanager
def later(hours):
    """The phone's clock goes ahead by so much meanwhile. What the log has by then is put away: lines from the time ahead would count as later than all that comes after."""
    at, began = int(sh("date +%s")), time.time()
    sh(f"settings put global auto_time 0; date @{at + round(hours * 3600)}")
    try:
        yield
    finally:
        sh(f"date @{at + round(time.time() - began)}; settings put global auto_time 1")
        (OUT / f"logcat-before-{len(list(OUT.glob('logcat-before-*'))) + 1}.txt").write_bytes(adb("logcat", "-d"))
        sh("logcat -b main -c")

@step("beam", 960, "beam-walk beam-bus beam-turned beam-with-phone beam-directions beam-trip beam-old-trip beam-goes-on beam-resumed beam-halted beam-place beam-later beam-kept beam-after", extra=True)
def _():
    """The phone's place is a blue disc with a beam for the way the phone points, also while somebody walks or sits in a bus, as in Google Maps. It is an arrow on
    a trip only. OsmAnd has the arrow as soon as anything moves the phone. A trip that nobody has ended goes on by itself for a while only, whether the app was
    closed or not. What the log had before the clock went ahead is in a file of its own then."""
    global started, launched
    arrow, disc = "the location is an arrow", "the location is a disc"
    mall = [(51.5069, -0.1291), (51.5040, -0.1352)]
    def carried(metres, seconds):
        """The phone goes along The Mall by so many metres a second. The emulator tells a fix of its own each second, of a phone at rest: two of these come for each."""
        def go():
            spots = list(spots_along(mall, metres / 2))
            for (a, b), (c, d) in list(zip(spots, spots[1:]))[:2 * seconds]:
                began = time.time()
                carried_to(c, d, metres * 1.944, math.degrees(math.atan2((d - b) * math.cos(math.radians(a)), c - a)) % 360)
                time.sleep(max(0, began + 0.5 - time.time()))
        moving = threading.Thread(target=go, daemon=True)
        moving.start()
        return moving
    def told():
        """What Android has of a phone under way: metres a second, and degrees."""
        return [said for said in re.findall(r"vel=([\d.]+)[^\]]*? bear=([\d.]+)", sh("dumpsys location")) if float(said[0]) > 1 and float(said[1]) > 90]
    at_map()
    close_up()
    wait_map()
    locate(True)
    for name, metres_, what in (("beam-walk", 1.4, "somebody who walks"), ("beam-bus", 9, "somebody in a bus")):
        since = now()
        moving = carried(metres_, 30)
        under_way = until(told, 15)
        time.sleep(4)
        at, lit = beam()
        shot(name)
        moving.join()
        arrows = engine_said(arrow, since)
        check(f"{what} is a disc with a beam, and no arrow", under_way and at and lit >= 40 and not arrows, (under_way and under_way[0], at, lit, len(arrows)))
    # Somebody who stands and turns slowly, by less than a degree from one word of the compass to the next. OsmAnd waited for the next fix
    close_up()
    looking(0)
    time.sleep(20)
    at, up = beam()
    locate(False)
    try:
        turned_round(0, 90, 15)
        time.sleep(2)
        shot("beam-turned")
        there, right = beam(across=True)
    finally:
        turned_round(90, 0, 3)
        locate(True)
    check("the beam goes with a phone that is turned slowly", at and up >= 40 and there and right >= 40, (at, up, there, right))
    # The map turns with the phone, and the beam points up it
    close_up()
    since = now()
    tap("My location", 4)
    turns = until(lambda: logged("Map screen: the map turns with the phone(?! no longer)", since), 15)
    until(lambda: engine_said(r"the lean has come to (\d+) degrees", since), 20)
    at, lit = beam()
    shot("beam-with-phone")
    check("the beam stays while the map turns with the phone", turns and at and lit >= 40, (at, lit))
    tap("My location", 4)
    # On the page of the directions too
    since = now()
    opened = open_gallery() and tap_for(SHEET, "Driving.*", text_only=True) and wait_for(ROUTE, 90)
    moving = carried(1.4, 20)
    until(told, 15)
    at = dot()
    shot("beam-directions")
    moving.join()
    check("while a trip is planned it is a disc too", opened and at and not engine_said(arrow, since), at)
    # The phone is where it was before that walk. The way from there was known, with the place on it that the walk had come to, and was taken up anew each second:
    # nothing on the page came to rest for minutes
    time.sleep(6)
    rested = now()
    time.sleep(6)
    anew = len(logged("Recalculate route, because", rested))
    check("whoever is back where the planned way begins has it as it was", anew <= 1, anew)
    going = tap_for("Start|Go", "Stop navigation", 30)
    arrows = until(lambda: engine_said(arrow, since), 20)
    time.sleep(4)
    shot("beam-trip")
    check("on a trip it is an arrow", going and arrows)
    # The app is closed with the trip on, and opened three days later
    offer = "Your trip to .* was not ended"
    stop()
    file = f"/data/data/{PKG}/shared_prefs/mine_trip.xml"
    kept, long_ago = sh(f"cat {file}"), int(sh("date +%s")) - 3 * 86400
    aged = re.sub(r'(name="got_on_at" value=")\d+', rf"\g<1>{long_ago * 1000}", kept)
    sh(f"echo {base64.b64encode(aged.encode()).decode()} | base64 -d > {file}")
    locate(True)
    since = started = now()
    launched = time.time()
    launch(3)
    offered = until(lambda: shown(nodes(), offer, text_only=True), 60)
    # What else is said there does not take its place
    tap("My location", 4)
    stays = shown(nodes(), offer, text_only=True)
    shot("beam-old-trip")
    dump("beam-old-trip")
    waits = not engine_said(arrow, since) and not find("Stop navigation")
    goes_on = tap_for("Go on", "Stop navigation", 40)
    arrows = until(lambda: engine_said(arrow, since), 20)
    time.sleep(4)
    shot("beam-goes-on")
    check("a trip that was left days ago is only offered when the app is opened", aged != kept and offered and stays and waits and engine_said(disc, since), (aged != kept, bool(offered), bool(stays), waits))
    check("and goes on at a tap", goes_on and arrows, (goes_on, bool(arrows)))
    # A trip that was halted, and goes on by the button of its notification with the map away: it has only just gone on when the map comes back
    sh("am broadcast -a OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION")
    time.sleep(2)
    sh("input keyevent HOME")
    time.sleep(2)
    follows = "Map screen: goes to the location, for a trip that is on since the map was away"
    with later(hours=1):
        since = now()
        sh("am broadcast -a OSMAND_RESUME_NAVIGATION_SERVICE_ACTION")
        time.sleep(3)
        sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
        on = wait_for("Stop navigation", 60)
        time.sleep(4)
        shot("beam-resumed")
        found = nodes()
        goes = logged(follows, since)
    check("a trip that somebody halted and went on with elsewhere is still on when the map comes back", on and shown(found, "Stop navigation") and not shown(found, offer, text_only=True),
          (bool(on), [n.get("text") for n in found if n.get("text")][:6]))
    check("and the map goes to where the phone is on it", goes)
    # Halted once more, and the app ends a moment later
    sh("am broadcast -a OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION")
    time.sleep(2)
    stop()
    launched, started, since = time.time(), now(), now()
    launch(3)
    offered = until(lambda: shown(nodes(), offer, text_only=True), 60)
    halted = not find("Stop navigation") and engine_said(disc, since)
    shot("beam-halted")
    goes_on = tap_for("Go on", "Stop navigation", 40)
    check("one that was halted is only offered as well once the app was closed", offered and halted and goes_on, (bool(offered), bool(halted), bool(goes_on)))
    # Gone on with once more while the map is away, and this time another app brings it back, with a place
    sh("am broadcast -a OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION")
    time.sleep(2)
    sh("input keyevent HOME")
    time.sleep(2)
    since = now()
    sh("am broadcast -a OSMAND_RESUME_NAVIGATION_SERVICE_ACTION")
    time.sleep(3)
    follow("geo:51.5194,-0.1270?q=51.5194,-0.1270(British Museum)")
    named = wait_for("British Museum.*", 60, text_only=True)
    time.sleep(5)
    shot("beam-place")
    pin = screen().middle_of(PIN_RED, MAP)
    check("the place that another app shows stays in view then", named and pin and not logged(follows, since), (bool(named), pin, bool(logged(follows, since))))
    back()
    # Now the app lives on with it, as it does with every trip, and is on the screen again hours later
    sh("input keyevent HOME")
    time.sleep(3)
    with later(hours=3):
        since = now()
        sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
        offered = until(lambda: shown(nodes(), offer, text_only=True), 60)
        discs = until(lambda: engine_said(disc, since), 20)
        time.sleep(4)
        shot("beam-later")
        found = dump("beam-later")
        same = not engine_said("attached", since)
        # Nothing else knows where it led to, and Android ends an app that nobody looks at
        stop()
        launched, started = time.time(), now()
        launch(3)
        kept = until(lambda: shown(nodes(), offer, text_only=True), 60)
        shot("beam-kept")
        declined = tap("Close", 2) and not shown(nodes(), offer, text_only=True)
    check("nobody has ended a trip for hours: the app offers it as well where it was never closed", offered and discs and same and not shown(found, "Stop navigation"), (bool(offered), bool(discs), same))
    check("the offer is still there when the app was closed meanwhile", kept)
    check("and it is gone when somebody declines", declined)
    if find("Stop navigation"):
        end_trip()
    at = dot()
    shot("beam-after")
    found = nodes()
    check("and a disc again once the trip is over", at and shown(found, SEARCH_BAR), at)
    # OsmAnd's own signs for a car were left on the map after a trip that somebody had gone on with
    check("nothing of the trip is left on the map", not shown(found, "mph|km/h", text_only=True))
    at_map()

@step("typos", 110, "typos")
def _():
    """Two misspelt words, the second still being typed, find the place in one go, and the page says by which
    spelling. OsmAnd corrects one word a search."""
    at_map()
    opened = tap_for(SEARCH_BAR, SEARCH_PAGE)
    since = now()
    type_text("britsh musem")
    until(lambda: rows(nodes(), "british museum.*") >= 1, 60)
    time.sleep(2)
    shot("typos")
    found = dump("typos")
    check("two misspelt words find the place", opened and rows(found, "british museum.*") >= 1)
    check("the page tells which spelling it searched", shown(found, "Showing results for .british museum."))
    took = logged(r"Search page: \d+ letters searched in (\d+) ms, \d+ found, spelling corrected", since)
    check("a search tells how long it took", bool(took), took[-1][0][-90:] if took else None)
    back(3)
    at_map()

# Misspelt names of public landmarks and the row each should find
LAB = [
    ("towr bridge", "tower bridge.*"),
    ("bukingham palace", "buckingham palace.*"),
    ("westminster abey", "westminster abbey.*"),
    ("picadilly circus", "piccadilly circus.*"),
    ("trafalger square", "trafalgar square.*"),
    ("natural histry museum", "natural history museum.*"),
    ("covent gardn", "covent garden.*"),
    ("tate modrn", "tate modern.*"),
    ("st pauls cathedral", "st.? paul.s cathedral.*"),
    ("kings cross", "king.s cross.*"),
    ("lester square", "leicester square.*"),
    ("hyde prk", "hyde park.*"),
    ("oxferd street", "oxford street.*"),
    ("regant street", "regent street.*"),
    ("padington station", ".*paddington.*"),
    ("wesminster bridge", "westminster bridge.*"),
    # Short names that are right as they are
    ("the ivy", "the ivy.*"),
    ("bar italia", "bar italia.*"),
]

@step("search lab", 600, "", extra=True)
def _():
    """How the search does with misspelt names, one after the other, and how long each takes: what the ranking
    and the spelling help are tuned by. Asked for by name; no part of the regular run."""
    hits, firsts, alls = 0, [], []
    for typed, wanted in LAB:
        at_map()
        tap_for(SEARCH_BAR, SEARCH_PAGE)
        since = now()
        type_text(typed)
        hit = bool(until(lambda: rows(nodes(), wanted) >= 1, 20))
        time.sleep(1)
        took = logged(r"Search page: \d+ letters searched in (\d+) ms, \d+ found(?:.*?, the first after (\d+) ms)?", since)
        whole = int(took[-1][1]) if took else None
        first = int(took[-1][2]) if took and took[-1][2] else None
        hits += hit
        if whole is not None:
            alls.append(whole)
        if first is not None:
            firsts.append(first)
        seen = [] if hit else [n.get("text") for n in nodes() if n.get("text")
                               and n.get("class", "").endswith("TextView")][:7]
        check(f"lab: \"{typed}\" finds its place", hit, f"first results after {first} ms, all after {whole} ms"
              + (f"; on the page: {seen}" if seen else ""))
        back(3)
    at_map()
    alls.sort()
    firsts.sort()
    check("lab: most misspelt names find their place", hits >= len(LAB) * 3 // 4, f"{hits} of {len(LAB)}; "
          f"median {alls[len(alls) // 2] if alls else None} ms to the end, "
          f"{firsts[len(firsts) // 2] if firsts else None} ms to the first results")

# Searches as people type them into Google Maps: the text, what one of the first three rows then has to say, and what
# the search key is to bring: a list of places whose bar says so, one place, or either
PLAIN = [
    ("coffee", "Coffee", "list"),
    ("coffee near me", "Coffee near me", "list"),
    ("cof", "Coffee", "list"),
    ("pizza", "Pizza", "list"),
    ("best pizza nearby", "Pizza near me", "list"),
    ("restaurants", "Restaurants", "list"),
    ("resturants", "Restaurants", "list"),
    ("restaurants in soho", "Restaurants (in|near) Soho.*", "list"),
    ("pubs near kings cross", "Pubs near (London )?King.s Cross.*", "list"),
    ("petrol station", "Petrol stations", "list"),
    ("gas", "Petrol stations", "list"),
    ("cash machine", "Cash machines", "list"),
    ("atm near me", "Cash machines near me", "list"),
    ("chemist", "Pharmacies", "list"),
    ("pharmacy open now", "Pharmacies open now", "list"),
    ("supermarket", "Supermarkets", "list"),
    ("groceries", "Groceries", "list"),
    ("nearest toilet", "Toilets near me", "list"),
    ("gym", "Gyms", "list"),
    ("hotels near victoria station", "Hotels near .*Victoria.*", "list"),
    ("things to do", "Attractions", "list"),
    ("sushi", "Sushi", "list"),
    ("indian restaurant", "Indian restaurants", "list"),
    ("fish and chips", "Fish and chips", "list"),
    ("vegan", ".*vegan.*", "list"),
    ("tube station", "Tube stations", "list"),
    ("train station", "Train stations", "list"),
    ("bus stop", "Bus stops", "list"),
    ("bike parking", "Bike parking", "list"),
    ("car park", "Car parks", "list"),
    ("ev charger", "EV charging", "list"),
    ("post office", "Post offices", "list"),
    ("barber", "Hairdressers", "list"),
    ("bookshop", "Bookshops", "list"),
    ("starbucks", "Starbucks.*", "list"),
    ("nearest tesco", "Tesco.*", "list"),
    ("museums", "Museums", "list"),
]

# The same with names, some with where they are to be. In two parts: a text takes half a minute
NAMES = [
    ("tesco in camden", "Tesco.* (in|near) .*Camden.*", "list"),
    ("starbucks near victoria station", "Starbucks near .*Victoria.*", "list"),
    ("waterstones near trafalgar square", "Waterstones.*", "list|place"),
    # A name that has the word for a kind in it is a name first
    ("pizza express", "Pizza ?Express.*", "list|place"),
    ("bar italia", "Bar Italia.*", "place"),
    ("park lane", "Park Lane.*", "list|place"),
    ("10 downing street", "10 Downing Street.*|10", "place"),
    ("trafalgar sq", "Trafalgar Sq.*", "list|place"),
    ("st pauls", "St.? Paul.*", "list|place"),
    ("leicester sq station", "Leicester Square.*", "list|place"),
    ("find british museum", "(The )?British Museum", "place"),
    ("where is the national gallery", "(The )?National Gallery", "place"),
]

MORE_NAMES = [
    # A spot by its numbers, and by its plus code: both are the clock tower of the Palace of Westminster. The row has a
    # mark for the direction of writing before its numbers, and the sheet is called after the street there
    ("51.5007, -0.1246", ".?51[.]50.*|.*Westminster.*", "place"),
    ("9C3XGV2G+75", ".?51[.]50.*|.*Westminster.*", "place"),
    ("eiffel tower", "Eiffel Tower|Tour Eiffel", "place"),
    ("barcelona", "Barcelona", "place"),
    # What most people mean by a name goes before what else has it
    ("paris", "Paris", "place"),
    ("victoria", ".*Victoria.*", "place"),
    ("soho", "Soho.*", "place"),
    ("hyde park", "Hyde Park", "place"),
    ("saint pauls cathedral", "St.? Paul.s Cathedral", "place"),
    ("kings x station", ".*King.?s Cross.*", "list|place"),
    ("tesco", "Tesco", "list"),
    ("hilton hotel", ".*Hilton.*", "list|place"),
]

# The place first and the kind after it, shops by what they are called, and texts that end in half a word
PLACE_AND_KIND = [
    ("soho restaurants", "Restaurants in Soho", "list"),
    ("soho resta", "Restaurants in Soho", "list"),
    ("camden pubs", "Pubs in Camden Town", "list"),
    ("covent garden hotels", "Hotels in Covent Garden", "list"),
    ("paris hotels", "Hotels in Paris", "list"),
    ("soho theatres", "Theatres in Soho", "list"),
    ("boots store", "Boots", "list"),
    ("zara shop", "Zara.*", "list"),
    ("sheo shop", "Shoe shops", "list"),
    ("monmouth coffee", "Monmouth Coffee.*", "list"),
    # The other one is twice as far away
    ("columbia road", "Columbia Road", "place"),
    ("leicester square stati", "Leicester Square", "place"),
]

# Addresses of public places, as somebody would type or paste them
ADDRESSES = [
    ("10 downing st", "10 Downing Street.*|10", "place"),
    ("10 downing street london", "10 Downing Street.*|10", "place"),
    ("10 downing street, london", "10 Downing Street.*|10", "place"),
    ("10 Downing Street, London SW1A 2AA", "10 Downing Street.*|10", "place"),
    ("221b baker street", "221B Baker Street.*|221B|.*Sherlock Holmes.*", "place"),
    ("221b Baker St, London NW1 6XE", "221B Baker Street.*|221B|.*Sherlock Holmes.*", "place"),
    ("The Shard, 32 London Bridge St, London SE1 9SG, UK", "The Shard.*|32 London Bridge Street.*", "place"),
    ("the shard, london", "The Shard.*", "place"),
    ("30 st mary axe", "30 St.? Mary Axe.*|.*Gherkin.*", "place"),
    ("30 St Mary Axe, London EC3A 8BF", "30 St.? Mary Axe.*|.*Gherkin.*", "place"),
    ("British Museum, Great Russell St, London WC1B 3DG, United Kingdom", "(The )?British Museum", "place"),
    ("48 doughty street", "48 Doughty Street.*|.*Dickens.*", "place"),
    # The map has no such number
    ("33 gerrard street", "33 Gerrard Street", "place"),
    ("1 canada square", "(1|One) Canada Square.*", "place"),
    ("SW1A 1AA London", "SW1A 1AA", "place"),
    ("great russell street", "Great Russell Street.*", "list|place"),
    ("great russel st", "Great Russell Street.*", "list|place"),
    ("kings rd", "King.?s Road.*", "list|place"),
    ("tottenham ct rd", "Tottenham Court Road.*", "list|place"),
    ("piccadilly circus", "Piccadilly Circus.*", "place|list"),
    ("nando's, soho", "Nando.s.*", "list|place"),
    ("paris, france", "Paris", "place"),
    ("london, uk", "London", "place"),
]

def result_rows(found):
    """The rows of the search page from the top: the name, and what and where it is."""
    texts = sorted((bounds(n)[1], n.get("text")) for n in shown(found, ".+", text_only=True)
                   if 185 <= bounds(n)[0] <= 215 and bounds(n)[1] > 230 and n.get("class") != "android.widget.EditText")
    rows_ = []
    for y, text in texts:
        if rows_ and y - rows_[-1][0] <= 80 and len(rows_[-1]) == 2:
            rows_[-1] += (text,)
        else:
            rows_.append((y, text))
    return [row[1:] for row in rows_]

def typed(text):
    """The search page with that text in its field. Returns when the typing began."""
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    since = now()
    type_text(text)
    return since

def row(wanted, seconds=20, first=3):
    """The row of that name among the first ones: what and where it says it is."""
    got = until(lambda: [r for r in result_rows(nodes())[:first] if re.fullmatch(wanted, r[0], re.I)], seconds)
    return got and got[0]

def first_row(found):
    """The first row of a list of places that has its name in view: where that is, what it says, and where to tap it. Of a list that a finger has scrolled the first
    row may be cut off."""
    led = {n.get("content-desc")[len("Directions to "):] for n in shown(found, "Directions to .+")}
    names = sorted((bounds(n)[1], n.get("text"), middle(n)) for n in found if n.get("text") in led and bounds(n)[0] == 42 and bounds(n)[1] > LIST_ROWS)
    return names[0] if names else None

def tap_row(wanted):
    at = [middle(n) for n in shown(nodes(), wanted, text_only=True) if n.get("class") != "android.widget.EditText"]
    if at:
        sh("input tap {} {}".format(*at[0]))
    return bool(at)

def set_online(on):
    """The settings page, with the switch of the search online as asked for."""
    at_map()
    tap_for("Menu", "All tools")
    if not tap_for("Settings", "Distance units"):
        return False
    if switch(nodes(), "Online search") != on:
        tap("Online search", 2)
    return until(lambda: switch(nodes(), "Online search") == on, 10)

def brought():
    """What the search key has brought: a list of so many places, a place, or nothing yet."""
    found = nodes()
    if any(n.get("class") == "android.widget.EditText" for n in found):
        return None
    bar = [n.get("text") for n in found if n.get("text") and 60 <= bounds(n)[1] <= 260 and bounds(n)[0] >= 120]
    listed = shown(found, r"\d+ places?")
    if listed:
        return "list", listed[0].get("text"), bar[:1]
    return ("place", bar[:1]) if shown(found, SHEET, text_only=True) else None

@step("plain words", 1500, "", extra=True)
def _():
    """Searches as somebody would type them into Google Maps: kinds of places by their many names, "near me", "in
    Soho", "open now". Asked for by name, and with no other long step: a text takes more than a minute."""
    understood(PLAIN)

@step("typed names", 660, "", extra=True)
def _():
    """The same with names: what most people mean by one, with words around it, with where it is to be. Asked for by
    name."""
    understood(NAMES)

@step("more names", 660, "", extra=True)
def _():
    """The other half of them."""
    understood(MORE_NAMES)

@step("place and kind", 800, "streets-to-choose", extra=True)
def _():
    """The place before the kind, as many type it, and what the search key does where many streets have the name: it leaves the
    list to choose from, each with its part of the town. Asked for by name."""
    understood(PLACE_AND_KIND)
    since = typed("high street")
    until(lambda: logged(r"Search page: \d+ letters searched in", since), 25)
    enter()
    time.sleep(3)
    listed = result_rows(nodes())
    shot("streets-to-choose")
    streets = [row_ for row_ in listed if re.fullmatch("High Street", row_[0], re.I) and len(row_) > 1]
    check("many streets have the name: the search key leaves them to choose from", len(streets) >= 3 and brought() is None, listed)
    check("each tells where it is", len({row_[1] for row_ in streets}) == len(streets), [row_[1] for row_ in streets])
    back(2)
    at_map()

@step("from to", 400, "from-to from-to-directions walk-to walk-to-directions", extra=True)
def _():
    """Directions that are asked for in the search bar, as Google Maps takes them: from one place to another, and by a way
    to go. The place where the way begins stands over the list, and the search key opens the directions."""
    def ends(start, end):
        """Where the two stand in the card over the top of the map."""
        found = nodes()
        first, last = (top_of(found, name, text_only=True) for name in (start, end))
        return first and last and first < last < CARD_FOOT and (first, last)
    ASKED = r"Search page: the way to a place is asked for(, from another)?(?:, (\w+))?"
    since = typed("kings cross to british museum")
    begins = until(lambda: find("From .*King.s Cross.*", text_only=True), 40)
    there = row("(The )?British Museum", 40)
    shot("from-to")
    dump("from-to")
    check("\"kings cross to british museum\" is read as a way, with where it begins over the places where it may end",
          begins and there, (begins, there))
    enter()
    card = until(lambda: ends(".*King.s Cross.*", "(The )?British Museum.*"), 60)
    asked = logged(ASKED, since)
    route = wait_for(ROUTE, 90)
    wait_map(ABOVE_SHEET, 40)
    shot("from-to-directions")
    dump("from-to-directions")
    check("and the search key opens the directions from the one to the other", card and asked and asked[-1][1] and route,
          (card, asked and asked[-1][0], route))
    since = typed("walk to tate modern")
    there = row("Tate Modern", 40)
    shot("walk-to")
    dump("walk-to")
    enter()
    card = until(lambda: ends("Your location", "Tate Modern.*"), 60)
    asked = logged(ASKED, since)
    # The headline of the directions tells how
    on_foot = wait_for("Walk", 30)
    route = wait_for(ROUTE, 90)
    wait_map(ABOVE_SHEET, 40)
    shot("walk-to-directions")
    dump("walk-to-directions")
    check("\"walk to tate modern\" leads there from the location, on foot",
          there and card and asked and asked[-1][2] == "WALK" and on_foot and route, (there, card, asked and asked[-1][0], bool(on_foot), route))
    at_map()

@step("addresses", 700, "", extra=True)
def _():
    """The same with addresses: short forms, the town, the postcode and the country after them. Asked for by name."""
    understood(ADDRESSES)

def understood(texts):
    """What stands in the first three rows for each of the texts, after how long, and what the search key brings: a list
    or a place, by the name that the search bar has for it."""
    hits, brings, firsts = 0, 0, []
    for typed, wanted, key in texts:
        at_map()
        tap_for(SEARCH_BAR, SEARCH_PAGE)
        since = now()
        type_text(typed)
        good = lambda: any(re.fullmatch(wanted, row[0], re.I) for row in result_rows(nodes())[:3])
        until(lambda: good() or logged(r"Search page: \d+ letters searched in", since), 25)
        time.sleep(1)
        listed = result_rows(nodes())
        hit = any(re.fullmatch(wanted, row[0], re.I) for row in listed[:3])
        took = logged(r"Search page: \d+ letters searched in (\d+) ms, \d+ found(?:.*?, the first after (\d+) ms)?", since)
        first_ = int(took[-1][2]) if took and took[-1][2] else None
        enter()
        # The bar says what it is, a moment after the sheet is there: another place than the one that was meant is no answer
        got = until(lambda: next((b for b in [brought()] if b and (b[0] == "list" or b[1])), None), 25)
        named = bool(got) and any(re.fullmatch(wanted, name, re.I) for name in got[-1])
        right = bool(got) and got[0] in key.split("|") and named
        hits += hit
        brings += right
        if first_ is not None:
            firsts.append(first_)
        check(f"\"{typed}\"", hit and right, f"row {'yes' if hit else 'NO'}, key {'yes' if right else 'NO'}: {got}; "
              f"first after {first_} ms; rows: {listed[:5]}")
        if not (hit and right):
            shot("not-as-wanted-" + re.sub(r"\W+", "-", typed))
            dump("not-as-wanted-" + re.sub(r"\W+", "-", typed))
        about = [row_ for row_ in listed[:3] if len(row_) > 1 and row_[1].startswith("Approximate location")]
        if typed == "33 gerrard street":
            check("a house that the map lacks says that its place is about there",
                  about and shown(nodes(), "Approximate location.*", text_only=True), listed[:3])
        back(2)
    at_map()
    firsts.sort()
    check("most of them are understood", min(hits, brings) >= len(texts) * 0.85, f"rows {hits}, search key {brings}, "
          f"of {len(texts)}; first results after {firsts[len(firsts) // 2] if firsts else None} ms (median)")

@step("whole places", 420, "whole-park whole-city whole-part whole-photos", extra=True)
def _():
    """A park, a city and a part of town open at the size that they have: the line around them is inside of what the sheet
    leaves of the map. And the museums in the list have pictures. Asked for by name: it needs Wikipedia and OpenStreetMap."""
    def line():
        at = spots(screen(), [OUTLINE], (0, 150, 1080, 1900), near=8, step=3)
        if len(at) < 60:
            return None
        xs, ys, few = sorted(x for x, _ in at), sorted(y for _, y in at), len(at) // 100
        return xs[few], ys[few], xs[-1 - few], ys[-1 - few]
    for words, name, picture in (("hyde park", "Hyde Park", "whole-park"), ("berlin", "Berlin", "whole-city"), ("soho", "Soho", "whole-part")):
        typed(words)
        # What Wikipedia has on it comes with the row, or a moment after the key
        row(name)
        time.sleep(2)
        since = now()
        enter()
        opened = until(lambda: next((b for b in [brought()] if b and b[0] == "place" and b[1]), None), 40)
        wait_map(ABOVE_SHEET, 40)
        around = until(line, 30 if name != "Soho" else 10)
        # The line may have come after the sheet: the map goes to it then
        time.sleep(4)
        around = line()
        shot(picture)
        found = dump(picture)
        # The sheet begins some 60 pixels above the name on it
        foot = (sheet_top(found, name) or 0) - 50
        is_whole = around and around[0] > 3 and around[2] < 1077 and around[3] < foot and max(around[2] - around[0], around[3] - around[1]) > 300
        check(f"all of {name} is on the map", opened and opened[1] == [name] and (is_whole or name == "Soho" and not around),
              (opened, around, foot, [z[0] for z in logged(r"all of the place is shown, by its line.*, zoom (\d+)", since)]))
    since = typed("museums")
    enter()
    got = until(brought, 40)
    told = until(lambda: logged(r"Found list: (\d+) pictures for (\d+) places", since), 40)
    time.sleep(5)
    shot("whole-photos")
    found = dump("whole-photos")
    check("the museums in the list have pictures", got and got[0] == "list" and told and int(told[-1][1]) >= 5
          and shown(found, "Photo of .*"), (got, told and told[-1][0], len(shown(found, "Photo of .*"))))

@step("half up", 330, "half-up half-up-photos half-up-full half-up-again half-up-located half-up-list half-up-list-back", extra=True)
def _():
    """The sheet of a place that was looked for comes half up, as in Google Maps, with its pictures and what else there is to
    tell. The pin stands in the middle of the map that this leaves. Back closes it from there, and shows the list again if
    the place was one of that, with the map where it was. Asked for by name: it needs Wikipedia."""
    def is_half(found, name):
        return 1120 <= (sheet_top(found, name) or 0) <= 1300
    def pin():
        """The middle of the pin on the map between the search bar and the sheet."""
        return screen().middle_of(PIN_RED, (300, 320, 780, 1080))
    typed("national gallery")
    row("(The )?National Gallery")
    since = now()
    enter()
    opened = until(lambda: next((b for b in [brought()] if b and b[0] == "place" and b[1]), None), 40)
    wait_map(ABOVE_SHEET, 40)
    time.sleep(2)
    shot("half-up")
    found, at = dump("half-up"), pin()
    check("a place that was looked for has its sheet half up", opened and is_half(found, "National Gallery"),
          (opened, sheet_top(found, "National Gallery")))
    check("its pin is in the middle of the map above that", near(at, (540, 731), 70), at)
    photos = wait_for("Photo 1", 40)
    time.sleep(3)
    shot("half-up-photos")
    check("its photos are there without a finger", photos and is_half(nodes(), "National Gallery"),
          [line[0] for line in logged(r"Place: Wikipedia has .*", since)][-1:])
    up = whole_sheet()
    shot("half-up-full")
    back(2)
    again_ = until(lambda: is_half(nodes(), "National Gallery"), 15)
    shot("half-up-again")
    check("pulled up to the top, it goes back to there", up and again_, sheet_top(nodes(), "National Gallery"))
    # The location button is not there over a sheet that is half up: the location would come to lie behind that
    none = not find("My location")
    finger.move((540, 1300, 540, 1900), ms=500, hold=200)
    low = until(lambda: (sheet_top(nodes(), "National Gallery") or 0) > 1700, 10)
    check("the location button stands over the sheet only once that is low", none and low and wait_for("My location", 10), (none, sheet_top(nodes(), "National Gallery")))
    locate(True)
    tap("My location", 4)
    wait_map(ABOVE_SHEET)
    here = dot()
    shot("half-up-located")
    check("it takes the map to the location, and the sheet stays low", near(here, (540, 1184), 60)
          and (sheet_top(nodes(), "National Gallery") or 0) > 1700, (here, sheet_top(nodes(), "National Gallery")))
    back(2)
    check("and Back closes it", until(lambda: find(SEARCH_BAR) and not find(SHEET, text_only=True), 20))
    typed("museums")
    enter()
    got = until(brought, 40)
    wait_map(ABOVE_LIST, 40)
    time.sleep(3)
    before = screen()
    first = first_row(nodes())
    if first:
        sh("input tap {} {}".format(*first[2]))
    opened = first and wait_for(SHEET, 30, text_only=True)
    wait_map(ABOVE_SHEET, 40)
    time.sleep(2)
    shot("half-up-list")
    # The other places of the list keep their pins around it
    found, room = dump("half-up-list"), (430, 580, 650, 860)
    at, large = screen().middle_of(PIN_RED, room), screen().count(PIN_RED, room)
    check("so has one of the list, in the middle of the map", got and got[0] == "list" and opened and is_half(found, re.escape(first[1]))
          and near(at, (540, 721), 60) and large >= 2000,
          (first and first[1], sheet_top(found, re.escape(first[1])) if first else None, at, large))
    back(2)
    listed = until(list_half, 20)
    time.sleep(3)
    wait_map(ABOVE_LIST, 40)
    # By the pins: the location may lie under the sign of a saved place
    moved = pins_moved(before, screen())
    shot("half-up-list-back")
    check("Back shows the list again, and the map where it was", listed and near(moved, (0, 0), 40), (listed, moved))
    tap_for("Clear", SEARCH_BAR)

@step("sheet", 720, "sheet-half sheet-full sheet-read sheet-low sheet-ways sheet-ways-read sheet-dark", extra=True)
def _():
    """A finger on the sheet of a place and on that of the directions: where they come to rest, what a page does, and how they
    look at each height. Asked for by name: it needs Wikipedia for a page that is worth reading."""
    HALF, FULL, LOW = (1120, 1340), (200, 350), (1850, 2250)
    def edge():
        """The round button that closes the sheet: it goes with the sheet's edge, and stays at the top while the page is read."""
        at = find("Close")
        return at and at[1]
    def stands(where, seconds=15):
        return until(lambda: (lambda y: y and where[0] <= y <= where[1] and y)(edge()), seconds)
    typed("national gallery")
    row("(The )?National Gallery")
    enter()
    wait_for("Photo 1", 60)
    time.sleep(3)
    half = stands(HALF)
    shot("sheet-half")
    check("a place that was looked for stands half up", half, edge())
    if not half:
        return
    finger.move((540, 1160, 540, 1050), ms=500, hold=200)
    time.sleep(2)
    check("dragged up a little and let go, it goes back", abs((edge() or 0) - half) <= 8, (half, edge()))
    finger.move((540, 1160, 540, 860), ms=500, hold=200)
    full = stands(FULL)
    time.sleep(1)
    shot("sheet-full")
    check("dragged by more than a fifth of the way it goes on, all the way up", full, edge())
    strip, paper = screen().brightness((300, 60, 700, 150)), screen().brightness((40, 330, 200, 350))
    check("some of the map is left above it, darker than the sheet", strip < 235 and paper >= 250, (strip, paper))
    # OsmAnd's rows make the page longer than the screen
    tap("More details", 3)
    # What the emulator makes of the finger's speed is a quarter of it at times, and the page runs as far as that tells it to. Of nothing it does not run
    for _ in range(3):
        before = top_of(nodes(), "More details") or top_of(nodes(), "Fewer details")
        since = now()
        finger.move((540, 1700, 540, 1300), ms=120)
        time.sleep(3)
        speed = [int(m[1]) for m in logged(r"Sheet: let go at -?\d+, (-?\d+) pixels", since)]
        if not speed or speed[-1]:
            break
    shot("sheet-read")
    found = dump("sheet-read")
    after = top_of(found, "More details") or top_of(found, "Fewer details")
    run = None if before is None or after is None else before - after - 400
    check("thrown, its page runs on after the finger", before and speed and (run is None or run > (200 if speed[-1] < -2000 else 10)),
          (before, after, speed))
    # OsmAnd's rows further down have some of these words as well
    small = [box for box in (bounds(n) for n in shown(found, "(The )?National Gallery", text_only=True)) if box[3] < 340]
    check("the name is in a small bar at the top by now, with the round buttons", len(small) == 1 and stands(FULL, 3), (small, edge()))
    foot = find("Directions")
    # OsmAnd's row "Website" can be right above them
    beside = [box for box in (bounds(n) for n in shown(found, "Start|Website|More", text_only=True)) if foot and abs((box[1] + box[3]) / 2 - foot[1]) < 30]
    check("and the row of buttons is at the foot, with the first one a disc", foot and foot[1] > 2150 and not shown(found, "Directions", text_only=True)
          and len(beside) >= 2, (foot, beside))
    sh("input tap 420 235")
    top = until(lambda: find("Directions", text_only=True), 15)
    check("a tap on that bar takes the page back to its top", top and stands(FULL, 5), (top, edge()))
    sh("input tap 420 235")
    check("one on the name of the full sheet leaves it half up", stands(HALF), edge())
    sh("input tap 420 1230")
    check("and one there takes it all the way up again", stands(FULL), edge())
    # Back while the page still runs on: it was lost, and the next one closed the place
    finger.move((540, 1700, 540, 900), ms=90)
    back(0)
    check("Back in the middle of its run takes the sheet half up", stands(HALF), edge())
    sh("input tap 420 1230")
    stands(FULL)
    finger.move((540, 260, 540, 420), ms=80)
    check("thrown down it stands half up", stands(HALF), edge())
    finger.move((540, 1160, 540, 1460), ms=120)
    low = stands(LOW)
    time.sleep(1)
    shot("sheet-low")
    found = dump("sheet-low")
    pills = top_of(found, "Directions", text_only=True)
    check("and once more it is low, with its name and its buttons alone", low and pills and pills < 2300 and not shown(found, "(Art gallery|Museum).*", text_only=True), (low, pills))
    # A tap on one of the round buttons is that button's alone: with OsmAnd it pulled the sheet up as well
    tap("Share", 3)
    back(2)
    wait_for("Close", 20)
    time.sleep(2)
    check("a tap on Share leaves the sheet where it is", abs((edge() or 0) - (low or 0)) <= 8, (low, edge()))
    # On its side the sheet stands beside the map. Upright again half its height was the top of the screen
    sh("settings put system accelerometer_rotation 0")
    for turn in (1, 0):
        sh(f"settings put system user_rotation {turn}")
        time.sleep(6)
    wait_for("Close", 30)
    time.sleep(2)
    finger.move((540, (edge() or 2050) - 30, 540, 1500), ms=400, hold=200)
    check("half up is half up after the phone was turned and turned back", stands(HALF), edge())
    finger.move((540, 1160, 540, 1460), ms=120)
    stands(LOW)
    # The sheet of the directions has the same hand
    tap_for(SHEET, "Driving.*", text_only=True)
    ways = wait_for(ROUTE, 90)
    time.sleep(2)
    lowest = top_of(nodes(), "Drive", text_only=True)
    finger.move((540, 1830, 540, 830), ms=500, hold=200)
    up = until(lambda: (top_of(nodes(), "Drive", text_only=True) or 3000) < 500, 15)
    time.sleep(1)
    shot("sheet-ways")
    check("the sheet of the directions comes up with the finger", ways and lowest and up, (lowest, top_of(nodes(), "Drive", text_only=True)))
    before = top_of(nodes(), "Drive", text_only=True)
    finger.move((540, 1700, 540, 1300), ms=120)
    time.sleep(3)
    shot("sheet-ways-read")
    found = dump("sheet-ways-read")
    tabs = top_of(found, "Driving.*")
    check("its page runs on, and the ways to travel stay at the top", tabs and tabs < 330, (before, top_of(found, "Drive", text_only=True), tabs))
    finger.move((540, 700, 540, 1500), ms=120)
    time.sleep(2)
    finger.move((540, 700, 540, 1500), ms=120)
    time.sleep(2)
    finger.move((540, 1500, 540, 1900), ms=120)
    down = until(lambda: (top_of(nodes(), "Drive", text_only=True) or 0) > 1500, 15)
    check("thrown down it is low again, and stays while the trip is planned", down, top_of(nodes(), "Drive", text_only=True))
    back(3)
    wait_for("Close", 20)
    # Half up again, as it came, or low. What the emulator makes of the finger's speed is a quarter of it at times
    for _ in range(4):
        at = edge() or 2100
        finger.move((540, at - 20, 540, at + 180), ms=80)
        if wait_gone("Close", 8):
            break
    check("thrown down from its lowest the place's sheet goes", until(lambda: find(SEARCH_BAR) and not find("Close"), 20), edge())
    # The board of a station is counted anew every few seconds, and each time the map went back to it
    typed("westminster station")
    row("Westminster( .*)?")
    enter()
    came = wait_for("Departures", 45)
    stands(HALF)
    time.sleep(4)
    pin = screen().middle_of(PIN_RED, (0, 330, 1080, 1050))
    finger.move((300, 900, 700, 620), ms=500, hold=250)
    time.sleep(3)
    moved = screen().middle_of(PIN_RED, (0, 330, 1080, 1050))
    time.sleep(25)
    after = screen().middle_of(PIN_RED, (0, 330, 1080, 1050))
    check("the map stays where a finger has moved it while a station's board goes on", came and pin and moved and after
          and abs(moved[0] - pin[0]) > 150 and abs(after[0] - moved[0]) + abs(after[1] - moved[1]) < 20, (pin, moved, after))
    lines = lambda: [n for n in ("Jubilee", "District", "Circle") if find(n)]
    before = lines()
    sh("cmd uimode night yes")
    time.sleep(8)
    dark = lines()
    shot("sheet-dark")
    check("the station has its lines still when the phone goes dark", before and dark == before, (before, dark))
    sh("cmd uimode night no")
    time.sleep(5)

@step("online search", 720, "online-world online-world-place online-town online-offered online-results online-place online-place-full "
      "online-postcode online-key online-alone online-settings", extra=True)
def _():
    """The search online, for what the phone's maps do not have. Towns and sights come from Wikipedia as their names are
    typed, postcodes from postcodes.io, and what none of these knows from Photon. OpenStreetMap's own service allows no
    search as somebody types, so nothing goes there before the row for it is tapped. The settings switch it all off.
    Asked for by name: it needs the services to answer, and is not to bother them at each run."""
    ASKED = r"Search page: online search, (\d+) found in (\d+) ms"
    AFAR = r"Search page: places far away, (\d+) found in (\d+) ms"
    WORLD = r"Search page: world places, (\d+) found in (\d+) ms"
    def search(typed):
        at_map()
        tap_for(SEARCH_BAR, SEARCH_PAGE)
        since = now()
        type_text(typed)
        until(lambda: logged(r"Search page: \d+ letters searched in", since), 40)
        return since
    # Photon as it really is, for this step alone
    stop()
    preset("mapsand_search", {})
    fresh()
    # A sight that the phone has no map of, by the beginning of its name
    since = search("eiff")
    told = until(lambda: logged(WORLD, since), 30)
    tower = until(lambda: [n for n in shown(nodes(), "Eiffel Tower", text_only=True) if n.get("class") != "android.widget.EditText"], 20)
    time.sleep(1)
    shot("online-world")
    found = dump("online-world")
    check("a sight far away comes up as its name is begun, and the page says who has named it",
          # The second time it is in the history, above the list, with all that was asked for it
          told and int(told[-1][1]) > 0 and tower and shown(found, ".*Paris.*")
          and (again or shown(found, "Places beyond your.*Wikipedia")),
          (told and told[-1][0], result_rows(found)[:4]))
    if tower:
        sh("input tap {} {}".format(*middle(tower[0])))
    opened = tower and wait_for(SHEET, 40, text_only=True) and wait_for("Eiffel Tower", 20)
    more = until(lambda: logged(TOLD, since), 30)
    wait_map(ABOVE_SHEET, 40)
    whole_sheet()
    seen = wait_for("Photo 1", 40)
    time.sleep(3)
    shot("online-world-place")
    found = dump("online-world-place")
    rows_ = [p for p in (r".*Paris, France", "Opening hours", r".*toureiffel\.paris.*") if shown(found, p, text_only=True)]
    check("it opens with photos, and has its address, its hours and its website from OpenStreetMap",
          opened and seen and (again or more and not more[-1][1]) and len(rows_) == 3, (more and more[-1][0], rows_))
    # A town, with the line around it as OpenStreetMap has that: left and right of the pin, which is as red
    since = search("paris")
    town = until(lambda: [n for n in shown(nodes(), "Paris", text_only=True) if n.get("class") != "android.widget.EditText"], 30)
    if town:
        sh("input tap {} {}".format(*middle(town[0])))
    opened = town and wait_for(SHEET, 40, text_only=True)
    wait_map(ABOVE_SHEET, 40)
    around = until(lambda: (lambda n: n >= 400 and n)(sum(coloured([OUTLINE], (x, 480, x + 420, 1100), near=8) for x in (0, 660))), 40)
    shot("online-town")
    dump("online-town")
    check("a town far away is shown with the line around it", opened and around, around)
    far, row = ".*Sagrada Fam.*", "Search online for .*"
    since = search("sagrada familia")
    offered = wait_for(row, 20)
    time.sleep(3)
    asked = logged(r"Search page: online search", since)
    shot("online-offered")
    dump("online-offered")
    check("a search on OpenStreetMap's own server is offered, and nothing goes there before that is tapped", offered and not asked,
          f"{len(asked)} questions")
    tap(row, 1)
    told = until(lambda: logged(ASKED, since), 30)
    listed = until(lambda: [n for n in shown(nodes(), far, text_only=True) if n.get("class") != "android.widget.EditText"
                            and not re.fullmatch(row, n.get("text"))], 20)
    time.sleep(1)
    shot("online-results")
    found = dump("online-results")
    check("a tap on it finds a landmark that the phone's maps do not have", told and int(told[-1][1]) > 0 and listed,
          told and told[-1][0])
    check("the page says whose places these are", shown(found, "Online results.*OpenStreetMap contributors"))
    if listed:
        sh("input tap {} {}".format(*middle(listed[0])))
    opened = listed and wait_for(SHEET, 40, text_only=True) and wait_for(far, 20)
    wait_map(ABOVE_SHEET, 40)
    shot("online-place")
    found = dump("online-place")
    check("the place opens on the map with Directions", opened)
    # The maps on the phone know no street there: OsmAnd wrote "No address determined"
    check("the line under its name has its address", shown(found, "Place of worship · .*Barcelona"),
          [n.get("text") for n in shown(found, "Place of worship.*")])
    # Its sheet has what OpenStreetMap says of it, as that of a place on the phone's maps. That far away the phone's
    # clock does not tell whether it is open now
    whole_sheet()
    seen = wait_for("Photo 1", 40)
    time.sleep(3)
    shot("online-place-full")
    found = dump("online-place-full")
    rows_ = [p for p in (r".*Barcelona, Spain", "Opening hours", r"sagradafamilia\.org.*") if shown(found, p, text_only=True)]
    check("its sheet has photos, its address, its hours and its website",
          seen and len(rows_) == 3 and not shown(found, r"(Open|Closed)( · .*)?", text_only=True), rows_)
    # The history has it as it was
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    kept_ = tap_for(far, SHEET, 30, text_only=True)
    whole_sheet()
    told = kept_ and wait_for("Photo 1", 40)
    time.sleep(2)
    found = nodes()
    rows_ = [p for p in (r".*Barcelona, Spain", "Opening hours", r"sagradafamilia\.org.*") if shown(found, p, text_only=True)]
    # What the phone keeps of the places from online: two sights that everybody knows
    kept = sh(f"grep -o 'name=\"[^\"]*\"\\|mapsand_address' /data/data/{PKG}/shared_prefs/mapsand_online_places.xml")
    check("the history opens it with all of that again", told and len(rows_) == 3, (rows_, " ".join(kept.split())))
    since = search("SW1A 1AA")
    told = until(lambda: logged(ASKED + ", a postcode", since), 30)
    code = wait_for("Postcode.*", 20)
    shot("online-postcode")
    dump("online-postcode")
    check("a postcode is found as it is typed", told and int(told[-1][1]) == 1 and code, told and told[-1][0])
    back(3)
    # Neither the phone nor Wikipedia knows of an address far away
    since = search("5 avenue anatole france paris")
    told = until(lambda: logged(AFAR, since), 30)
    named = until(lambda: [r for r in result_rows(nodes())[:3] if re.search("Anatole.France", r[0])], 20)
    enter()
    wait_for(SHEET, 60, text_only=True)
    time.sleep(3)
    shot("online-key")
    # The one place of that name opens at once, in a part of the world that the phone has no map of
    found = dump("online-key")
    check("an address far away comes up as it is typed, and the search key opens it",
          told and int(told[-1][1]) > 0 and named and shown(found, ".*(Anatole France|Eiffel).*") and shown(found, SHEET, text_only=True)
          and not logged(ASKED, since), (told and told[-1][0], named))
    # Without a connection the page says so
    sh("svc wifi disable; svc data disable")
    try:
        search("atomium brussels")
        tap(row, 1)
        check("without a connection the page says so", wait_for("Online search needs a connection", 40))
        shot("online-alone")
    finally:
        sh("svc wifi enable; svc data enable")
        time.sleep(5)
    off = set_online(False)
    shot("online-settings")
    dump("online-settings")
    back()
    since = search("SW1A 1AA")
    time.sleep(4)
    quiet = not find(row) and not logged(r"Search page: online search", since)
    for text in ("barcel", "atomium brussels"):
        since = search(text)
        time.sleep(4)
        quiet = quiet and not logged(r"Search page: (online search|world places|places far away)", since)
    check("the settings switch it off, and nothing goes out any more", off and quiet)
    back(3)
    # On again for the steps after this one, or for a second try
    set_online(True)
    stop()
    preset("mapsand_search", {"photon": photon.address})
    fresh()

@step("far names", 720, "far-name far-name-place far-number far-other far-kinds far-name-off far-tired", extra=True)
def _():
    """What is far from all maps of the phone, by its name or its address with the town behind it, comes up as that is typed, with no tap on anything: Photon knows it (photon.py
    stands for it here). It is asked only for what nobody else knows, and told no more than the text and about where the map is. Not at all once the search online is switched off,
    and for a while not when it has had enough."""
    # The second time the first one is in the history
    name, title, town = ("chez janou paris", "Chez Janou", "Paris, France") if again else ("trattoria mario firenze", "Trattoria Mario", "Firenze, Italy")
    over(51.5072, -0.1276, 15)
    begun, since = len(photon.asked), typed(name)
    there = row(title, 40, first=1)
    shot("far-name")
    dump("far-name")
    check("a restaurant in another country comes up as its name is typed, with the town it is in", there and town in " ".join(there), there or result_rows(nodes())[:3])
    time.sleep(2)
    asked = photon.asked[begun:]
    given = [question for _, question, _ in asked]
    check("the service is asked for what was typed, and told no more than about where the map is", given and len(given) <= 2 and given[-1]["q"] == name
          and all(set(q) == {"q", "limit", "lang", "lat", "lon"} and (q["lat"], q["lon"]) == ("51.5", "-0.1") for q in given)
          and {who for _, _, who in asked} == {"Mapsand, a map app for Android"}, asked)
    opened = tap_for(title, SHEET, 40, text_only=True)
    wait_map(ABOVE_SHEET, 60)
    time.sleep(2)
    shot("far-name-place")
    # Its sheet opens low, and the pin stands in the middle of all that is left of the map
    found, red = dump("far-name-place"), screen().count(PIN_RED, (0, 480, 1080, 1750))
    check("a tap opens it, with its pin on the map there", opened and shown(found, title, text_only=True) and red >= 1500, red)

    # The number of a house, and the key as soon as it is typed
    typed("via toledo 256 napoli")
    enter()
    got = until(brought, 40)
    wait_map(ABOVE_SHEET, 60)
    shot("far-number")
    found = dump("far-number")
    check("the search key opens an address there", got == ("place", ["Via Toledo 256"]) and shown(found, ".*Napoli.*"), got)
    check("the line under it says where it is, and no kind of place, as nobody knows more", shown(found, r"80132 Napoli, Italy") and not shown(found, "User defined.*"),
          [n.get("text") for n in shown(found, ".*Napoli.*")])
    typed("hotel sacher vienna")
    there = row("Hotel Sacher.*", 40, first=2)
    shot("far-other")
    dump("far-other")
    check("a town goes by its name in English as well", there and re.search("Wien|Vienna", " ".join(there)), there or result_rows(nodes())[:3])
    if on_engine():
        typed("parking via toledo napoli")
        enter()
        got = until(lambda: next((b for b in [brought()] if b and b[0] == "list"), None), 60)
        wait_map(ABOVE_LIST, 60)
        shot("far-kinds")
        dump("far-kinds")
        check("so are the places of a kind in a street there", got and got[2] == ["Car parks near Via Toledo"] and int(re.sub(r"\D", "", got[1])) >= 1, got)

    begun = len(photon.asked)
    typed("covent garden")
    known = row("Covent Garden.*", 40)
    time.sleep(4)
    check("nobody is asked for what the phone knows", known and len(photon.asked) == begun, photon.asked[begun:])
    off = set_online(False)
    typed("rifugio auronzo")
    time.sleep(6)
    shot("far-name-off")
    check("nor for anything once the search online is switched off", off and len(photon.asked) == begun, photon.asked[begun:])
    set_online(True)
    photon.tired = True
    try:
        typed("osteria francescana modena")
        until(lambda: len(photon.asked) > begun, 20)
        time.sleep(3)
        first = len(photon.asked) - begun
        typed("getreidegasse 9 salzburg")
        offered = wait_for("Search online for .*", 20)
        time.sleep(5)
        shot("far-tired")
        dump("far-tired")
        check("a service that has had enough is left alone, and the search is there without it", first == 1 and len(photon.asked) == begun + 1 and offered,
              (first, photon.asked[begun:]))
    finally:
        photon.tired = False
        # By the app's own clock it would be left alone for two more minutes
        fresh()
    said = [m[0] for m in logged("Search page: .*", since)]
    check("the log tells how many were found, and not what was looked for", any("places far away" in line for line in said)
          and not any(re.search("mario|janou|toledo|sacher", line, re.I) for line in said), said[-3:])

@step("google link", 290, "google-link google-short-link link-pasted link-followed google-link-cold")
def _():
    global started, launched
    # What a link shared from Google Maps (maps.app.goo.gl) leads to: a name, an address and Google's ID
    museum = ("https://www.google.com/maps/place/British+Museum,+Great+Russell+St,+London+WC1B+3DG/"
              "data=!4m2!3m1!1s0x48761b323093d307:0x2fb199016d5642a7?utm_source=mstt_1&entry=gps")
    follow(museum)
    opened = wait_for(".*British Museum.*", 60) and wait_for(SHEET, 20, text_only=True)
    wait_map(ABOVE_SHEET)
    shot("google-link")
    found = dump("google-link")
    # Its opening hours show that it is the map's own place, not just the pin with the link's name
    check("a Google Maps link opens the museum", opened and shown(found, "(The )?British Museum")
          and shown(found, r"(Open|Closed|Opens|Closes|24/7).*"), [n.get("text") for n in shown(found, "(Museum|Historic).*")])
    # A short link, from the Charles Dickens Museum's own site: only its redirect has the place
    follow("https://goo.gl/maps/gupDXFcqNxS2")
    opened = wait_for(".*Dickens.*", 60) and wait_for(SHEET, 20, text_only=True)
    wait_map(ABOVE_SHEET)
    shot("google-short-link")
    found = dump("google-short-link")
    check("a short Google Maps link opens its place", opened and shown(found, "Museum.*"))
    # The same link among the words that come with it when a place is shared, in the search field
    at_map()
    if not find(SEARCH_BAR):
        tap_for("Clear", SEARCH_BAR)
    page = tap_for(SEARCH_BAR, SEARCH_PAGE)
    type_text("Charles Dickens Museum https://goo.gl/maps/gupDXFcqNxS2")
    offered = wait_for("Open the place of this link", 20)
    shot("link-pasted")
    dump("link-pasted")
    enter()
    opened = wait_for(SHEET, 60, text_only=True) and wait_for(".*Dickens.*", 20)
    wait_map(ABOVE_SHEET)
    shot("link-followed")
    found = dump("link-followed")
    check("a link pasted into the search field opens its place", page and offered and opened and shown(found, "Museum.*"))
    # The first link once more, with the app not running. The place of a link is read as soon as the maps are
    # open, and the map comes while the rest of the app's start goes on behind it. The link waited for the
    # whole start before, OsmAnd's own renderer included, which the new engine does not use
    stop()
    time.sleep(2)
    started, launched = now(), time.time()
    follow(museum)
    opened = wait_for(".*British Museum.*", 90) and wait_for(SHEET, 20, text_only=True)
    took = time.time() - launched
    wait_map(ABOVE_SHEET)
    shot("google-link-cold")
    found = dump("google-link-cold")
    check("a link opens its place with the app not running", opened and shown(found, "(The )?British Museum")
          and shown(found, r"(Open|Closed|Opens|Closes|24/7).*"), f"its sheet after {took:.0f} s")

# What the app's log says of a link
HANDED = "Map screen: another app has handed over words to look for"
ASKED_WAY = "Map screen: a link asks for a way"

def share(text):
    """What the share sheet of another app does with it."""
    sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{text}' {PKG}")

@step("links", 1260, "links-start links-start-way links-address links-name links-around links-google links-way links-walk links-ride links-shared links-page links-search links-pin links-osmand links-osmand-way links-nowhere links-track", extra=True)
def _():
    """What other apps hand over: words to look for, with a spot or without, a way with its ends, a text that was shared, and the launcher's own way to the search. All of it comes up on our
    own pages, and over whatever was open. A link that names no place left an empty screen before."""
    global started, launched
    handed, asked = HANDED, ASKED_WAY
    if find("Stop navigation"):
        end_trip()
    # One that starts the app, whose map was miles away and miles up
    over(51.4700, -0.4543, 11)
    stop()
    started, launched = now(), time.time()
    follow("geo:51.5072,-0.1276?z=18")
    there = wait_for(SHEET, 90, text_only=True)
    wait_map(ABOVE_SHEET, 60)
    time.sleep(2)
    shot("links-start")
    dump("links-start")
    seen, on_it = screen(), dot()
    houses = sum(seen.count(colour, ABOVE_SHEET, near=3) for colour in (HOUSE, BUSY_HOUSE))
    check("one that starts the app brings the map to its place, and as near as it says", there and near(on_it, (540, 775), 60) and (houses > 10000 or not on_engine()), (on_it, houses))
    # One that only moves the map, while the app is there: the map stayed where it was before
    back()
    until(lambda: shown(nodes(), SEARCH_BAR) and not shown(nodes(), SHEET, text_only=True), 15)
    view("https://osmand.net/map#17/51.5072/-0.1276")
    there = until(lambda: near(dot(), (540, 1184), 60), 20)
    check("one that only moves the map does so while the app is there", there, dot())
    # The sheet was made anew five times a second for as long as nobody had looked up what is at its ends, and could not be read by then
    at_map()
    stop()
    started, launched = now(), time.time()
    follow("https://www.google.com/maps/dir/?api=1&origin=51.5194,-0.1270&destination=51.5096,-0.0765&travelmode=bicycling")
    led = way_open("Cycle", "(?!Looking up).+", "(?!Looking up).+")
    shot("links-start-way")
    check("one for a way that starts the app has the names of both ends, and its sheet is at rest", led, [n.get("text") for n in nodes() if n.get("text")][:8])
    # An address as a calendar or a contact has it, with a page of ours open over the map
    opened = open_privacy()
    since = now()
    follow("geo:0,0?q=48+Doughty+Street,+London")
    got = until(brought, 90)
    time.sleep(2)
    shot("links-address")
    dump("links-address")
    check("an address from another app opens as a place, over a page that was open", opened and got and got[0] == "place" and "Doughty" in " ".join(got[1]) and logged(handed, since), got)
    # The name of a place that is right there: nothing has to be looked for
    since = now()
    follow("geo:51.5194,-0.1270?q=British+Museum")
    there = until(lambda: [g for g in [brought()] if g and g[0] == "place" and "British Museum" in " ".join(g[1])], 60)
    shot("links-name")
    dump("links-name")
    check("the name of a place with its spot opens the place itself", there and not logged(handed, since), there or brought())
    # A word with a spot: Greenwich, more than five miles from the phone
    follow("geo:51.4826,-0.0077?q=pharmacy")
    there = until(lambda: [g for g in [brought()] if g and g[0] == "list"], 90)
    time.sleep(2)
    shot("links-around")
    far = row_distances(dump("links-around"), (600, LIST_ROWS, 1080, 2330))
    check("a word that comes with a spot is looked for around there", there and far and min(far) > 6500, (there, far))
    # "&" ends a part of a link, but not where it is written by its number
    at_map()
    follow("geo:0,0?q=Marks+%26+Spencer")
    got = until(brought, 90)
    check("words with an ampersand are taken whole", got and "Spencer" in " ".join(got[-1]), got)
    # Google's own kind of link for a search
    at_map()
    since = now()
    follow("https://www.google.com/maps/search/?api=1&query=Tate+Modern")
    got = until(brought, 90)
    time.sleep(2)
    shot("links-google")
    dump("links-google")
    check("what a link of Google Maps looks for is looked for here", got and got[0] == "place" and "Tate Modern" in " ".join(got[1]) and logged(handed, since), got)
    # The way to an address, which was "invalid" for OsmAnd
    at_map()
    since = now()
    follow("google.navigation:q=48+Doughty+Street,+London")
    led = way_open("Drive|Walk|Cycle", "Your location", ".*Doughty.*")
    shot("links-way")
    found = dump("links-way")
    check("one that asks for the way to an address opens its directions", led and logged(asked, since), [n.get("text") for n in found if n.get("text")][:12])
    # While these are open: a way on foot from a place in words to a spot, and one by bicycle between two spots
    since = now()
    follow("https://www.google.com/maps/dir/?api=1&origin=Tate+Modern&destination=51.5138%2C-0.0984&travelmode=walking")
    led = way_open("Walk", "Tate Modern.*", ".+")
    shot("links-walk")
    found = dump("links-walk")
    check("one for a way on foot from somewhere else has both ends", led and logged(asked + ", from another place, WALK", since), [n.get("text") for n in found if n.get("text")][:12])
    since = now()
    follow("https://www.openstreetmap.org/directions?engine=fossgis_osrm_bike&route=51.5080%2C-0.1281%3B51.5194%2C-0.1270")
    led = way_open("Cycle", "(?!Your location|Tate).+", ".+")
    shot("links-ride")
    found = dump("links-ride")
    check("OpenStreetMap's for a way by bicycle is read as well", led and logged(asked + ", from another place, CYCLE", since), [n.get("text") for n in found if n.get("text")][:12])
    # A text that was shared, in two lines
    at_map()
    since = now()
    share("10 Downing Street\nLondon")
    got = until(brought, 90)
    time.sleep(2)
    shot("links-shared")
    dump("links-shared")
    check("a text that is shared with the app is looked for on our page", got and "10 Downing Street" in " ".join(got[-1]) and logged(handed, since), got)
    # The address of a web page is nobody's business but the phone's
    at_map()
    begun, since = len(photon.asked), now()
    share("Worth a read https://www.example.org/news/rifugio-auronzo")
    looked = until(lambda: logged(r"Search page: \d+ letters searched", since), 60)
    time.sleep(8)
    shot("links-page")
    check("a web address that is shared is told to nobody online", looked and len(photon.asked) == begun and not logged("Search page: (world places|online search|places far away)", since),
          (bool(looked), photon.asked[begun:]))
    # The app's own list of shortcuts at its icon
    at_map()
    sh(f"am start -n {PKG}/net.osmand.plus.activities.MapActivity -a android.intent.action.VIEW -d 'osmand.shortcuts://shortcut?id=search'")
    page = wait_for(SEARCH_PAGE, 40)
    shot("links-search")
    dump("links-search")
    check("the launcher's shortcut to the search opens our page", page and find(SEARCH_PAGE) and field_text() == "", field_text())
    # Over what else can be open. The pin for a spot on the map: the page that asked for one was there again once the pin had to go, over the way of the link
    at_map()
    tap_for("Directions", "Choose destination")
    tap_for("Choose destination", "Choose on map")
    pinned = tap_for("Choose on map", "Select", 30, text_only=True)
    follow("google.navigation:q=51.5081,-0.0761")
    led = way_open("Drive|Walk|Cycle", "Your location", ".+")
    time.sleep(3)
    shot("links-pin")
    found = dump("links-pin")
    check("a way comes in place of the pin for a spot on the map, with no page over it", pinned and led and shown(found, WAYS) and not any(n.get("class") == "android.widget.EditText" for n in found),
          (bool(pinned), bool(led), [n.get("text") for n in found if n.get("text")][:8]))
    # OsmAnd's own search, and OsmAnd's own kinds of links
    theirs = their_search()
    follow("https://osmand.net/map?pin=51.5194,-0.1270")
    there = until(lambda: [g for g in [brought()] if g and g[0] == "place"], 40)
    shot("links-osmand")
    found = dump("links-osmand")
    check("the place of one of OsmAnd's own links is not behind its search", theirs and there and not shown(found, THEIR_SEARCH), (bool(theirs), there, [n.get("text") for n in found if n.get("text")][:8]))
    at_map()
    page = tap_for(SEARCH_BAR, SEARCH_PAGE)
    follow("https://osmand.net/map/navigate/?end=51.5194,-0.1270&profile=pedestrian")
    led = way_open("Walk", "Your location", ".+")
    shot("links-osmand-way")
    found = dump("links-osmand-way")
    check("nor is the way of one behind our search page", page and led and not any(n.get("class") == "android.widget.EditText" for n in found),
          (bool(page), bool(led), [n.get("text") for n in found if n.get("text")][:8]))
    at_map()
    follow("geo:nowhere")
    back_there = until(lambda: any(shown(found, SEARCH_BAR) or shown(found, SEARCH_PAGE) for found in [nodes()]), 40)
    shot("links-nowhere")
    check("one that names no place leaves the app as it was", back_there, [n.get("text") for n in nodes() if n.get("text")][:6])
    # Something to load comes only when somebody has said so
    at_map()
    view("https://osmand.net/open-gpx?url=https%3A%2F%2Fwww.example.org%2Friver-walk.gpx")
    question = wait_for("Load this track.", 40)
    shot("links-track")
    found = dump("links-track")
    check("one that has a track to load is asked about first", question and shown(found, r".*river-walk.*example\.org.*", text_only=True) and shown(found, "Load") and shown(found, "Cancel"),
          [n.get("text") for n in found if n.get("text")][:6])
    tap("Cancel", 2)
    at_map()

@step("links start", 900, "links-cold links-words links-over links-refused links-again", extra=True)
def _():
    """Links that find the app closed, on a page of OsmAnd's, or without leave to know where the phone is. And what was shared once is not looked for again."""
    global started, launched
    def cold(open_):
        """The app is not there at all, and what is opened starts it."""
        global started, launched
        stop()
        locate(True)
        started, launched = now(), time.time()
        open_()
        return started
    # The maps are not open yet, and nothing would be found on them
    since = cold(lambda: view("google.navigation:q=51.5194,-0.1270&mode=w"))
    led = way_open("Walk", "Your location", ".+")
    shot("links-cold")
    found = dump("links-cold")
    check("one for a way starts the app, and has its directions there", led and logged(ASKED_WAY + ", WALK", since), [n.get("text") for n in found if n.get("text")][:12])
    # Both ends are names, and each is looked for in its turn
    at_map()
    since = now()
    follow("https://www.google.com/maps/dir/?api=1&origin=Tate+Modern&destination=British+Museum&travelmode=walking")
    led = way_open("Walk", "Tate Modern.*", "British Museum.*")
    shot("links-words")
    found = dump("links-words")
    check("a way between two places that are names only", led and logged(ASKED_WAY + ", from another place, WALK", since), [n.get("text") for n in found if n.get("text")][:12])
    at_map()
    tap_for("Menu", "All tools")
    tap_for("Settings", "Distance units")
    for _ in range(2):
        finger.move((540, 1900, 540, 500), ms=300, hold=150)
        if wait_for("All OsmAnd settings", 8):
            break
    theirs = tap_for("All OsmAnd settings", "Global settings|OsmAnd settings|Configure profile.*|Profiles.*", 30)
    since = now()
    follow("google.navigation:q=48+Doughty+Street,+London")
    led = way_open("Drive|Walk|Cycle", "Your location", ".*Doughty.*")
    shot("links-over")
    found = dump("links-over")
    check("the directions are not behind OsmAnd's settings", theirs and led and logged(ASKED_WAY, since), (theirs, [n.get("text") for n in found if n.get("text")][:12]))
    # A phone that may not be asked where it is: the way begins somewhere else then
    places = [f"android.permission.ACCESS_{kind}_LOCATION" for kind in ("FINE", "COARSE")]
    try:
        for place in places:
            sh(f"pm revoke {PKG} {place}")
        since = cold(lambda: view("google.navigation:q=51.5194,-0.1270"))
        refuse = "Don.t allow"
        for _ in range(3):
            # Once by OsmAnd when it starts, and once for the directions
            if not wait_for(refuse, 40, text_only=True):
                break
            tap(refuse, 3, text_only=True)
            if find("Choose start point"):
                break
        page = wait_for("Choose start point", 40)
        shot("links-refused")
        found = dump("links-refused")
        check("where the app may not know the phone's place, the directions ask for another start", page and not field_text(), [n.get("text") for n in found if n.get("text")][:12])
    finally:
        stop()
        for place in places:
            sh(f"pm grant {PKG} {place}; pm clear-permission-flags {PKG} {place} user-set user-fixed")
    # Android ends an app that has been out of sight for a while, and starts it with what it was started for once. Meanwhile it was opened by its icon as well
    cold(lambda: share("10 Downing Street"))
    first = until(brought, 120)
    back(2)
    for _ in range(2):
        sh("input keyevent HOME")
        time.sleep(3)
        launch(4)
        wait_for(SEARCH_BAR, 30)
    sh("input keyevent HOME")
    time.sleep(3)
    ended = until(lambda: (sh(f"am kill {PKG}"), not sh(f"pidof {PKG}").strip())[1], 40, every=3)
    since = now()
    launch(8)
    wait_for(SEARCH_BAR, 60)
    time.sleep(10)
    shot("links-again")
    check("what was looked for once is not looked for again when Android has ended the app", first and ended and shown(nodes(), SEARCH_BAR) and not brought()
          and not logged(HANDED, since), (first, ended, brought()))
    at_map()

@step("station", 95, "station-results station-sheet departures")
def _():
    # King's Cross St. Pancras from search, then the sheet pulled up to its departure board
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    type_text("kings cross st pancras")
    # Not the field, which has no apostrophe
    listed = wait_for(r"King.s Cross St.? Pancras", 60)
    time.sleep(3)
    shot("station-results")
    dump("station-results")
    check("a station is found without its apostrophe", listed)
    tap_for(r"King's Cross St.? Pancras.*", SHEET, 30, text_only=True)
    wait_for("Departures", 30)
    time.sleep(3)
    shot("station-sheet")
    found = dump("station-sheet")
    height = screen().height
    button = shown(found, SHEET, text_only=True)
    check("Directions on the station's sheet", button and bounds(button[0])[3] < height - 60)
    check("the station's lines", all(shown(found, line) for line in ("Victoria", "Piccadilly", "Northern")))
    # A station's sheet comes half up, with its departures. OsmAnd takes all from the top of the map then
    crosses = [bounds(n)[1] for n in shown(found, "Clear")]
    check("what was looked for stays in the bar while the sheet is half up", button and bounds(button[0])[1] < 1800 and crosses and min(crosses) < 320,
          f"the sheet's buttons at {button and bounds(button[0])[1]}, the bar's cross at {crosses}")
    pull_up((540, 2000, 540, 800), SHEET, text_only=True)
    shot("departures")
    found = dump("departures")
    due = [n for n in shown(found, r"Due|\d+ min")]
    # With hardly a train left (the end of a night, Christmas Day) TfL itself lists a few arrivals or none for
    # King's Cross St Pancras, and four of them cannot be asked of the app
    listed = None if len(due) >= 4 else tfl_lists("940GZZLUKSX")
    check("live departures", len(due) >= 4 or (listed is not None and listed < 8 and len(due) <= listed + 2),
          len(due) if listed is None else f"{len(due)}, and TfL lists {listed} now")
    # A station's sheet closed with Back three times ends the app, and the next link starts it again: once the
    # old screen's end took the new one's menus away
    back()
    back()
    back()

# A time of day, and what the log says of the page of one bus or train
CLOCK = r"\d{1,2}:\d{2}(\s?[AP]M)?"
RUN = (r"a page of one (\S+) has (\d+) stops, (\d+) of them live, (\d+|nobody knows how many) to go until here, "
       r"(\d+) points of its way")
BOARD = r"a page of a stop has (\d+) departures of (\d+) lines"

def head_end(found, from_):
    """How far down the screen the head of such a page reaches: under the stop that one looks from are the tabs of the line's other departures."""
    return (top_of(found, from_, text_only=True) or 0) + 216

def stops_listed(found, from_):
    """The stops on the page of a bus or a train from the top: the name of each, its time, and where that is."""
    listed = []
    for clock in shown(found, CLOCK, text_only=True):
        x, y = middle(clock)
        names = [n.get("text") for n in shown(found, ".+", text_only=True) if bounds(n)[0] < 640 and abs(middle(n)[1] - y) <= 40]
        if x > 800 and y > head_end(found, from_) and names:
            listed.append((names[0], clock.get("text"), (x, y)))
    return sorted(listed, key=lambda stop: stop[2][1])

def in_time(listed):
    """Whether each stop comes after the one above it, midnight or not."""
    at = [minutes(clock) for _, clock, _ in listed]
    return all((b - a) % 1440 < 720 for a, b in zip(at, at[1:]))

def tabs_of(found, from_):
    """The departures beside that one: when each is, and where its tab is."""
    head = head_end(found, from_)
    return sorted((middle(n), n.get("text")) for n in shown(found, CLOCK, text_only=True) if head - 216 < middle(n)[1] < head)

@step("one train", 460, "train-board train-page train-stops train-stop train-later train-all train-line", extra=True)
def _():
    """A tap on a departure shows that one train: its stops with their times, where it is, and those of its line after it. A stop there leads to all
    that leaves it, and Back goes the same way back, as in Google Maps. TfL itself is asked, so there have to be trains: not in the small hours."""
    typed("oxford circus")
    row("Oxford Circus", 40)
    tap_row("Oxford Circus")
    board = wait_for("Departures", 40, text_only=True)
    time.sleep(5)
    def leaving():
        """Where to tap for a train that is still there when its page has come: the rows are in the order in which they leave. Not at the very edge of the
        screen, where the system takes the finger."""
        found = nodes()
        top = top_of(found, "Departures", text_only=True) or 0
        return sorted((middle(n) for n in shown(found, r"\d+ min", text_only=True) if bounds(n)[1] > top and bounds(n)[3] < 2320 and bounds(n)[0] > 640),
                      key=lambda at: -at[1])
    due = until(leaving, 60)
    shot("train-board")
    dump("train-board")
    if not check("a station has its departures", board and due, len(due or [])):
        say("TfL lists", tfl_lists("940GZZLUOXC"))
        return
    from_, since = "from Oxford Circus.*", now()
    sh("input tap {} {}".format(*due[0]))
    page = wait_for(from_, 20, text_only=True)
    told = until(lambda: [m for m in logged(RUN, since) if int(m[2]) >= 3 and int(m[5]) >= 3], 40)
    time.sleep(4)
    shot("train-page")
    found = dump("train-page")
    check("a tap on a departure opens that one train with its stops, live", page and told and int(told[-1][3]) >= 2, told and told[-1][0])
    tabs = tabs_of(found, from_)
    check("with those of its line that leave after it beside it", len(tabs) >= 2, [clock for _, clock in tabs])
    above = (0, 480, 1080, (top_of(found, from_, text_only=True) or 1300) - 200)
    line = until(lambda: coloured(TFL, above, 3) >= 1500 and coloured(TFL, above, 3), 30)
    check("the map above shows where it goes", line, line or coloured(TFL, above, 3))
    pull_up((540, 1900, 540, 500), from_, text_only=True)
    shot("train-stops")
    found = dump("train-stops")
    listed = stops_listed(found, from_)
    check("the stops ahead have their times, each after the one before", len(listed) >= 4 and in_time(listed), [stop[:2] for stop in listed])
    if len(listed) >= 3:
        name, _, at = listed[2]
        since = now()
        sh("input tap {} {}".format(*at))
        told = until(lambda: [m for m in logged(BOARD, since) if int(m[1]) > 0], 30)
        time.sleep(1)
        shot("train-stop")
        found = dump("train-stop")
        check("a tap on one of them opens all that leaves there", told and shown(found, re.escape(name) + ".*", text_only=True) and not shown(found, from_),
              (name, told and told[-1][0]))
        back(1)
        found = nodes()
        check("and Back leads back to the train", shown(found, from_) and len(stops_listed(found, from_)) >= 4)
    if len(tabs) >= 2:
        # The sheet is up now
        at, clock = tabs_of(nodes(), from_)[-1]
        since = now()
        sh("input tap {} {}".format(*at))
        told = until(lambda: [m for m in logged(RUN, since) if int(m[2]) >= 3], 30)
        time.sleep(2)
        shot("train-later")
        listed = stops_listed(dump("train-later"), from_)
        # What is known of it live can be a minute or two off what the board of the stop says
        check("another departure has its own stops", told and listed and abs(minutes(listed[0][1]) - minutes(clock)) <= 3,
              (clock, [stop[:2] for stop in listed[:3]]))
    tap("Close", 2)
    back_ = wait_for("Departures", 20, text_only=True)
    check("the cross leads back to the station", back_ and not find(from_))
    whole_sheet()
    lines = "Victoria|Central|Bakerloo"
    def of_lines(found):
        """The lines at the head of the page, and those of its rows."""
        names = sorted((bounds(n)[1], middle(n), n.get("text")) for n in shown(found, lines, text_only=True))
        head = names[0][0] if names else 0
        return {name: at for y, at, name in names if y <= head + 60}, {name for y, _, name in names if y > head + 60}
    opened = tap("All departures", 2, text_only=True) and wait_gone("All departures", 15)
    shot("train-all")
    chips, listed = of_lines(dump("train-all"))
    check("all departures stand in one list, whatever the line", opened and len(chips) >= 2 and len(listed) >= 2, (sorted(chips), sorted(listed)))
    if chips:
        name = min(chips, key=lambda n: chips[n][0])
        sh("input tap {} {}".format(*chips[name]))
        time.sleep(2)
        shot("train-line")
        _, listed = of_lines(dump("train-line"))
        check("a tap on a line leaves only that one", listed == {name}, (name, sorted(listed)))
        sh("input tap {} {}".format(*chips[name]))
        time.sleep(1)
        _, listed = of_lines(nodes())
        check("and the next tap brings the others back", len(listed) >= 2, sorted(listed))
    tap("Close", 2)
    at_map()

LINE_PAGE = r"a page of a line has (\d+) ways and (\d+) stations near here, (\d+|no) departures for (\d+) places, (\d+) points of its way"
ALL_LINES = r"the page of all lines has (\d+) of them, (\d+) with a trouble"
VICTORIA, NORTHERN, BUS_RED = (0x00, 0x98, 0xD4), (0x00, 0x00, 0x00), (0xDC, 0x24, 0x1F)

@step("line", 760, "line-search line-page line-station line-stations line-stop line-again line-states line-ways line-other line-dark line-bus line-bus-run line-badge", extra=True)
def _():
    """The lines of London's public transport in the search, each with a page of its own, as in Google Maps: what comes next at the stations near here, how it
    runs, where it goes, and all of it on the map. One more page tells how all of them run. TfL itself is asked: in the small hours only a bus has anything to come."""
    clock = datetime.now(timezone.utc)
    trains = not 0.4 <= clock.hour + clock.minute / 60 < 5.9
    def named(found, title):
        """Where the badge with the words beside it stands, which has the whole name for whoever listens."""
        return sorted((middle(n) for n in found if re.fullmatch(title, n.get("content-desc", "")) and n.get("class") != "android.widget.EditText"), key=lambda at: at[1])
    def told(since, seconds=45):
        return until(lambda: [m for m in logged(LINE_PAGE, since) if m[3] != "no"], seconds)
    def tabs_under(found, about):
        """The stations near here, from the left."""
        under_ = [bounds(n)[3] for n in shown(found, about, text_only=True)]
        return sorted((middle(n), n.get("text")) for n in shown(found, ".+", text_only=True) if under_ and under_[0] <= middle(n)[1] <= under_[0] + 150)
    def on_map(found, colour, about):
        top = (top_of(found, about, text_only=True) or 1300) - 150
        return coloured((colour,), (0, 480, 1080, top), 4)

    about = "Tube · Brixton to Walthamstow Central"
    typed("victoria line")
    offered = until(lambda: named(nodes(), "Victoria line"), 20)
    time.sleep(3)
    shot("line-search")
    found = dump("line-search")
    listed = result_rows(found)
    parts = [r[0] for r in listed if re.search("tunnel|viaduct|bridge|platform", " ".join(r), re.I)]
    # Its name is no text of its own: what stands under it is the first of the rows
    check("a line of the Tube is found by its name, above all else, and none of its tunnels", offered and listed and listed[0][0] == about and not parts, (listed[:3], parts))
    since = now()
    enter()
    first = told(since)
    time.sleep(2)
    drawn = until(lambda: on_map(nodes(), VICTORIA, about) >= 1200, 60, every=3)
    wait_map(ABOVE_SHEET, 40)
    shot("line-page")
    found = dump("line-page")
    near_ = tabs_under(found, about)
    check("the search key opens the page of the line, with its stations near here", first and closed() and named(found, "Victoria line") and len(near_) == 3, (first and first[-1][0], near_))
    due = [n.get("text") for n in shown(found, r"Due|\d+|\d+:\d+\s[AP]M", text_only=True)]
    check("with what comes next there, or that nothing does at this hour", first and (int(first[-1][3]) > 0 and due if trains else True), (trains, first and first[-1][3], due[:6]))
    state = [n.get("text") for n in shown(found, "(?s)Good service|.*(line:|service|Service|closed|Closed).*", text_only=True)]
    check("and how it runs", state, state[:3])
    if on_engine():
        check("the line is on the map in its colour, from end to end", drawn, on_map(found, VICTORIA, about))
    bar = [n for n in shown(found, "Victoria line", text_only=True) if bounds(n)[3] < 420]
    check("its name stands in the search bar, and nothing else lies on the map", bar and not shown(found, "Restaurants") and not find("Directions"), len(bar))
    if len(near_) > 1:
        since = now()
        sh("input tap {} {}".format(*near_[1][0]))
        second = told(since)
        time.sleep(3)
        wait_map(ABOVE_SHEET, 40)
        shot("line-station")
        found = dump("line-station")
        check("a tap on another station tells what comes there, and the map goes to it", second and tabs_under(found, about) and engine_said("moved by OsmAnd, .*", since),
              (near_[1][1], second and second[-1][0]))

    pull_up((540, 1900, 540, 500), about, text_only=True)
    stations = ["Brixton", "Stockwell", "Vauxhall", "Pimlico", "Victoria", "Green Park", "Oxford Circus", "Warren Street", "Euston", "King's Cross St. Pancras", "Highbury & Islington",
                "Finsbury Park", "Seven Sisters", "Tottenham Hale", "Blackhorse Road", "Walthamstow Central"]
    def stops(found, names):
        """Those of the names that stand under each other in the list, from the top, and where."""
        top = top_of(found, "Stations|Stops", text_only=True) or 0
        return sorted((bounds(n)[1], n.get("text"), middle(n)) for n in found if n.get("text") in names and bounds(n)[1] > top and bounds(n)[3] < 2300)
    seen_ = []
    for _ in range(6):
        seen_ = stops(nodes(), stations)
        if len(seen_) >= 8:
            break
        finger.move((540, 1900, 540, 1000), ms=400, hold=150)
        time.sleep(1.5)
    shot("line-stations")
    seen_ = stops(dump("line-stations"), stations)
    order = [stations.index(name) for _, name, _ in seen_]
    check("all its stations stand in a list, in their order", len(order) >= 8 and (order == sorted(order) or order == sorted(order, reverse=True)), [name for _, name, _ in seen_])
    if len(seen_) > 3:
        _, name, at = seen_[2]
        since = now()
        sh("input tap {} {}".format(*at))
        board = until(lambda: logged(BOARD, since), 30)
        time.sleep(1)
        shot("line-stop")
        found = dump("line-stop")
        check("a tap on one of them opens all that leaves there", board and shown(found, re.escape(name) + ".*", text_only=True), (name, board and board[-1][0]))
        back(2)
        check("and Back leads back to the line", named(nodes(), "Victoria line"))
    back(2)
    again_ = until(lambda: field_text() == "victoria line", 15)
    shot("line-again")
    check("Back leads from the line to the words that it was looked for with", again_, field_text())

    typed("tube status")
    since = now()
    enter()
    states = until(lambda: logged(ALL_LINES, since), 40)
    time.sleep(1)
    shot("line-states")
    found = dump("line-states")
    good = shown(found, "Good service", text_only=True)
    check("the state of all lines is a page as well", states and int(states[-1][1]) >= 18 and shown(found, "Tube and train status", text_only=True) and shown(found, "Bakerloo|Central|Victoria|Northern|Jubilee", text_only=True),
          (states and states[-1][0], len(good)))
    at = None
    for _ in range(5):
        found = nodes()
        at = next((middle(n) for n in shown(found, "Northern", text_only=True) if 700 < bounds(n)[1] < 2250), None)
        if at:
            break
        finger.move((540, 1900, 540, 1200), ms=400, hold=150)
        time.sleep(1.5)
    since = now()
    if at:
        sh("input tap {} {}".format(*at))
    northern = told(since)
    until(lambda: len(logged(LINE_PAGE, since)) and int(logged(LINE_PAGE, since)[-1][5]) > 60, 40)
    time.sleep(3)
    wait_map(ABOVE_SHEET, 40)
    shot("line-ways")
    found = dump("line-ways")
    check("a tap on one of them opens its page", at and northern and int(northern[-1][1]) >= 4 and named(found, "Northern line"), northern and northern[-1][0])
    ways_, whole = [], "Tube · .* to .*"
    for go in range(7):
        found = nodes()
        ways_ = [n for n in shown(found, ".+ – .+", text_only=True) if bounds(n)[3] < 2250]
        if len(ways_) > 1:
            break
        # The page of all lines may have been at full height, and this one is then
        if go == 0:
            pull_up((540, 1900, 540, 500), whole, text_only=True)
        else:
            finger.move((540, 1900, 540, 1100), ms=400, hold=150)
        time.sleep(1.5)
    chosen, ends = None, None
    if len(ways_) > 1:
        # The way that goes by the nearest station is chosen already, with a tick before its name
        chosen = min((middle(n), n.get("text")) for n in ways_)
        sh("input tap {} {}".format(*chosen[0]))
        time.sleep(2)
        ends = re.fullmatch(r"(.+) – (.+?)( via .+)?", chosen[1])
    shot("line-other")
    found = dump("line-other")
    first_ = ends and [bounds(n)[1] for n in shown(found, re.escape(ends[1]), text_only=True)]
    ticked = chosen and [n.get("text") for n in shown(found, re.escape(chosen[1]), text_only=True) if bounds(n)[0] > chosen[0][0] - (bounds(ways_[0])[2] - bounds(ways_[0])[0]) // 2 + 20]
    check("where a line has more than one way to go, each of them has a chip and its own stations", ends and first_ and ticked, ([n.get("text") for n in ways_], ticked))
    sh("cmd uimode night yes")
    time.sleep(5)
    for _ in range(4):
        if (top_of(nodes(), whole, text_only=True) or 0) > 900:
            break
        finger.move((540, 500, 540, 1500), ms=400, hold=150)
        time.sleep(1.5)
    wait_map(ABOVE_SHEET, 60, dark=True)
    shot("line-dark")
    dim = screen().brightness((0, 1700, 1080, 2250))
    check("the sheet turns dark while it is open", dim < 90, dim)
    sh("cmd uimode night no")
    time.sleep(5)
    back(2)
    check("Back leads back to all lines", shown(nodes(), "Tube and train status", text_only=True))
    tap("Close", 2)
    check("the cross leads to the bare map", until(lambda: shown(nodes(), SEARCH_BAR) and not shown(nodes(), "Tube and train status", text_only=True), 20))

    typed("bus 24")
    since = now()
    enter()
    bus = told(since)
    red_ = until(lambda: on_map(nodes(), BUS_RED, ".* to .*") >= 600, 60, every=3)
    wait_map(ABOVE_SHEET, 40)
    shot("line-bus")
    found = dump("line-bus")
    check("a bus has such a page too, with what comes at its stops near here at any hour", bus and int(bus[-1][3]) > 0 and named(found, "Bus 24") and (red_ or not on_engine()),
          (bus and bus[-1][0], on_map(found, BUS_RED, ".* to .*")))
    due = sorted((middle(n) for n in shown(found, r"\d+", text_only=True) if bounds(n)[0] > 640 and bounds(n)[1] > (top_of(found, ".* to .*", text_only=True) or 0)), key=lambda p: (p[1], p[0]))
    if due:
        since = now()
        sh("input tap {} {}".format(*due[0]))
        ride = until(lambda: [m for m in logged(RUN, since) if int(m[2]) >= 3], 40)
        time.sleep(2)
        shot("line-bus-run")
        found = dump("line-bus-run")
        check("a tap on its minutes opens that one bus with its stops", ride and len(shown(found, CLOCK, text_only=True)) >= 3, ride and ride[-1][0])
        back(2)

    typed("oxford circus")
    row("Oxford Circus", 40)
    tap_row("Oxford Circus")
    wait_for("Departures", 40, text_only=True)
    time.sleep(3)
    badge = sorted((middle(n) for n in shown(nodes(), "Victoria", text_only=True)), key=lambda p: p[1])
    since = now()
    if badge:
        sh("input tap {} {}".format(*badge[0]))
    from_ = told(since)
    time.sleep(3)
    shot("line-badge")
    found = dump("line-badge")
    near_ = tabs_under(found, about)
    check("a tap on the badge of a line at a station opens the line's page, which begins with that station", badge and from_ and named(found, "Victoria line") and near_ and near_[0][1] == "Oxford Circus",
          (from_ and from_[-1][0], near_))
    tap("Close", 2)
    check("and the cross leads back to the station", wait_for("Departures", 20, text_only=True) and not named(nodes(), "Victoria line"))
    at_map()

@step("line kept", 560, "kept-line kept-turned kept-closed kept-board kept-pier", extra=True)
def _():
    """The page of a line stays when the phone is turned, and takes its line off the map as it goes. And two boards of what TfL calls by another name in its
    lists than on its boards: the stations of the Elizabeth line, and the piers of the river buses. By day there is something to come at both."""
    clock = datetime.now(timezone.utc)
    hour = clock.hour + clock.minute / 60
    purple = (0x69, 0x50, 0xA1)
    def named(title):
        return [n for n in nodes() if re.fullmatch(title, n.get("content-desc", "")) and n.get("class") != "android.widget.EditText"]
    def open_line(text):
        typed(text)
        since = now()
        enter()
        return until(lambda: [m for m in logged(LINE_PAGE, since) if m[3] != "no"], 45)
    def open_board(about):
        """All that leaves at the station that the page is turned to: the number of departures."""
        for _ in range(3):
            if find("More departures", text_only=True):
                break
            pull_up((540, 1900, 540, 500), about, text_only=True)
            time.sleep(1)
        since = now()
        tap("More departures", 1, text_only=True)
        said = until(lambda: [m for m in logged(BOARD, since) if int(m[1]) > 0], 30) or logged(BOARD, since)
        time.sleep(1)
        return said and int(said[-1][1])

    first = open_line("elizabeth line")
    before = until(lambda: (lambda n: n if n >= 600 else 0)(coloured((purple,), (0, 480, 1080, 1100), 4)), 60, every=3)
    wait_map(ABOVE_SHEET, 40)
    shot("kept-line")
    dump("kept-line")
    check("the page of the Elizabeth line has what comes next", first and named("Elizabeth line") and (int(first[-1][3]) > 0 or not 6 <= hour < 23.5), (hour, first and first[-1][0]))
    # Android ends the screen and makes another when the phone is turned
    sh("settings put system accelerometer_rotation 0")
    kept = []
    for turn in (1, 0):
        sh(f"settings put system user_rotation {turn}")
        time.sleep(6)
        kept.append(bool(until(lambda: named("Elizabeth line"), 40)))
        if turn:
            shot("kept-turned")
            dump("kept-turned")
    check("the page of a line stays when the phone is turned, and when it is turned back", all(kept), kept)
    count = open_board("Elizabeth line · .*|.* to .*")
    shot("kept-board")
    dump("kept-board")
    check("and by day the board of its station has trains", count or not 6 <= hour < 23.5, (hour, count))
    back(2)
    tap("Close", 3)
    wait_for(SEARCH_BAR, 20)
    wait_map(seconds=40)
    after = until(lambda: (lambda n: n + 1 if n < 100 else 0)(coloured((purple,), (0, 480, 1080, 1100), 4)), 40, every=3)
    shot("kept-closed")
    check("closed it takes the line off the map, though the phone was turned", (before or not on_engine()) and after and not named("Elizabeth line"), (before, after))

    pier = open_line("rb1")
    count = open_board("River bus · .*|.* to .*")
    shot("kept-pier")
    found = dump("kept-pier")
    check("by day the board of a pier has its next boats", count or not 8 <= hour < 21, (hour, pier and pier[-1][0], count, [n.get("text") for n in shown(found, ".*Pier.*", text_only=True)][:2]))
    at_map()

@step("beside the way", 560, "way-quiet way-moved way-turned way-place way-back way-pin way-stop", extra=True)
def _():
    """The map above the sheet of the directions is a map like any other, as in Google Maps: a finger moves it, and it stays there; two turn it; and a
    tap on the sign of a place opens that, with "Add stop" as its first button. Closed again it leaves the directions as they were."""
    at_map()
    since = now()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    # The other ways and the times on the tabs come after it, and the map makes room for all of them
    until(lambda: logged(r"Other routes: (\d+) in (\d+) ms", since), 60)
    until(lambda: set(tab_times(nodes())) >= set(MODES[:3]), 90, every=3)
    wait_map(ABOVE_WAYS, 40)
    shot("way-quiet")
    dump("way-quiet")
    quiet = engine_said("places of the map itself: BEST_KNOWN", since)
    check("of the map's places only the best known stay under the directions", quiet)

    # Down, so that the pin at the end of the route stays on the map
    before, moved_ = screen(), None
    for _ in range(4):
        since = now()
        finger.move((300, 800, 300, 1150), ms=700, hold=150)
        moved_ = until(lambda: engine_said(r"moved by hand, [1-9]\d* frames in \d+ ms", since), 15)
        if moved_:
            break
    wait_map(ABOVE_WAYS, 40)
    after = screen()
    way = pins_moved(before, after, CARD_FOOT)
    shot("way-moved")
    check("a finger moves the map above the directions, and they stay", moved_ and way and way[1] > 200 and find(ROUTE, text_only=True),
          (way, moved_ and moved_[-1][0]))
    # What comes later, such as the time of another way, moved it back once
    time.sleep(15)
    stays = pins_moved(after, screen(), CARD_FOOT)
    check("and it stays there", stays and max(map(abs, stays)) <= 12, stays)

    turned = None
    for _ in range(3):
        finger.turn(500, 900, 260, 50)
        turned = wait_for("Compass", 10)
        if turned:
            break
    wait_map(ABOVE_WAYS, 40)
    shot("way-turned")
    check("two fingers turn it, and the compass is there", turned)
    tap("Compass", 2)
    check("a tap on that sets north up again", wait_gone("Compass", 20))
    wait_map(ABOVE_WAYS, 40)

    # The sign of a place, clear of the round buttons and of the card. Pins and the route's line have other colours
    def sign():
        seen = screen()
        return next((at for at in (seen.dot_of((colour,), (40, CARD_FOOT + 60, 860, 1560), radius=24) for colour in SIGNS) if at), None)
    def open_place():
        at = until(sign, 20)
        if at:
            sh("input tap {} {}".format(*at))
        return at and wait_for("Add stop", 25, text_only=True)
    since = now()
    opened = open_place()
    time.sleep(2)
    shot("way-place")
    found = dump("way-place")
    stop_, to_ = (shown(found, name, text_only=True) for name in ("Add stop", SHEET))
    filled = stop_ and screen().count((0x1B, 0x6F, 0xE4), bounds(stop_[0]))
    check("a tap on a place opens it beside the directions, with Add stop as its first button, and filled",
          opened and to_ and bounds(stop_[0])[0] < bounds(to_[0])[0] and filled >= 1500 and not shown(found, "Start", text_only=True)
          and logged("Tidy map: a place is opened beside the directions", since), filled)
    back_ = []
    for leave in (lambda: tap("Close", 1), lambda: back(1)):
        since = now()
        leave()
        back_.append(bool(wait_for(ROUTE, 20, text_only=True) and logged("Tidy map: back from the place to the directions", since)))
        if len(back_) == 1:
            shot("way-back")
            dump("way-back")
            open_place()
    check("its cross leads back to the directions, and so does Back", all(back_), back_)

    since = now()
    finger.move((260, 760, 260, 760), ms=100, hold=2000)
    pinned = wait_for("Add stop", 25, text_only=True)
    time.sleep(2)
    shot("way-pin")
    dump("way-pin")
    back(1)
    check("a long press drops a pin there, and Back leads back as well", pinned and wait_for(ROUTE, 20, text_only=True))

    open_place()
    since = now()
    tap("Add stop", 1, text_only=True)
    added = until(lambda: logged(r"Map screen: a stop is added to the route, number (\d+)", since), 20)
    there = wait_for(ROUTE, 90, text_only=True)
    time.sleep(3)
    wait_map(ABOVE_WAYS, 40)
    shot("way-stop")
    found = dump("way-stop")
    check("Add stop makes it a stop of the route, and the directions are there with it", added and there and len(card(found)) == 3, (added and added[-1][0], card(found)))
    since = now()
    tap("Close", 3)
    at_map()
    check("and with the directions the quiet of the map goes", until(lambda: engine_said("places of the map itself: ALL", since), 20))

# How long until the first ride of a journey leaves, or at what time it does
LEAVES = r"((in \d+ min|now)( \(.*\))?(, \d+ min.*)?|\d{1,2}:\d{2}.*) from .*"
# The sign on the headline of the directions while public transport is chosen: its own way to choose the time
AT_ONCE = "Leave now"
# The cross on the page of a journey
PAGE = "All journeys"

def wheel(found, name):
    """A wheel of the window for the time: what it says, and where it is."""
    for n in found:
        if n.get("content-desc") == name:
            return n.get("text"), bounds(n)
    return None, None

# How far apart the numbers of a wheel are, and how far a finger goes before that counts as a drag
WHEEL_ROW, SLOP = 131, 21

def turn(name, wanted, size):
    """Turns a wheel to a number by a finger: it has so many, 1 to 12 or 00 to 59, round and round."""
    for _ in range(8):
        said, box = wheel(nodes(), name)
        if box is None or said == wanted:
            return said == wanted
        away = (int(wanted) - int(said)) % size
        away = max(-4, min(4, away - size if away > size / 2 else away))
        x, y = (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
        reach = away * WHEEL_ROW + (SLOP if away > 0 else -SLOP)
        start = y + (100 if away > 0 else -100)
        finger.move((x, start, x, start - reach), ms=300 + abs(reach) // 2, hold=250)
        time.sleep(1)
    return False

def set_time(chip, page, hours):
    """Opens the window for the time by a tap on that chip, and sets a time so many whole hours on from the one that it says there. What the window said, and the time that was set."""
    tap_for(chip, "Set", 15, text_only=True)
    tap(page, 0.7, text_only=True)
    found = nodes()
    hour, half = wheel(found, "Hour")[0], wheel(found, "AM or PM")[0]
    if hour is None:
        return found, None
    whole = int(hour) % 12 + (12 if half == "PM" else 0) if half else int(hour)
    then = (whole + hours) % 24
    turned = turn("Hour", str(then % 12 or 12) if half else f"{then:02d}", 12 if half else 24)
    if half and (then >= 12) != (whole >= 12):
        box = wheel(nodes(), "AM or PM")[1]
        away = 1 if then >= 12 else -1
        x, y = (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
        finger.move((x, y + 60 * away, x, y - 90 * away), ms=300, hold=250)
        time.sleep(1)
    found = nodes()
    says = [wheel(found, name)[0] for name in ("Hour", "Minute", "AM or PM")]
    is_right = turned and (not half or says[2] == ("PM" if then >= 12 else "AM"))
    return found, then * 60 + int(says[1]) if is_right else None

def journeys(car_route_first):
    # Trafalgar Square to King's Cross: TfL should offer the Tube and buses
    since = now()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    # The sheet's title can be "London King's Cross" or "King's Cross St Pancras"
    opened = wait_for(r".*King.s Cross.*", 60) and wait_for(SHEET, 30, text_only=True)
    check("the link opens the station with Directions", opened)
    tap_for(SHEET, "Public transport.*", 30, text_only=True)
    # A route that was planned before and left with Back is put aside. OsmAnd asked what the new place is to
    # be: the destination, the start or a stop
    check("Directions asks nothing about a route planned before", not find("You have already set a destination.*"))
    # TfL's card has to take the place of the car route's card, which it did not once the route was there (v5.5.0-26).
    # The car's "(5:20 AM)" has no dash
    if car_route_first:
        wait_for(ROUTE, 90)
        # The journeys are asked for with the directions, so the tab has its time beside those of the other ways to travel
        times = until(lambda: tab_times(nodes()).get("Public transport") and tab_times(nodes()), 40)
        check("the tab of public transport has its time before it is opened", times, tab_times(nodes()))
        shot("transit-before")
    listed = tap_for("Public transport", JOURNEY, 60, tries=2)
    if not listed and find("Try again") and tap("Try again", 1):
        listed = wait_for(JOURNEY, 60)
    live = until(lambda: [n.get("text") for n in shown(nodes(), r".*\((on time|early|delayed)\).*", text_only=True)], 30)
    # TfL's first answer can be one bus at three times (run 52282242097): the others come after it
    until(lambda: rows(nodes(), JOURNEY) >= 3, 20)
    shot("transit")
    found = dump("transit")
    check("TfL's journeys with their times", listed and rows(found, JOURNEY) >= 2, rows(found, JOURNEY))
    check("the tab of public transport tells how long the quickest takes",
          not listed or "Public transport" in tab_times(found), tab_times(found))
    if not listed:
        # Nothing of the rest can be seen
        return
    said = [n.get("text") for n in shown(found, LEAVES, text_only=True)]
    check("each says in how many minutes its first ride leaves, and from where", len(said) >= 2, said)
    # TfL does not say what it knows live: only a time that differs from the timetable is. In the middle of a morning all can be on time
    known = logged(r"Public transport: [1-9]\d* journeys in \d+ ms, (\d+) live", since)
    # Nor is there a timetable for the trains of the Tube, or for each bus: then there is only how many of them are known live
    heard = logged(r"Public transport: \d+ ways asked after, (\d+) departures live, (\d+) of them held against the timetable", since)
    check("and how that stands to the timetable, live", live or known and known[-1][1] == "0" or heard and int(heard[-1][1]) > 0,
          (live and live[0], known and known[-1][0], heard and heard[-1][0]))
    check("the lines to take", shown(found, "Bakerloo|Victoria|Piccadilly|Northern|Circle|Metropolitan|"
                                            "Hammersmith & City|Central|Elizabeth line|[0-9]{1,3}", text_only=True))
    # The first of them is on the map above the sheet
    above = (0, CARD_FOOT, 1080, (top_of(found, "Public transport", text_only=True) or 1160) - 110)
    line = until(lambda: coloured(TFL, above, 3) >= 1500 and coloured(TFL, above, 3), 30)
    check("the first is on the map above them", line, (line or coloured(TFL, above, 3), above))
    found, then = set_time(AT_ONCE, "Arrive by", 2)
    shot("transit-time")
    dump("transit-time")
    check("a window asks when: to leave, to arrive or the last connection, by wheels and for any day",
          all(shown(found, p, text_only=True) for p in ("Depart at", "Arrive by", "Last", "Today|Tomorrow", AT_ONCE, "Cancel", "Set")) and then is not None,
          (then, [wheel(found, name)[0] for name in ("Hour", "Minute", "AM or PM")]))
    since_then = now()
    tap("Set", 2, text_only=True)
    until(lambda: logged(r"Public transport: [1-9]\d* journeys", since_then), 60)
    wait_for(JOURNEY, 30)
    shot("transit-arrive")
    found = dump("transit-arrive")
    by = [minutes(m[1]) for m in (re.fullmatch(r"Arrive by (?:\w+, )?(\d.*)", n.get("text", "")) for n in found) if m]
    ends = [minutes(n.get("text").split(" – ")[1]) for n in shown(found, JOURNEY, text_only=True)]
    # Minutes of the day: just after midnight a journey that ends at 23:54 is in time for 00:06
    check("journeys that arrive by the chosen time",
          by == [then] and ends and all((by[0] - end) % 1440 < 720 for end in ends), f"{ends} by {by}")
    tap_for("Arrive by .*", "Set", 15, text_only=True)
    tap("Last", 1, text_only=True)
    shot("transit-last-window")
    # Before four in the morning the day of the time that was chosen before is the coming night
    asks = find("Tonight|\\w+, \\w+ \\d+", text_only=True) and find("The last trains of that day.*", text_only=True)
    since_then = now()
    tap("Set", 2, text_only=True)
    until(lambda: logged(r"Public transport: [1-9]\d* journeys", since_then), 60)
    wait_for(JOURNEY, 30)
    # The buses of the night come after the trains
    time.sleep(4)
    shot("transit-last")
    found = dump("transit-last")
    spans = [[minutes(t) for t in n.get("text").split(" – ")] for n in shown(found, JOURNEY, text_only=True)]
    check("the last connection of the day: each of them leaves in the night, and is there by four",
          asks and shown(found, "Last connection.*", text_only=True) and spans and all((start - 21 * 60) % 1440 < 7 * 60 and (240 - end) % 1440 < 7 * 60 for start, end in spans),
          f"{spans}")
    tap_for("Last connection.*", "Set", 15, text_only=True)
    tap(AT_ONCE, 2, text_only=True)
    wait_for(JOURNEY, 60)
    check("and back to now", find(AT_ONCE, text_only=True))
    tap_for(JOURNEY, LEG, 20)
    time.sleep(1)
    shot("transit-legs")
    found = dump("transit-legs")
    check("a journey opens into its parts", shown(found, r"Walk \d+ min.*") and rows(found, LEG) >= 2,
          [n.get("text") for n in shown(found, LEG, text_only=True)])
    check("on a page of its own: the list, the tabs and the card with both ends of the trip are away", shown(found, PAGE)
          and shown(found, "Share", text_only=True) and not rows(found, JOURNEY) and not shown(found, "Driving.*") and not shown(found, SWAP))
    head = top_of(found, PAGE)
    up = pull_up((540, 1900, 540, 700), LEG)
    shot("transit-full")
    found = dump("transit-full")
    check("the page comes up with the finger", *up)
    wanted = ("Your location", r".*King.s Cross.*", r"Fare £\d.*", "Updated .*")
    there, moves = {text for text in wanted if shown(found, text, text_only=True)}, 0
    while len(there) < len(wanted) and moves < 3:
        # At night a journey can have more parts than the screen has room for
        finger.move((540, 1800, 540, 800), ms=400, hold=200)
        time.sleep(2)
        moves += 1
        found = nodes()
        there |= {text for text in wanted if shown(found, text, text_only=True)}
    check("and has both ends of the trip on it, what it costs, and how old all this is", len(there) == len(wanted), sorted(there))
    for _ in range(moves):
        finger.move((540, 800, 540, 1800), ms=400, hold=200)
        time.sleep(1)
    finger.move((540, 700, 540, 1700), ms=400, hold=150)
    time.sleep(3)
    # A walk on the map: the sheet makes room for it
    walk = tap_for(r"Walk \d+ min.*", PAGE)
    low = until(lambda: (top_of(nodes(), PAGE) or 0) > (head or 0) + 300, 15)
    time.sleep(2)
    shot("transit-walk")
    check("a tap on a walk lowers the sheet, and the map shows it", walk and low, (head, top_of(nodes(), PAGE)))
    # A tap beside the sheet leaves the whole map to the journey, as to the route of a car
    gone = tap_beside(PAGE)
    time.sleep(3)
    shot("transit-on-map")
    dump("transit-on-map")
    lines = logged(r"Journey on the map: (\d+) legs, (\d+) points", since)
    check("the journey is given to the map", lines and int(lines[-1][2]) > 10, lines and lines[-1][0])
    if on_engine():
        signs = engine_said(r"signs of a journey on the map, (\d+)", since)
        check("with the names of its stops and its lines", signs and int(signs[-1][1]) >= 3, signs and signs[-1][0])
    line = coloured(TFL, (0, 330, 1080, 2200), 3)
    check("the whole map shows it once the sheet is out of the way", gone and line >= 3000, (gone, line))
    back(1)
    again = wait_for(PAGE, 20)
    tap(PAGE, 2)
    shot("transit-list")
    found = dump("transit-list")
    check("the page is there again with the sheet, and its cross brings the list back", again and rows(found, JOURNEY) and shown(found, "Driving.*")
          and not shown(found, PAGE), (again, rows(found, JOURNEY)))
    # Minutes after the directions were opened TfL's first journeys have all set off (run 52501898021)
    hour, minute = sh("date +%H:%M").strip().split(":")
    clock = int(hour) * 60 + int(minute)
    starts = [minutes(n.get("text").split(" – ")[0]) for n in shown(found, JOURNEY, text_only=True)]
    check("by then there is still more than one way, and none that has left", len(starts) >= 2 and all((start - clock + 2) % 1440 < 720 for start in starts),
          f"{starts} at {clock}")
    tap("Driving.*", 4)
    tap("Close", 3)
    at_map()

@step("transit", 420, "transit-before transit transit-time transit-arrive transit-last-window transit-last transit-legs transit-full transit-walk transit-on-map transit-list")
def _():
    journeys(car_route_first=True)

@step("transit early", 420, "", extra=True)
def _():
    """Public transport chosen while the car's route is still being worked out."""
    journeys(car_route_first=False)

def set_switch(name, on):
    """The settings page, with that switch as asked for."""
    at_map()
    tap_for("Menu", "All tools")
    if not tap_for("Settings", "Distance units"):
        return False
    for _ in range(4):
        if find(name):
            break
        finger.move((540, 1900, 540, 1000), ms=400, hold=150)
        time.sleep(1)
    if switch(nodes(), name) != on:
        tap(name, 2)
    return until(lambda: switch(nodes(), name) == on, 10)

def set_elsewhere(on):
    """The same for public transport outside London."""
    return set_switch("Public transport outside London", on)

@step("transit options", 330, "ride-options ride-chosen ride-by-bus ride-reset", extra=True)
def _():
    """The options of public transport, as Google Maps has them: what to go by, and what counts among the ways. Only by bus and with
    fewer changes, the journeys are asked for again and hold to that, the card says what is chosen, and Reset brings the others back."""
    trains = "Bakerloo|Victoria|Piccadilly|Northern|Circle|Metropolitan|Hammersmith & City|Central|Elizabeth line|Thameslink"
    fresh()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Public transport.*", 30, text_only=True)
    listed = tap_for("Public transport", JOURNEY, 60, tries=2)
    if not listed and find("Try again") and tap("Try again", 1):
        listed = wait_for(JOURNEY, 60)
    check("there are journeys", listed)
    since = now()
    opened = tap_for("Route options", "Only by", 15)
    time.sleep(1)
    shot("ride-options")
    found = dump("ride-options")
    names = ("Bus", "Tube", "Train", "Tram and light rail", "Best route", "Fewer changes", "Less walking", "Step-free")
    check("public transport has options of its own: what to go by, and what counts", opened
          and all(shown(found, name, text_only=True) for name in names), [name for name in names if not shown(found, name, text_only=True)])
    tap("Bus", 1)
    tap("Fewer changes", 1)
    shot("ride-chosen")
    tap("Done", 1)
    said = until(lambda: logged(r"Public transport: [1-9]\d* journeys in \d+ ms, \d+ live, by ([\w+-]+)", since), 40)
    # What TfL says to the further questions comes after that
    time.sleep(6)
    shot("ride-by-bus")
    found = dump("ride-by-bus")
    check("then they are by bus and nothing else", said and said[-1][1] == "bus" and rows(found, JOURNEY) >= 1
          and not shown(found, trains, text_only=True), said and said[-1][0])
    check("the card says what is chosen", shown(found, "Bus, Fewer changes", text_only=True))
    tap_for("Bus, Fewer changes", "Only by", 15)
    tap("Reset", 1)
    tap("Done", 1)
    back_again = wait_for(trains, 40, text_only=True)
    shot("ride-reset")
    check("Reset brings the others back", back_again and not find("Bus, Fewer changes"))
    tap("Close", 3)
    at_map()

@step("other city", 720, "other-journeys other-options other-by-tram other-by-train other-opened other-stops other-late other-on-map other-none "
      "other-settings other-off other-again other-no-map other-maps", extra=True)
def _():
    """Public transport outside London, which TfL knows nothing of: Transitous plans the trip, and the journeys are there as in London, without a word before that. Once it is switched
    off nothing is asked any more: then the card says who could plan the trip and what that gets to know, and has the button. From a server of the test's own in the place of the real one."""
    station, ground = (53.4774, -2.2309), (53.4631, -2.2913)
    server = JourneyServer()
    files = []
    offer = r"Look for journeys online\?"
    try:
        stop()
        # The end of it is about the map that the phone lacks for a drive. "far trip" has the ways that are found online
        files += [preset("mapsand_transit", {"address": server.address}), preset("mapsand_ways", {}, on=False)]
        # Manchester Piccadilly to Old Trafford
        adb("emu", "geo", "fix", str(station[1]), str(station[0]))
        fresh()
        since = now()
        follow("geo:{0},{1}?q={0},{1}(Old Trafford)".format(*ground))
        wait_for("Old Trafford", 60)
        # Nobody is told of a place that is only looked at
        time.sleep(3)
        quiet = not server.asked
        tap_for(SHEET, "Public transport.*", 30, text_only=True)
        came = tap_for("Public transport.*", JOURNEY, 60, tries=2)
        time.sleep(3)
        shot("other-journeys")
        found = dump("other-journeys")
        said = [n.get("text") for n in shown(found, LEAVES, text_only=True)]
        check("outside London the journeys are there too, and nobody has to say yes to anything first", came and rows(found, JOURNEY) >= 2 and not shown(found, "Turn on"), rows(found, JOURNEY))
        check("but nothing is asked before the directions are opened", quiet, len(server.asked))
        check("with what leaves next, on time or delayed",
              any(re.match(r"in \d+ min \(on time\), \d+ min \(delayed\) from Palace Theatre", t) for t in said), said)
        check("and with the names of the lines", shown(found, "250", text_only=True)
              and shown(found, "Red Line|TransPennine Express|Yellow Line", text_only=True))
        check("the tab has the time of the quickest", tab_times(found).get("Public transport"), tab_times(found))
        check("the service gets the trip, the app's name and where its code is, and nothing else",
              server.asked and all(is_trip(given, station, ground) for _, given, _ in server.asked)
              and all(re.fullmatch(r"Mapsand/[\w.-]+ \(https://github\.com/NASpi5/osmand-private\)", agent)
                      for _, _, agent in server.asked), server.asked and server.asked[-1][1:])
        # The tab may have asked a minute before the card did
        first = len(server.asked)
        check("once, for all that goes but planes", first in (1, 2) and {"BUS", "COACH", "RAIL", "TRAM", "FERRY"} <= set(server.asked[0][1]["transitModes"].split(","))
              and "AIRPLANE" not in server.asked[0][1]["transitModes"], (first, server.asked and server.asked[0][1]["transitModes"]))
        # The options are those of public transport, not those of a car
        opened = tap_for("Route options", "Only by", 15)
        tap("Tram and light rail", 1)
        tap("Step-free", 1)
        shot("other-options")
        found = dump("other-options")
        check("the metro of another town is no Tube", opened and shown(found, "Metro", text_only=True) and not shown(found, "Tube", text_only=True))
        check("nothing is asked while one chooses", len(server.asked) == first, len(server.asked) - first)
        tap("Done", 1)
        until(lambda: len(server.asked) > first + 1, 20)
        time.sleep(3)
        shot("other-by-tram")
        found = dump("other-by-tram")
        given = server.asked[first][1]
        check("the service is asked for journeys by tram and without steps",
              is_trip(given, station, ground, wished=STEP_FREE) and "TRAM" in given["transitModes"].split(",")
              and "BUS" not in given["transitModes"].split(",") and given["pedestrianProfile"] == "WHEELCHAIR", given)
        check("where it knows of no such tram, for walks without steps and with time to change, and the card says what is not known",
              len(server.asked) == first + 2 and is_trip(server.asked[first + 1][1], station, ground, wished=STEP_FREE_WALKS)
              and shown(found, "The walks are step-free. Nothing is known of the vehicles and of some changes.", text_only=True),
              len(server.asked) - first)
        lines = {n.get("text") for n in shown(found, ".* Line", text_only=True)}
        check("a change without a way free of steps, or without the time for it, is no journey",
              "Green Line" in lines and not lines & {"Navy Line", "Purple Line"}, sorted(lines))
        chosen = "Tram and light rail, Step-free"
        check("then there is no bus among them, and the card says why", rows(found, JOURNEY) >= 2
              and not shown(found, "250", text_only=True) and shown(found, chosen, text_only=True), rows(found, JOURNEY))
        # By train there is none on this way
        tap_for(chosen, "Only by", 15)
        tap("Tram and light rail", 1)
        tap("Train", 1)
        tap("Done", 1)
        none = wait_for("None fits the route options you chose.", 20)
        shot("other-by-train")
        check("where none is as wished the card says that, and leads to the options", none
              and tap_for("Route options", "Only by", 15, text_only=True))
        tap("Reset", 1)
        tap("Done", 1)
        check("Reset brings the others back", wait_for("250", 20, text_only=True) and not find(".*Step-free"))
        asked = len(server.asked) - first
        check("each time one question, or two without steps", asked == 5, asked)
        tap_for(JOURNEY, LEG, 20)
        time.sleep(1)
        shot("other-opened")
        found = dump("other-opened")
        check("a journey opens into its parts", shown(found, r"Walk \d+ min.*") and shown(found, "towards The Trafford Centre.*"),
              [n.get("text") for n in shown(found, LEG, text_only=True)])
        tap(r"\d+ stops · .*", 1)
        pull_up((540, 1900, 540, 900), LEG)
        shot("other-stops")
        found = dump("other-stops")
        check("the ride unfolds into its stops with their times", shown(found, "Oxford Road Station", text_only=True)
              and shown(found, "Aquatics Centre", text_only=True) and rows(found, r"\d+:\d\d.*") >= 5, rows(found, r"\d+:\d\d.*"))
        # A minute after the journeys came the open one is asked for again, and by then its bus is late
        late = until(lambda: find("3 min late", text_only=True), 100)
        shot("other-late")
        dump("other-late")
        check("the page is kept up to date by itself", late, logged("Public transport: news of the open journey, .*", since))
        # Back to half of the screen, for some of the map to be there to tap on
        for _ in range(3):
            if (top_of(nodes(), PAGE) or 0) > 900:
                break
            finger.move((540, 260, 540, 1300), ms=400, hold=150)
            time.sleep(2)
        gone = tap_beside(PAGE)
        time.sleep(4)
        shot("other-on-map")
        lines = logged(r"Journey on the map: (\d+) legs, (\d+) points", since)
        signs = engine_said(r"signs of a journey on the map, (\d+)", since)
        check("and is on the map with its stops and its line", gone and lines and int(lines[-1][2]) > 10
              and signs and int(signs[-1][1]) == 3, (lines and lines[-1][0], signs and signs[-1][0]))
        back(1)
        wait_for(PAGE, 20)
        back(1)
        check("Back leads from the page to the list", wait_for("Public transport.*", 20) and find(JOURNEY))
        # Where nobody has put a timetable
        server.empty = True
        tap("Refresh", 1)
        none = wait_for("No journey found", 40)
        # The bus was drawn in the app's own blue. The dot of the location has a little of that
        # nor is the button of the place, at the right side
        left = until(lambda: coloured([(0x1b, 0x6f, 0xe4)], (0, CARD_FOOT, 880, 1150)) < 400, 20)
        shot("other-none")
        dump("other-none")
        check("where the service knows of no journey the card says so, and the one before leaves the map",
              none and find("Try again") and left)
        tap("Close", 3)
        # The switch on the settings page takes it back
        shown_on = set_elsewhere(True)
        off = shown_on and set_elsewhere(False)
        shot("other-settings")
        back()
        asked = len(server.asked)
        follow("geo:{0},{1}?q={0},{1}(Old Trafford)".format(*ground))
        wait_for("Old Trafford", 60)
        tap_for(SHEET, "Public transport.*", 30, text_only=True)
        offered = tap_for("Public transport.*", offer, 40, tries=2)
        time.sleep(8)
        shot("other-off")
        found = dump("other-off")
        told = [n.get("text") for n in shown(found, ".*Transitous.*", text_only=True)]
        check("the settings have the switch for it, and once that is off nothing more is asked", off and offered and len(server.asked) == asked,
              (shown_on, off, offered, len(server.asked) - asked))
        check("then the card says who could plan the trip, and what that service gets to know", offered and any("start and the end of a trip" in t for t in told) and shown(found, "Turn on"), told)
        # There are timetables again
        server.empty = False
        tap("Turn on", 1)
        came = wait_for(JOURNEY, 40)
        shot("other-again")
        check("and a tap on its button brings the journeys back", came and len(server.asked) > asked, len(server.asked) - asked)
        # A drive is worked out on the phone, which has the map of London only. OsmAnd went on saying that it was working on it
        lacks = "The phone has no map for this trip"
        lacking = tap_for("Driving.*", lacks, 40, tries=2)
        time.sleep(2)
        shot("other-no-map")
        found = dump("other-no-map")
        check("by car the sheet says which map the phone lacks for the way", lacking and shown(found, "(?s).*North West England.*", text_only=True)
              and not shown(found, "Calculating.*|Start", text_only=True), [n.get("text") for n in found if n.get("text")][:12])
        page = tap_for("Download maps", "Missing maps", 20, text_only=True)
        time.sleep(6)
        shot("other-maps")
        dump("other-maps")
        check("and leads to where it can be had", page)
        back(2)
        wait_for(lacks, 20)
        tap("Close", 3)
    finally:
        stop()
        server.close()
        sh("rm -f " + " ".join(files))
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

@step("far trip", 1020, "far-way far-ways far-steps far-maps far-on-foot far-trip far-lost far-journeys far-night far-journey far-settings far-off far-again", extra=True)
def _():
    """A trip across the country, to a Roman fort on Hadrian's Wall. The phone has the map of London only, and no bus goes there. By car the way is found online, without a word before
    that: it is there as one of the phone's own, with the other ways, its steps and the maps that it leads through, and a trip goes along it. By public transport somebody has to drive from
    the last station. Once the switch for it is off nobody is asked any more, and the sheet says who could be and has a button. Both from servers of the test's own."""
    fort, lacks, there = "Housesteads Roman Fort", "The phone has no map for this trip", r"Arrive .*\d:\d\d.*"
    link, name = "geo:{0},{1}?q={0},{1}({2})".format(*FORT, fort), "Ways beyond the phone's maps"
    london = ZoneInfo("Europe/London")
    server = FarServer()
    files = []
    def by(mode, pattern, seconds=60):
        """The directions to the fort by that mode, with what they are to show."""
        follow(link)
        wait_for(fort, 60)
        tap_for(SHEET, "Driving.*", 30, text_only=True)
        return tap_for(mode + ".*", pattern, seconds, tries=2)
    def is_near(place, other, most=150):
        return metres((place["lat"], place["lon"]), other) <= most
    try:
        stop()
        files += [preset("mapsand_ways", {"address": server.way_address}), preset("mapsand_transit", {"address": server.journey_address})]
        fresh()
        follow(link)
        wait_for(fort, 60)
        time.sleep(5)
        check("nobody is told of a place that is only looked at", not server.ways and not server.journeys, (len(server.ways), len(server.journeys)))
        came = by("Driving", there)
        line = until(lambda: (lambda on: len(on) >= 25 and max(y for _, y in on) - min(y for _, y in on) >= 350 and on)(spots(screen(), ROUTE_LINE, ABOVE_WAYS)), 60, every=3)
        shot("far-way")
        found = dump("far-way")
        times = tab_times(found)
        check("where the phone has no map the way is there all the same, with how long it takes and how far it is, and nobody has to say yes to anything first", came
              and re.fullmatch("6 hr (18|19|20)", times.get("Driving") or "") and shown(found, r".*\b306 mi\b.*", text_only=True) and not shown(found, "Find it online"),
              (times, [n.get("text") for n in shown(found, r".*\d mi\b.*", text_only=True)]))
        check("and it is on the map from end to end", line, line and len(line))
        asked = [question for _, question, _ in server.ways]
        cars = [question for question in asked if question["costing"] == "auto"]
        who = {key.lower(): value for key, value in server.ways[0][2].items()} if server.ways else {}
        check("the server gets the two ends, how one travels and the app's name, and nothing else", len(cars) == 1 and {question["costing"] for question in asked} <= {"auto", "bicycle"}
              and all(set(question) <= {"locations", "costing", "costing_options", "units", "directions_type", "turn_lanes", "alternates"} and len(question["locations"]) == 2
                      and all(set(place) == {"lat", "lon", "type"} for place in question["locations"])
                      and is_near(question["locations"][0], (51.5072, -0.1276)) and is_near(question["locations"][1], FORT) for question in asked)
              and who.get("user-agent") == "Mapsand, a map app for Android" and who.get("x-client-id") == "mapsand", (asked, who.get("user-agent"), who.get("x-client-id")))

        pull_up((540, 1900, 540, 700), WAYS)
        shot("far-ways")
        found = dump("far-ways")
        others = ways(found)
        check("the other two ways are in the list, and that one of them costs a toll", len(others) == 2 and sum("Tolls" in " ".join(texts) for _, texts in others) == 1, others)
        maps = [n.get("text") for n in shown(found, "With .* the phone finds a new way without a connection", text_only=True)]
        # The motorway cuts through the South East too, so there are five of them: the row names three
        check("and the maps that the way leads through", shown(found, "Download the maps for this way", text_only=True) and maps and "Greater London" not in maps[0]
              and "East of England, South East England, East Midlands and 2 more" in maps[0], maps)
        for _ in range(3):
            finger.move((540, 1900, 540, 700), ms=400, hold=150)
            time.sleep(1)
        shot("far-steps")
        found = dump("far-steps")
        steps = [n.get("text") for n in shown(found, STEP + "|Take exit .*", text_only=True)]
        check("its steps are those of a road sign", len(steps) >= 5 and any(re.match(r"Take exit \d+ towards .*", text) for text in steps), steps)
        for _ in range(12):
            if find("Download the maps for this way", text_only=True):
                break
            finger.move((540, 800, 540, 1800), ms=400, hold=150)
            time.sleep(1)
        page = tap_for("Download the maps for this way", "Missing maps", 20, text_only=True)
        time.sleep(5)
        shot("far-maps")
        dump("far-maps")
        check("OsmAnd's page has these maps", page)
        back(3)
        asked = len(server.ways)

        far = tap_for("Walking.*", "Too far for one trip", 60) or by("Walking", "Too far for one trip")
        shot("far-on-foot")
        dump("far-on-foot")
        check("on foot it is too far, which the phone knows without asking", far and not any(question["costing"] == "pedestrian" for _, question, _ in server.ways), len(server.ways) - asked)

        # A trip along that way: as long as the phone is on it nothing more is asked
        by("Driving", there)
        points = road(server.told)
        near = [points[0]]
        while metres(near[-1], points[len(near)]) < 60 and sum(metres(a, b) for a, b in zip(near, near[1:])) < 700:
            near.append(points[len(near)])
        since, asked = now(), len(server.ways)
        going = tap_for("Start|Go", "Stop navigation", 40)
        time.sleep(3)
        first = card_says(nodes())
        travel(near, 10).join()
        time.sleep(3)
        shot("far-trip")
        found = dump("far-trip")
        after = card_says(found)
        check("a trip goes along it, with the next turn on its card", going and first[1] and after[1] and first != after and shown(found, "Stop navigation"), (first, after))
        check("and as long as the phone is on that way nothing more is asked", len(server.ways) == asked, len(server.ways) - asked)
        # Half a mile aside. The server has no time at first
        server.busy = True
        aside = near[-1][0], near[-1][1] + 0.011
        # So many metres a second, and as many knots
        travel([near[-1], aside], 14, knots=27).join()
        refused = until(lambda: len(server.ways) > asked, 45)
        time.sleep(6)
        kept = find("Stop navigation")
        server.busy = False
        turned = until(lambda: logged(r"Way online: 1 in \d+ ms", since), 150, every=2)
        time.sleep(5)
        shot("far-lost")
        found = dump("far-lost")
        last = server.ways[-1][1]
        again = [question for _, question, _ in server.ways[asked:]]
        check("off the way the server is asked again, also when it had no time at first, and the trip goes on meanwhile", refused and kept and turned and card_says(found)[1], (refused, kept, turned, card_says(found)))
        check("from where the phone is now, for one way only, and with where it is heading", is_near(last["locations"][0], aside, 400) and not any("alternates" in question for question in again)
              and any("heading" in question["locations"][0] for question in again), again)
        end_trip()
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        time.sleep(3)

        listed = by("Public transport", JOURNEY)
        time.sleep(4)
        shot("far-journeys")
        found = dump("far-journeys")
        # The tab of public transport has its time while one goes by car, too: each time with these two questions
        questions = [given for _, given, _ in server.journeys]
        kinds = [set(given) - SENT for given in questions]
        check("no stop is near enough to walk: Transitous is asked once more, for journeys that end with a drive", listed and kinds[:2] == [set(), {"postTransitModes"}]
              and all(kind in kinds[:2] for kind in kinds) and SENT <= set(questions[0]) and questions[1]["postTransitModes"] == DRIVEN and questions[1]["maxPostTransitTime"] == "1800", questions[:4])
        # A bus goes right there, on the next day: so the words are not that nothing stops near by
        check("the card says so", shown(found, "Some of these are hours faster, with a car or taxi for part of the way.", text_only=True))
        pull_up((540, 1900, 540, 900), WAYS)
        shot("far-night")
        found = dump("far-night")
        def clock(at):
            return rf"{at.hour % 12 or 12}:{at.minute:02d}\s{'AM' if at.hour < 12 else 'PM'}"
        begins, ends = (at.replace(tzinfo=timezone.utc).astimezone(london) for at in server.hours[-1])
        today = datetime.now(timezone.utc).astimezone(london).date()
        if begins.date() != ends.date():
            hours = rf"{clock(begins)} \({begins:%a}\) – {clock(ends)} \({ends:%a}\)"
        else:
            hours = f"{clock(begins)} – {clock(ends)}" + ("" if begins.date() == today else rf" \({begins:%a}\)")
        check("a journey over a night has both days", shown(found, hours, text_only=True), (hours, [n.get("text") for n in shown(found, JOURNEY, text_only=True)]))
        opened = tap_for(JOURNEY, PAGE, 20)
        time.sleep(2)
        drive = r"Car or taxi 13 min \(7\.\d+ mi\)"
        for _ in range(4):
            if find(drive, text_only=True):
                break
            finger.move((540, 1900, 540, 900), ms=400, hold=150)
            time.sleep(1)
        shot("far-journey")
        found = dump("far-journey")
        check("the page of a journey has the drive as a part of its own", opened and shown(found, drive, text_only=True) and shown(found, r"Walk \d+ min.*", text_only=True),
              [n.get("text") for n in shown(found, "Walk .*|Car or taxi .*", text_only=True)])

        # The switch on the settings page takes it back
        asked = len(server.ways)
        off = set_switch(name, True) and set_switch(name, False)
        shot("far-settings")
        back()
        offered = by("Driving", lacks)
        time.sleep(4)
        shot("far-off")
        found = dump("far-off")
        check("the settings have the switch for it, and once that is off nothing more is asked", off and offered and len(server.ways) == asked, (off, offered, len(server.ways) - asked))
        told = [n.get("text") for n in shown(found, "(?s).*FOSSGIS.*", text_only=True)]
        check("then the sheet offers to have the way found online, and says who gets to know what", offered
              and any("the start, the stops and the destination" in t and "for all trips until you turn it off" in t for t in told) and shown(found, "Find it online", text_only=True) and shown(found, "Download maps", text_only=True), told)
        both = [bounds(n) for n in shown(found, "Find it online|Download maps", text_only=True)]
        check("both buttons are in view without a pull", len(both) == 2 and all(foot < SCREEN_FOOT - 20 for *_, foot in both), both)
        tap("Find it online", 1, text_only=True)
        came = wait_for(there, 60, text_only=True)
        shot("far-again")
        check("and a tap on its button brings the way back", came and len(server.ways) > asked, len(server.ways) - asked)
    finally:
        stop()
        server.close()
        sh("rm -f " + " ".join(files))
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

@step("back online", 960, "back-busy back-way back-no-way back-no-journeys back-own-lines back-journeys back-no-search back-search back-called-off back-started", extra=True)
def _():
    """What could not be had for lack of a connection is there by itself as soon as the phone is online again: a far way by road, journeys, places of a search. A server that has too much to
    do is asked again while the directions are open. Where nobody can be asked for journeys, the lines on the phone's own map are there instead, under the word that says so. "Start" is taken
    back by Back, and does its work once if it is tapped twice."""
    fort, there = "Housesteads Roman Fort", r"Arrive .*\d:\d\d.*"
    link = "geo:{0},{1}?q={0},{1}({2})".format(*FORT, fort)
    server = FarServer()
    files = []
    def directions(mode, pattern, seconds=60):
        wait_for(SHEET, 30, text_only=True)
        tap_for(SHEET, "Driving.*", 30, text_only=True)
        return tap_for(mode + ".*", pattern, seconds, tries=2)
    asked_again = "Back online: what was missed is asked for again"
    try:
        stop()
        files += [preset("mapsand_ways", {"address": server.way_address}), preset("mapsand_transit", {"address": server.journey_address})]
        server.busy = True
        fresh()
        locate(True)
        follow(link)
        wait_for(fort, 60)
        since = now()
        busy = directions("Driving", "The server is busy")
        shot("back-busy")
        server.busy = False
        came = wait_for(there, 110)
        shot("back-way")
        found = dump("back-way")
        check("a server that is busy is asked again by itself while the directions are open", busy and came and logged("Directions: the way is asked for again", since)
              and not shown(found, "The server is busy", text_only=True), (busy, came))

        fresh()
        asked = len(server.ways)
        with offline():
            follow(link)
            wait_for(fort, 60)
            since = now()
            none = directions("Driving", "No connection")
            shot("back-no-way")
            told = dump("back-no-way")
        came = wait_for(there, 90)
        check("a way that could not be had without a connection comes by itself once there is one", none and shown(told, "No connection", text_only=True) and came
              and len(server.ways) > asked and logged(asked_again, since), (none, came, len(server.ways) - asked))

        # Journeys to the fort: the phone has no map of there, so it has no lines either
        fresh()
        with offline():
            follow(link)
            wait_for(fort, 60)
            since = now()
            none = directions("Public transport", "No connection")
            time.sleep(6)
            shot("back-no-journeys")
            told = dump("back-no-journeys")
        came = wait_for(JOURNEY, 90)
        check("so do the journeys, and lines on the phone are not looked for where it has no map", none and came and logged(asked_again, since)
              and not shown(told, ".*lines on this phone.*", text_only=True) and not logged("Public transport: the phone looks for lines of its own", since), (none, came))
        # Across London it has
        at_map()
        with offline():
            follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
            wait_for(r".*King.s Cross.*", 60)
            since = now()
            none = directions("Public transport", "No connection")
            own = wait_for("From the lines on this phone, without times", 150, text_only=True)
            shot("back-own-lines")
            told = dump("back-own-lines")
        # OsmAnd's cards for them
        lines = shown(told, "(?i)details|show on map", text_only=True)
        check("where nobody can be asked the lines on the phone's map are there, under the word that says so", none and own and lines, (none, own, len(lines)))
        came = wait_for(JOURNEY, 90)
        time.sleep(3)
        shot("back-journeys")
        found = dump("back-journeys")
        check("and give way to the journeys with their times", came and not shown(found, ".*lines on this phone.*", text_only=True), came)

        fresh()
        with offline():
            tap_for(SEARCH_BAR, SEARCH_PAGE)
            since = now()
            type_text("trattoria mario firenze")
            # What the phone knows by these words is there all the same: restaurants
            none = until(lambda: logged("Search page: world places, .*NO_CONNECTION", since), 60)
            time.sleep(2)
            shot("back-no-search")
            early = shown(dump("back-no-search"), "Trattoria Mario", text_only=True)
        # The words in the field have a town behind them
        came = wait_for("Trattoria Mario", 90, text_only=True)
        shot("back-search")
        dump("back-search")
        check("the places of a search come by themselves too, with nothing typed anew", none and not early and came and logged(asked_again, since), (bool(none), len(early), came))

        # "Start", and Back before the way is there. A slow emulator takes its time to press Back
        fresh()
        locate(True)
        server.takes = 20
        follow(link)
        ready = wait_for(fort, 60) and wait_for("Start", 30, text_only=True)
        since = now()
        tap("Start", 0, text_only=True)
        sh("input keyevent KEYCODE_BACK")
        off = until(lambda: logged("Map screen: the trip is called off before it began", since), 15)
        time.sleep(10)
        shot("back-called-off")
        found = dump("back-called-off")
        check("Back calls a trip off that has not begun yet, and nothing of it is left", ready and off and not shown(found, "Stop navigation") and not shown(found, "Driving.*")
              and len(spots(screen(), ROUTE_LINE, ABOVE_WAYS)) < 5, (ready, bool(off), [n.get("text") for n in found if n.get("text")][:8]))
        at_map()
        server.takes = 8
        follow(link)
        ready = wait_for(fort, 60) and wait_for("Start", 30, text_only=True)
        since = now()
        button = shown(nodes(), "Start", text_only=True)
        if button:
            x, y = middle(button[-1])
            sh(f"input tap {x} {y}; input tap {x} {y}")
        going = wait_for("Stop navigation", 60)
        shot("back-started")
        times = len(logged("Quick start: the route is asked for", since))
        check("a second tap on Start does no harm: the trip begins once its way is there", ready and going and times == 1, (ready, going, times))
        end_trip()
    finally:
        stop()
        server.close()
        sh("rm -f " + " ".join(files))
        fresh()
    at_map()

@step("other stops", 560, "stops-offer stops-board stops-bus stops-way stops-next stops-late stops-all stops-line stops-ride stops-taken", extra=True)
def _():
    """What leaves a stop outside London: from Transitous. Where that was switched off the sheet says who could tell, and has a button that switches it on again. A bus there has its stops and
    times as one in London, and a journey goes on by another bus if one takes that. From the test's own server again."""
    spot, station, ground = (53.47521, -2.23924), (53.4774, -2.2309), (53.4631, -2.2913)
    server = JourneyServer()
    file = None
    from_ = "from Palace Theatre.*"
    end = "The Trafford Centre Bus Station"
    try:
        stop()
        file = preset("mapsand_transit", {"address": server.address}, transitous=False)
        adb("emu", "geo", "fix", str(station[1]), str(station[0]))
        fresh()
        # The sign of the stop on the map: no map on the phone has this town
        over(*spot, 19)
        sign = until(lambda: screen().dot_of((TRANSIT_SIGN,), (420, 1060, 660, 1300), radius=24), 20)
        if sign:
            sh("input tap {} {}".format(*sign))
        opened = sign and wait_for(SHEET, 30, text_only=True)
        # A tap asks what is there: the offer is further down than the sheet comes up by itself
        whole_sheet()
        offered = wait_for(r"See departures online\?", 20)
        time.sleep(3)
        shot("stops-offer")
        found = dump("stops-offer")
        check("where that is switched off, a stop outside London says who could tell what leaves there", opened and offered and shown(found, "Turn on"), sign)
        check("nothing is asked before its button is tapped", not server.looked and not server.asked, len(server.looked))
        tap("Turn on", 1)
        came = wait_for(end, 30, text_only=True)
        half_sheet()
        time.sleep(4)
        shot("stops-board")
        found = dump("stops-board")
        # Who told them stands under them, further down than the sheet shows now
        check("then its departures are there, with who told them", came and rows(found, r"Due|\d+ min") >= 2
              and any((n.get("text") or "").startswith("Timetables: Transitous") for n in found),
              rows(found, r"Due|\d+ min"))
        since = now()
        tap(end, 1, text_only=True)
        page = wait_for(from_, 20, text_only=True)
        told = until(lambda: [m for m in logged(RUN, since) if int(m[2]) == 18], 30)
        time.sleep(3)
        shot("stops-bus")
        found = dump("stops-bus")
        check("a tap on one opens that bus with all its stops, live", page and told and told[-1][3] == "18", told and told[-1][0])
        check("it says that the bus comes here next, and that it is on time", shown(found, "Comes here next") and shown(found, "On time"))
        tabs = tabs_of(found, from_)
        check("the later ones of its line are beside it", len(tabs) >= 3, [clock for _, clock in tabs])
        lines = logged(r"Journey on the map: (\d+) stops, (\d+) points", since)
        check("the map shows where it goes", lines and int(lines[-1][1]) >= 15 and int(lines[-1][2]) > 50, lines and lines[-1][0])
        first = stops_listed(found, from_)
        pull_up((540, 1900, 540, 500), from_, text_only=True)
        shot("stops-way")
        found = dump("stops-way")
        # The list goes on by itself for a bit where the finger left the page
        listed = stops_listed(found, from_)
        check("its stops have their times", len(listed) >= 8 and in_time(listed) and {"Oxford Road Station", "Aquatics Centre"} <= {stop[0] for stop in first + listed},
              [stop[:2] for stop in listed])
        since = now()
        tap("Aquatics Centre", 1, text_only=True)
        told = until(lambda: [m for m in logged(BOARD, since) if int(m[1]) > 0], 20)
        time.sleep(1)
        shot("stops-next")
        found = dump("stops-next")
        check("a tap on one of them opens what leaves there", told and shown(found, "Aquatics Centre", text_only=True) and not shown(found, from_), told and told[-1][0])
        back(1)
        wait_for(from_, 15, text_only=True)
        tabs = tabs_of(nodes(), from_)
        if len(tabs) >= 2:
            sh("input tap {} {}".format(*tabs[1][0]))
        late = wait_for("4 min late", 20, text_only=True)
        shot("stops-late")
        dump("stops-late")
        check("the next bus is late, and its page says by how much", late, [clock for _, clock in tabs])
        tap("Close", 2)
        whole_sheet()
        opened = tap("All departures", 2, text_only=True) and wait_gone("All departures", 15)
        shot("stops-all")
        found = dump("stops-all")
        def numbers(found):
            """The lines of the rows: under the page's head, at the left."""
            badges = sorted((bounds(n)[1], n.get("text")) for n in shown(found, r"\d{2,3}", text_only=True) if bounds(n)[0] < 120)
            return [text for y, text in badges if y > badges[0][0] + 60]
        check("all departures stand in one list, whatever the line", opened and len(set(numbers(found))) >= 4, numbers(found))
        chip = min((middle(n) for n in shown(found, "250", text_only=True)), key=lambda at: at[1], default=None)
        if chip:
            sh("input tap {} {}".format(*chip))
        time.sleep(1)
        shot("stops-line")
        found = dump("stops-line")
        check("a tap on a line leaves only that one", set(numbers(found)) == {"250"}, numbers(found))
        tap("All lines", 1, text_only=True)
        check("and the row under them brings the others back", len(set(numbers(nodes()))) >= 4)
        allowed = ({"center", "radius", "exactRadius", "n"}, {"tripId"}, {"stopId", "n", "window"})
        check("the service gets the stops and buses that are looked at, the app's name and where its code is, and nothing else",
              server.looked and not server.asked and all(set(given) in allowed and re.fullmatch(r"Mapsand/[\w.-]+ \(https://github\.com/NASpi5/osmand-private\)", agent)
                                                         for _, given, agent in server.looked), server.looked and server.looked[-1])
        check("and hardly more than once a minute", len(server.looked) <= 14, len(server.looked))
        tap("Close", 2)
        # The same bus in a journey
        follow("geo:{0},{1}?q={0},{1}(Old Trafford)".format(*ground))
        wait_for("Old Trafford", 60)
        tap_for(SHEET, "Public transport.*", 30, text_only=True)
        tap_for("Public transport.*", JOURNEY, 60, tries=2)
        tap_for(JOURNEY, LEG, 20)
        since = now()
        tap("towards The Trafford Centre.*", 1)
        page = wait_for(from_, 20, text_only=True)
        time.sleep(3)
        shot("stops-ride")
        found = dump("stops-ride")
        tabs = tabs_of(found, from_)
        check("a tap on a ride of a journey opens that bus, and the next one beside it", page and len(tabs) >= 2, [clock for _, clock in tabs])
        if len(tabs) >= 2:
            sh("input tap {} {}".format(*tabs[1][0]))
        taken = tap_for("Take this one", PAGE, 30, text_only=True)
        time.sleep(2)
        shot("stops-taken")
        found = dump("stops-taken")
        said = logged("Public transport: the journey goes by another one, .*", since)
        check("Take this one puts it into the journey", taken and said and len(tabs) >= 2 and shown(found, re.escape(tabs[1][1]), text_only=True)
              and not shown(found, from_), said and said[-1][0])
        tap(PAGE, 2)
        tap("Close", 3)
    finally:
        stop()
        server.close()
        sh(f"rm -f {file}")
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

def preset(name, texts, **switches):
    """Writes the app's own preferences of that name while it is not running."""
    file = f"/data/data/{PKG}/shared_prefs/{name}.xml"
    owner = sh(f"stat -c %u /data/data/{PKG}").strip()
    parts = [f'<string name="{key}">{value}</string>' for key, value in texts.items()]
    parts += [f'<boolean name="{key}" value="{str(on).lower()}" />' for key, on in switches.items()]
    sh(f"""echo '<map>{"".join(parts)}</map>' > {file}; chown {owner}:{owner} {file}; chmod 660 {file}; restorecon {file}""")
    return file

@step("live trains", 620, "trains-offer trains-key trains-refused trains-on trains-board trains-all trains-page trains-late trains-stop trains-parted trains-off", extra=True)
def _():
    """The trains of National Rail at a station of London, from a server of the test's own. A row under the departures leads to the settings page, which
    asks for the key and says what National Rail gets to know. Then the board has the trains beside what TfL tells, late ones and those that do not come
    among them, and each opens with all its stops. The key goes out in a line of its own, and is in no log."""
    key = "K3yOfThisTest"
    server = BoardServer(key, at_clapham_junction)
    name, from_ = "Live trains in Great Britain", "from Clapham Junction.*"
    file = None
    try:
        stop()
        file = preset("mapsand_rail", {"address": server.address})
        fresh()
        typed("clapham junction")
        row("Clapham Junction", 40)
        tap_row("Clapham Junction")
        board = wait_for("Departures", 40, text_only=True)
        time.sleep(4)
        whole_sheet()
        for _ in range(3):
            if find("See live train times", text_only=True):
                break
            finger.move((540, 1900, 540, 1200), ms=400, hold=150)
            time.sleep(1)
        shot("trains-offer")
        dump("trains-offer")
        opened = tap("See live train times", 2, text_only=True) and wait_for("National Rail key", 20)
        shot("trains-key")
        found = dump("trains-key")
        told = [n.get("text") for n in shown(found, "(?s).*National Rail then learns.*", text_only=True)]
        check("a railway station leads to the live trains: the key is asked for, and it is told what National Rail gets to know", board and opened and told, told)
        check("nothing is asked before there is a key", not server.asked, len(server.asked))
        tap("National Rail key", 1)
        type_text("Wrong1")
        tap("Save", 2, text_only=True)
        refused = wait_for("National Rail does not accept the key", 40)
        shot("trains-refused")
        check("a key that is refused is told where it was typed", refused and find("Save", text_only=True) and server.asked and server.asked[-1][2] == "Wrong1",
              len(server.asked))
        sh("input keyevent " + " ".join(["67"] * 8))
        type_text(key)
        since = now()
        tap("Save", 1, text_only=True)
        taken = until(lambda: logged("National Rail: the key was tried, it is good", since), 40)
        check("one that is good needs no more words: the station is there again", taken and wait_gone("National Rail key", 20) and find("Departures", text_only=True),
              len(server.asked))
        came = wait_for("Basingstoke", 40, text_only=True)
        time.sleep(4)
        shot("trains-board")
        found = dump("trains-board")
        check("back at the station its trains are there, with their platforms", came and shown(found, "SWR") and shown(found, "Platform 9") and shown(found, "Brighton"),
              [n.get("text") for n in shown(found, "Platform .*", text_only=True)])
        check("one of which nobody knows when it comes is delayed", shown(found, "Richmond", text_only=True) and shown(found, "Delayed", text_only=True))
        # At night TfL has no trains there, and is not named either
        by_day = 7 <= datetime.now(ZoneInfo("Europe/London")).hour < 22
        check("beside what TfL tells, and with the names of both", shown(found, "Live trains: National Rail Enquiries")
              and (not by_day or shown(found, "Windrush|Mildmay") and shown(found, "Powered by TfL.*")), by_day)
        opened = tap("All departures", 2, text_only=True) and wait_gone("All departures", 15)
        chip = min((middle(n) for n in shown(nodes(), "SWR", text_only=True)), key=lambda at: at[1], default=None)
        if chip:
            sh("input tap {} {}".format(*chip))
        time.sleep(1)
        shot("trains-all")
        found = dump("trains-all")
        check("all departures have the late one with its minutes, and the one that does not come", opened and shown(found, "7 min late.*") and shown(found, "Cancelled.*"),
              [n.get("text") for n in shown(found, ".*(late|time|Delayed|Cancelled).*", text_only=True)])
        since = now()
        tap("Basingstoke", 1, text_only=True)
        page = wait_for(from_, 20, text_only=True)
        told = until(lambda: [m for m in logged(RUN, since) if int(m[2]) == 4], 30)
        time.sleep(3)
        pull_up((540, 1900, 540, 500), from_, text_only=True)
        shot("trains-page")
        found = dump("trains-page")
        listed = stops_listed(found, from_)
        check("a tap on a train opens it with all its stops, live", page and told and told[-1][3] == "4" and in_time(listed)
              and {"Surbiton", "Woking", "Basingstoke"} <= {stop[0] for stop in listed}, (told and told[-1][0], [stop[:2] for stop in listed]))
        check("with who runs it and how long it is", shown(found, "Run by South Western Railway") and shown(found, "10 coaches"))
        tabs = tabs_of(found, from_)
        if len(tabs) >= 2:
            sh("input tap {} {}".format(*tabs[1][0]))
        late = wait_for("7 min late.*", 20, text_only=True)
        time.sleep(2)
        shot("trains-late")
        found = dump("trains-late")
        check("the next one is late, and there is why", late and shown(found, "This train has been delayed by a points failure"), [clock for _, clock in tabs])
        since = now()
        tap("Woking", 1, text_only=True)
        told = until(lambda: [m for m in logged(BOARD, since) if int(m[1]) > 0], 30)
        time.sleep(1)
        shot("trains-stop")
        found = dump("trains-stop")
        check("a tap on one of its stops opens the board there", told and shown(found, "Woking", text_only=True) and not shown(found, from_), told and told[-1][0])
        since = now()
        tap("Portsmouth & Southsea & Guildford", 1, text_only=True)
        parted = wait_for("The train is parted on the way", 20)
        time.sleep(2)
        shot("trains-parted")
        found = dump("trains-parted")
        check("one that is parted says where the coaches go", parted and shown(found, "Some coaches go .*to Guildford.*"),
              [n.get("text") for n in shown(found, "Some coaches.*", text_only=True)])
        tap("Close", 2)
        asked = [each for each in server.asked if each[2] == key]
        check("the key goes out in a line of its own, to boards alone, and nothing of the phone's owner with it", asked and all(
            re.fullmatch(r"/LDBWS/api/20220120/Get\w+/[A-Z]{3}\?[\w=&-]+", path) and key not in path and agent == "Mapsand, a map app for Android" for _, path, _, agent in asked),
            asked and asked[-1][1:2])
        gaps = [b[0] - a[0] for a, b in zip(asked, asked[1:])]
        check("no more than one question a second", all(gap > 0.9 for gap in gaps), min(gaps, default=None))
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key is in no log", logs and key not in logs, f"{len(logs.splitlines())} lines")
        # The key can be taken off the phone again
        at_map()
        tap_for("Menu", "All tools")
        tap_for("Settings", "Distance units")
        # Its second line has to be in view too
        for _ in range(4):
            on = find("On, from National Rail")
            if on:
                break
            finger.move((540, 1900, 540, 1000), ms=400, hold=150)
            time.sleep(1)
        shot("trains-on")
        tap(name, 2, text_only=True)
        tap("Remove the key from this phone", 3)
        off = find("Off. National Rail gives a free key for it")
        kept = sh(f"cat {file}")
        shot("trains-off")
        back()
        check("the settings say that it is on, and take the key off the phone", on and off and "address" in kept and key not in kept, (on, off))
    finally:
        stop()
        server.close()
        if file:
            sh(f"rm -f {file}")
        fresh()

@step("train journey", 480, "journey-trains journey-train journey-train-stops journey-train-gone journey-train-list", extra=True)
def _():
    """A journey outside London with a train in it. The timetable is from Transitous, where the train really is from National Rail: it is late, and what comes
    after it with it. Then it does not come at all. Both from servers of the test's own."""
    station, ground = (53.4774, -2.2309), (53.4631, -2.2913)
    key = "K3yOfThisTest"
    journeys = JourneyServer()
    # How the train is by now
    how = {}
    boards = BoardServer(key, lambda first: [to_liverpool(*journeys.train, **how)])
    files = []
    from_ = "from Manchester Piccadilly.*"
    try:
        stop()
        files.append(preset("mapsand_transit", {"address": journeys.address}, transitous=True))
        files.append(preset("mapsand_rail", {"address": boards.address, "key": key}))
        adb("emu", "geo", "fix", str(station[1]), str(station[0]))
        fresh()
        since = now()
        follow("geo:{0},{1}?q={0},{1}(Old Trafford)".format(*ground))
        wait_for("Old Trafford", 60)
        tap_for(SHEET, "Public transport.*", 30, text_only=True)
        came = tap_for("Public transport.*", JOURNEY, 60, tries=2)
        known = until(lambda: logged(r"Public transport: (\d+) trains of the journeys are known, (\d+) of them late, (\d+) do not come, (\d+) are missed", since), 40)
        check("the trains of the journeys are looked for", came and known and boards.asked, known and known[-1][0])
        # From then on it is late
        how.update(late=4, reason="This train has been delayed by a late running freight train")
        late = until(lambda: [n for n in shown(nodes(), LEAVES, text_only=True) if re.match(r"in \d+ min \(delayed\).* from Manchester Piccadilly", n.get("text"))], 90)
        time.sleep(1)
        shot("journey-trains")
        found = dump("journey-trains")
        check("the journey by train says that it is late", late, [n.get("text") for n in shown(found, LEAVES, text_only=True)])
        # Under the journeys, so mostly further down than the screen reaches
        named = [n.get("text") or "" for n in found]
        check("both who planned it and who knows the train are named", any(t.startswith("Timetables: Transitous") for t in named) and "Live trains: National Rail Enquiries" in named)
        # That row, and not the first one
        at = [middle(n) for n in shown(found, "in \\d+ min .*from Manchester Piccadilly.*", text_only=True)]
        if at:
            sh("input tap {} {}".format(*at[0]))
        opened = wait_for(PAGE, 20)
        time.sleep(2)
        pull_up((540, 1900, 540, 900), LEG)
        shot("journey-train")
        found = dump("journey-train")
        check("its page has the platform, how late it is and why", opened and shown(found, ".*Platform 14.*") and shown(found, "4 min late.*")
              and shown(found, ".*late running freight train.*"), [n.get("text") for n in shown(found, ".*(Platform|late).*", text_only=True)])
        since = now()
        tap("4 min late.*", 1)
        page = wait_for(from_, 20, text_only=True)
        told = until(lambda: [m for m in logged(RUN, since) if int(m[2]) == 4], 30)
        time.sleep(2)
        shot("journey-train-stops")
        found = dump("journey-train-stops")
        check("a tap on the train shows where it goes from there", page and told and told[-1][3] == "4", told and told[-1][0])
        back(1)
        wait_for(PAGE, 15)
        how.update(cancelled=True, reason="This train has been cancelled because of a fault on this train")
        gone = wait_for("Cancelled.*", 100)
        time.sleep(1)
        shot("journey-train-gone")
        found = dump("journey-train-gone")
        check("a train that does not come any more is told on the open page", gone and shown(found, ".*fault on this train.*"),
              [n.get("text") for n in shown(found, ".*(Cancelled|fault).*", text_only=True)])
        back(1)
        listed = wait_for(".* at .* is cancelled", 20)
        shot("journey-train-list")
        found = dump("journey-train-list")
        check("and in the list of the journeys", listed and rows(found, JOURNEY) >= 2, [n.get("text") for n in shown(found, ".*cancelled", text_only=True)])
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key is in no log", logs and key not in logs, f"{len(logs.splitlines())} lines")
        tap("Close", 3)
    finally:
        stop()
        journeys.close()
        boards.close()
        for file in files:
            sh(f"rm -f {file}")
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

def travel(points, metres, knots=0):
    """The phone goes along that way by so many metres a second, while the step looks at what comes of it. Gives the thread that sees to that.
    [knots]: what its fixes say of the speed; they are of one that stands still without that."""
    def go():
        for latitude, longitude in spots_along(points, metres):
            began = time.time()
            adb("emu", "geo", "fix", f"{longitude:.6f}", f"{latitude:.6f}", *(("0", "10", str(knots)) if knots else ()))
            time.sleep(max(0, began + 1 - time.time()))
    moving = threading.Thread(target=go, daemon=True)
    moving.start()
    return moving

def told_to_do():
    """The title and the text of the notification of a journey; None if there is none."""
    there = notices("mapsand_journey")
    return (said_by(there[0], "title"), said_by(there[0], "text")) if there else None

def set_off(station, ground):
    """The page of the first journey between these two places, from the sheet of the second. Then the journey begins with its button."""
    adb("emu", "geo", "fix", str(station[1]), str(station[0]))
    fresh()
    follow("geo:{0},{1}?q={0},{1}(Old Trafford)".format(*ground))
    wait_for("Old Trafford", 60)
    tap_for(SHEET, "Public transport.*", 30, text_only=True)
    came = tap_for("Public transport.*", JOURNEY, 60, tries=2)
    return came and tap_for(JOURNEY, PAGE, 20)

TO_LEAVE, TO_STOP, TO_BUS = "Leave (in .*|now)", "Walk to Palace Theatre", "Take bus 250 to The Trafford Centre.*"

@step("follow", 860, "follow-page follow-begun follow-walk follow-wait follow-late follow-whole follow-ride follow-shade follow-off follow-back follow-there", extra=True)
def _():
    """Somebody sets off on a journey: what there is to do next stands at the foot of the map and in a notification, by where the phone is, with the app on
    the screen and without it. By bus from Manchester Piccadilly to Old Trafford, faster than the real one goes; the journey from the test's own server."""
    station, ground = (53.4774, -2.2309), (53.4631, -2.2913)
    server = JourneyServer()
    # A minute at least to set off, and a bus that leaves soon after that
    server.ahead, server.walk = 3, 1
    file = None
    try:
        stop()
        file = preset("mapsand_transit", {"address": server.address}, transitous=True)
        sh("settings put global heads_up_notifications_enabled 1")
        opened = set_off(station, ground)
        time.sleep(1)
        shot("follow-page")
        since = now()
        begun = opened and tap("Start", 1, text_only=True) and wait_for("End the journey", 20)
        gone = until(lambda: not find(PAGE), 10)
        time.sleep(3)
        shot("follow-begun")
        found = dump("follow-begun")
        check("Start on the page of a journey: its first step is at the foot of the map, and the directions are gone",
              begun and gone and shown(found, f"{TO_LEAVE}|{TO_STOP}", text_only=True) and shown(found, "Arrive .*", text_only=True) and shown(found, SEARCH_BAR),
              [n.get("text") for n in found if n.get("text")][:12])
        told = until(told_to_do, 15)
        check("the notification says the same", told and re.fullmatch(f"{TO_LEAVE}|{TO_STOP}", told[0]), told)
        drawn = logged(r"Journey on the map: (\d+) legs ahead, (\d+) points", since)
        signs = engine_said(r"signs of a journey on the map, (\d+)", since)
        check("the map has it with its stops, its line and where it goes", drawn and int(drawn[-1][1]) == 3 and signs and int(signs[-1][1]) == 4,
              (drawn and drawn[-1][0], signs and signs[-1][0]))
        walk, ride, end = map(way, server.soonest)
        # The last 150 m of it: from further away nobody would catch that bus. Not faster, or it is over before the app is sure that somebody set off
        moving = travel(list(spots_along(walk, 50))[-4:], 3)
        walking = wait_for(TO_STOP, 40, text_only=True)
        time.sleep(2)
        shot("follow-walk")
        dump("follow-walk")
        moving.join()
        waiting = wait_for(TO_BUS, 30, text_only=True)
        time.sleep(2)
        shot("follow-wait")
        found = dump("follow-wait")
        check("on the way it says where to, and at the stop which bus to take and in how many minutes", walking and waiting
              and shown(found, r"(in \d+ min|now) · .*on time", text_only=True), (walking, [n.get("text") for n in shown(found, ".* · .*", text_only=True)]))
        # Its bus is late from now on
        server.late = (2, 4)
        late = until(lambda: find(".* · 2 min late", text_only=True), 90)
        shot("follow-late")
        found = dump("follow-late")
        check("the bus is asked after again and again: it is late now, and so is the journey", late, (told_to_do(), [n.get("text") for n in shown(found, "Arrive .*", text_only=True)]))
        # A tap on that step has the whole journey under it
        tap(TO_BUS, 3, text_only=True)
        shot("follow-whole")
        found = dump("follow-whole")
        rides = r"\d+ stops? · .*"
        whole = shown(found, "Palace Theatre", text_only=True) and shown(found, rides, text_only=True)
        back(3)
        check("pulled up it has the page of the journey, and Back leads down from it", whole and find(TO_BUS) and not find(rides, text_only=True),
              [n.get("text") for n in shown(found, ".+", text_only=True)][:14])
        # Without the app on the screen
        sh("input keyevent 3")
        leaves = datetime.strptime(server.soonest[1]["startTime"], STAMP).replace(tzinfo=timezone.utc).timestamp()
        time.sleep(max(0, leaves - 45 - time.time()))
        moving = travel(ride, 35)
        riding = until(lambda: (told_to_do() or [""])[0] == "Get off at Matt Busby Way", 60)
        launch(4)
        shot("follow-ride")
        dump("follow-ride")
        sh("input keyevent 3")
        time.sleep(1)
        said = [told_to_do()]
        sh("cmd statusbar expand-notifications")
        time.sleep(3)
        shot("follow-shade")
        dump("follow-shade")
        sh("cmd statusbar collapse")
        def is_next():
            told = told_to_do()
            if told and told != said[-1]:
                said.append(told)
            return told and told[0] == "Get off at the next stop"
        off = until(is_next, 150, every=2)
        time.sleep(1)
        shot("follow-off")
        left = [int(m[1]) for m in (re.match(r"(\d+) stops? left · there at .*", told[1] or "") for told in said if told) if m]
        check("in the bus it counts the stops, with another app on the screen", riding and len(left) >= 2 and left == sorted(left, reverse=True), said)
        check("and says when to get off", off, said[-1])
        moving.join()
        moving = travel(end, 8)
        launch(4)
        walking = wait_for("Walk to Old Trafford", 30, text_only=True)
        shot("follow-back")
        dump("follow-back")
        moving.join()
        there = wait_for("You have arrived", 30, text_only=True)
        shot("follow-there")
        dump("follow-there")
        check("back in the app it is the walk to where one wanted to go, and then one is there", walking and there, told_to_do())
        over_ = until(lambda: not told_to_do() and not find("End the journey"), 120, every=3)
        check("a minute later the journey is over", over_ and logged(r"Journey: it ends, at THERE", since), told_to_do())
        check("nobody was asked but once a minute", len(server.asked) <= 2 and len(server.looked) <= 14, (len(server.asked), len(server.looked)))
    finally:
        stop()
        server.close()
        sh(f"rm -f {file}; settings put global heads_up_notifications_enabled 0")
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

@step("other way", 620, "way-cancelled way-found way-late way-shade way-ended", extra=True)
def _():
    """What stands in the way of a journey that somebody is on: its bus does not come, and another way is looked for from where the phone is. That one
    leaves before one can be there. Then the button of the notification ends the journey."""
    station, ground = (53.4774, -2.2309), (53.4631, -2.2913)
    server = JourneyServer()
    server.ahead = 3
    file = None
    try:
        stop()
        file = preset("mapsand_transit", {"address": server.address}, transitous=True)
        opened = set_off(station, ground)
        since = now()
        # The journey itself does not tell it, only the bus does
        server.cancelled = server.soonest[1]["tripId"]
        begun = opened and tap("Start", 1, text_only=True) and wait_for("End the journey", 20)
        cancelled = wait_for(r"Bus 250 at .* is cancelled", 90, text_only=True)
        time.sleep(2)
        shot("way-cancelled")
        found = dump("way-cancelled")
        told = told_to_do()
        check("a bus that does not come is told in place of the step", begun and cancelled and shown(found, "Find another way", text_only=True),
              [n.get("text") for n in shown(found, ".+", text_only=True)][:8])
        check("and in the notification", told and re.fullmatch(r"Bus 250 at .* is cancelled", told[0]), told)
        server.cancelled = None
        server.walk = 1
        asked = len(server.asked)
        tap("Find another way", 1, text_only=True)
        found_ = until(lambda: find(f"{TO_LEAVE}|{TO_STOP}", text_only=True), 40)
        time.sleep(2)
        shot("way-found")
        dump("way-found")
        way_ = logged(r"Journey: another way, (.*)", since)
        check("another way from here takes its place", found_ and len(server.asked) == asked + 1 and way_ and "rides" in way_[-1][1]
              and is_trip(server.asked[-1][1], station, ground), (len(server.asked) - asked, way_ and way_[-1][0]))
        # The phone stays where it is
        late = wait_for(r"Too late for bus 250 at .*", 240, text_only=True)
        time.sleep(2)
        shot("way-late")
        dump("way-late")
        check("who does not go is too late for the bus, and is told so", late, told_to_do())
        sh("cmd statusbar expand-notifications")
        time.sleep(3)
        shot("way-shade")
        found = dump("way-shade")
        ended = tap("End", 3, text_only=True) and until(lambda: not told_to_do(), 20)
        sh("cmd statusbar collapse")
        time.sleep(3)
        # The bus is drawn in the app's own blue. The dot of the location has a little of that
        away = until(lambda: coloured([(0x1b, 0x6f, 0xe4)], MAP) < 400, 40)
        shot("way-ended")
        check("the notification has a button that ends the journey", ended and wait_for(SEARCH_BAR, 20) and not find("End the journey"),
              [n.get("text") for n in shown(found, ".+", text_only=True)][:12])
        check("and the journey leaves the map", away)
    finally:
        stop()
        server.close()
        sh(f"rm -f {file}")
        adb("emu", "geo", "fix", "-0.1276", "51.5072")
        fresh()

@step("menu", 240, "menu menu-all layers layers-transit transit-map configure-map")
def _():
    at_map()
    tap_for("Menu", "All tools")
    shot("menu")
    found = dump("menu")
    check("menu card", all(shown(found, p) for p in ("Saved", "Offline maps", "Settings", "All tools")))
    tap_for("All tools", "Configure profile|Plugins")
    time.sleep(2)
    shot("menu-all")
    check("OsmAnd's own menu", shown(dump("menu-all"), "Maps & Resources|Plugins"))
    back()
    wait_map()
    engine = on_engine()
    if engine:
        # The lines are read for all that the map shows: close up that is one part, and the same at each run
        close_up()
    # On the engine's map London's lines are in TfL's own colours
    palette = LINES + TFL if engine else LINES
    before = coloured(palette)
    since = now()
    opened = tap_for("Map layers", "Map details")
    time.sleep(1)
    shot("layers")
    dump("layers")
    check("layers sheet", opened)
    tap("Public transport", 8)
    shot("layers-transit")
    back(3)
    told = engine and until(lambda: engine_said(
        r"lines of public transport in their colours, (\d+) of (\d+) on rails", since), 90)
    wait_map()
    shot("transit-map")
    after = coloured(palette)
    check("Tube and rail lines in their colours", after >= before + 2500, f"{before} to {after}")
    if engine:
        check("lines that OsmAnd's maps give a colour", told and int(told[-1][1]) >= 10, told and told[-1][0])
        london = told and re.search(r"(\d+) in TfL's colours", told[-1].string)
        check("London's lines in TfL's own colours", london and int(london[1]) >= 6, london and london[0])
        # Lines that share rails lie side by side: the District line hid the Circle line
        beside = told and re.search(r"(\d+) of them beside other lines", told[-1].string)
        circle = coloured([CIRCLE])
        check("lines that share rails lie side by side", beside and int(beside[1]) >= 4 and circle >= 600,
              f"{beside and beside[0]}, {circle} of the Circle line's yellow")
        # A town has stops by the thousand: on the engine's map they show from close up only
        stops = coloured([STOP], near=14)
        check("no crowd of single stops from this far", stops < 3000, stops)
        # The dark map: the lines are where they were, the dark ones in a lighter colour
        day = screen()
        sh("cmd uimode night yes")
        dark = wait_map(dark=True)
        shot("transit-night")
        kept, places = night_lines(day, screen())
        check("the lines keep their colours on the dark map", dark and places >= 120 and kept >= 0.6 * places,
              f"{kept} of {places}")
        sh("cmd uimode night no")
        wait_map(dark=False)
    tap_for("Map layers", "Map details")
    tap("Public transport", 4)
    back()
    tap_for("Map layers", "Map details")
    tap_for("More map settings", "Configure map")
    time.sleep(2)
    shot("configure-map")
    check("OsmAnd's map settings", find("Configure map"))
    back()

LAND = (0xF7, 0xF6, 0xF4)
# The outline of the open place on the light map
OUTLINE = (0xD9, 0x30, 0x25)
# The colour OsmAnd gives the places of the chosen kinds, which is the fork's blue
CHOSEN = (0x1B, 0x6F, 0xE4)

@step("map types", 400, "layers-types satellite satellite-back chosen-kinds chosen-places chosen-place", extra=True)
def _():
    """The layers sheet has the kind of map: streets, or the same over pictures from above. And bicycle parking,
    one of the kinds of places that OsmAnd shows on the map (POI overlay): on the engine's map each is a small
    dot, and a sign with its icon where the map has room. OsmAnd painted them over the map, large and a frame
    late."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    close_up()
    land = coloured([LAND])
    since = now()
    opened = tap_for("Map layers", "Map details")
    shot("layers-types")
    found = dump("layers-types")
    check("the layers sheet has the kinds of map", opened and shown(found, "Satellite") and shown(found, "Default"))
    tap("Satellite", 2)
    back(3)
    said = until(lambda: engine_said("style loaded, satellite", since), 30)
    time.sleep(12)
    shot("satellite")
    over = coloured([LAND])
    check("Satellite puts the map over pictures from above", said and over < land / 4, f"{land} of the land's colour, then {over}")
    check("and says whose pictures they are", shown(dump("satellite"), ".*Esri.*"))
    since = now()
    tap_for("Map layers", "Map details")
    tap("Default", 2)
    back(3)
    said = until(lambda: engine_said("style loaded, light", since), 30)
    wait_map()
    shot("satellite-back")
    again = coloured([LAND])
    check("Default has the map of streets again", said and again > land / 2, f"{again} of {land}")

    # Bicycle parking, of the kinds of places that OsmAnd can show on the map: a tile of the layers sheet
    before = coloured([CHOSEN])
    since = now()
    opened = tap_for("Map layers", "Map details")
    chosen = opened and tap("Bike parking", 3)
    shot("chosen-kinds")
    dump("chosen-kinds")
    back(3)
    told = until(lambda: [m for m in engine_said(r"places of the chosen kinds on the map, (\d+)", since)
                          if int(m[1]) > 0], 40)
    wait_map()
    time.sleep(3)
    shot("chosen-places")
    after = coloured([CHOSEN])
    check("the layers sheet has bicycle parking", chosen)
    check("the engine's map draws the chosen places", told, told and told[-1][0])
    check("as small signs on the map", after >= before + 150, f"{before} to {after}")
    # Two levels closer they stand apart, and more of them have their sign: a tap on one opens it. Not near the
    # middle of the screen, where the location's dot is, in a blue like theirs
    for _ in range(2):
        finger.move((540, 1020, 540, 870), (540, 1320, 540, 1470), ms=500, hold=150)
        time.sleep(3)
    wait_map()
    time.sleep(4)
    seen = screen()
    spot = None
    for box in CHOSEN_BOXES:
        spot = seen.dot_of((CHOSEN,), box, near=6, radius=24, least=8)
        if spot:
            break
    if spot:
        sh(f"input tap {spot[0]} {spot[1]}")
    opened = spot and wait_for(SHEET, 30, text_only=True)
    time.sleep(2)
    shot("chosen-place")
    found = dump("chosen-place")
    check("a tap on a chosen place opens it", opened and shown(found, "(?i).*(bicycle|cycle|bike) parking.*"), spot)
    for _ in range(3):
        if shown(nodes(), SEARCH_BAR) and not find(SHEET, text_only=True):
            break
        back()
    # And off again
    since = now()
    tap_for("Map layers", "Map details")
    tap("Bike parking", 3)
    back(3)
    gone = until(lambda: engine_said(r"places of the chosen kinds on the map, 0\b", since), 30)
    check("and takes them off when none is chosen", gone)

@step("transit far", 420, "transit-far transit-far-close", extra=True)
def _():
    """Public transport chosen over a map of the whole town, from a cold start: the lines are there without a look
    at each part of the town from close up first, as in Google Maps. The engine reads the lines on rails for all
    that the map shows, part by part, and none of the bus routes."""
    fresh()
    wait_map()
    check("the new engine draws the map", on_engine())
    # A start shows the map as the app last left it, which may be a map of half a continent: on the location
    # first, close up. No public transport is chosen yet, so nothing is read there
    close_up()
    # Out to the town whole: some miles to the bar of the scale. Not further, where the lines are no longer read
    far = scale()
    for _ in range(10):
        if far and far >= 3000:
            break
        finger.move((540, 870, 540, 1020), (540, 1470, 540, 1320), ms=500, hold=150)
        time.sleep(3)
        far = scale()
    wait_map()
    palette = LINES + TFL
    before = coloured(palette)
    since = now()
    opened = tap_for("Map layers", "Map details")
    tap("Public transport", 4)
    back(3)

    def read():
        return engine_said(r"lines of public transport read for (\d+) tiles of the map, (\d+) stops, "
                           r"(\d+) of (\d+) routes on rails, (\d+) ms", since)
    # Part by part, the middle of the map first: until no part has come for a while
    until(read, 60)
    parts = read()
    quiet = 0
    for _ in range(30):
        time.sleep(4)
        more = read()
        quiet = quiet + 1 if len(more) == len(parts) else 0
        parts = more
        if quiet >= 3:
            break
    told = engine_said(r"lines of public transport in their colours, (\d+) of (\d+) on rails", since)
    wait_map()
    time.sleep(3)
    shot("transit-far")
    after = coloured(palette)
    stops = sum(int(m[2]) for m in parts)
    rails = sum(int(m[3]) for m in parts)
    named = sum(int(m[4]) for m in parts)
    slowest = max([int(m[5]) for m in parts] or [0])
    check("the map shows the town whole", opened and far and 3000 <= far <= 17000, far)
    check("the lines on rails of all the town are read, and no bus route",
          stops >= 2000 and rails >= 10 and named >= 2 * rails,
          f"{len(parts)} parts: {stops} stops, {rails} of {named} routes on rails")
    check("each part within some seconds", parts and slowest < 15000, f"{slowest} ms the slowest")
    check("Tube and rail lines in their colours over the whole town", told and after >= before + 1500,
          f"{before} to {after}, {told and told[-1][0]}")
    # Closer by, the lines are there already: nothing is read again
    since = now()
    for _ in range(2):
        finger.move((540, 1020, 540, 870), (540, 1320, 540, 1470), ms=500, hold=150)
        time.sleep(3)
    wait_map()
    time.sleep(3)
    shot("transit-far-close")
    closer = scale()
    again = read()
    close = coloured(palette)
    check("nothing is read again for a closer look", parts and closer and far and closer < far and not again
          and close >= before + 1500, f"{far} to {closer} m, {before} to {close}, {again and again[-1][0]}")
    tap_for("Map layers", "Map details")
    tap("Public transport", 4)
    back()

@step("stops", 260, "stops stop-open", extra=True)
def _():
    """With Public transport chosen, the single stops are part of the engine's map from close up: a dot each, a
    small sign for a stop of buses where there is room, and a tap opens one. OsmAnd painted them over the map
    a frame late, so that they swayed on it while fingers moved it."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    close_up()
    # Closer: single stops show from zoom 16 on
    for _ in range(2):
        finger.move((540, 1020, 540, 870), (540, 1320, 540, 1470), ms=500, hold=150)
        time.sleep(3)
    wait_map()

    def bars():
        # A sign has stretches of its colour across its width, above and below its icon: a dot is too narrow
        # for one, and so are the letters of the stations' names. The stations' own signs have them too, so
        # the count before the stops is taken off
        seen = screen()
        return sum(seen.bars((TRANSIT_SIGN,), box) for box in CHOSEN_BOXES)
    before = bars()
    since = now()
    opened = tap_for("Map layers", "Map details")
    tap("Public transport", 4)
    back(3)
    told = until(lambda: [m for m in engine_said(r"stops of public transport on the map, (\d+)", since)
                          if int(m[1]) > 0], 60)
    wait_map()
    time.sleep(2)
    shot("stops")
    check("the engine's map draws the single stops", opened and told, told and told[-1][0])
    seen, after = screen(), bars()
    buses = told and re.search(r"(\d+) of them of buses", told[-1].string)
    check("stops of buses with their small signs", buses and int(buses[1]) > 0 and after >= before + 12,
          f"{buses and buses[0]}, {before} to {after} stretches of the signs' colour")
    # OsmAnd's own were squares in a blue of their own
    painted = coloured([STOP], near=14)
    check("and OsmAnd paints none over it", told and painted < 300, painted)
    # A tap on one opens it, with what leaves from there. Not near the middle of the screen, where the
    # location's dot is
    spot = None
    for box in CHOSEN_BOXES:
        spot = seen.dot_of((TRANSIT_SIGN,), box, near=8, radius=24, least=8)
        if spot:
            break
    if spot:
        sh(f"input tap {spot[0]} {spot[1]}")
    sheet = spot and wait_for(SHEET, 30, text_only=True)
    board = sheet and wait_for("Departures", 30)
    time.sleep(2)
    shot("stop-open")
    dump("stop-open")
    check("a tap on a stop opens it with its departures", sheet and board, spot)
    for _ in range(3):
        if shown(nodes(), SEARCH_BAR) and not find(SHEET, text_only=True):
            break
        back()
    tap_for("Map layers", "Map details")
    tap("Public transport", 4)
    back()

# A track (GPX) round the fountains of Trafalgar Square, with a place on its way
TRACK, TRACK_PLACE, FLAG = (0xC2, 0x18, 0xB8), (0x12, 0x8A, 0x3C), (0x21, 0x96, 0xF3)
GPX = """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="check" xmlns="http://www.topografix.com/GPX/1/1" xmlns:osmand="https://osmand.net">
<wpt lat="51.50865" lon="-0.12905"><name>Fountains</name><extensions><osmand:color>#128A3C</osmand:color>
<osmand:background>circle</osmand:background></extensions></wpt>
<trk><name>check</name><trkseg>
<trkpt lat="51.50780" lon="-0.12950"/><trkpt lat="51.50870" lon="-0.12990"/><trkpt lat="51.50905" lon="-0.12860"/>
<trkpt lat="51.50890" lon="-0.12700"/><trkpt lat="51.50800" lon="-0.12640"/><trkpt lat="51.50740" lon="-0.12700"/>
</trkseg></trk><extensions><osmand:color>#C218B8</osmand:color><osmand:width>bold</osmand:width>
<osmand:show_start_finish>true</osmand:show_start_finish></extensions></gpx>"""

@step("tracks", 260, "tracks marker", extra=True)
def _():
    """Tracks (GPX) and map markers are part of the engine's map: OsmAnd painted them over it a frame late. The
    app's interface for other apps shows one of each: the track goes along with the call, for its path would only
    be read for an app that was given leave."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    close_up()
    try:
        since = now()
        sh("am start -a android.intent.action.VIEW -d osmand.api://show_gpx --es data '{}' {}".format(
            GPX.replace("\n", ""), PKG))
        lines = until(lambda: [m for m in engine_said(r"tracks on the map, (\d+) lines", since) if int(m[1]) > 0], 40)
        places = until(lambda: [m for m in engine_said(r"places along tracks on the map, (\d+)", since)
                                if int(m[1]) > 0], 10)
        wait_map()
        time.sleep(2)
        shot("tracks")
        dump("tracks")
        line, place = coloured([TRACK], near=10), coloured([TRACK_PLACE], near=10)
        check("the engine's map draws a track", lines and line >= 3000, f"{lines and lines[-1][0]}, {line}")
        check("and the place along it", places and place >= 300, f"{places and places[-1][0]}, {place}")
        since = now()
        view("osmand.api://add_map_marker?lat=51.50700&lon=-0.12860&name=Check")
        planted = until(lambda: [m for m in engine_said(r"markers on the map, (\d+)", since) if int(m[1]) > 0], 40)
        opened = wait_for("Check", 20)
        dump("marker")
        # The pin of the open place stands on the flag until the sheet is closed
        back()
        until(lambda: shown(nodes(), SEARCH_BAR) and not find(SHEET, text_only=True), 20)
        wait_map()
        time.sleep(2)
        shot("marker")
        flag = coloured([FLAG], near=8)
        check("the engine's map draws the flag of a map marker", planted and opened and flag >= 600,
              f"{planted and planted[-1][0]}, {flag}")
    finally:
        # Neither is to stay for the steps after this one
        stop()
        sh(f"rm -f /data/data/{PKG}/databases/map_markers_db*")
        launch(8)

# The colours of traffic on the light map (EngineTraffic): as fast as can be, slower, slow, standing
FREE, SLOWER, SLOW, STANDING = (0x3A, 0xAE, 0x6F), (0xF3, 0x9C, 0x1F), (0xE2, 0x3B, 0x30), (0x8F, 0x1D, 0x17)

def two_way_road(seen, upper, lower, near=12, apart=24):
    """Where a column of the map shows a line in one colour and right below it one in the other, or None."""
    def of(p, colour):
        return all(abs(a - b) <= near for a, b in zip(p, colour))
    for x in range(120, 860, 60):
        last = None
        for y, p in enumerate(seen.sample((x, 620, x + 1, 1950), 1), 620):
            if of(p, upper):
                last = y
            elif of(p, lower) and last and y - last <= apart:
                return x, last
    return None

@step("traffic", 400, "traffic-key traffic-refused traffic traffic-later", extra=True)
def _():
    """Live traffic, from a server of the test's own in the place of TomTom's. The layers sheet asks for the key first, and says there whether
    it is good: it is tried with a piece of the map and with a way between two streets in the middle of London. The key goes out with each
    request and is in no log. The lines have the colours of their speeds, each way of a road on its own side, and are fetched anew after two
    minutes with no moment without; by then the key is none any more for the newer of TomTom's services, and the older one has them. They go
    with the switch, and so do the requests."""
    key = "A1b2C3d4E5"
    server = TrafficServer(key)
    settings = None
    try:
        stop()
        settings = preset("mapsand_traffic", {"server": server.address})
        fresh()
        wait_map()
        check("the new engine draws the map", on_engine())
        close_up()
        opened = tap_for("Map layers", "Map details")
        wanted = tap("Traffic", 2) and wait_for("TomTom key", 15)
        shot("traffic-key")
        dump("traffic-key")
        check("the layers sheet asks for a key first, and nothing goes out without one",
              opened and wanted and not server.asked and not server.ways, (len(server.asked), len(server.ways)))
        tap("TomTom key", 1)
        type_text("Wrong1")
        tap("Save", 2, text_only=True)
        refused = wait_for("TomTom does not accept this key", 40)
        shot("traffic-refused")
        tried = {(ask[4], ask[2]) for ask in server.asked}, {(ask.family, ask.key) for ask in server.ways}
        check("a key that is refused by both of its services is told where it was typed", refused and find("Save", text_only=True)
              and tried == ({("orbis", "Wrong1"), ("classic", "Wrong1")},) * 2, tried)
        sh("input keyevent " + " ".join(["67"] * 8))
        type_text(key)
        since, began = now(), time.time()
        tap("Save", 2, text_only=True)
        tried = until(lambda: logged("TomTom: the key was tried, (.*?)(?: {|$)", since), 40)
        told = wait_for("Live traffic from TomTom", 40)
        check("one that is good needs no more words: the traffic is on the map", tried and told and not find("TomTom key"), tried and tried[-1][1])
        back(3)
        wait_map()
        time.sleep(3)
        shot("traffic")
        found = dump("traffic")
        seen = screen()
        counts = [seen.count(c, MAP, 10) for c in (FREE, SLOWER, SLOW, STANDING)]
        check("roads in the colours of their traffic", told and min(counts) >= 100, counts)
        pair = two_way_road(seen, FREE, SLOW)
        check("each way of a road on its own side, the left where they drive there", pair, pair)
        check("the map says whose the traffic is", shown(found, ".*TomTom.*"))
        given = [ask for ask in server.asked if ask[0] >= began]
        check("the key goes out with each request, and nothing of the phone's", given and all(
            k == key and set(more) <= {"apiVersion", "attributes"} for _, _, k, more, _ in given),
            f"{len(given)} tiles, zooms {sorted({ask[1] for ask in given})}, {given[-1][3:]}")
        # Two minutes on the lines are fetched anew: by then the cars stand on every road
        server.jam, server.refusing = True, {"orbis"}
        least, jammed = sum(counts), None
        end = time.time() + 170
        while time.time() < end and not jammed:
            seen = screen()
            free, slower, slow, standing = (seen.count(c, MAP, 10) for c in (FREE, SLOWER, SLOW, STANDING))
            least = min(least, free + slower + slow + standing)
            jammed = free + slower < 40 and standing >= 300 and int(time.time() - began)
            time.sleep(3)
        shot("traffic-later")
        check("the lines are fetched anew after two minutes, from the other service where the first has no use for the key any more",
              jammed and server.asked[-1][4] == "classic", f"after {jammed} s, from {server.asked[-1][4]}")
        check("with no moment without", least >= sum(counts) / 3, f"{sum(counts)} at first, {least} at least")
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key is in no log", logs and key not in logs, f"{len(logs.splitlines())} lines")
        opened = tap_for("Map layers", "Map details")
        tap("Traffic", 2)
        back(3)
        wait_map()
        asked = len(server.asked)
        finger.move((540, 1300, 540, 700), ms=400)
        time.sleep(8)
        left = coloured([FREE, SLOWER, SLOW, STANDING], near=10)
        check("traffic goes with its switch, and nothing more is asked for", opened and left < 60
              and len(server.asked) == asked, f"{left}, {len(server.asked) - asked} requests")
        # The key can be taken off the phone again
        tap_for("Map layers", "Map details")
        tap("Traffic", 3)
        tap("Change key", 2)
        tap("Remove the key from this phone", 3)
        kept = sh(f"cat {settings}")
        back()
        check("the key can be taken off the phone", "server" in kept and key not in kept)
    finally:
        stop()
        if settings:
            sh(f"rm -f {settings}")
        server.close()
        launch(8)

# The colours of a time that the traffic makes much longer, and of stretches of the other ways where the cars are held up
LATE = (0xD9, 0x30, 0x25)
PALE_JAMS = [(0xf8, 0xcf, 0x9a), (0xf0, 0xa3, 0x9d), (0xc4, 0x8d, 0x8a)]

def lasts(text):
    """"1 hr 5 min" in minutes."""
    hours, minutes_ = re.search(r"(\d+) hr", text or ""), re.search(r"(\d+) min", text or "")
    return (int(hours[1]) * 60 if hours else 0) + (int(minutes_[1]) if minutes_ else 0)

def drive_to_kings_cross():
    """The directions from Trafalgar Square to King's Cross by car, with the ways there are: how many the app has found besides the best one."""
    since = now()
    follow("geo:51.5309,-0.1233?q=51.5309,-0.1233(Kings Cross)")
    wait_for(r".*King.s Cross.*", 60)
    tap_for(SHEET, "Driving.*", 30, text_only=True)
    wait_for(ROUTE, 90)
    count = until(lambda: logged(r"Other routes: (\d+) in (\d+) ms", since), 60)
    return int(count[-1][1]) if count else 0

def lower_ways():
    """The sheet of the directions down again, by its handle."""
    for _ in range(4):
        if (top_of(nodes(), "Drive", text_only=True) or 0) >= 1650:
            return True
        at = find("Drive", text_only=True)
        if at:
            finger.move((at[0] + 250, at[1], at[0] + 250, at[1] + 900), ms=400, hold=150)
        time.sleep(2)
    return False

def big_time(found):
    """The first number on the sheet of the directions, which is how long the way takes: what it says, and where it is."""
    unit = [n for n in shown(found, "min|hr.*", text_only=True) if bounds(n)[0] < 200]
    for n in found:
        if unit and re.fullmatch(r"\d+", n.get("text", "")) and bounds(n)[0] < 200 and abs(bounds(n)[3] - bounds(unit[0])[1]) <= 40:
            return int(n.get("text")), bounds(n)
    return None, None

@step("driving times", 760, "times-offer times-key times-way times-list times-tabs times-place times-faster times-off", extra=True)
def _():
    """How long a drive takes with the traffic of the moment, from a server of the test's own in the place of TomTom's. The list of the ways to go leads to the
    key. With it each way has its time, in the colour of its traffic, with what holds one up in words and on its line; so have the tabs and the sheet of a place.
    One that is faster by far is the one to take. The older of TomTom's services does as well as the newer. Without the switch for it nothing is asked."""
    key = "A1b2C3d4E5"
    server = TrafficServer(key)
    server.late = 900
    heavy = r".*Heavy traffic, \+1[45] min.*"
    settings = None
    try:
        stop()
        settings = preset("mapsand_traffic", {"server": server.address})
        fresh()
        others = drive_to_kings_cross()
        before = until(lambda: tab_times(nodes()).get("Driving"), 60)
        pull_up((540, 1830, 540, 830), "Driving")
        for _ in range(12):
            at = find("See times with the traffic", text_only=True)
            if at and at[1] < 2050:
                break
            finger.move((540, 1900, 540, 800), ms=300, hold=100)
            time.sleep(1)
        shot("times-offer")
        dump("times-offer")
        wanted = tap("See times with the traffic", 2, text_only=True) and wait_for("TomTom key", 15)
        shot("times-key")
        found = dump("times-key")
        check("without a key the list of the ways leads to it, and nothing is asked", others and before and wanted and not server.ways,
              f"{others} others, {before} by car, {len(server.ways)} asked")
        check("it is told what TomTom gets to know", shown(found, "(?s).*TomTom then learns.*", text_only=True))
        tap("TomTom key", 1)
        type_text(key)
        since, began = now(), time.time()
        tap("Save", 1, text_only=True)
        gone = wait_gone("TomTom key", 40)
        told = until(lambda: [m for m in [logged(r"Traffic: the way takes (\d+) s, (\d+) s of them for the traffic, (\d+) jams", since)] if len(m) > others], 60)
        check("with a good key the question goes, and each of the ways has its traffic", gone and told, [m[0].split("Traffic: ")[1][:80] for m in told[-1]] if told else None)
        lowered = lower_ways()
        time.sleep(3)
        wait_map(ABOVE_WAYS, 40)
        shot("times-way")
        found, seen = dump("times-way"), screen()
        asked = [a for a in server.ways if a.is_way and a.key == key]
        best = asked[0].seconds / 60 if asked else 0
        number, box = big_time(found)
        own = next((float(m[1]) for m in (re.match(r"([\d.,]+) mi · ", n.get("text") or "") for n in found) if m), 0)
        tab = lasts(tab_times(found).get("Driving"))
        check("the way that is chosen takes as long as with the traffic", lowered and number and abs(number - best) <= 1.5 and abs(tab - number) <= 1 and number - lasts(before) >= 4,
              f"{before} before, {number} min now, {tab} on the tab, {best:.1f} told")
        check("in words, and in the colour of it", shown(found, heavy, text_only=True) and box and seen.count(LATE, box, 40) >= 60,
              ([n.get("text") for n in shown(found, r".*[tT]raffic.*", text_only=True)], box and seen.count(LATE, box, 40)))
        if on_engine():
            above = (0, CARD_FOOT, 860, (top_of(found, "Drive", text_only=True) or 1760) - 110)
            jams, pale = [seen.count(c, above, 5) for c in (SLOWER, SLOW, STANDING)], sum(seen.count(c, above, 5) for c in PALE_JAMS)
            check("its line has the colours of the traffic where the cars are held up, and so have the others, paler", min(jams) >= 100 and pale >= 300, (jams, pale))
        pull_up((540, 1830, 540, 830), "Driving")
        # It may still stand at its end
        for _ in range(4):
            if ways(nodes()):
                break
            finger.move((540, 1200, 540, 2200), ms=300, hold=100)
            time.sleep(1)
        shot("times-list")
        found = dump("times-list")
        listed = ways(found)
        check("each of the other ways says how it is there", len(listed) == others and all(any(re.fullmatch(heavy, t) for t in says) for _, says in listed), [says for _, says in listed])
        tap_for("Cycling", "Ride|Cycle|Bicycle|Cycling", 20)
        time.sleep(4)
        shot("times-tabs")
        found = dump("times-tabs")
        tab = lasts(tab_times(found).get("Driving"))
        check("the tab of the car keeps it while another one is open", number and abs(tab - number) <= 1, tab_times(found))
        tap("Driving", 3)
        wait_for(ROUTE, 60)
        lower_ways()
        tap("Close", 2)
        near_ = until(lambda: [n for n in shown(nodes(), r"(\d+ hr )?\d+ min(, .*)?") if "Driving" in n.get("content-desc", "")], 40)
        shot("times-place")
        dump("times-place")
        says = near_[0].get("content-desc") if near_ else None
        check("so does the sheet of the place", number and says and abs(lasts(says) - number) <= 1, says)
        given = {name for a in server.ways if a.at >= began for name in a.given}
        check("TomTom gets the way, the key and what is asked, and nothing else", asked and all(a.key == key for a in server.ways if a.at >= began)
              and given <= {"apiVersion", "traffic", "travelMode", "sectionType", "extendedRouteRepresentation", "maxAlternatives", "alternativeType", "minDeviationTime",
                            "avoid", "reconstructionMode"}, sorted(given))
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key and the places are in no log of it", logs and key not in logs and "supportingPoints" not in logs and "calculateRoute" not in logs, len(logs.splitlines()))
        # Another one than that is free now, and the newer service has no use for the key any more. They are asked about in any order
        lines = sorted(server.lines, key=lambda line: lengths(line)[-1])
        server.better = next((line for line in lines if abs(lengths(line)[-1] / 1609.344 - own) > 0.05), None)
        server.refusing = {"orbis"}
        since = now()
        fresh()
        drive_to_kings_cross()
        faster = until(lambda: logged(r"Faster way: (-?\d+) s less", since), 60)
        time.sleep(6)
        itself = logged("The fastest way with the traffic is taken", since)
        # By then somebody has read what is there, and it stays: the emulator is slow
        begun = logged(r"Map engine: draws the route", since)
        shot("times-faster")
        found = dump("times-faster")
        number, box = big_time(found)
        free = lengths(server.better)[-1] / 8 / 60 if server.better else 0
        check("a way that is faster with the traffic is found, by the older service as well", faster and int(faster[-1][1]) > 600 and server.ways[-1].family == "classic",
              (faster and faster[-1][0], server.ways[-1].family))
        if itself:
            check("it is the one to take, by itself", number and abs(number - free) <= 1.5 and shown(found, ".*Fastest.*", text_only=True), f"{number} min, {free:.1f} told")
        else:
            pull_up((540, 1830, 540, 830), "Driving")
            listed = ways(nodes())
            check("it is among the ways as the fastest", any("Fastest" in " ".join(says) and abs(lasts(says[0]) - free) <= 1.5 for _, says in listed), [says for _, says in listed])
        # The switch in the settings, as it is kept
        stop()
        preset("mapsand_traffic", {"server": server.address, "key": key}, times=False)
        asked = len(server.ways)
        fresh()
        drive_to_kings_cross()
        time.sleep(8)
        shot("times-off")
        found = dump("times-off")
        number, box = big_time(found)
        check("without the switch for driving times nothing is asked, and the times are the phone's own", len(server.ways) == asked and number and abs(number - lasts(before)) <= 1
              and not shown(found, r".*[tT]raffic.*", text_only=True), (len(server.ways) - asked, number, before))
    finally:
        stop()
        if settings:
            sh(f"rm -f {settings}")
        server.close()
        launch(8)

@step("later drive", 640, "later-offer later-window later-way later-hours later-other later-arrive later-now later-after", extra=True)
def _():
    """A drive that begins later, or has to end by a time, as Google Maps has it with the window for the time of public transport: with a key each way takes as long as it does at that hour,
    in words that say so, and bars tell how long it takes at the hours around it. From a server of the test's own, which has another delay for each hour. Now is one tap away, a trip that
    sets off does so now, and the next one is for now again."""
    key = "A1b2C3d4E5"
    server = TrafficServer(key)
    server.late = 900
    settings = None
    begins = datetime.now(timezone.utc).hour
    # The minutes of delay by how many hours it is from now: in two hours it is worst
    server.late_then = lambda hour: 60 * {0: 2, 1: 4, 2: 18, 3: 9, 4: 6, 5: 5, 6: 3, 7: 1}.get((hour - begins) % 24, 1)
    then_ = r"Traffic then: the way takes (\d+) s"
    def by(moment):
        """How many minutes the way takes that is chosen for who leaves then."""
        return (metres_ / 8 + server.late_then(moment.hour)) / 60
    try:
        stop()
        settings = preset("mapsand_traffic", {"server": server.address, "key": key})
        fresh()
        since = now()
        others = drive_to_kings_cross()
        until(lambda: len(logged(r"Traffic: the way takes", since)) > others, 60)
        time.sleep(3)
        shot("later-offer")
        found, seen = dump("later-offer"), screen()
        at_once, _ = big_time(found)
        above = (0, CARD_FOOT, 860, (top_of(found, "Drive", text_only=True) or 1760) - 110)
        held = sum(seen.count(c, above, 5) for c in (SLOWER, SLOW, STANDING))
        metres_ = min((lengths(line)[-1] for line in server.lines), key=lambda long: abs(long / 8 / 60 + 15 - (at_once or 0)), default=0)
        check("with a key a later start is offered beside the other things to do", at_once and shown(found, "Leave later", text_only=True) and shown(found, ROUTE, text_only=True), at_once)
        asked = len(server.ways)
        since = now()
        found, then = set_time("Leave later", "Depart at", 2)
        shot("later-window")
        dump("later-window")
        check("the same window asks when, but for no last connection", then is not None and shown(found, "Arrive by", text_only=True) and not shown(found, "Last", text_only=True), then)
        tap("Set", 1, text_only=True)
        until(lambda: len(logged(then_, since)) > others, 40)
        time.sleep(3)
        shot("later-way")
        found, seen = dump("later-way"), screen()
        number, box = big_time(found)
        sent = [a for a in server.ways[asked:] if a.then]
        check("each of the ways is asked about for that time, once", len(sent) == others + 1 and then is not None and all(a.leaves and a.leaves.minute == then % 60 for a in sent), [str(a.then) for a in sent])
        moment = sent[0].then if sent else datetime.now(timezone.utc).replace(tzinfo=None)
        check("the way takes as long as it does then", number and abs(number - by(moment)) <= 1.5, f"{number} min, {by(moment):.1f} told, {at_once} now")
        # Late in the evening the hour is one of the next day: "Wed 1:36 AM – 2:02 AM"
        spans = [n.get("text") for n in shown(found, r"(\w+,? )?\d.* – \d.*", text_only=True)]
        ends = [[minutes(t) for t in re.findall(r"\d+:\d\d(?:\s?[AP]M)?", text)] for text in spans]
        check("from when to when", number and ends and len(ends[0]) == 2 and ends[0][0] == then and abs((ends[0][1] - then) % 1440 - number) <= 1, spans)
        check("the traffic is told as what is usual, in its colour", shown(found, rf".*Usually (some|heavy) traffic, \+{server.late_then(moment.hour) // 60} min.*", text_only=True) and box and seen.count(LATE, box, 40) >= 60,
              [n.get("text") for n in shown(found, r".*[tT]raffic.*", text_only=True)])
        check("a button beside Start says the hour", shown(found, r"Depart at .*\d.*", text_only=True))
        check("the tab of the car has that time too", number and abs(lasts(tab_times(found).get("Driving")) - number) <= 1, tab_times(found))
        if on_engine():
            now_held = sum(seen.count(c, above, 5) for c in (SLOWER, SLOW, STANDING))
            check("where the cars stand now is not on the way any more", held >= 300 and now_held < held / 5, (held, now_held))
        since = now()
        pull_up((540, 1830, 540, 830), "Driving")
        bar = r"\d+(:\d\d)?\s?[AP]M, .*\d+ min|\d+:\d\d, .*\d+ min"
        def bars(found):
            return sorted(((bounds(n)[0], n.get("content-desc")) for n in found if re.fullmatch(bar, n.get("content-desc", ""))))
        until(lambda: len(bars(nodes())) >= 7, 40)
        # The buttons at the foot of the sheet lie over them until it is all the way up
        for _ in range(3):
            if all(bounds(n)[3] <= 2150 for n in nodes() if re.fullmatch(bar, n.get("content-desc", ""))):
                break
            finger.move((540, 1700, 540, 700), ms=400, hold=150)
            time.sleep(2)
        shot("later-hours")
        found = dump("later-hours")
        told = [(text.split(", ")[0], lasts(text)) for _, text in bars(found)]
        first = next((i for i, (hour, _) in enumerate(told) if minutes(hour if ":" in hour else re.sub(r"(\d+)", r"\1:00", hour, count=1)) == then), None)
        check("bars tell how long it takes at the hours around it", len(told) == 7 and first is not None and all(abs(time_ - by(moment + timedelta(hours=i - first))) <= 1.5 for i, (_, time_) in enumerate(told)),
              (told, first))
        listed = ways(found)
        check("each of the other ways says how it is then", len(listed) == others and all(any("Usually" in t for t in says) for _, says in listed), [says for _, says in listed])
        if told and first is not None and first < 6:
            left = bars(found)[-1]
            node = next(n for n in found if n.get("content-desc") == left[1])
            sh("input tap {} {}".format(*middle(node)))
            time.sleep(3)
            shot("later-other")
            found = dump("later-other")
            other_ = (then or 0) + 60 * (6 - first)
            chip = [n.get("text") for n in shown(found, r"Depart at .*\d.*", text_only=True)]
            said = [minutes(m) for text in chip for m in re.findall(r"\d+:\d\d(?:\s?[AP]M)?", text)]
            check("a tap on one of them is another time to leave", said == [other_ % 1440], (chip, other_ % 1440))
        lower_ways()
        asked = len(server.ways)
        since = now()
        found, then = set_time(r"Depart at .*\d.*", "Arrive by", 0)
        tap("Set", 1, text_only=True)
        until(lambda: len(logged(then_, since)) > others, 40)
        time.sleep(3)
        shot("later-arrive")
        found = dump("later-arrive")
        number, _ = big_time(found)
        spans = [n.get("text") for n in shown(found, r".*\d.* – \d.*", text_only=True)]
        ends = [[minutes(t) for t in re.findall(r"\d+:\d\d(?:\s?[AP]M)?", text)] for text in spans]
        check("to be there by a time is asked for as such, and one leaves so much earlier", all(a.arrives for a in server.ways[asked:] if a.then) and len(server.ways) > asked and then is not None
              and number and ends and len(ends[0]) == 2 and ends[0][1] == then and abs((then - ends[0][0]) % 1440 - number) <= 1, (spans, then, number))
        tap_for(r"Arrive by .*\d.*", "Set", 15, text_only=True)
        tap(AT_ONCE, 3, text_only=True)
        shot("later-now")
        found = dump("later-now")
        number, _ = big_time(found)
        check("Leave now brings back what is now", number and at_once and abs(number - at_once) <= 1 and shown(found, ".*Heavy traffic.*", text_only=True) and shown(found, "Leave later", text_only=True), (number, at_once))
        # A trip begins now, whatever was asked for, and the next one is for now
        found, then = set_time("Leave later", "Depart at", 3)
        tap("Set", 2, text_only=True)
        going = tap_for("Start|Go", "Stop navigation", 30)
        time.sleep(4)
        left = [n for n in shown(nodes(), TIME, text_only=True) if bounds(n)[1] > 1900]
        check("who starts does so now", going and left and at_once and abs(lasts(left[0].get("text")) - at_once) <= 2, [n.get("text") for n in left])
        tap_for("Stop navigation", SEARCH_BAR, 30)
        time.sleep(2)
        drive_to_kings_cross()
        time.sleep(3)
        shot("later-after")
        found = dump("later-after")
        check("and the next trip is for now again", shown(found, ROUTE, text_only=True) and not shown(found, r"Depart at .*", text_only=True))
        given = {name for a in server.ways for name in a.given}
        check("TomTom gets the way, the key, the hour and what is asked, and nothing else", given <= {"apiVersion", "traffic", "travelMode", "sectionType", "extendedRouteRepresentation",
              "maxAlternatives", "alternativeType", "minDeviationTime", "avoid", "reconstructionMode", "departAt", "arriveAt"}, sorted(given))
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key and the places are in no log of it", logs and key not in logs and "supportingPoints" not in logs and "calculateRoute" not in logs, len(logs.splitlines()))
    finally:
        stop()
        if settings:
            sh(f"rm -f {settings}")
        server.close()
        launch(8)

@step("home traffic", 260, "home-traffic home-traffic-way", extra=True)
def _():
    """The card of home on the search page tells how long the drive there takes with the traffic, in the colour of it, and the directions that a tap leads to say the same. From a server
    of the test's own."""
    key = "A1b2C3d4E5"
    server = TrafficServer(key)
    server.late = 900
    settings = None
    try:
        stop()
        settings = preset("mapsand_traffic", {"server": server.address, "key": key})
        fresh()
        since = now()
        home_card()
        at_map()
        tap_for(SEARCH_BAR, SEARCH_PAGE)
        until(lambda: logged(r"Traffic: the way takes (\d+) s", since), 60)
        time.sleep(2)
        shot("home-traffic")
        found, seen = dump("home-traffic"), screen()
        told, box = under(found, "Home")
        best = server.ways[-1].seconds / 60 if server.ways else 0
        check("the card of home has the time with the traffic", told and re.fullmatch(TIME, told) and abs(lasts(told) - best) <= 1.5 and best > 15, f"{told}, {best:.1f} told")
        check("in the colour of it", box and seen.count(LATE, box, 40) >= 25, box and seen.count(LATE, box, 40))
        led = tap_for("Home", ROUTE, 60, text_only=True)
        time.sleep(4)
        found = dump("home-traffic-way")
        number, _ = big_time(found)
        check("and so have the directions", led and told and number and abs(number - lasts(told)) <= 1 and shown(found, ".*Heavy traffic.*", text_only=True), number)
        way = until(lambda: [n for n in [coloured(ROUTE_LINE, ABOVE_SHEET)] if n >= 100], 40, every=3)
        shot("home-traffic-way")
        check("with all of the way on the map", way or not on_engine(), way)
    finally:
        stop()
        if settings:
            sh(f"rm -f {settings}")
        server.close()
        launch(8)

@step("faster way", 760, "faster-ahead faster-offer faster-stay faster-again faster-taken faster-back", extra=True)
def _():
    """The traffic ahead on a trip by car, from a server of the test's own: from Trafalgar Square to King's Cross by a way that is not the best one. The trip tells
    how full it is. A way that is a good deal faster is offered on a card and on the map, and nothing changes without a tap: it is refused, comes again once it
    saves much more, is taken, and is given back for the one before. Without animations: the answer that fills by itself keeps the emulator's graphics so busy
    that its map stands still, and a dump waits for a screen at rest."""
    key = "A1b2C3d4E5"
    server = TrafficServer(key)
    server.late = 900
    settings = None
    offer = r"Faster way, .* less"
    more_time = time_to_act(60)
    more_time.__enter__()
    try:
        stop()
        settings = preset("mapsand_traffic", {"server": server.address, "key": key})
        fresh()
        since = now()
        others = drive_to_kings_cross()
        until(lambda: len(server.lines) > others, 40)
        lines = sorted(server.lines, key=lambda line: lengths(line)[-1])
        first = lines[0] if lines else None
        # The way that goes along with the best one for a while: what is offered has to begin ahead of the phone
        other = max(lines[1:], key=lambda line: together(line, first), default=None)
        along = together(other, first) if other else 0
        pull_up((540, 1830, 540, 830), "Driving")
        time.sleep(1)
        found = nodes()
        listed = ways(found)
        def miles(says):
            told = [re.fullmatch(r"\(([\d.,]+) mi\)", text) for text in says]
            return next((float(m[1]) for m in told if m), 99)
        wanted = lengths(other)[-1] / 1609.344 if other else 0
        # The app knows no traffic when it chooses one of them by itself: that may be this one. It tells miles with one digit behind the point
        own = next((float(m[1]) for m in (re.match(r"([\d.,]+) mi · ", n.get("text") or "") for n in found) if m), 0)
        row_ = min(listed, key=lambda way: abs(miles(way[1]) - wanted), default=None) if other and abs(own - wanted) > 0.06 else None
        asked = now()
        if row_:
            sh("input tap {} {}".format(*row_[0]))
        chosen = until(lambda: logged("Other route chosen", asked), 20) if row_ else other
        check("the trip goes by the second best way", chosen and along >= 200, f"{others} others, {row_ and row_[1] or own}, {wanted:.2f} mi, together for {along:.0f} m")
        time.sleep(2)
        server.better = first
        sh("settings put global animator_duration_scale 0")
        begun = now()
        going = tap_for("Start|Go", "Stop navigation", 30)
        time.sleep(1)
        shot("faster-ahead")
        dump("faster-ahead")
        # For the way that the app has chosen by itself a faster one was asked for while the trip was planned, and that is good for two minutes
        offered = until(lambda: logged("Trip: another way takes", begun), 90 if row_ else 170, every=0.5)
        # Where the ways part can be further ahead than the map of the trip shows
        tap("Whole route", 4)
        if on_engine():
            until(lambda: len(spots(screen(), OTHER_ROUTE, (0, 480, 1080, 1600))) >= 15, 20)
        shot("faster-offer")
        found, seen = dump("faster-offer"), screen()
        # On the first trip after an installation the route was worked out anew once more, and was the best one again
        check("the trip keeps to the way that was chosen", going and not logged("Start finding route", begun), [m[0] for m in logged("Traffic: .*", begun)])
        check("a way that is a good deal faster is offered on the trip", going and offered and all(shown(found, p, text_only=True) for p in (offer, r"via .* · Arrive (?:\w+ )?\d.*", "Take it", "No, thanks")),
              [n.get("text") for n in shown(found, "Faster way.*|via .*", text_only=True)] or [m[0] for m in logged("Trip: .*|Traffic: .*", begun)])
        left = [n for n in shown(found, TIME, text_only=True) if bounds(n)[1] > 1900]
        check("the trip tells how long it takes with the traffic, in the colour of it", left and lasts(left[0].get("text")) >= 20 and seen.count(LATE, bounds(left[0]), 40) >= 60,
              [n.get("text") for n in left])
        pale = spots(seen, OTHER_ROUTE, (0, 480, 1080, 1600))
        if on_engine():
            check("the other way is on the map, paler", len(pale) >= 15, len(pale))
        tap("No, thanks", 1, text_only=True)
        refused = wait_gone(offer, 15)
        shot("faster-stay")
        check("it goes when it is refused, and the way stays", refused and logged("Trip: the other way is not taken", begun) and not logged("Trip: the other way is taken", begun))
        # The traffic is looked at again after two minutes: by then it saves ten minutes more
        server.late = 1500
        since = now()
        again_ = until(lambda: logged("Trip: another way takes", since), 170)
        time.sleep(3)
        shot("faster-again")
        found, seen = dump("faster-again"), screen()
        check("it is offered again once it saves much more", again_ and shown(found, offer, text_only=True), [m[0] for m in logged("Trip: .*|Traffic: .*", since)])
        tap("Take it", 0.5, text_only=True)
        taken = until(lambda: logged("Trip: the route is another now", since), 20, every=0.5)
        # The map comes some seconds after its lines have changed, and may have made room for the whole way anew: what tells is that nothing is pale or held up any more
        def lines(of):
            return [len(spots(of, colours, (0, 480, 1080, 1600))) for colours in (OTHER_ROUTE, [SLOWER, STANDING], ROUTE_LINE)]
        before, turned = lines(seen), False
        for _ in range(8):
            time.sleep(1)
            after = screen()
            now_ = lines(after)
            turned = before[0] >= 15 and before[1] >= 15 and now_[0] < before[0] / 3 and now_[1] < before[1] / 3 and now_[2] > before[2]
            if not on_engine() or turned:
                break
        back_ = tap("Undo", 1, text_only=True)
        shot("faster-taken", after)
        check("a tap takes it, and for a moment there is a way back", taken and back_, [m[0] for m in logged("Trip: .*", since)])
        if on_engine():
            check("the way that was pale is the route on the map now", turned, (before, now_))
        returned = until(lambda: len(logged("Trip: the route is another now", since)) >= 2, 20)
        time.sleep(3)
        shot("faster-back")
        found = dump("faster-back")
        check("which brings the one before", returned and logged("Trip: back to the way before", since) and not find("Undo", text_only=True), [m[0] for m in logged("Trip: .*", since)])
        away = find("Follow again")
        tap("Follow again", 3)
        check("the map shows all of the way until it is told to follow the trip again", away and not find("Follow again"))
        tap_for("Stop navigation", SEARCH_BAR, 30)
        logs = sh(f"logcat -d --pid=$(pidof {PKG})")
        check("the key and the places are in no log of it", logs and key not in logs and "supportingPoints" not in logs and "calculateRoute" not in logs, len(logs.splitlines()))
    finally:
        more_time.__exit__(None, None, None)
        sh("settings put global animator_duration_scale 1")
        stop()
        if settings:
            sh(f"rm -f {settings}")
        server.close()
        launch(8)

def frames(seconds):
    """How many frames each of the app's threads draws in that time, by the emulator's own log of them."""
    since, pid = now(), sh(f"pidof {PKG}").strip()
    time.sleep(seconds)
    counts = Counter()
    for line in sh(f"logcat -d -v threadtime -T '{since}' 'EGL_emulation:V' '*:S'").splitlines():
        m = re.search(r"^\S+ \S+ +(\d+) +(\d+) .*app_time_stats.*count=(\d+)", line)
        if m and m[1] == pid:
            counts[m[2]] += int(m[3])
    return dict(counts)

@step("saved", 90, "saved saved-home")
def _():
    """The saved places on a page of our own, as Google Maps' Saved tab: home and work, then the lists. OsmAnd's
    screen of favourites is one row of it."""
    at_map()
    tap_for("Menu", "All tools")
    opened = tap_for("Saved", "Your lists")
    time.sleep(1)
    shot("saved")
    found = dump("saved")
    check("the menu's Saved opens our page of saved places",
          opened and all(shown(found, p, text_only=True)
                         for p in ("Home", "Work", "Favourites", "Want to go", "Starred places", "Manage saved places")))
    home = tap_for("Home", SHEET, 60, text_only=True)
    time.sleep(3)
    shot("saved-home")
    check("home opens its place from there", home and not shown(nodes(), "Your lists"))
    at_map()

@step("lists", 960, "save-sheet list-new list-saved list-row list-sign list-places list-names lists-place lists-low list-hidden list-left list-known list-view list-empty")
def _():
    """Save on the sheet of a place offers the lists, as in Google Maps, and a new list is made right there. A list is a
    sheet over the map, which shows its places and no others: a row leads to its place and back, and a finger on the
    map takes the sheet down. From there a place is moved, taken out and brought back, and a list is hidden and deleted.
    In the end no more is saved than before."""
    place, other = ".*National Gallery.*", ".*British Museum.*"
    # Between the search bar and the sheet at half height, where the places of a list are fitted in: the one to the north and the other
    north, south = (60, 330, 1020, 740), (60, 740, 1020, 1150)
    def page():
        at_map()
        tap_for("Menu", "All tools")
        return tap_for("Saved", "Your lists")
    def sign_in(box, seconds=20):
        """Where in the box the sign of the purple list stands."""
        return until(lambda: screen().dot_of((LIST_PURPLE,), box, radius=24), seconds)
    opened = open_gallery()
    wait_map(ABOVE_SHEET)
    # Saved already when the step is done again
    offered = tap_for("Save|Saved", "Save to list|Saved in")
    time.sleep(2)
    shot("save-sheet")
    found = dump("save-sheet")
    check("Save on a place's sheet offers the lists", opened and offered and all(
        shown(found, p, text_only=True) for p in ("Favourites", "Want to go", "Starred places", "New list")))
    since = now()
    tap_for("New list", "Create", text_only=True)
    type_text("Museums")
    tap("Purple", 1)
    shot("list-new")
    dump("list-new")
    tap("Create", 2, text_only=True)
    wait_gone("Save to list|Saved in", 30)
    said = until(lambda: logged(r"Saved places: (a place is .*)", since), 15)
    wait_map(ABOVE_SHEET)
    shot("list-saved")
    found = dump("list-saved")
    check("a new list takes the place", said and "not" not in said[-1][1] and shown(found, "Saved")
          and shown(found, place), said and said[-1][1])
    # A row of the sheet names the list, and leads to it
    pull_up((540, 2050, 540, 700), SHEET, text_only=True)
    whole_sheet()
    named = wait_for("Saved in Museums", 20, text_only=True)
    shot("list-row")
    dump("list-row")
    led = named and tap_for("Saved in Museums", "1 place", text_only=True)
    check("a row of the sheet names the list and leads to it", led and find(place, text_only=True), (named, led))
    # Another screen takes the place of this one each time
    sh("settings put system accelerometer_rotation 0")
    for turn in (1, 0):
        sh(f"settings put system user_rotation {turn}")
        time.sleep(6)
    kept = wait_for("1 place", 30, text_only=True)
    back(2)
    check("Back leads from there to the place again, also once the phone was turned", kept and wait_for(SHEET, 20, text_only=True) and find("Saved"), kept)
    # Under the pin of the open place there is no small one
    for _ in range(6):
        if shown(nodes(), SEARCH_BAR):
            break
        back(2)
    wait_map(seconds=40)
    sign = sign_in((100, 500, 900, 1900))
    shot("list-sign")
    if on_engine():
        check("the map shows it in the colour of the list", sign, sign)
    typed("british museum")
    second = row(other) and tap_row(other) and save_to("Museums")
    page()
    inside = tap_for("Museums", "Nearest", text_only=True)
    wait_map((0, 330, 1080, 1150))
    signs = on_engine() and (sign_in(north), sign_in(south))
    shot("list-places")
    found = dump("list-places")
    tops = [top_of(found, p, text_only=True) for p in ("2 places", place, other)]
    check("the page of saved places opens a list over the map, the nearest of its places first, with ways to sort", second and inside
          and all(tops) and 1100 < tops[0] < tops[1] < tops[2] and all(shown(found, p, text_only=True) for p in ("Newest", "A to Z")), (second, inside, tops))
    check("its rows tell what the places are, how far, and whether they are open", shown(found, r"[\d.]+ (yd|ft|mi) · (Art gallery|Museum).*", text_only=True)
          and shown(found, r"(Open|Closed)( ·.*)?", text_only=True), [n.get("text") for n in shown(found, ".* · .*", text_only=True)][:5])
    if on_engine():
        check("all of its places are in view above it", all(signs), signs)
    tap("A to Z", 2, text_only=True)
    shot("list-names")
    found = dump("list-names")
    tops = [top_of(found, p, text_only=True) for p in (other, place)]
    check("by name the other one is the first", all(tops) and tops[0] < tops[1], tops)
    tap_row(other)
    there = wait_for(SHEET, 40, text_only=True)
    wait_map(ABOVE_SHEET)
    shot("lists-place")
    found = dump("lists-place")
    there = there and shown(found, other, text_only=True)
    in_bar = [n for n in shown(found, "Museums", text_only=True) if bounds(n)[3] < 320]
    back(2)
    again_ = wait_for("2 places", 20, text_only=True)
    wait_map((0, 330, 1080, 1150))
    signs = on_engine() and (sign_in(north), sign_in(south))
    check("a row opens its place, with the list's name in the search bar, and Back leads to the list", there and in_bar and again_
          and (not on_engine() or all(signs)), (there, len(in_bar), again_, signs))
    # Not so far that a sign comes to lie under the button for the layers
    finger.move((300, 800, 500, 900), ms=300, hold=150)
    low = until(lambda: (top_of(nodes(), "2 places", text_only=True) or 0) > 1900, 20)
    time.sleep(1)
    shot("lists-low")
    dump("lists-low")
    tap("2 places", 2, text_only=True)
    up = until(lambda: 1100 < (top_of(nodes(), "2 places", text_only=True) or 0) < 1500, 20)
    check("it makes room for a map that is moved, and a tap brings it back", low and up, (low, up))
    tap_for("Options for Museums", "Hide on the map")
    tap("Hide on the map", 2)
    hidden = wait_for("2 places · hidden", 20, text_only=True)
    tap_for("Options for " + place, "Edit lists")
    tap_for("Edit lists", "Saved in")
    tap("Museums", 1, text_only=True)
    tap("Want to go", 1, text_only=True)
    tap("Done", 2, text_only=True)
    moved = wait_for("1 place · hidden", 30, text_only=True)
    time.sleep(2)
    sign = on_engine() and sign_in((60, 330, 1020, 1150))
    shot("list-hidden")
    found = dump("list-hidden")
    check("a place moves to another list", moved and not shown(found, place, text_only=True), moved)
    # The place that has gone to the green list is on this part of the map as well
    others = screen().count(LIST_GREEN, (60, 330, 1020, 1150), near=12)
    check("a list that is hidden on the map is there while it is open, and no other is", hidden and (sign and others < 10 or not on_engine()), (hidden, sign, others))
    back(2)
    lists = wait_for("Your lists", 20, text_only=True)
    back(2)
    bare = wait_for(SEARCH_BAR, 20)
    wait_map(seconds=40)
    shot("list-left")
    dump("list-left")
    rest = screen().count(LIST_PURPLE, (sign[0] - 30, sign[1] - 30, sign[0] + 30, sign[1] + 30), near=12) if sign else 0
    check("Back leads to all lists, and with the page its places are gone", lists and bare and (sign or not on_engine()) and rest < 10, (lists, bare, sign, rest))
    typed("british museum")
    known = row(other) and tap_row(other) and wait_for(SHEET, 40, text_only=True) and wait_for("Saved", 10)
    time.sleep(2)
    shot("list-known")
    dump("list-known")
    check("a place that was looked for is known as saved, also in a list that is hidden", known, known)
    page()
    inside = tap_for("Want to go", "Options for " + place, text_only=True)
    wait_map((0, 330, 1080, 1150))
    sign = screen().count(LIST_GREEN, (60, 330, 1020, 1150), near=12)
    shot("list-view")
    dump("list-view")
    check("a list shows on the map as a whole", inside and (sign >= 40 or not on_engine()), sign)
    undone = None
    for _ in range(2):
        tap_for("Options for " + place, "Remove")
        # The way back is there for seven seconds only
        tap("Remove", 0.5, text_only=True)
        undone = tap("Undo", 2, tries=1)
        if undone:
            break
    check("a place that was removed can come back", undone and wait_for(place, 20, text_only=True))
    tap_for("Options for " + place, "Remove")
    tap("Remove", 1, text_only=True)
    gone = wait_for("No places in this list yet.*", 20)
    shot("list-empty")
    dump("list-empty")
    back(2)
    wait_for("Your lists", 20, text_only=True)
    tap_for("Museums", "Options for " + other, text_only=True)
    tap_for("Options for Museums", "Delete list")
    asked = tap_for("Delete list", r"Delete Museums\?")
    tap("Delete list", 2, text_only=True)
    check("a list is deleted, once that is confirmed", gone and asked and wait_for("Your lists", 20, text_only=True)
          and wait_gone("Museums", 20), (gone, asked))
    at_map()

@step("two lists", 840, "two-boxes two-rows two-note two-list two-one two-gone two-back two-recent two-pin", extra=True)
def _():
    """A place can be in several lists: each has a box, and those that are ticked count with "Done". Its sheet has a row for each, with a note of its own, and the map one sign.
    Taken out of all of them it can come back for a while, and a mere spot on the map has its lists as well."""
    place = ".*National Gallery.*"
    # An earlier step or an earlier try may have left it in one of them
    opened = open_gallery() and save_to() and tap_for("Save|Saved", "Save to list|Saved in")
    tap("Want to go", 1, text_only=True)
    tap("Starred places", 1, text_only=True)
    shot("two-boxes")
    boxes = [n for n in dump("two-boxes") if n.get("checkable") == "true"]
    since = now()
    tap("Done", 2, text_only=True)
    wait_gone("Save to list|Saved in", 30)
    marked = until(lambda: engine_said(r"saved places on the map, (\d+)", since), 20) if on_engine() else None
    head = wait_for(r"Want to go \+1 · .*", 20, text_only=True)
    pull_up((540, 2050, 540, 700), SHEET, text_only=True)
    whole_sheet()
    lists = ("Saved in Want to go", "Saved in Starred places")
    rows_ = [wait_for(one, 15, text_only=True) for one in lists]
    shot("two-rows")
    dump("two-rows")
    check("a place is saved in two lists at once, and its sheet names both", opened and len(boxes) >= 3 and head and all(rows_), (opened, len(boxes), head, rows_))
    if on_engine():
        check("the map has one sign for it", marked and marked[-1][1] == "1", marked and marked[-1][0])

    found = nodes()
    y = top_of(found, lists[1], text_only=True)
    pens = [middle(n) for n in shown(found, "Edit name and note") if y and abs(middle(n)[1] - y) < 90]
    if pens:
        sh("input tap {} {}".format(*pens[0]))
    fields = until(lambda: [middle(n) for n in nodes() if n.get("class") == "android.widget.EditText"], 10)
    if fields:
        sh("input tap {} {}".format(*fields[-1]))
        time.sleep(1)
        sh("input text Sunflowers")
        time.sleep(1)
        tap("Save", 2, text_only=True)
    whole_sheet()
    told = wait_for("Sunflowers", 15, text_only=True)
    shot("two-note")
    found = dump("two-note")
    at = [top_of(found, p, text_only=True) for p in lists + ("Sunflowers",)]
    check("a note belongs to the place in one of them", told and all(at) and sum(0 < at[2] - y < 90 for y in at[:2]) == 1 and 0 < at[2] - at[1] < 90, at)

    led = tap_for(lists[0], "1 place", text_only=True)
    time.sleep(2)
    shot("two-list")
    found = dump("two-list")
    check("and is not in the other list", led and shown(found, place, text_only=True) and not shown(found, "Sunflowers", text_only=True), led)
    tap_for("Options for " + place, "Remove")
    tap("Remove", 1, text_only=True)
    wait_for("No places in this list yet.*", 20)
    back(3)
    whole_sheet()
    left = wait_for(lists[1], 20, text_only=True) and not find(lists[0], text_only=True)
    shot("two-one")
    dump("two-one")
    check("taken out of one list, it is still in the other", left and find("Saved"), left)

    # Its sheet is all the way up, where a word on the map would be under it
    with time_to_act(60):
        out = save_to()
        told = wait_for("Removed from Starred places", 10, text_only=True)
        time.sleep(1)
        shot("two-gone")
        bare = find("Save")
        undone = tap("Undo", 2, text_only=True)
    whole_sheet()
    again_ = [wait_for(p, 15, text_only=True) for p in (lists[1], "Sunflowers")]
    shot("two-back")
    dump("two-back")
    check("taken out of the last one it can come back for a while, with what was written about it", out and told and bare and undone and all(again_), (out, told, bare, undone, again_))
    # OsmAnd keeps a copy of a saved place among those looked for before, and that has no note
    typed("national gallery")
    row(place)
    tap_row(place)
    wait_for(SHEET, 40, text_only=True)
    at_map()
    tap_for(SEARCH_BAR, SEARCH_PAGE)
    kept = wait_for(place, 20, text_only=True)
    tap(place, 2, text_only=True)
    wait_for(SHEET, 40, text_only=True)
    whole_sheet()
    noted = [wait_for(p, 15, text_only=True) for p in (lists[1], "Sunflowers")]
    shot("two-recent")
    dump("two-recent")
    check("opened from the places looked for before it has its list and its note too", kept and all(noted), (kept, noted))

    save_to()
    follow("geo:51.50790,-0.12870?z=17")
    until(lambda: find(SHEET, text_only=True) and not find(place, text_only=True), 40)
    kept = save_to("Want to go", "Starred places")
    whole_sheet()
    rows_ = [wait_for(one, 15, text_only=True) for one in lists]
    shot("two-pin")
    dump("two-pin")
    check("a mere spot on the map that is in two lists has a row for each on its sheet too", kept and all(rows_), (kept, rows_))
    half_sheet()
    save_to()
    at_map()

@step("saved search", 760, "saves-typed saves-slip saves-view saves-list saves-off saves-map saves-on saves-early", extra=True)
def _():
    """One field looks through all saved places, by their names and what is known of them, and chips leave those of one list or on the map. One switch takes all of them off the
    map, and brings back those that were there."""
    place, other = ".*National Gallery.*", ".*British Museum.*"
    def page():
        over(51.5081, -0.1281, 17)
        wait_map(seconds=40)
        tap_for("Menu", "All tools")
        return tap_for("Saved", "Your lists")
    def names(found):
        return [bool(shown(found, p, text_only=True)) for p in (place, other)]
    def asked(text):
        """The field with that text, and which of the two places are there."""
        if find("Clear"):
            tap("Clear", 1)
        tap("Search saved places", 1)
        type_text(text)
        until(lambda: sum(names(nodes())) == 1, 15)
        time.sleep(1)
        return names(nodes())
    first = open_gallery() and save_to("Want to go")
    typed("british museum")
    second = row(other) and tap_row(other) and save_to("Starred places")
    at_map()
    # A first try may have ended with all of them off the map
    page()
    if switch(nodes(), "Saved places on the map") is False:
        tap("Saved places on the map", 2, text_only=True)
    opened = wait_for("Your lists", 10, text_only=True)
    got = asked("brit")
    shot("saves-typed")
    found = dump("saves-typed")
    check("one field looks for a place in all lists, by the beginning of its name", first and second and opened and got == [False, True] and shown(found, "1 place", text_only=True),
          (first, second, opened, got))
    got = asked("galery")
    shot("saves-slip")
    dump("saves-slip")
    check("a slip in the name is no matter", got == [True, False], got)
    tap("Clear", 2)
    tap("On this map", 3, text_only=True)
    shot("saves-view")
    got = names(dump("saves-view"))
    check("a chip leaves those on the part of the map that was to be seen", got == [True, False], got)
    back(2)
    lists = wait_for("Your lists", 10, text_only=True)
    tap_for("List", "All lists", text_only=True)
    tap("Starred places", 3, text_only=True)
    shot("saves-list")
    got = names(dump("saves-list"))
    check("another those of one list, and Back leads to all lists first", lists and got == [False, True], (lists, got))
    back(2)

    back(2)
    sign = until(lambda: screen().dot_of((LIST_GREEN,), (100, 500, 900, 1900), radius=24), 20) if on_engine() else True
    page()
    tap("Saved places on the map", 2, text_only=True)
    said = wait_for("Turn it on to see.*", 10)
    shot("saves-off")
    dump("saves-off")
    back(3)
    def left():
        return screen().count(LIST_GREEN, (sign[0] - 30, sign[1] - 30, sign[0] + 30, sign[1] + 30), near=12) if on_engine() and sign else 0
    gone = until(lambda: left() < 10, 20)
    shot("saves-map")
    page()
    tap("Saved places on the map", 2, text_only=True)
    back(3)
    again_ = until(lambda: not on_engine() or left() >= 10, 20)
    shot("saves-on")
    check("one switch takes all of them off the map, and brings them back", sign and said and gone and again_, (sign, said, gone, again_))
    # Another app starts this one and has a place saved, before the saved ones have been read. OsmAnd wrote that one alone then, and all others were gone
    global started, launched
    stop()
    locate(True)
    started, launched = now(), time.time()
    view("osmand.api://add_favorite?lat=51.5033&lon=-0.1195&name=Early+bird&category=Early+birds")
    wait_for(SEARCH_BAR + "|" + SHEET, 60)
    time.sleep(15)
    fresh()
    tap_for("Menu", "All tools")
    opened = tap_for("Saved", "Your lists")
    tap("Search saved places", 1)
    there = {}
    for text, name in (("early", "Early bird"), ("national", place), ("brit", other)):
        if find("Clear"):
            tap("Clear", 1)
            tap("Search saved places", 1)
        type_text(text)
        there[text] = wait_for(name, 15, text_only=True)
        time.sleep(1)
    shot("saves-early")
    dump("saves-early")
    check("a place that is saved in the first seconds of a start is one more, and takes none away", opened and all(there.values()), there)
    at_map()

@step("list ways", 900, "ways-planned ways-list ways-undo ways-link ways-note ways-address", extra=True)
def _():
    """In and out of an open list: over the directions to one of its places, out of a list that a place's sheet had opened, and by a link from another app. What was taken out by
    mistake can be brought back after the list is left, a note shows at once, and an address is known as saved."""
    place, other = ".*National Gallery.*", ".*British Museum.*"
    def signs():
        """Where the two places have their signs, over the sheet at half height: the one is north of the other."""
        wait_map((0, 330, 1080, 1150))
        return all([until(lambda: screen().dot_of((LIST_GREEN,), box, radius=24), 20) for box in ((60, 330, 1020, 740), (60, 740, 1020, 1150))])
    first = open_gallery() and save_to("Want to go")
    typed("british museum")
    second = row(other) and tap_row(other) and save_to("Want to go")
    at_map()
    tap_for("Menu", "All tools")
    tap_for("Saved", "Your lists")
    opened = tap_for("Want to go", "2 places", text_only=True)

    tap_for(other, SHEET, text_only=True)
    planned = tap_for("Directions", ROUTE, 90, text_only=True)
    time.sleep(3)
    finger.move((400, 700, 700, 850), ms=400, hold=150)
    time.sleep(2)
    shot("ways-planned")
    dump("ways-planned")
    back(3)
    there = wait_for(SHEET, 30, text_only=True) and find(other, text_only=True)
    back(2)
    again_ = wait_for("2 places", 20, text_only=True)
    seen = signs() if on_engine() else True
    shot("ways-list")
    dump("ways-list")
    check("over the directions to one of its places, whose map was moved, the list is there again with all of them", first and second and opened and planned and there and again_ and seen,
          (first, second, opened, planned, there, again_, seen))

    # A list that the sheet of a place has opened leads back to that place
    open_gallery()
    pull_up((540, 2050, 540, 700), SHEET, text_only=True)
    whole_sheet()
    led = tap_for("Saved in Want to go", "2 places", text_only=True)
    with time_to_act(60):
        tap_for("Options for " + other, "Remove")
        tap("Remove", 0.5, text_only=True)
        back(1)
        undone = tap("Undo", 1, text_only=True)
    shot("ways-undo")
    dump("ways-undo")
    whole_sheet()
    both = tap_for("Saved in Want to go", "2 places", text_only=True)
    check("what was taken out of a list can be brought back after one has left it", led and undone and both, (led, undone, both))

    follow("geo:51.5138,-0.0984?q=51.5138,-0.0984(St Pauls)")
    # The map writes it with a dot
    come = wait_for(r"St\.? Paul.*", 60) and wait_for(SHEET, 20, text_only=True)
    time.sleep(2)
    shot("ways-link")
    found = dump("ways-link")
    named = [n for n in shown(found, "Want to go", text_only=True) if bounds(n)[3] < 320]
    back(3)
    left = not find("2 places", text_only=True)
    check("a place from another app takes the place of the open list", come and not named and left, (come, len(named), left))

    open_gallery()
    tap_for("Saved", "Saved in")
    tap_for("Edit name and note", "Note", text_only=True)
    at = [middle(n) for n in nodes() if n.get("class") == "android.widget.EditText"]
    if len(at) > 1:
        sh("input tap {} {}".format(*at[-1]))
        time.sleep(1)
        # With the note of an earlier try in it
        sh("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * 20)
        sh("input text Sunflowers")
        time.sleep(1)
        tap("Save", 2, text_only=True)
    whole_sheet()
    told = wait_for("Sunflowers", 15, text_only=True)
    shot("ways-note")
    dump("ways-note")
    check("a new note is there at once, on the sheet that is open", len(at) > 1 and told, (len(at), told))

    def address():
        typed("48 doughty street")
        return row("48 Doughty Street", 60) and tap_row("48 Doughty Street") and wait_for(SHEET, 40, text_only=True)
    kept = address() and save_to("Want to go")
    known = address() and wait_for("Saved", 10)
    shot("ways-address")
    dump("ways-address")
    check("an address is known as saved when it is looked for again", kept and known, (kept, known))
    at_map()

@step("settings", 280, "settings settings-scale settings-dark settings-more settings-all")
def _():
    """The settings used most on a page of our own, one list as in Google Maps; OsmAnd's settings are its rows."""
    at_map()
    tap_for("Menu", "All tools")
    opened = tap_for("Settings", "Distance units")
    time.sleep(1)
    shot("settings")
    found = dump("settings")
    check("the menu's Settings opens our page of settings",
          opened and all(shown(found, p, text_only=True) for p in (
              "Theme", "Same as phone", "Distance units", "Avoid when driving", "Voice guidance", "New map engine")))
    # What a route by car avoids is OsmAnd's own setting of its car profile
    def avoided():
        return "true" in sh(f"grep avoid_motorway /data/data/{PKG}/shared_prefs/net.osmand.settings.car.xml")
    before = avoided()
    tap("Motorways", 2, text_only=True)
    on = until(avoided, 10)
    tap("Motorways", 2, text_only=True)
    check("routes by car avoid motorways once that is chosen", not before and on and until(lambda: not avoided(), 10))
    # The scale is there while somebody zooms, or always
    if on_engine():
        tap("Always", 2, text_only=True)
        at_map()
        wait_map()
        time.sleep(5)
        stays = scale_is_there()
        shot("settings-scale")
        tap_for("Menu", "All tools")
        tap_for("Settings", "Scale on the map")
        tap("While zooming", 2, text_only=True)
        at_map()
        goes = until(lambda: not scale_is_there(), 15)
        tap_for("Menu", "All tools")
        tap_for("Settings", "Theme")
        check("the scale is on the map for good, or while somebody zooms", stays and goes, (bool(stays), bool(goes)))
    else:
        taken.add("settings-scale")
    # The page and the map turn dark at once, and light again
    page = (0, 300, 1080, 2300)
    tap("Dark", 2, text_only=True)
    dark = until(lambda: screen().brightness(page) < 90, 20)
    back()
    map_dark = wait_map(dark=True)
    shot("settings-dark")
    dump("settings-dark")
    tap_for("Menu", "All tools")
    tap_for("Settings", "Theme")
    tap("Same as phone", 2, text_only=True)
    light = until(lambda: screen().brightness(page) > 150, 20)
    check("the theme changes at once, for the page and the map", dark and map_dark and light,
          f"page dark {bool(dark)}, map dark {bool(map_dark)}, page light {bool(light)}")
    for _ in range(2):
        finger.move((540, 1900, 540, 500), ms=300, hold=150)
        if wait_for("All OsmAnd settings", 8):
            break
    shot("settings-more")
    found = dump("settings-more")
    check("and has rows for offline maps and OsmAnd's own screens", all(
        shown(found, p, text_only=True) for p in ("Offline maps", "Navigation settings", "All OsmAnd settings")))
    theirs = tap_for("All OsmAnd settings", "Global settings|OsmAnd settings|Configure profile.*|Profiles.*", 30)
    time.sleep(2)
    shot("settings-all")
    check("its last row leads to OsmAnd's settings", bool(theirs))
    back()
    at_map()

WAY_OUT = "How the app goes online"

def open_privacy():
    """The page on privacy, from its row in the settings."""
    at_map()
    tap_for("Menu", "All tools")
    return tap_for("Settings", "Distance units") and tap_for("Privacy", WAY_OUT, text_only=True)

def to_row(pattern, tries=14):
    """Moves the page on until that is in view, well above its foot."""
    for _ in range(tries):
        found = nodes()
        if any(230 < bounds(n)[1] and bounds(n)[3] < 2200 for n in shown(found, pattern)):
            return found
        finger.move((540, 1700, 540, 900), ms=500, hold=200)
        time.sleep(1)
    return None

def told_on_map(link, word, button):
    """A part of the map is looked at that nobody has seen before: the word that comes up over it, with its button."""
    follow(link)
    return until(lambda: any(shown(found, word) and shown(found, button) for found in [nodes()]), 60)

class WaysOut:
    """What of the app gets out of the emulator, by the packets of its user. On the way to this machine they pass; all else is dropped, and counted. [by_vpn]: those pass that go into
    a VPN, and no others."""

    def __init__(self, by_vpn=False):
        self.uid = sh(f"stat -c %u /data/data/{PKG}").strip()
        self.said = ""
        for tables in ("iptables", "ip6tables"):
            self.said += sh(f"{tables} -w -N mine_out 2>&1; {tables} -w -F mine_out 2>&1")
            if by_vpn:
                self.said += sh(f"{tables} -w -A mine_out -o tun+ -j RETURN 2>&1")
            elif tables == "iptables":
                self.said += sh(f"{tables} -w -A mine_out -d 10.0.2.2 -j RETURN 2>&1")
            self.said += sh(f"{tables} -w -A mine_out -j DROP 2>&1; {tables} -w -I OUTPUT ! -o lo -m owner --uid-owner {self.uid} -j mine_out 2>&1")

    def start(self):
        """Counts anew from here on."""
        for tables in ("iptables", "ip6tables"):
            sh(f"{tables} -w -Z mine_out")
        self.since = sh("date +%H:%M:%S").strip()

    def lookups(self, network=None):
        """The names of servers that the phone has looked up for it since then, as far as Android tells them. None where it keeps no list. [network]: only those that this one was asked for, by its number."""
        lines = sh("dumpsys dnsresolver").splitlines()
        if not any("DNS query log" in line for line in lines):
            return None
        found = [re.search(rf"time=(\S+) .*\buid={self.uid}\b.* hostname=(\S+)", line) for line in lines if not network or re.search(rf"\bnetId={network}\b", line)]
        return sorted({m[2] for m in found if m and m[1] >= self.since})

    def counts(self):
        """How many packets went to this machine or into the VPN, and how many wanted to go elsewhere. None where the emulator does not tell."""
        there, astray = 0, 0
        lines = [line.split() for tables in ("iptables", "ip6tables") for line in sh(f"{tables} -w -nvxL mine_out").splitlines()]
        rules = [line for line in lines if len(line) > 2 and line[2] in ("RETURN", "DROP")]
        if [line[2] for line in rules].count("DROP") != 2:
            return None
        for line in rules:
            if line[2] == "DROP":
                astray += int(line[0])
            else:
                there += int(line[0])
        return there, astray

    def open_ones(self):
        """Whom it wants to talk to just now, as the kernel writes it."""
        lines = [line.split() for file in ("tcp", "tcp6") for line in sh(f"cat /proc/net/{file}").splitlines()[1:]]
        return sorted({line[2] for line in lines if len(line) > 7 and line[7] == self.uid and not line[2].startswith("00000000")})[:12]

    def end(self):
        for tables in ("iptables", "ip6tables"):
            sh(f"{tables} -w -D OUTPUT ! -o lo -m owner --uid-owner {self.uid} -j mine_out; {tables} -w -F mine_out; {tables} -w -X mine_out")

@step("privacy", 1200, "privacy privacy-service privacy-off privacy-others privacy-end privacy-shut privacy-shut-map privacy-shut-search privacy-tor privacy-tor-stop privacy-no-tor privacy-tor-page privacy-no-vpn", extra=True)
def _():
    """Who is asked for what, on a page of its own with a switch for each, and how the app goes online. Through Tor (tor.py stands for it) all of it goes there and nothing past it. Where that or a
    VPN is missing, or nothing is to go out, nothing does, and the app says why."""
    # What is kept of the map goes first, by the page's own button: a second try of this step would else have on the phone what is to be asked for here
    kept = "Delete kept pieces of the map and photos"
    opened = open_privacy() and to_row(kept, 40)
    deleted = opened and tap_for(kept, "Delete", text_only=True) and tap_for("Delete", "Deleted", 60, text_only=True)
    check("what is kept of the map and of photos can be deleted there", deleted)
    over(51.5081, -0.1281, 16)
    opened = open_privacy()
    time.sleep(3)
    shot("privacy")
    found = dump("privacy")
    check("a row of the settings opens the page, and the app goes online directly", opened and chip_on(found, "Directly"),
          [n.get("text") for n in shown(found, "Directly|Through Tor|VPN only|Never")])
    ways_out = [bounds(n) for n in shown(found, "Directly|Through Tor|VPN only|Never", text_only=True)]
    check("the four ways to go online stand in one line", len(ways_out) == 4 and max(b[1] for b in ways_out) - min(b[1] for b in ways_out) < 20, ways_out)
    found = to_row("OpenFreeMap · .*") or []
    told = [n.get("text") for n in shown(found, "OpenFreeMap · .*")]
    check("it tells how often the map's server was asked", told and re.fullmatch(r"OpenFreeMap · Asked (once|\d+ times), (last )?at \d.*", told[0]), told)
    more = to_row("More about Photon, by komoot")
    whole = more and tap_for("More about Photon, by komoot", "What it keeps, by its own words", text_only=True)
    time.sleep(1)
    shot("privacy-service")
    found = dump("privacy-service")
    # More than a screen of it, with letters as large as these
    told, wanted = set(), ("Who that is", "What it keeps, by its own words", "Its privacy policy", "When it is off", "The last questions", "Less about Photon, by komoot")
    for _ in range(5):
        told |= {p for p in wanted if shown(found, p, text_only=True)}
        if len(told) == len(wanted):
            break
        finger.move((540, 1700, 540, 1000), ms=500, hold=200)
        time.sleep(1)
        found = nodes()
    check("a tap tells who a service is, what it keeps and how it is without it", whole and told >= set(wanted) - {"The last questions"}, sorted(told))

    # One service less
    def turn_photon(on):
        """Its switch, from the head of the page on. Whether it was the other way round before, and is so now."""
        page = open_privacy() and to_row("More about Photon, by komoot")
        was = switch(page or [], "Photon, by komoot")
        there = shown(page or [], "Photon, by komoot")
        if there and was is not None and was != on:
            sh("input tap {} {}".format(*middle(there[0])))
        return was == (not on) and until(lambda: switch(nodes(), "Photon, by komoot") == on, 10)
    off = turn_photon(False)
    begun = len(photon.asked)
    typed("rifugio auronzo")
    time.sleep(7)
    shot("privacy-off")
    dump("privacy-off")
    check("a service that is switched off there is not asked any more", off and len(photon.asked) == begun, (off, photon.asked[begun:]))
    # The questions of today are there to be read, also those to a server that is none of the services
    on = turn_photon(True)
    begun = len(photon.asked)
    typed("trattoria mario firenze")
    asked = until(lambda: len(photon.asked) > begun, 30)
    time.sleep(2)
    opened = open_privacy()
    found = to_row(r"10\.0\.2\.2:\d+", 30) or []
    time.sleep(1)
    shot("privacy-others")
    dump("privacy-others")
    seen = " ".join(n.get("text") for n in shown(found, r"(?s).*/api/\?.*"))
    check("what was asked last can be read there", on and asked and "trattoria mario firenze" in seen, (bool(on), bool(asked), seen[:200]))
    found = to_row("Clear the counts and questions above", 30) or []
    shot("privacy-end")
    dump("privacy-end")
    check("at its end it has what stays on the phone, to be deleted", all(shown(found, p, text_only=True) for p in (
        "Recent searches and places", "Delete kept pieces of the map and photos")))

    # Never
    page = open_privacy() and tap_for("Never", "Nothing goes out.*", text_only=True)
    shot("privacy-shut")
    dump("privacy-shut")
    out = WaysOut()
    file = f"/data/data/{PKG}/shared_prefs/mapsand_privacy.xml"
    tor = SocksServer()
    try:
        say("rules:", out.said.strip() or "in place")
        # Also the start, where OsmAnd has questions of its own. What was open to the servers says goodbye before that
        stop()
        time.sleep(2)
        out.start()
        fresh()
        begun = len(photon.asked)
        # Nobody has looked there before
        follow("geo:48.8584,2.2945?z=14")
        wait_for(SHEET, 30, text_only=True)
        back()
        map_says = wait_for("Not online: switched off under Privacy. This part of the map is not on the phone.", 40)
        shot("privacy-shut-map")
        typed("rifugio auronzo")
        said = wait_for("Not online: switched off under Privacy", 30)
        time.sleep(3)
        shot("privacy-shut-search")
        dump("privacy-shut-search")
        counts = out.counts()
        looked_up = out.lookups()
        check("with the app offline nothing leaves the phone, not at its start either", page and counts == (0, 0) and not looked_up and len(photon.asked) == begun,
              (counts, looked_up, out.open_ones()))
        check("and the map and the search say why", map_says and said, (map_says, said))

        # Through Tor
        stop()
        preset("mapsand_privacy", {"door": "tor", "tor": tor.spot})
        out.start()
        since = time.time()
        fresh()
        over(48.8584, 2.2945, 14)
        drawn = wait_map()
        shot("privacy-tor")
        by_tor = tor.servers(since)
        check("through Tor the map is drawn", drawn and ("tiles.openfreemap.org", True) in by_tor, by_tor)
        begun = len(photon.asked)
        typed("getreidegasse 9 salzburg")
        found_far = until(lambda: len(photon.asked) > begun, 30)
        follow("geo:51.5074,-0.1223?q=51.5074,-0.1223(Embankment)")
        wait_for(SHEET, 60, text_only=True)
        until(lambda: any(host == "api.tfl.gov.uk" for host, _ in tor.servers(since)), 40)
        time.sleep(3)
        shot("privacy-tor-stop")
        dump("privacy-tor-stop")
        by_tor, counts, looked_up = tor.servers(since), out.counts(), out.lookups()
        check("so are the search and the departures of a station", found_far and ("api.tfl.gov.uk", True) in by_tor and ("10.0.2.2", True) in by_tor, by_tor)
        check("Tor is told the names of the servers, and nothing goes past it", all(named for _, named in by_tor) and counts and counts[0] > 0 and counts[1] == 0 and not looked_up,
              (counts, looked_up, out.open_ones(), by_tor))

        # Nobody there
        at_map()
        tor.close()
        out.start()
        said = told_on_map("geo:41.8902,12.4922?z=14", "Not online: Tor is not running", "Get Orbot")
        shot("privacy-no-tor")
        dump("privacy-no-tor")
        time.sleep(5)
        counts = out.counts()
        check("without Tor the map says so, with a button, and nothing goes out", said and counts and counts[1] == 0, (bool(said), counts))
        page = open_privacy()
        said = wait_for("Tor is not running", 20)
        shot("privacy-tor-page")
        dump("privacy-tor-page")
        tor.open()
        again_there = wait_for("Tor is running", 30)
        at_map()
        check("once Tor is there again the map goes on by itself", page and said and again_there and wait_map(seconds=90), (said, again_there))

        # A VPN that is not on
        page = open_privacy() and tap_for("VPN only", "No VPN is on", text_only=True)
        at_map()
        out.start()
        since = time.time()
        said = told_on_map("geo:52.5163,13.3777?z=14", "Not online: no VPN is on", "VPN settings")
        shot("privacy-no-vpn")
        dump("privacy-no-vpn")
        time.sleep(5)
        counts = out.counts()
        check("without a VPN nothing goes out where one is wanted", page and said and counts and counts[1] == 0 and not tor.servers(since), (bool(said), counts, tor.servers(since)))
    finally:
        stop()
        sh(f"rm -f {file}")
        out.end()
        tor.close()
        fresh()

@step("vpn", 1100, "vpn-map vpn-search vpn-page vpn-gone vpn-part vpn-part-page vpn-never", extra=True)
def _():
    """The app that goes online with a VPN only. All that it asks goes by that one, the names of the servers too. Nothing goes out once it is gone, or where it carries only what is meant for a
    network at home; and what was made while the app went by it goes no way of its own afterwards. The VPN is one of the checks' own (vpn.py)."""
    vpn = TestVpn()
    check("there is one for the test", vpn.is_there)
    if not vpn.is_there:
        return
    out = WaysOut(by_vpn=True)
    outside = re.search(r"Active default network: (\d+)", sh("dumpsys connectivity"))
    outside = outside and outside[1]
    file = f"/data/data/{PKG}/shared_prefs/mapsand_privacy.xml"
    def gone_out():
        """Packets by the VPN and past it, and names that the network outside was asked for."""
        return out.counts(), out.lookups(outside)
    try:
        say("rules:", out.said.strip() or "in place", "the network outside:", outside)
        stop()
        time.sleep(2)
        # What the engine has kept of the map it does not ask for: these places were looked at by the steps before, or by the first try
        sh(f"rm -f /data/data/{PKG}/files/mbgl-offline.db*")
        preset("mapsand_privacy", {"door": "vpn"})
        on = vpn.start()
        out.start()
        fresh()
        # Venice, where nobody has looked before
        over(45.4379, 12.3352, 15)
        drawn = wait_map(seconds=120)
        shot("vpn-map")
        begun = len(photon.asked)
        typed("getreidegasse 9 salzburg")
        found_far = until(lambda: len(photon.asked) > begun, 40)
        time.sleep(2)
        shot("vpn-search")
        servers, names, (counts, looked_up) = vpn.servers(), vpn.names(), gone_out()
        check("with a VPN the map is drawn, and the search asks", on and drawn and found_far and "tiles.openfreemap.org" in names and any(s.startswith("10.0.2.2:") for s in servers),
              (on, bool(drawn), bool(found_far), names[:12], servers[:12]))
        check("and nothing goes past it, the look-up of names neither", counts and counts[0] > 0 and counts[1] == 0 and not looked_up, (counts, looked_up, out.open_ones()))
        page = open_privacy()
        said = wait_for("A VPN is on", 20, text_only=True)
        shot("vpn-page")
        dump("vpn-page")
        check("the page says that it is on", page and said)

        # It ends
        at_map()
        ended = vpn.stop()
        time.sleep(2)
        out.start()
        said = told_on_map("geo:41.8902,12.4922?z=14", "Not online: no VPN is on", "VPN settings")
        shot("vpn-gone")
        dump("vpn-gone")
        time.sleep(5)
        counts, looked_up = gone_out()
        check("once it is gone nothing goes out, and the map says so", ended and said and counts == (0, 0) and not looked_up, (ended, bool(said), counts, looked_up, out.open_ones()))
        on = vpn.start()
        at_map()
        check("once it is there again the map goes on by itself", on and wait_map(seconds=90))

        # One that carries only what is meant for a network at home. Android sends the rest past it, also what an app asks that is bound to it
        vpn.stop()
        on = vpn.start(routes="10.9.0.0/16")
        time.sleep(2)
        out.start()
        said = told_on_map("geo:52.5163,13.3777?z=14", "Not online: the VPN carries only a part", "VPN settings")
        shot("vpn-part")
        dump("vpn-part")
        page = open_privacy() and wait_for("The VPN that is on carries only a part.*", 20)
        shot("vpn-part-page")
        dump("vpn-part-page")
        counts, looked_up = gone_out()
        check("with one that carries only a part nothing goes past it, and the app says why", on and said and page and counts and counts[1] == 0 and not looked_up,
              (on, bool(said), bool(page), counts, looked_up))

        # As the app is bound to a VPN Android puts its own way online in place of the app's. The client that follows Google's short links is made then, and lives as long as the app does
        vpn.stop()
        on = vpn.start()
        at_map()
        follow("https://goo.gl/maps/gupDXFcqNxS2")
        opened = wait_for(".*Dickens.*", 60)
        page = open_privacy() and tap_for("Never", "Nothing goes out.*", text_only=True)
        time.sleep(6)
        out.start()
        follow("https://goo.gl/maps/gupDXFcqNxS2")
        time.sleep(20)
        shot("vpn-never")
        counts, looked_up = gone_out()
        check("what was made meanwhile does not go out either once the app is to stay offline", on and opened and page and counts == (0, 0) and not looked_up,
              (on, bool(opened), bool(page), counts, looked_up, out.open_ones()))
    finally:
        stop()
        sh(f"rm -f {file}")
        out.end()
        vpn.leave()
        fresh()

def start_tor():
    """The real Tor, on this machine: put here for the step that wants it. Whether it has found its way."""
    def do(words):
        return subprocess.run(["sudo"] + words.split(), capture_output=True, text=True, timeout=400)
    do("apt-get update -q")
    put = do("apt-get install -y -q tor")
    if put.returncode:
        say("no Tor:", put.stderr[-300:])
        return False
    do("systemctl start tor@default")
    return bool(until(lambda: "Bootstrapped 100%" in do("journalctl -u tor@default --no-pager").stdout, 240, 4))

@step("through tor", 1200, "real-tor-map real-tor-photos real-tor-search real-tor-way real-tor-journeys real-tor-stop real-tor-page", extra=True)
def _():
    """The app with the real Tor between it and the services: the map, photos, an address far away and a way beyond the phone's maps are there as without it, and nothing goes past Tor. TfL answers
    nobody who comes from there: the journeys and the departures of London are Transitous's then."""
    there = start_tor()
    check("Tor has found its way", there)
    if not there:
        return
    out = WaysOut()
    files = []
    try:
        stop()
        files.append(preset("mapsand_privacy", {"door": "tor", "tor": "10.0.2.2:9050"}))
        # Photon as it really is
        preset("mapsand_search", {})
        out.start()
        fresh()
        since = now()
        # Naples, where nobody has looked before
        over(40.8359, 14.2488, 15)
        drawn = wait_map(seconds=120)
        shot("real-tor-map")
        check("the map of a town far away is drawn", drawn)
        follow("geo:51.5194,-0.1270?q=51.5194,-0.1270(British Museum)")
        wait_for("British Museum", 60)
        whole_sheet()
        photos = until(lambda: logged(r"Place: Wikipedia has [1-9]\d* letters and [1-9]\d* photos", since), 90)
        time.sleep(4)
        shot("real-tor-photos")
        check("a place has its photos and its words", photos)
        since = now()
        typed("getreidegasse 9 salzburg")
        found_far = until(lambda: logged(r"Search page: places far away, [1-9]\d* found in", since), 60)
        time.sleep(2)
        shot("real-tor-search")
        found = dump("real-tor-search")
        check("the search finds an address far away", found_far and shown(found, "Getreidegasse 9.*", text_only=True), [n.get("text") for n in shown(found, "(?i)getreide.*")])

        # Further than the phone's map
        since = now()
        follow("geo:51.2798,1.0828?q=51.2798,1.0828(Canterbury Cathedral)")
        wait_for("Canterbury Cathedral", 60)
        tap_for(SHEET, "Driving.*", 30, text_only=True)
        came = tap_for("Driving.*", ROUTE, 120, tries=2)
        shot("real-tor-way")
        dump("real-tor-way")
        check("a way that the phone cannot find comes from online", came and logged(r"Way online: \d+ in \d+ ms", since), came)

        since = now()
        at_map()
        follow("geo:51.5308,-0.1238?q=51.5308,-0.1238(Kings Cross)")
        wait_for(r".*King.s Cross.*", 60)
        tap_for(SHEET, "Public transport.*", 30, text_only=True)
        came = tap_for("Public transport.*", JOURNEY, 150, tries=2)
        time.sleep(3)
        shot("real-tor-journeys")
        found = dump("real-tor-journeys")
        turned = logged("Public transport: TfL turns this way online away.*", since)
        by_tfl = shown(found, "Powered by TfL Open Data", text_only=True)
        # Should Tor come out where TfL does answer, the journeys are its own
        check("journeys in London are there, from Transitous where TfL turns Tor away", came and rows(found, JOURNEY) >= 2 and (turned or by_tfl), (came, bool(turned), bool(by_tfl), rows(found, JOURNEY)))
        at_map()
        follow("geo:51.5074,-0.1223?q=51.5074,-0.1223(Embankment)")
        wait_for(SHEET, 60, text_only=True)
        due = wait_for(r"\d+ min|Due", 90, text_only=True)
        shot("real-tor-stop")
        dump("real-tor-stop")
        check("so are the departures of a station", due)
        counts, looked_up = out.counts(), out.lookups()
        check("and nothing of all that has gone past it", counts and counts[0] > 0 and counts[1] == 0 and not looked_up, (counts, looked_up, out.open_ones()))
        def turned_away():
            page = open_privacy() and to_row("Transport for London · .*")
            return page and wait_for("It turns this connection away, so Transitous is asked about London, if that is on.", 10)
        said = turned_away()
        if turned and not said:
            # The app was started anew on the way there, and has forgotten who was asked
            at_map()
            follow("geo:51.5074,-0.1223?q=51.5074,-0.1223(Embankment)")
            wait_for(r"\d+ min|Due", 90, text_only=True)
            said = turned_away()
        shot("real-tor-page")
        dump("real-tor-page")
        check("the page on privacy says who turns the app away", said or not turned, bool(said))
    finally:
        stop()
        for file in files:
            sh(f"rm -f {file}")
        preset("mapsand_search", {"photon": photon.address})
        out.end()
        subprocess.run(["sudo", "systemctl", "stop", "tor@default"], capture_output=True)
        fresh()

@step("names", 150, "town-name glide-stopped", extra=True)
def _():
    """The name of a town answers a tap, and a finger that stops a gliding map is no tap."""
    at_map()
    wait_map()
    # Croydon's name stands on the town's place (OpenStreetMap node 51.3728, -0.1009): the middle of this map
    over(51.3728, -0.1009, 11)
    opened = False
    for dy in (0, -30, 30, -60):
        finger.move((540, 1180 + dy, 540, 1180 + dy), ms=40)
        if wait_for("Croydon.*", 8):
            opened = bool(wait_for(SHEET, 10, text_only=True))
            break
    shot("town-name")
    dump("town-name")
    check("a tap on a town's name opens the town", opened)

    # A sheet is open. The map is thrown, and a finger comes down and lifts while it glides: before, that was a
    # tap on the map, which closed the open place. Where the emulator was too slow for a throw, the map lies still by
    # then, and the finger is a tap: that closes the place, and it is opened anew
    def was_late(since):
        """The map had come to rest before the finger came: Android tells a tap a third of a second after it, to wait for a second one."""
        text = sh(f"logcat -d -v epoch -T '{since}' 'net.osmand:V' '*:S'")
        rest, taps = ([float(m[1]) for m in re.finditer(r"^\s*(\d+\.\d+) .*" + said, text, re.M)] for said in ("Map engine: moved by hand", "On click event"))
        return bool(rest) and any(tap - rest[0] > 0.4 for tap in taps)
    glided = False
    kept = False
    for _ in range(4):
        opened = bool(shown(nodes(), SHEET, text_only=True))
        if not opened:
            finger.move((400, 900, 400, 900), ms=100, hold=2000)
            opened = bool(wait_for(SHEET, 30, text_only=True))
        since = now()
        # As far as a thumb throws: such a glide lasts for a second and a half, and the next finger takes one to come
        finger.move((540, 1000, 540, 440), ms=60)
        finger.move((540, 700, 540, 700), ms=30)
        time.sleep(2)
        glided = [g for g in engine_said(r"glides on from (\d+) px a second, for (\d+) px", since) if int(g[2]) >= 200 and not was_late(since)]
        kept = bool(shown(nodes(), SHEET, text_only=True))
        if glided:
            break
    shot("glide-stopped")
    check("a finger that stops the gliding map does not close the open place", bool(opened and glided and kept),
          f"{glided and glided[-1][0]}; the sheet {'stays' if kept else 'is gone'}")
    back(3)
    at_map()

@step("country", 120, "country-name", extra=True)
def _():
    """The name of a country answers a tap, as a town's does."""
    at_map()
    wait_map()
    # Ireland's name stands on the country's place (OpenStreetMap node 53.1754, -8.1459), far from any city's
    over(53.1754, -8.1459, 6)
    time.sleep(4)
    opened = False
    for dx, dy in ((0, 0), (0, -30), (0, 30), (-40, 0), (40, 0), (0, -60)):
        finger.move((540 + dx, 1180 + dy, 540 + dx, 1180 + dy), ms=40)
        if wait_for("Ireland.*", 8):
            opened = bool(wait_for(SHEET, 10, text_only=True))
            break
    shot("country-name")
    seen = [n.get("text") for n in dump("country-name") if n.get("text")][:8]
    check("a tap on a country's name opens the country", opened, None if opened else seen)
    back(3)
    at_map()

# Squares that everybody knows, in cities that write other letters than the Latin ones: from Bangkok and Delhi on, letters
# that change with their neighbours, which the engine writes itself with the phone's own fonts
OTHER_LETTERS = (("athens", 37.9761, 23.7257), ("moscow", 55.7558, 37.6178), ("cairo", 30.0444, 31.2357), ("tel-aviv", 32.0780, 34.7741),
                 ("tbilisi", 41.6934, 44.8015), ("bangkok", 13.7567, 100.5018), ("delhi", 28.6315, 77.2167), ("tokyo", 35.6595, 139.7005))

@step("letters", 560, "letters-near letters-town letters-far letters-dark letters-athens letters-moscow letters-cairo letters-tel-aviv "
      "letters-tbilisi letters-bangkok letters-delhi letters-tokyo", extra=True)
def _():
    """The names on the map are written in the phone's own font, as all else in the app is: its letters are made at the
    app's first start. The names of other scripts are there as well."""
    fresh()
    said = until(lambda: engine_said(r"style loaded, \w+, .*, after (\d+) ms, in the phone's own letters", started), 40)
    # From the log's first line on: they are made once, at the first start of all
    made = engine_said(r"(\d+) letters made from the phone's own font, the first of them in (\d+) ms, all in (\d+) ms", "01-01 00:00:00.000")
    check("the letters of the map are made from the phone's own font", made and int(made[0][1]) > 1500, made and made[0][0])
    check("and the map is written in them from its first picture on", said, said and said[0][0])
    since = now()
    for name, zoom in (("near", 16), ("town", 13), ("far", 9)):
        over(51.5117, -0.1300, zoom)
        shot(f"letters-{name}")
    sh("cmd uimode night yes")
    until(lambda: engine_said("style loaded, dark", since), 30)
    wait_map(dark=True)
    shot("letters-dark")
    sh("cmd uimode night no")
    until(lambda: engine_said("style loaded, light", since), 30)
    wait_map()
    for name, latitude, longitude in OTHER_LETTERS:
        over(latitude, longitude, 17)
        time.sleep(2)
        shot(f"letters-{name}")
    failed = [line.strip() for line in sh(f"logcat -d -v brief -T '{since}' 'Mbgl:W' '*:S'").splitlines() if re.search("glyph|font|letter", line, re.I)]
    check("the engine misses no file of letters", not failed, failed[:3])
    at_map()

@step("trip look", 330, "trip-look trip-look-later", extra=True)
def _():
    """A finger looks around on a trip: the map keeps its lean under it. A drag used to set the map level, and
    it leant back again when the map went back to the location."""
    at_map()
    wait_map()
    opened = tap_for("Map layers", ENGINE)
    armed = opened and tap_for("Trial drive at the next Start", "Trial drive at the next Start: on")
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    open_gallery()
    locate(True)
    tap_for(SHEET, "Driving.*", text_only=True)
    found_route = wait_for(ROUTE, 90)
    since = now()
    going = tap_for("Start|Go", "Stop navigation", 30)
    begun = until(lambda: engine_said(r"trial drive begins, (\d+) fixes", since), 30)
    leant = until(lambda: engine_said(r"the lean has come to (4\d|5\d) degrees", since), 60)
    check("a trial drive is under way with the map leant back", bool(armed and found_route and going and begun and leant),
          leant and leant[-1][0])
    dragged = now()
    # The finger rests before it lifts: a swipe that the emulator tells at the most speed there is threw the
    # map six kilometres off (run 52104462130)
    finger.move((540, 1300, 700, 1000), ms=500, hold=150)
    time.sleep(5)
    shot("trip-look")
    # The emulator takes up to half a minute over a frame of the leaning map (see the step "trip"): the first
    # picture showed the frame from before (run 52078887763), so there is a second, for the eye
    time.sleep(25)
    shot("trip-look-later")
    moved = engine_said(r"moved by hand", dragged)
    level = engine_said(r"(level again|leans as it did before the trip|the lean has come to \d degrees)", dragged)
    still = bool(find("Stop navigation"))
    check("the map keeps its lean while a finger looks around on a trip", bool(leant and moved and still and not level),
          f"{'moved by hand' if moved else 'not moved'}; {level[-1][0] if level else 'no word of a level map'}")
    if find("Stop navigation"):
        tap_for("Stop navigation", SEARCH_BAR, 30)
    else:
        back()
    at_map()

@step("rest", 200, "rest", extra=True)
def _():
    """What keeps the app drawing when nothing happens: the location, the compass, or itself."""
    fresh()
    say("map drawn", wait_map())
    say("at rest", frames(20))
    sh("cmd location set-location-enabled false")
    time.sleep(6)
    say("no location", frames(20))
    sh("dumpsys sensorservice restrict nobody")
    time.sleep(6)
    say("no location, no compass", frames(20))
    sh("cmd location set-location-enabled true")
    time.sleep(6)
    say("no compass", frames(20))
    sh("dumpsys sensorservice enable")
    time.sleep(6)
    say("all back", frames(20))
    say(sh("top -b -n 1 -m 14"))
    finger.move((540, 1400, 540, 1000), ms=400, hold=150)
    time.sleep(20)
    say("moved off the location", frames(20))
    sh("cmd location set-location-enabled false")
    time.sleep(6)
    say("moved off, no location", frames(20))
    shot("rest")
    sh("cmd location set-location-enabled true")
    check("at rest", True)

@step("junction", 200, "junction peak", extra=True)
def _():
    """Motorway junctions carry their numbers on the new engine's map, as on the signs along the road and in Google
    Maps: where the M25 meets the M4, west of London. And the summits of mountains carry a sign and their name,
    and open at a tap like any place: Scafell Pike, the highest of England, and those around it. The last
    step, the map stays there."""
    at_map()
    wait_map()
    check("the new engine draws the map", on_engine())
    follow("geo:51.4925,-0.4920?z=13")
    drawn = until(lambda: engine_said("draws the numbers of motorway junctions", started), 60)
    time.sleep(5)
    shot("junction")
    check("motorway junctions carry their numbers", drawn)
    # A link's pin stands in this part of the screen while its sheet is open. The junction's goes with its
    # sheet, so the next pin that shows is the mountain's: the engine draws it with its first picture of the
    # map there, which may come some seconds after the sheet in an emulator
    pin_at = (340, 560, 740, 1250)
    def pinned():
        return screen().middle_of(PIN_RED, pin_at)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    until(lambda: not pinned(), 15)
    follow("geo:54.4542,-3.2116?z=14")
    wait_for(SHEET, 60, text_only=True)
    until(pinned, 60)
    wait_map(seconds=40, located=True)
    # The link's pin stands on the summit, over the summit's own sign: its sheet is closed first. A summit's
    # sign is a disc in the green of the outdoors. (The map asks for its picture once, with the first summit
    # it shows, which may have been a hill of London: that it was drawn is told since the app's start.)
    back()
    until(lambda: shown(nodes(), SEARCH_BAR), 15)
    until(lambda: not pinned(), 15)
    sign = until(lambda: screen().dot_of((SIGNS[2],), (40, 620, 900, 1700), radius=24), 60)
    time.sleep(3)
    shot("peak")
    since = now()
    if sign:
        sh(f"input tap {sign[0]} {sign[1]}")
    opened = sign and wait_for(SHEET, 30, text_only=True)
    said = until(lambda: engine_said(r"tap on a place of the map, known (to OsmAnd|from the map alone)", since), 15)
    found = dump("peak")
    check("mountain summits carry their sign", sign and engine_said("draws the summits of mountains", started),
          sign)
    check("a tap on a summit opens it", opened and said and not shown(found, "No address determined"),
          said and said[-1][0])
