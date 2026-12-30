"""Transitous for the tests: journeys and stops from a server of their own, so that none is asked of the real one, which volunteers
run. What it answers is what the real one said on 28 Dec 2026 of the way from Manchester Piccadilly to Old Trafford
(journeys_manchester.json, without what the app does not read), and a day later of a bus stop on that way (stops_manchester.json),
with its times moved to now. No bus was live at that hour: here two of them are. The timetables are those of the operators (Bus
Open Data Service, National Rail), the ways on foot OpenStreetMap's."""
import json
import math
import re
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

PATH = "/api/v6/plan"
STOPS, TRIP = "/api/v6/stoptimes", "/api/v6/trip"
STAMP = "%Y-%m-%dT%H:%M:%SZ"
# The times of a stop: by what the operator says of the bus, and by the timetable
SAID, PLANNED = ("arrival", "departure"), ("scheduledArrival", "scheduledDeparture")
# What the app is to send: the trip, how many journeys with how long a walk, and by what: by all there is but planes, if nobody wants anything else
SENT = {"fromPlace", "toPlace", "numItineraries", "maxPreTransitTime", "maxPostTransitTime", "transitModes"}
# By this name it knows all kinds of trains
TRAINS = {"RAIL": ["HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_RAIL", "SUBURBAN", "SUBWAY"]}
# And what more if it is to be without steps: at first in vehicles too, which the real one knows of none there
STEP_FREE = {"pedestrianProfile", "useRoutedTransfers"}
STEP_FREE_WALKS = {"pedestrianProfile", "transferTimeFactor"}
# The minutes until one has to set off for the first journey, and by how many the two buses are late, at first and a minute later
AHEAD, LATE, LATER = 2, (0, 4), (3, 4)

# By tram with a change in Cornbrook, as the real one answers in other towns when the ways are to be without steps: how long the change is. For
# the first it knows of no such way, for the second the timetable has not enough time, and in the third both platforms are at one spot
CHANGES = {"Navy Line": None, "Purple Line": 400.0, "Green Line": 0.0}

def with_changes(said):
    """The same, and three more journeys with one change each."""
    plain = next(it for it in said["itineraries"] if it["legs"][1].get("displayName") == "Red Line")
    for line, metres in CHANGES.items():
        walk, ride, end = json.loads(json.dumps(plain["legs"]))
        begins = datetime.strptime(ride["startTime"], STAMP)
        off, on = ((begins + timedelta(minutes=by)).strftime(STAMP) for by in (2, 5))
        there = {**ride["to"], "name": "Cornbrook (Manchester Metrolink)"}
        change = {**walk, "from": there, "to": there, "legGeometry": {**walk["legGeometry"], "points": ""},
                  "startTime": off, "scheduledStartTime": off, "endTime": on, "scheduledEndTime": on}
        change.pop("distance", None)
        if metres is not None:
            change["distance"] = metres
        said["itineraries"].append({**plain, "legs": [
            walk, {**ride, "to": there, "endTime": off, "scheduledEndTime": off}, change,
            {**ride, "displayName": line, "from": there, "startTime": on, "scheduledStartTime": on}, end]})
    return said

def soon(minutes=AHEAD):
    """When the first of the journeys sets off that are asked for now."""
    return datetime.now(timezone.utc).replace(tzinfo=None, second=0, microsecond=0) + timedelta(minutes=minutes)

def read(name):
    return json.loads((Path(__file__).parent / name).read_text(encoding="utf-8"))

def moved(parts, keys, by):
    for key in keys:
        if key in parts:
            parts[key] = (datetime.strptime(parts[key], STAMP) + by).strftime(STAMP)

def end_to_end(bus, ride):
    """That bus from its first stop to its last: the stops of the ride that the journeys have with one of its line, and the two ends that its own timetable
    names, twelve minutes before and after."""
    own = bus["place"]
    begins = datetime.strptime(ride["scheduledStartTime"], STAMP)
    said, planned = (datetime.strptime(own[key], STAMP) - begins for key in ("departure", "scheduledDeparture"))
    last = {**ride["to"], **{key: ride["endTime"] for key in SAID}, **{key: ride["scheduledEndTime"] for key in PLANNED}}
    way = [dict(stop) for stop in [*ride["intermediateStops"], last]]
    for stop in way:
        moved(stop, SAID, said)
        moved(stop, PLANNED, planned)
    def after(stop, key, minutes):
        return (datetime.strptime(stop[key], STAMP) + timedelta(minutes=minutes)).strftime(STAMP)
    return {**{key: v for key, v in bus.items() if key not in ("place", "tripFrom", "tripTo")}, "legGeometry": ride["legGeometry"],
            "from": bus["tripFrom"], "startTime": after(own, "departure", -12), "scheduledStartTime": after(own, "scheduledDeparture", -12),
            "to": bus["tripTo"], "endTime": after(way[-1], "arrival", 12), "scheduledEndTime": after(way[-1], "scheduledArrival", 12),
            "intermediateStops": [own, *way]}

