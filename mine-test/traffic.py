"""A server of traffic tiles in the place of TomTom's, for the step "traffic": there is no key for the real one here.
The app reads its address from a setting that nothing but the test writes (Traffic.ADDRESS). Every tile has the same
roads, each across the whole of it, in the layout of TomTom's tiles: a one-way road for each speed, a closed one, and
one that goes both ways, on the left as in London, free one way and jammed the other."""
import re, struct, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

PATH = "/traffic/map/4/tile/flow/relative/"
EXTENT = 4096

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

def roads(jam):
    """The roads of every tile. With a jam the cars stand on all of them."""
    def across(y, back=False):
        ends = [(-64, y), (EXTENT // 2, y), (EXTENT + 64, y)]
        return ends[::-1] if back else ends
    def road(level, coverage="full", **more):
        return {"road_type": "Major road", "traffic_level": 0.05 if jam else level,
                "traffic_road_coverage": coverage, "left_hand_traffic": True, **more}
    made = [(across(400 + 600 * i), road(level)) for i, level in enumerate((1.0, 0.5, 0.25, 0.05))]
    made.append((across(2800), {**road(0.0), "road_closure": True}))
    # To the east as fast as can be, to the west at a crawl: on the left, the east's lane is the northern one
    made.append((across(3400), road(1.0, "one_side")))
    made.append((across(3400, back=True), road(0.25, "one_side")))
    return made

class TrafficServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2."""

    def __init__(self, key):
        self.key = key
        self.jam = False
        # When, the zoom of the tile, the key that came along, and what else did
        self.asked = []
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                parts = urlsplit(self.path)
                at = re.fullmatch(re.escape(PATH) + r"(\d+)/(\d+)/(\d+)\.pbf", parts.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                if not at:
                    return self.answer(404, b"{}", "application/json")
                outer.asked.append((time.time(), int(at[1]), given.pop("key", None), given))
                if outer.asked[-1][2] != outer.key:
                    return self.answer(403, b'{"error": "Forbidden"}', "application/json")
                self.answer(200, tile(roads(outer.jam)), "image/pbf")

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

    @property
    def address(self):
        return f"http://10.0.2.2:{self.server.server_port}{PATH}" + "{z}/{x}/{y}.pbf"

    def close(self):
        self.server.shutdown()
        self.server.server_close()
