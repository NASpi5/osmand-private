"""A server in the place of TomTom's, for the steps "traffic", "driving times", "later drive" and "faster way": there is no key for the
real one here. The app reads where it is from a setting that nothing but the test writes (TomTom.SERVER_KEY). It has both
of TomTom's sets of services, the newer one ("orbis") and the older ("classic"), and each can say that the key is none for
it. Every tile of the map has the same roads, each across the whole of it, in the layout of TomTom's tiles: a one-way road
for each speed, a closed one, and one that goes both ways, on the left as in London, free one way and jammed the other. A
way that is asked about comes back with the times and the jams that the test wants on it, and next to it a better one if the
test has one."""
import json, math, re, struct, threading, time
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

TILES = {"orbis": r"/maps/orbis/traffic/flow/vector/tile/(\d+)/(\d+)/(\d+)", "classic": r"/traffic/map/4/tile/flow/relative/(\d+)/(\d+)/(\d+)\.pbf"}
ROUTES = {"orbis": r"/maps/orbis/routing/calculateRoute/([^/]+)/json", "classic": r"/routing/1/calculateRoute/([^/]+)/json"}
EXTENT = 4096
# In metres a second: how fast one gets on where nobody is in the way
SPEED = 8.0

def varint(value):
    out = bytearray()
    while value > 0x7F:
        out.append(value & 0x7F | 0x80)
        value >>= 7
    out.append(value)
    return bytes(out)

def field(number, kind, data):
    """A field of a protocol buffer: kind 0 is a number, 2 are bytes with their length in front."""
    return varint(number << 3 | kind) + (varint(data) if kind == 0 else varint(len(data)) + data)

def value(v):
    """A value of a vector tile, as TomTom writes them: texts, doubles and booleans."""
    if isinstance(v, bool):
        return field(7, 0, int(v))
    if isinstance(v, str):
        return field(1, 2, v.encode())
    return varint(3 << 3 | 1) + struct.pack("<d", v)

def zigzag(n):
    return n * 2 if n >= 0 else -n * 2 - 1

def tile(roads):
    """A vector tile with one layer, "Traffic flow". A road is its points and its properties."""
    keys, values, features = [], [], []
    for points, properties in roads:
        tags = []
        for name, v in properties.items():
            if name not in keys:
                keys.append(name)
            if value(v) not in values:
                values.append(value(v))
            tags += [keys.index(name), values.index(value(v))]
        (x, y), rest = points[0], points[1:]
        shape = [9, zigzag(x), zigzag(y), len(rest) << 3 | 2]
        for nx, ny in rest:
            shape += [zigzag(nx - x), zigzag(ny - y)]
            x, y = nx, ny
        features.append(field(2, 2, b"".join(varint(t) for t in tags)) + field(3, 0, 2)
                        + field(4, 2, b"".join(varint(s) for s in shape)))
    layer = (field(15, 0, 2) + field(1, 2, b"Traffic flow") + b"".join(field(2, 2, f) for f in features)
             + b"".join(field(3, 2, k.encode()) for k in keys) + b"".join(field(4, 2, v) for v in values)
             + field(5, 0, EXTENT))
    return field(3, 2, layer)

