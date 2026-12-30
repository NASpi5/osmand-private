"""Writes the list of London's lines that comes with the app (OsmAnd/res-mine/raw/mine_lines.txt), from two answers of TfL's open data:

    curl -o rail.json "https://api.tfl.gov.uk/Line/Mode/tube,dlr,overground,elizabeth-line,tram,river-bus/Route?serviceTypes=Regular,Night"
    curl -o bus.json "https://api.tfl.gov.uk/Line/Mode/bus/Route?serviceTypes=Regular,Night"
    python3 mine-style/make_lines.py rail.json bus.json

Where a line on rails goes is written down here, as it has more ends than a row has room for; the answer only has to know them.
"""
import json
import pathlib
import re
import sys

OUT = pathlib.Path(__file__).resolve().parent.parent / "OsmAnd/res-mine/raw/mine_lines.txt"
HEAD = """# The lines of London's public transport: the name that TfL's service knows one by, its name or number, what kind it is, and where it goes the one way and the other.
# Written by mine-style/make_lines.py from TfL's open data. Powered by TfL Open Data. Contains OS data (c) Crown copyright and database rights 2016,
# and Geomni UK Map data (c) and database rights 2019.
"""
ENDS = {
    "bakerloo": ("Harrow & Wealdstone", "Elephant & Castle"),
    "central": ("West Ruislip, Ealing Broadway", "Epping, Hainault"),
    "circle": ("Hammersmith", "Edgware Road"),
    "district": ("Ealing Broadway, Richmond, Wimbledon", "Upminster"),
    "hammersmith-city": ("Hammersmith", "Barking"),
    "jubilee": ("Stanmore", "Stratford"),
    "metropolitan": ("Amersham, Chesham, Watford, Uxbridge", "Aldgate"),
    "northern": ("Edgware, High Barnet, Mill Hill East", "Morden, Battersea Power Station"),
    "piccadilly": ("Heathrow, Uxbridge", "Cockfosters"),
    "victoria": ("Brixton", "Walthamstow Central"),
    "waterloo-city": ("Waterloo", "Bank"),
    "dlr": ("Bank, Tower Gateway, Stratford", "Lewisham, Beckton, Woolwich Arsenal"),
    "elizabeth": ("Reading, Heathrow", "Shenfield, Abbey Wood"),
    "liberty": ("Romford", "Upminster"),
    "lioness": ("Watford Junction", "Euston"),
    "mildmay": ("Richmond, Clapham Junction", "Stratford"),
    "suffragette": ("Gospel Oak", "Barking Riverside"),
    "weaver": ("Liverpool Street", "Enfield Town, Cheshunt, Chingford"),
    "windrush": ("Highbury & Islington", "Clapham Junction, Crystal Palace, West Croydon, New Cross"),
    "tram": ("Wimbledon", "Beckenham Junction, Elmers End, New Addington"),
    "rb1": ("Battersea Power Station", "Barking Riverside"),
    "rb4": ("Canary Wharf", "Rotherhithe"),
    "rb6": ("Putney", "Barking Riverside"),
}
# A place that the maps have as such, and not a line that somebody looks for
PLACES = {"london-cable-car", "woolwich-ferry"}
STATION = re.compile(r"\b(Station|Stn)\b")
OF_KIND = re.compile(r" (Underground Station|Rail Station|DLR Station|Bus Station|Bus Stn|Bus Garage|Station|Stn)$")
SHORT = {"Stn": "Station", "Sq": "Square", "Rd": "Road", "St": "St", "Ct": "Court", "Gt": "Great"}


def bus_end(name):
    """A stop as people call it: "Oxford Circus Station  / Margaret Street" is Oxford Circus."""
    parts = [re.sub(r"\s+", " ", part).strip() for part in name.split(" / ")]
    # The station is what people know of the two
    part = next((p for p in parts if STATION.search(p)), parts[0])
    words = " ".join(SHORT.get(word, word) for word in OF_KIND.sub("", part).split(" "))
    return words or part


def main(rail, bus):
    lines = []
    for line in json.loads(pathlib.Path(rail).read_text(encoding="utf-8")):
        if line["id"] in PLACES:
            continue
        one, other = ENDS[line["id"]]
        known = " ".join(s["name"] for s in line["routeSections"])
        for end in (one + ", " + other).split(", "):
            if end not in known:
                raise SystemExit(f"{line['id']} does not go to {end} any more: {known}")
        lines.append((line["id"], line["name"].removesuffix(" line"), line["modeName"], one, other))
    for line in json.loads(pathlib.Path(bus).read_text(encoding="utf-8")):
        way = line["routeSections"][0]
        lines.append((line["id"], line["name"], line["modeName"], bus_end(way["originationName"]), bus_end(way["destinationName"])))
    for line in lines:
        if any("|" in field or not field for field in line):
            raise SystemExit(f"not to be written: {line}")
    lines.sort(key=lambda l: (l[2] == "bus", re.sub(r"\d+", lambda n: n[0].zfill(4), l[0])))
    OUT.write_text(HEAD + "".join("|".join(line) + "\n" for line in lines), encoding="utf-8")
    print(f"{OUT}: {len(lines)} lines, {OUT.stat().st_size} bytes")


if __name__ == "__main__":
    main(*sys.argv[1:])
