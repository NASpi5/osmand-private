"""Which of the services that the app asks answer through Tor as well, and how long that takes. Each is asked for something small: once without Tor, and three times through it by three ways,
as one way out can be shut where another is open. For a runner on GitHub with Tor on port 9050; it tells them nothing of anybody.

What a service says to a question without a key, or with nothing in it, does as well: it has let it in."""
import re
import subprocess
import sys

SERVICES = [
    ("OpenFreeMap", "https://tiles.openfreemap.org/planet"),
    ("OpenFreeMap, a tile", "https://tiles.openfreemap.org/planet/latest/14/8186/5448.pbf"),
    ("Esri, a tile", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/14/5448/8186"),
    ("Photon", "https://photon.komoot.io/api/?q=british%20museum&limit=1"),
    ("Wikipedia", "https://en.wikipedia.org/w/api.php?action=query&format=json&titles=British%20Museum"),
    ("Wikimedia Commons", "https://commons.wikimedia.org/w/api.php?action=query&format=json&prop=imageinfo&iiprop=url&titles=File:Example.jpg"),
    ("OpenStreetMap", "https://nominatim.openstreetmap.org/status"),
    ("postcodes.io", "https://api.postcodes.io/postcodes/SW1A1AA"),
    ("Transport for London", "https://api.tfl.gov.uk/Line/Mode/tube/Status"),
    ("Transitous", "https://api.transitous.org/api/v6/plan"),
    ("FOSSGIS", "https://valhalla1.openstreetmap.de/status"),
    ("National Rail", "https://api1.raildata.org.uk/"),
    ("TomTom", "https://api.tomtom.com/"),
    ("OsmAnd", "https://download.osmand.net/"),
    ("Google's short links", "https://maps.app.goo.gl/"),
]
WAYS = ("one", "two", "three")

def ask(address, way=None):
    """The code, the seconds and the first words of the answer."""
    # Another name for the proxy is another way through Tor
    proxy = ["--socks5-hostname", "127.0.0.1:9050", "--proxy-user", f"{way}:{way}"] if way else []
    said = subprocess.run(["curl", "-sS", "--compressed", "-m", "60", "-A", "map-app-test/1.0", "-w", "\n%{http_code} %{time_total}", *proxy, address], capture_output=True)
    text = said.stdout.decode(errors="replace")
    body, _, last = text.rpartition("\n")
    code, seconds = last.split()
    words = " ".join(re.sub(r"(?s)<(script|style).*?</\1>|<[^>]*>", " ", body).split())[:90]
    if any(ord(c) < 32 or c == "\ufffd" for c in words):
        words = f"({len(body)} signs of data)"
    return code, float(seconds), words if code != "000" else said.stderr.decode(errors="replace").strip()[:120]

lines = ["| Service | Without Tor | Through Tor, three ways | What it says |", "|---|---|---|---|"]
for name, address in SERVICES:
    straight = ask(address)
    by_tor = [ask(address, way) for way in WAYS]
    odd = next((it for it in by_tor if it[0] != straight[0]), None)
    row = f"| {name} | {straight[0]}, {straight[1]:.1f} s | " + "; ".join(f"{code}, {seconds:.1f} s" for code, seconds, _ in by_tor) + f" | {(odd or straight)[2].replace('|', '/')} |"
    print(row, flush=True)
    lines.append(row)
with open(sys.argv[1], "a", encoding="utf-8") as out:
    out.write("\n".join(lines) + "\n")