def roads(jam, family):
    """The roads of every tile, in the words of that set of services. With a jam the cars stand on all of them."""
    def across(y, back=False):
        ends = [(-64, y), (EXTENT // 2, y), (EXTENT + 64, y)]
        return ends[::-1] if back else ends
    def road(level, is_one_side=False, **more):
        level = 0.05 if jam else level
        if family == "orbis":
            side = {"part_of_two_way_road": True} if is_one_side else {}
            return {"road_category": "primary", "relative_speed": level, "left_hand_traffic": True, **side, **more}
        return {"road_type": "Major road", "traffic_level": level, "traffic_road_coverage": "one_side" if is_one_side else "full",
                "left_hand_traffic": True, **more}
    made = [(across(400 + 600 * i), road(level)) for i, level in enumerate((1.0, 0.5, 0.25, 0.05))]
    made.append((across(2800), {**road(0.0), "road_closure": True}))
    # To the east as fast as can be, to the west at a crawl: on the left, the east's lane is the northern one
    made.append((across(3400), road(1.0, True)))
    made.append((across(3400, back=True), road(0.25, True)))
    return made

def metres(a, b):
    """Between two places, each a latitude and a longitude."""
    north = (b[0] - a[0]) * 111195
    east = (b[1] - a[1]) * 111195 * math.cos(math.radians(a[0]))
    return math.hypot(north, east)

def lengths(points):
    along = [0.0]
    for a, b in zip(points, points[1:]):
        along.append(along[-1] + metres(a, b))
    return along

def seconds(points, late):
    return round(lengths(points)[-1] / SPEED + late)

def told(points, late, closed=False, is_now=True):
    """A way as TomTom tells it, so many seconds later than on empty roads: the cars are held up in its middle, first a
    little, then more, then for good. For another hour than now it says only how long the way takes: where the cars stand
    then nobody knows, and what is usual at such an hour is no delay to it."""
    along = lengths(points)
    whole = along[-1]
    def index(share):
        return next(i for i, at in enumerate(along) if at >= whole * share)
    begins, ends = 0.35 * whole, 0.65 * whole
    def at(metres_):
        return metres_ / SPEED + late * min(1.0, max(0.0, (metres_ - begins) / (ends - begins)))
    sections = []
    for i, share in enumerate((0.35, 0.45, 0.55)):
        a, b = index(share), index(share + 0.1)
        if late > 0 and b > a and is_now:
            sections.append({"startPointIndex": a, "endPointIndex": b, "sectionType": "TRAFFIC", "simpleCategory": "JAM",
                             "delayInSeconds": late // 3, "magnitudeOfDelay": i + 1, "effectiveSpeedInKmh": 9})
    if closed:
        sections.append({"startPointIndex": index(0.8), "endPointIndex": index(0.85), "sectionType": "TRAFFIC", "simpleCategory": "ROAD_CLOSURE",
                         "delayInSeconds": 0, "magnitudeOfDelay": 4})
    summary = {"lengthInMeters": round(whole), "travelTimeInSeconds": round(at(whole)), "trafficDelayInSeconds": late if is_now else 0,
               "trafficLengthInMeters": round(ends - begins) if late and is_now else 0}
    return {"summary": summary, "sections": sections,
            "legs": [{"summary": summary, "points": [{"latitude": a, "longitude": b} for a, b in points]}],
            "progress": [{"pointIndex": i, "travelTimeInSeconds": round(at(d)), "distanceInMeters": round(d)} for i, d in enumerate(along)]}

def is_like(one, other, most=60):
    """Whether two ways go by the same places in their middle: each is told with points of its own."""
    along = lengths(one)
    middle = one[next(i for i, at in enumerate(along) if at >= along[-1] / 2)]
    return min(metres(middle, p) for p in dense(other)) < most

def together(one, other, most=40):
    """How far, in metres, one way goes along another from where both begin."""
    others, along = dense(other), 0.0
    line = dense(one)
    for a, b in zip(line, line[1:]):
        if min(metres(b, p) for p in others) > most:
            break
        along += metres(a, b)
    return along

def dense(points, apart=30):
    """The same way with a place every so many metres."""
    made = [points[0]]
    for a, b in zip(points, points[1:]):
        n = max(1, int(metres(a, b) // apart))
        made += [(a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n) for i in range(1, n + 1)]
    return made

class Asked:
    """A question for how long a way takes. [points]: the way, or its two ends. [given]: what else came along."""
    def __init__(self, family, key, places, points, given):
        self.at, self.family, self.key, self.places, self.points, self.given = time.time(), family, key, places, points, given
        self.is_way = len(points) > 2
        self.wants_better = "betterRoute" in given.get("alternativeType", [])
        # Not for now: when one leaves, or is to be there
        self.leaves, self.arrives = (datetime.strptime(given[name][0], "%Y-%m-%dT%H:%M:%SZ") if name in given else None for name in ("departAt", "arriveAt"))
        self.then = self.leaves or self.arrives
        # What was said to it
        self.seconds = None

class TrafficServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2."""

    def __init__(self, key):
        self.key = key
        # The sets of services that say that the key is none for them
        self.refusing = set()
        self.jam = False
        # When, the zoom of the tile, the key that came along, and what else did
        self.asked = []
        # The questions for ways, and how much later than on empty roads one is there; not on the better way
        self.ways = []
        self.late = 0
        # The same for another time than now, by the hour of the day as all the world counts it
        self.late_then = lambda hour: 0
        self.closed = False
        self.better = None
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                self.serve(None)

            def do_POST(self):
                self.serve(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))

            def serve(self, body):
                parts = urlsplit(self.path)
                given = parse_qs(parts.query)
                key = given.pop("key", [None])[0]
                for family in TILES:
                    is_good = key == outer.key and family not in outer.refusing
                    at = re.fullmatch(TILES[family], parts.path)
                    if at and body is None:
                        outer.asked.append((time.time(), int(at[1]), key, {name: values[0] for name, values in given.items()}, family))
                        return self.answer(200, tile(roads(outer.jam, family)), "image/pbf") if is_good else self.refuse()
                    way = re.fullmatch(ROUTES[family], parts.path)
                    if way:
                        places = [tuple(map(float, place.split(","))) for place in way[1].replace("%3A", ":").replace("%2C", ",").split(":")]
                        points = [(p["latitude"], p["longitude"]) for p in body["supportingPoints"]] if body else places
                        asked = Asked(family, key, places, points, given)
                        outer.ways.append(asked)
                        return self.answer(200, json.dumps(outer.answer(asked)).encode(), "application/json") if is_good else self.refuse()
                self.answer(596, b"<h1>596 Service Not Found</h1>", "text/xml")

            def refuse(self):
                self.answer(403, b'{"detailedError": {"code": "Forbidden", "message": "You do not have permission"}}', "application/json")

            def answer(self, code, body, kind):
                self.send_response(code)
                self.send_header("Content-Type", kind)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Answer)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def answer(self, asked):
        better = self.better
        is_better = better is not None and asked.is_way and is_like(better, asked.points)
        late = 0 if is_better else self.late if asked.then is None else self.late_then(asked.then.hour)
        asked.seconds = seconds(asked.points, late)
        ways = [told(dense(asked.points), late, self.closed and not is_better, asked.then is None)]
        if asked.wants_better and better is not None and not is_better:
            ways.append(told(dense(better), 0))
        return {"formatVersion": "0.0.12", "routes": ways}

    @property
    def lines(self):
        """The ways that were asked about, each once."""
        made = []
        for asked in list(self.ways):
            if asked.is_way and asked.key == self.key and not any(is_like(asked.points, line) for line in made):
                made.append(asked.points)
        return made

    @property
    def address(self):
        return f"http://10.0.2.2:{self.server.server_port}"

    def close(self):
        self.server.shutdown()
        self.server.server_close()
