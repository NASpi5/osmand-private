"""Transitous for the tests: journeys from a server of their own, so that none is asked of the real one, which volunteers
run. What it answers is what the real one said on 28 Dec 2026 of the way from Manchester Piccadilly to Old Trafford
(journeys_manchester.json, without what the app does not read), with its times moved to now. No bus was live at that hour:
here two of them are. The timetables are those of the operators (Bus Open Data Service, National Rail), the ways on foot
OpenStreetMap's."""
import json
import re
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

PATH = "/api/v6/plan"
STAMP = "%Y-%m-%dT%H:%M:%SZ"
# What the app is to send: the trip, and how many journeys with how long a walk
SENT = {"fromPlace", "toPlace", "numItineraries", "maxPreTransitTime", "maxPostTransitTime"}
# And what more if it is to be by certain means, and without steps: at first in vehicles too, which the real one knows of none there
BY = {"transitModes"}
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

def soon():
    """When the first of the journeys sets off that are asked for now."""
    return datetime.now(timezone.utc).replace(tzinfo=None, second=0, microsecond=0) + timedelta(minutes=AHEAD)

def answer(start, modes=None, changes=False, late=LATE):
    """The journeys, the first of which sets off at the start. Only those by these modes, if any are given."""
    said = json.loads((Path(__file__).parent / "journeys_manchester.json").read_text(encoding="utf-8"))
    if changes:
        said = with_changes(said)
    if modes:
        said["itineraries"] = [it for it in said["itineraries"] if all(leg["mode"] in {"WALK", *modes} for leg in it["legs"])]
        if not said["itineraries"]:
            return json.dumps(said).encode()
    first = min(datetime.strptime(it["startTime"], STAMP) for it in said["itineraries"])
    late = list(late)
    def moved(parts, keys, by=0):
        for key in keys:
            if key in parts:
                parts[key] = (datetime.strptime(parts[key], STAMP) - first + start + timedelta(minutes=by)).strftime(STAMP)
    for it in said["itineraries"]:
        for leg in it["legs"]:
            by = 0
            if leg.get("displayName") == "250" and len(it["legs"]) == 3 and late:
                leg["realTime"], by = True, late.pop(0)
            moved(leg, ("startTime", "endTime"), by)
            moved(leg, ("scheduledStartTime", "scheduledEndTime"))
            for stop in leg.get("intermediateStops", []):
                moved(stop, ("arrival", "departure"), by)
                moved(stop, ("scheduledArrival", "scheduledDeparture"))
        it["startTime"], it["endTime"] = it["legs"][0]["startTime"], it["legs"][-1]["endTime"]
    return json.dumps(said).encode()

class JourneyServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2."""

    def __init__(self):
        # When, what was asked for, and by whom
        self.asked = []
        # Without any journey, as where nobody has put a timetable there
        self.empty = False
        # When the first journey sets off, for those that were asked for last without a time
        self.start = None
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                parts = urlsplit(self.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                outer.asked.append((time.time(), given, self.headers.get("User-Agent", "")))
                if parts.path != PATH:
                    return self.answer(404, b"{}")
                modes = [mode for mode in given.get("transitModes", "").split(",") if mode]
                # With a time it is one of these journeys that is asked for again: by then the first bus is late too
                again = "time" in given and outer.start
                outer.start = outer.start if again else soon()
                self.answer(200, b'{"itineraries": []}' if outer.empty or STEP_FREE <= set(given)
                            else answer(outer.start, modes, STEP_FREE_WALKS <= set(given), LATER if again else LATE))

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