def buses(start, late=LATE):
    """What leaves the stop at the Palace Theatre, the first of them a minute after the start, and those of line 250 from end to end. The first two of these
    are live, and late by so many minutes."""
    ride = next(leg for it in read("journeys_manchester.json")["itineraries"] for leg in it["legs"] if leg.get("displayName") == "250")
    there = read("stops_manchester.json")["stopTimes"]
    by = start + timedelta(minutes=1) - datetime.strptime(there[0]["place"]["departure"], STAMP)
    late, trips = list(late), {}
    for bus in there:
        bus["realTime"] = bus["displayName"] == "250" and bool(late)
        moved(bus["place"], PLANNED, by)
        moved(bus["place"], SAID, by + timedelta(minutes=late.pop(0) if bus["realTime"] else 0))
        if bus["displayName"] == "250":
            trips[bus["tripId"]] = end_to_end(bus, ride)
    return there, trips

def at_stop(start, given, late):
    """What leaves the stop that is asked for, by its number or by the spot where it is."""
    there, trips = buses(start, late)
    def is_meant(stop):
        if "stopId" in given:
            return stop["stopId"] == given["stopId"]
        latitude, longitude = map(float, given["center"].split(","))
        return math.hypot(stop["lat"] - latitude, (stop["lon"] - longitude) * math.cos(math.radians(latitude))) * 111320 <= float(given["radius"])
    if is_meant(there[0]["place"]):
        return there
    return sorted(({**{key: v for key, v in bus.items() if key not in ("intermediateStops", "from", "to", "legGeometry")}, "place": stop}
                   for bus in trips.values() for stop in bus["intermediateStops"] if is_meant(stop)), key=lambda bus: bus["place"]["departure"])

def decoded(text, digits):
    """The points of a line in few letters, as Google's maps write it: each as the step from the one before. As (latitude, longitude)."""
    unit = 10 ** digits
    at, place, points = 0, [0, 0], []
    while at < len(text):
        for axis in (0, 1):
            value = shift = 0
            bits = 32
            while bits >= 32:
                bits = ord(text[at]) - 63
                value |= (bits & 31) << shift
                at, shift = at + 1, shift + 5
            place[axis] += ~(value >> 1) if value & 1 else value >> 1
        points.append((place[0] / unit, place[1] / unit))
    return points

def way(leg):
    """The way of one part of a journey."""
    return decoded(leg["legGeometry"]["points"], leg["legGeometry"]["precision"])

def move_all(it, by):
    """A journey as it is, so much later."""
    for leg in it["legs"]:
        moved(leg, ("startTime", "endTime", "scheduledStartTime", "scheduledEndTime"), by)
        for stop in leg.get("intermediateStops", []):
            moved(stop, SAID + PLANNED, by)
    moved(it, ("startTime", "endTime"), by)

def spots_along(points, metres):
    """Spots on that way, each so many metres after the one before, and its end."""
    left = 0
    for (a, b), (c, d) in zip(points, points[1:]):
        long = math.hypot(c - a, (d - b) * math.cos(math.radians(a))) * 111320
        while left < long:
            yield a + (c - a) * left / long, b + (d - b) * left / long
            left += metres
        left -= long
    yield points[-1]

def sooner(it, minutes):
    """The same journey with only so many minutes for its first walk: all that comes after it is as much sooner."""
    walk, *rest = it["legs"]
    by = datetime.strptime(walk["startTime"], STAMP) + timedelta(minutes=minutes) - datetime.strptime(walk["endTime"], STAMP)
    moved(walk, ("endTime", "scheduledEndTime"), by)
    for leg in rest:
        moved(leg, ("startTime", "endTime", "scheduledStartTime", "scheduledEndTime"), by)
        for stop in leg.get("intermediateStops", []):
            moved(stop, SAID + PLANNED, by)

