"""National Rail for the tests: the boards of its stations from a server of their own, with trains that are made up. The real one gives each person a
key of their own, and none was ever used here. This one only knows the key that the test types in."""
import json
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit
from zoneinfo import ZoneInfo

BOARDS = "/LDBWS/api/20220120"
LONDON = ZoneInfo("Europe/London")
# The letters by which it knows them, as in the app's own list
STATIONS = {"BSK": "Basingstoke", "BTN": "Brighton", "CLJ": "Clapham Junction", "ECR": "East Croydon", "GLD": "Guildford", "HAV": "Havant",
            "LIV": "Liverpool Lime Street", "MAN": "Manchester Piccadilly", "MCO": "Manchester Oxford Road", "PMS": "Portsmouth & Southsea",
            "RMD": "Richmond", "SUR": "Surbiton", "VIC": "London Victoria", "WAC": "Warrington Central", "WAT": "London Waterloo", "WOK": "Woking"}

def clock(at):
    return at.astimezone(LONDON).strftime("%H:%M")

class Train:
    """calls: the stations on its way by their letters, and when it is there by the timetable. late: by how many minutes; None: it is late, and nobody
    says how much. part: where some of its coaches go, from the station on where they are taken off."""

    def __init__(self, company, calls, platform=None, late=0, reason=None, cancelled=False, coaches=0, part=()):
        self.company, self.calls, self.platform, self.late = company, list(calls), platform, late
        self.reason, self.cancelled, self.coaches, self.part = reason, cancelled, coaches, list(part)

    def word(self, at):
        if self.cancelled:
            return "Cancelled"
        return "Delayed" if self.late is None else "On time" if not self.late else clock(at + timedelta(minutes=self.late))

    def beyond(self, code):
        """Where it goes from that station on, and its part if that is still with it there."""
        codes = [c for c, _ in self.calls]
        index = codes.index(code)
        with_it = self.part and index <= codes.index(self.part[0][0])
        return self.calls[index + 1:], [call for call in self.part if call[0] != code] if with_it else []

    def service(self, code, whole):
        at = dict(self.calls)[code]
        ways = [way for way in self.beyond(code) if way]
        told = {"std": clock(at), "etd": self.word(at), "platform": self.platform, "operator": self.company, "isCancelled": self.cancelled,
                "cancelReason": self.reason if self.cancelled else None, "delayReason": None if self.cancelled else self.reason,
                "length": self.coaches, "serviceType": "train",
                "destination": [{"locationName": STATIONS[way[-1][0]], "crs": way[-1][0], "via": None} for way in ways]}
        if whole:
            told["subsequentCallingPoints"] = [{"callingPoint": [
                {"locationName": STATIONS[c], "crs": c, "st": clock(t), "et": self.word(t), "isCancelled": self.cancelled} for c, t in way]} for way in ways]
        return told

class BoardServer:
    """Answers on this machine, which the emulator knows as 10.0.2.2. trains: gives those that there are, by when the first question came that had the key."""

    def __init__(self, key, trains):
        self.key, self.trains, self.first = key, trains, None
        # When, what was asked for, with which key and by whom
        self.asked = []
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                parts = urlsplit(self.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                sent = self.headers.get("x-apikey")
                outer.asked.append((time.time(), self.path, sent, self.headers.get("User-Agent", "")))
                if sent != outer.key:
                    return self.answer(401, {"error": "Invalid ApiKey"})
                question, _, code = parts.path.removeprefix(BOARDS + "/").partition("/")
                if question not in ("GetDepartureBoard", "GetDepBoardWithDetails") or code not in STATIONS:
                    return self.answer(404, {})
                outer.first = outer.first or datetime.now(timezone.utc).replace(second=0, microsecond=0)
                self.answer(200, outer.board(code, question == "GetDepBoardWithDetails", given))

            def answer(self, status, told):
                body = json.dumps(told).encode()
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Answer)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def board(self, code, whole, given):
        now, to = datetime.now(timezone.utc), given.get("filterCrs")
        first = now + timedelta(minutes=int(given.get("timeOffset", 0)))
        there = []
        for train in self.trains(self.first):
            at = dict(train.calls[:-1]).get(code)
            # It stays for two minutes after it has left
            if at and at <= first + timedelta(minutes=int(given.get("timeWindow", 120))) \
                    and (train.late is None or at + timedelta(minutes=train.late) > first - timedelta(minutes=2)) \
                    and (not to or any(c == to for way in train.beyond(code) for c, _ in way)):
                there.append((at, train))
        there.sort(key=lambda each: each[0])
        services = [train.service(code, whole) for _, train in there[:int(given.get("numRows", 10))]]
        return {"generatedAt": now.isoformat(), "locationName": STATIONS[code], "crs": code, "nrccMessages": None, "platformAvailable": True,
                "trainServices": services or None, "busServices": None, "ferryServices": None}

    @property
    def address(self):
        return f"http://10.0.2.2:{self.server.server_port}{BOARDS}"

    def close(self):
        self.server.shutdown()
        self.server.server_close()

def at_clapham_junction(first):
    """What leaves Clapham Junction from twelve minutes after the first question on: a train on time and one that is late, one of which nobody knows when it
    comes, one that does not come, one that is parted in Woking, and one of another company."""
    def calls(*stops):
        return [(code, first + timedelta(minutes=minutes)) for code, minutes in stops]
    return [
        Train("South Western Railway", calls(("WAT", 4), ("CLJ", 12), ("SUR", 25), ("WOK", 40), ("BSK", 62)), "9", coaches=10),
        Train("South Western Railway", calls(("WAT", 10), ("CLJ", 18), ("SUR", 31), ("WOK", 46), ("BSK", 68)), "11", late=7,
              reason="This train has been delayed by a points failure"),
        Train("South Western Railway", calls(("WAT", 15), ("CLJ", 23), ("RMD", 31)), "5", late=None),
        Train("South Western Railway", calls(("WAT", 22), ("CLJ", 30), ("RMD", 38)), "5", cancelled=True,
              reason="This train has been cancelled because of a shortage of train crew"),
        Train("South Western Railway", calls(("WAT", 26), ("CLJ", 34), ("WOK", 60), ("HAV", 100), ("PMS", 118)), "9",
              part=calls(("WOK", 60), ("GLD", 71))),
        Train("Southern", calls(("VIC", 30), ("CLJ", 37), ("ECR", 48), ("BTN", 90)), "13")]

def to_liverpool(leaves, arrives, **how):
    """The train that one of the journeys of the tests takes from Manchester Piccadilly to Oxford Road (journeys.py), with where it goes from there."""
    leaves, arrives = (at.replace(tzinfo=timezone.utc) for at in (leaves, arrives))
    return Train("TransPennine Express", [("MAN", leaves), ("MCO", arrives), ("WAC", arrives + timedelta(minutes=18)), ("LIV", arrives + timedelta(minutes=46))], "14", **how)
