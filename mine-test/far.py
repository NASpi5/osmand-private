"""Two services for the test of a trip right across the country, from Trafalgar Square to the Roman fort of Housesteads, in the place of the real ones, so that neither of these is asked. The
ways by road are those that FOSSGIS' server, which runs Valhalla, told on 30 Dec 2026 (ways_far.json, from OpenStreetMap), the journeys those that Transitous had for that day
(journeys_far.json, from the timetables of the operators, without what the app does not read and with fewer points on the lines of trains). The fort has a bus, which does not go at every hour:
here none goes at all, and there are journeys only for those who can be driven there from a station."""
import json
import math
import threading
import time
from datetime import datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

from journeys import PATH, STAMP, decoded, move_all, read, soon

WAY = "/route"
FORT = (55.0130, -2.3310)
# How the app asks for somebody to be driven at an end of a journey
DRIVEN = "WALK,CAR_DROPOFF"
# By bicycle on the same roads
SLOWER = 4.0

def encoded(points, digits):
    """The opposite of decoded()."""
    out, last = [], [0, 0]
    for point in points:
        for axis in (0, 1):
            step = round(point[axis] * 10 ** digits) - last[axis]
            last[axis] += step
            step = ~(step << 1) if step < 0 else step << 1
            while step >= 32:
                out.append(chr((32 | step & 31) + 63))
                step >>= 5
            out.append(chr(step + 63))
    return "".join(out)

def metres(a, b):
    return math.hypot(b[0] - a[0], (b[1] - a[1]) * math.cos(math.radians(a[0]))) * 111320

def road(answer):
    """The points of the way."""
    return decoded(answer["trip"]["legs"][0]["shape"], 6)

def from_here(answer, place):
    """The same way for somebody who is at that place: from where the road is nearest, for the real one tells ways on roads only, and on along it."""
    leg = answer["trip"]["legs"][0]
    points = road(answer)
    at = min(range(len(points)), key=lambda i: metres(place, points[i]))
    left = []
    for step in leg["maneuvers"]:
        begin, end = step["begin_shape_index"], step["end_shape_index"]
        if end <= at and left == [] and end < len(points) - 1:
            continue
        # As long as it is: the piece that is over already is short
        left.append({**step, "begin_shape_index": max(0, begin - at) if left else 0, "end_shape_index": end - at})
    left[0] = {**left[0], "type": 1}
    leg = {**leg, "shape": encoded(points[at:], 6), "maneuvers": left}
    total = {**answer["trip"]["summary"], "time": sum(step["time"] for step in left), "length": sum(step["length"] for step in left)}
    return {"trip": {**answer["trip"], "legs": [{**leg, "summary": total}], "summary": total}}

def ridden(answer):
    """The same way by bicycle."""
    leg = answer["trip"]["legs"][0]
    total = {**answer["trip"]["summary"], "time": answer["trip"]["summary"]["time"] * SLOWER}
    steps = [{**step, "time": step["time"] * SLOWER} for step in leg["maneuvers"]]
    return {"trip": {**answer["trip"], "legs": [{**leg, "maneuvers": steps, "summary": total}], "summary": total}}

class FarServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2."""

    def __init__(self):
        # What was asked of the one and of the other, and who asked
        self.ways, self.journeys = [], []
        # The server of the ways has too much to do
        self.busy = False
        # How long that one takes for an answer
        self.takes = 1
        # When the first journey sets off
        self.start = None
        self.told = read("ways_far.json")
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_POST(self):
                question = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
                outer.ways.append((time.time(), question, dict(self.headers.items())))
                if self.path != WAY:
                    return self.answer(404, b"{}")
                # The real one takes about a second for so far a way
                time.sleep(outer.takes)
                if outer.busy:
                    return self.answer(503, b"no room")
                first = question["locations"][0]
                here, told = (first["lat"], first["lon"]), outer.told
                if metres(here, road(told)[0]) > 100:
                    told = from_here(told, here)
                elif not question.get("alternates"):
                    told = {"trip": told["trip"]}
                self.answer(200, json.dumps(told if question["costing"] == "auto" else ridden(told)).encode())

            def do_GET(self):
                parts = urlsplit(self.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                outer.journeys.append((time.time(), given, self.headers.get("User-Agent", "")))
                if parts.path != PATH:
                    return self.answer(404, b"{}")
                outer.start = outer.start if "time" in given and outer.start else soon()
                self.answer(200, json.dumps(outer.found() if given.get("postTransitModes") == DRIVEN else {"itineraries": []}).encode())

            def answer(self, code, body):
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Answer)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def found(self):
        """The journeys, the first of which sets off soon."""
        said = read("journeys_far.json")
        first = min(datetime.strptime(it["startTime"], STAMP) for it in said["itineraries"])
        for it in said["itineraries"]:
            move_all(it, self.start - first)
        return said

    @property
    def hours(self):
        """From when to when each journey goes, in UTC."""
        return [tuple(datetime.strptime(it[key], STAMP) for key in ("startTime", "endTime")) for it in self.found()["itineraries"]]

    @property
    def way_address(self):
        return f"http://10.0.2.2:{self.server.server_port}{WAY}"

    @property
    def journey_address(self):
        return f"http://10.0.2.2:{self.server.server_port}{PATH}"

    def close(self):
        self.server.shutdown()
        self.server.server_close()