def answer(start, modes=None, changes=False, late=LATE, walk=None):
    """The journeys, the first of which sets off at the start. Only those by these modes, if any are given. walk: how many minutes there are for the first
    walk of the first of them."""
    said = read("journeys_manchester.json")
    if walk is not None:
        sooner(said["itineraries"][0], walk)
    if changes:
        said = with_changes(said)
    if modes:
        said["itineraries"] = [it for it in said["itineraries"] if all(leg["mode"] in {"WALK", *modes} for leg in it["legs"])]
        if not said["itineraries"]:
            return json.dumps(said).encode()
    by = start - min(datetime.strptime(it["startTime"], STAMP) for it in said["itineraries"])
    late = list(late)
    for it in said["itineraries"]:
        for leg in it["legs"]:
            then = by
            if leg.get("displayName") == "250" and len(it["legs"]) == 3 and late:
                leg["realTime"], then = True, by + timedelta(minutes=late.pop(0))
            moved(leg, ("startTime", "endTime"), then)
            moved(leg, ("scheduledStartTime", "scheduledEndTime"), by)
            for stop in leg.get("intermediateStops", []):
                moved(stop, SAID, then)
                moved(stop, PLANNED, by)
        it["startTime"], it["endTime"] = it["legs"][0]["startTime"], it["legs"][-1]["endTime"]
    return json.dumps(said).encode()

class JourneyServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2."""

    def __init__(self):
        # When, what was asked for, and by whom: the journeys, and besides what of stops and of single buses
        self.asked, self.looked = [], []
        # Without any journey, as where nobody has put a timetable there
        self.empty = False
        # When the first journey sets off, for those that were asked for last without a time, and the same for the first bus of a stop
        self.start = self.first = None
        # By how much the buses are late by now
        self.late = LATE
        # The minutes until the first journey sets off, and those for its first walk, where not what the real one said
        self.ahead, self.walk = AHEAD, None
        # The number of a bus that does not come
        self.cancelled = None
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                parts = urlsplit(self.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                if parts.path in (STOPS, TRIP):
                    return self.look(parts.path, given)
                outer.asked.append((time.time(), given, self.headers.get("User-Agent", "")))
                if parts.path != PATH:
                    return self.answer(404, b"{}")
                modes = [each for mode in given.get("transitModes", "").split(",") if mode for each in TRAINS.get(mode, [mode])]
                # With a time it is one of these journeys that is asked for again: by then the first bus is late too
                again = "time" in given and outer.start
                outer.start = outer.start if again else soon(outer.ahead)
                outer.late = LATER if again else LATE
                self.answer(200, b'{"itineraries": []}' if outer.empty or STEP_FREE <= set(given)
                            else answer(outer.start, modes, STEP_FREE_WALKS <= set(given), outer.late, outer.walk))

            def look(self, path, given):
                outer.looked.append((path, given, self.headers.get("User-Agent", "")))
                # The same buses as long as somebody looks at them
                outer.first = outer.first or soon()
                if path == STOPS:
                    return self.answer(200, json.dumps({"stopTimes": at_stop(outer.first, given, outer.late)}).encode())
                number = given.get("tripId")
                # Or that of a ride of the journeys, from where one gets on to where one gets off
                bus = buses(outer.first, outer.late)[1].get(number) or next(
                    (leg for it in json.loads(answer(outer.start or outer.first, late=outer.late, walk=outer.walk))["itineraries"]
                     for leg in it["legs"] if number and leg.get("tripId") == number), None)
                if bus and number == outer.cancelled:
                    bus = {**bus, "cancelled": True}
                return self.answer(200, json.dumps({"legs": [bus]}).encode()) if bus else self.answer(404, b"{}")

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

    @property
    def soonest(self):
        """The parts of the first journey as it is by now."""
        return json.loads(answer(self.start, late=self.late, walk=self.walk))["itineraries"][0]["legs"]

    @property
    def train(self):
        """When the train of the journeys leaves Manchester Piccadilly and is in Oxford Road by the timetable, in UTC."""
        ride = next(leg for it in json.loads(answer(self.start))["itineraries"] for leg in it["legs"] if leg["mode"] == "REGIONAL_RAIL")
        return tuple(datetime.strptime(ride[key], STAMP) for key in ("scheduledStartTime", "scheduledEndTime"))

    @property
    def address(self):
        return f"http://10.0.2.2:{self.server.server_port}{PATH}"

    def close(self):
        self.server.shutdown()
        self.server.server_close()

def is_trip(given, start, end, near=0.003, wished=frozenset()):
    """Whether that and nothing else was asked for: the way from start to end, each (latitude, longitude), and what is wished of it."""
    def at(text, place):
        found = re.fullmatch(r"(-?\d+\.\d+),(-?\d+\.\d+)", text or "")
        return found and all(abs(float(a) - b) <= near for a, b in zip(found.groups(), place))
    return set(given) == SENT | wished and at(given["fromPlace"], start) and at(given["toPlace"], end)
