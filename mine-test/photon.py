"""Photon, which knows places anywhere in the world by what somebody types, on this machine: komoot's server of it is there for everybody, and is not to be asked at each run. It says what
the real one said to the same texts on 30 Dec 2026 (search/answers.json, from OpenStreetMap), and of any other text that nothing goes by it."""
import json
import pathlib
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

PATH = "/api/"
SERVICE = "photon "

class PhotonServer:
    """The emulator knows this machine as 10.0.2.2."""

    def __init__(self):
        # When something was asked, what, and who by their own word
        self.asked = []
        # It has had enough for now
        self.tired = False
        answers = json.loads((pathlib.Path(__file__).parent / "search" / "answers.json").read_text(encoding="utf-8"))
        self.told = {key[len(SERVICE):]: answer for key, answer in answers.items() if key.startswith(SERVICE)}
        outer = self

        class Answer(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                parts = urlsplit(self.path)
                given = {name: values[0] for name, values in parse_qs(parts.query).items()}
                outer.asked.append((time.time(), given, self.headers.get("User-Agent", "")))
                if parts.path != PATH:
                    return self.answer(404, {})
                # The real one takes about as long
                time.sleep(0.3)
                if outer.tired:
                    return self.answer(429, {"message": "too many"})
                self.answer(200, outer.told.get(f"{given.get('lang')} {given.get('q')}") or {"features": []})

            def answer(self, code, told):
                body = json.dumps(told).encode()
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
