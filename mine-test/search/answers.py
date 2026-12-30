#!/usr/bin/env python3
"""Asks Wikipedia, postcodes.io and Photon what the search lab wants to know of them, as the app does, and keeps it in answers.json.

    python3 answers.py < missing.txt

The lab lists what it has no answer for in missing.txt: "wikipedia eiffel tower", "postcode SW1A1AA", "photon default hotel sacher
wien". What is in the file already is not asked again. Wikimedia allows ten questions a minute to a client that does not say who is
behind it, one at a time. Photon's server at komoot is there for everybody and wants nothing but a fair use of it.
"""
import json
import pathlib
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

FILE = pathlib.Path(__file__).parent / "answers.json"
SECONDS = {"wikipedia": 6.5, "postcode": 1, "photon": 3}
PAGE = ("title", "index", "coordinates", "description", "pageprops", "length")
CODE = ("postcode", "outcode", "latitude", "longitude", "admin_district", "country")
FAR = ("osm_type", "osm_id", "osm_key", "osm_value", "type", "name", "housenumber", "street", "locality", "district", "city", "county",
       "state", "country", "countrycode", "postcode", "extent")

def main_spots(page):
    """An article can have a hundred spots in its text. The app wants the one of the thing itself, or the only one."""
    spots = page.get("coordinates", [])
    kept = [spot for spot in spots if spot.get("primary")] or (spots if len(spots) == 1 else [])
    return {**{key: page[key] for key in PAGE if key in page and key != "coordinates"}, **({"coordinates": kept} if kept else {})}

def get(address):
    request = urllib.request.Request(address, headers={"User-Agent": "place-search-test/1.0", "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=15) as answer:
        return json.load(answer)

def wikipedia(name):
    # The same question as in WorldPlaces.kt
    told = get("https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode({
        "action": "query", "format": "json", "formatversion": 2, "redirects": 1, "generator": "prefixsearch", "gpsnamespace": 0,
        "gpslimit": 10, "gpssearch": name, "prop": "coordinates|description|pageprops|info", "ppprop": "wikibase_item|disambiguation",
        "colimit": "max", "coprimary": "all", "coprop": "type|dim|globe", "maxage": 86400, "smaxage": 86400})).get("query", {})
    return {"query": {"redirects": told.get("redirects", []), "pages": [main_spots(page) for page in told.get("pages", [])]}}

def postcode(code):
    kind = "postcodes/" if len(code) > 4 else "outcodes/"
    result = get("https://api.postcodes.io/" + kind + code)["result"]
    return {"result": {key: result[key] for key in CODE if key in result}}

def photon(asked):
    # The same question as in Photon.kt, with the map at Trafalgar Square
    names, _, text = asked.partition(" ")
    found = get("https://photon.komoot.io/api/?" + urllib.parse.urlencode({"limit": 10, "lang": names, "lat": 51.5, "lon": -0.1, "q": text}))
    return {"features": [{"geometry": {"coordinates": place["geometry"]["coordinates"]},
                          "properties": {key: place["properties"][key] for key in FAR if key in place["properties"]}} for place in found["features"]]}

def save(answers):
    lines = [f"{json.dumps(key, ensure_ascii=False)}: {json.dumps(answers[key], ensure_ascii=False, separators=(',', ':'))}"
             for key in sorted(answers)]
    FILE.write_text("{\n" + ",\n".join(lines) + "\n}\n", encoding="utf-8")

def main():
    answers = json.loads(FILE.read_text(encoding="utf-8")) if FILE.exists() else {}
    for line in sys.stdin:
        key = " ".join(line.split())
        service, _, name = key.partition(" ")
        if not name or key in answers or service not in SECONDS:
            continue
        try:
            answers[key] = {"wikipedia": wikipedia, "postcode": postcode, "photon": photon}[service](name)
        except urllib.error.HTTPError as e:
            if e.code != 404:
                sys.exit(f"{key}: answer {e.code}, {len(answers)} answers kept")
            answers[key] = None
        save(answers)
        time.sleep(SECONDS[service])
    print(f"{len(answers)} answers")

if __name__ == "__main__":
    main()
