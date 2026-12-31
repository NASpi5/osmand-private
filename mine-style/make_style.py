#!/usr/bin/env python3
"""Writes the map styles of the new map engine (MapLibre): OsmAnd/res-mine/raw/mapsand_light.json and
mapsand_dark.json, and beside them mapsand_signs.txt, the names of the images the app draws at its start.
Run it after a change here and commit what it wrote: the release workflow checks that the files in the repo
are what this script writes.

The tiles are OpenFreeMap's, in the OpenMapTiles schema (https://openmaptiles.org/schema/). The colours are
those of our OsmAnd style, OsmAnd/resources-mine/net/osmand/render/mapsand.render.xml.

What the app (mine/engine) expects of a style:
- the sources "mapsand-outline", "mapsand-lines", "mapsand-tracks", "mapsand-track-points", "mapsand-transit",
  "mapsand-route", "mapsand-route-near", "mapsand-turns", "mapsand-saved", "mapsand-markers", "mapsand-pois",
  "mapsand-stops", "mapsand-pins", "mapsand-journey", "mapsand-times" and "mapsand-marks", which it fills, and the
  layer "mapsand-pin-dot", under which it puts the location;
- layers named "mapsand-saved", "mapsand-marker" and "mapsand-track-points", which it gives a filter: what has a
  red pin on it does not show;
- layer ids that begin with "poi-" for places that can be tapped, "transit-" for public transport lines and
  "cycle-" for cycleways, which it shows and hides, and the layer "building-3d", which it shows while the
  map leans back;
- images it draws when the map asks for them: "poi/<shape>/<colour>/<subclass>/<class>" (shape p is a small pin,
  o a disc, s a square; a summit has no subclass), "dot/<colour>" (a place that has no room for its sign),
  "town/<inside>/<edge>" (the ring where a town is, far out), "shield/<fill>/<edge>/<letters>" and
  "junction/<fill>/<edge>/<letters>" (the signs behind a road's and a junction's number), "oneway/<colour>" (the
  arrow of a one-way street, pointing right),
  "mapsand-dot", "pin/<icon>", "mapsand-turn-head" (the head of the arrow at a turn, pointing up; with "/<edge>"
  it has an edge in that colour), which the app names itself in the "image" of each of "mapsand-turns",
  "arrow/<colour>" (the arrows along a track, pointing right), and the signs of saved places, of those along a
  track and of its ends, those of map markers, the lines of a journey and the times of the ways to go, which
  the app names itself in the "image" of each place of "mapsand-saved", "mapsand-track-points", "mapsand-tracks",
  "mapsand-markers", "mapsand-journey" and "mapsand-times". The pin of the open place and the ends of a route
  ("mapsand-marks") it draws before it names them.
"""

import json
import os
import sys

# The tiles by the address that stays. The service's own list of tiles (https://tiles.openfreemap.org/planet)
# names an address with the day they were built in it, new each week: what the phone has kept of the map would
# then be of no use a week on. By this address a tile that was kept is shown at once, also without a
# connection, and asked for again behind it once it is a day old
TILES = "https://tiles.openfreemap.org/planet/latest/{z}/{x}/{y}.pbf"
TILES_ZOOMS = (0, 14)
GLYPHS = "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf"
# Pictures from above, for the satellite map: Esri's World Imagery, which asks for no key
IMAGERY = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
IMAGERY_ZOOMS = (0, 19)
# The app writes them in the phone's own font once it has made its letters (PhoneLetters.kt), and what is bold here in its medium weight
REGULAR = ["Noto Sans Regular"]
BOLD = ["Noto Sans Bold"]
ITALIC = ["Noto Sans Italic"]

# name: (day, night)
COLOURS = {
    "land": ("#f7f6f4", "#212a33"),
    "outline": ("#d93025", "#f28b82"),
    "water": ("#90daee", "#0d3b53"),
    "water_text": ("#3c7f9e", "#8fc3da"),
    "wood": ("#c5e8cc", "#1f3a33"),
    "grass": ("#d6f4de", "#22392f"),
    "park": ("#d0f5dc", "#203c32"),
    "park_edge": ("#b9e0c2", "#2a4a3e"),
    "cemetery": ("#d5ebd8", "#22392f"),
    "pitch": ("#b7e3c5", "#2b4d40"),
    "farm": ("#eeefe3", "#232d2a"),
    "sand": ("#f6efd5", "#33342c"),
    "ice": ("#f0f6f8", "#2a353d"),
    "wetland": ("#cfe9dd", "#1f3a36"),
    "residential": ("#f2f1ee", "#232c35"),
    "busy": ("#ffe8b4", "#ffd68c"),
    "industrial": ("#ecedee", "#242b31"),
    "school": ("#eeebe4", "#282d33"),
    "hospital": ("#f6e9e8", "#30292d"),
    "aerodrome": ("#e6e9f0", "#262d37"),
    "runway": ("#d5dae3", "#343d49"),
    "building": ("#e6e8ec", "#2b343a"),
    "building_edge": ("#cfd3da", "#3a454d"),
    "building_3d": ("#e9ebef", "#36414a"),
    "pedestrian_area": ("#eceef1", "#2b353d"),
    "motorway": ("#8fa9c4", "#5a7186"),
    "motorway_edge": ("#7790ab", "#46586a"),
    "trunk": ("#9db4cb", "#536879"),
    "trunk_edge": ("#8aa2ba", "#414f5c"),
    "primary": ("#b4c5d6", "#4b5d6c"),
    "primary_edge": ("#a3b5c8", "#3b4853"),
    "secondary": ("#c5d1de", "#44545f"),
    "secondary_edge": ("#b3c0ce", "#37434c"),
    "tertiary": ("#d3dbe4", "#3e4b55"),
    "tertiary_edge": ("#c3ccd6", "#323c44"),
    "minor": ("#dce2e9", "#39454e"),
    "minor_edge": ("#ced5dd", "#2f3940"),
    "service": ("#e4e8ed", "#343f47"),
    "service_edge": ("#d6dce3", "#2c353c"),
    "pedestrian": ("#e9ebee", "#36414a"),
    "pedestrian_edge": ("#d9dde3", "#2c353c"),
    "path": ("#a3aeb9", "#7c8994"),
    "rail": ("#b3b9c0", "#4c5963"),
    "transit": ("#6f7d8b", "#8796a5"),
    "railway": ("#8796a6", "#71808f"),
    "metro": ("#5b5fc7", "#a3a6f2"),
    "tram": ("#178f85", "#5fcfc4"),
    "cycleway": ("#2e9d5b", "#4bbf7b"),
    "ferry": ("#6fb4cc", "#2f6c88"),
    "oneway": ("#7b8896", "#8b99a7"),
    "boundary": ("#a9b2bc", "#55616b"),
    "halo": ("#ffffff", "#1f262b"),
    "text_minor": ("#4a545e", "#aab6c0"),
    "text_major": ("#3d4751", "#c8d2da"),
    "text_country": ("#4a545e", "#b6c0c9"),
    "text_city": ("#1f2a33", "#e3e8ec"),
    "text_town": ("#333d46", "#d0d7dd"),
    "text_suburb": ("#5b6670", "#9aa6b0"),
    "text_house": ("#8a949e", "#75818b"),
    "pin_name": ("#a50e0e", "#f6aea9"),
    # The ring where a town is, far out: what is in it, and its edge
    "town": ("#ffffff", "#212a33"),
    "town_edge": ("#4a545e", "#b6c0c9"),
    "other_route": ("#b4cbf5", "#5b74a8"),
    "other_route_edge": ("#6d8fd0", "#3a4f7d"),
    # Where the cars are held up on them: the colours of the traffic, as pale as those ways are
    "other_slow": ("#f8cf9a", "#a5834d"),
    "other_slow_edge": ("#d3a263", "#6f5730"),
    "other_heavy": ("#f0a39d", "#a35c57"),
    "other_heavy_edge": ("#c96f68", "#6e3c38"),
    "other_standing": ("#c48d8a", "#7d3f3b"),
    "other_standing_edge": ("#94615e", "#522826"),
    "other_walk": ("#9ba0a6", "#7d858d"),
    "shield": ("#ffffff", "#3a454d"),
    "shield_edge": ("#9aa3ad", "#5b6771"),
    "shield_text": ("#2c353d", "#e3e8ec"),
    "junction": ("#4a545e", "#6b7781"),
    "junction_edge": ("#3d4751", "#8b99a7"),
}

# Road numbers. Motorways have white on blue, the A roads that are trunk roads yellow on green, as on the
# signs along them. The same by day and by night: (the sign, its edge, the letters)
MOTORWAY_SHIELD = ("2b6fc2", "1f55a0", "#ffffff")
TRUNK_SHIELD = ("1f7a4d", "165c39", "#ffd84d")

# The kinds of places, told apart by colour as in Google Maps: the sign, the name by day and by night
KINDS = {
    "food": ("f29d38", "#b5651a", "#f6b56b"),
    "shop": ("4a8bf5", "#2c62c4", "#8fb7fa"),
    "health": ("ee675c", "#c0392f", "#f59a92"),
    "lodging": ("f06fa0", "#c2417a", "#f7a3c3"),
    "sight": ("12b5cb", "#0b7f90", "#6fd3e0"),
    "outdoors": ("34a853", "#1e7a3a", "#7fcf95"),
    "civic": ("7c8dd9", "#5262b8", "#aab5ec"),
    "transit": ("3f7ee8", "#2a5cb8", "#8fb4f6"),
    "other": ("7b8794", "#5b6670", "#aab4be"),
}

# The classes of the poi layer by kind. A class that is in none of these lists stays off the map: gates,
# bollards, bins and the like.
# Landmarks show from far out; the everyday ones by their rank among their neighbours; the late ones only
# close up.
SIGHTS = {
    "sight": ["museum", "castle", "zoo", "aquarium", "amusement_park", "stadium"],
}
LANDMARKS = {
    "sight": ["attraction", "theatre"],
    "outdoors": ["park", "golf"],
}
INSTITUTIONS = {
    "health": ["hospital"],
    "civic": ["college"],
}
EVERYDAY = {
    "food": ["restaurant", "fast_food", "cafe", "bar", "beer", "ice_cream", "bakery"],
    "shop": ["shop", "grocery", "clothing_store", "butcher", "music", "gift", "laundry", "hairdresser",
             "alcohol_shop", "car", "bicycle"],
    "health": ["pharmacy", "doctors", "dentist", "veterinary"],
    "lodging": ["lodging", "campsite"],
    "sight": ["cinema", "monument", "library", "art_gallery"],
    "outdoors": ["garden", "playground", "swimming", "sports_centre", "dog_park", "cemetery"],
    "civic": ["bank", "post", "fuel", "police", "fire_station", "town_hall", "school", "embassy"],
    "other": ["place_of_worship"],
}
LATE = {
    "civic": ["atm", "parking", "bicycle_rental", "toilets", "drinking_water", "office", "information"],
    "outdoors": ["picnic_site", "pitch"],
}
# Of the everyday ones those that somebody may be looking for while they look at the map: the others come half as often
LIVELY = [*EVERYDAY["food"], "shop", "grocery", "clothing_store", "butcher", "music", "gift", "alcohol_shop", "bicycle", "lodging",
          "cinema", "library", "art_gallery"]
# From which zoom how many of the everyday places have a sign: about as many on a screen at each, some ten, and all of them close up. By chance,
# with better odds for those that the tiles rank first in their square of the map (its side is 200 dp at zoom 14): the odds are "much" to the rank,
# so in a square with a thousand places there are hardly more signs than in one with a hundred. By rank alone it does not go: the tiles rank by kind,
# the restaurants last, and Soho was empty until one stood in the street.
# (name of the layer, zoom, much, dp that stay free around a sign)
EVERYDAY_SHOW = [
    ("poi-first", 14.4, 0.7, 14),
    ("poi-mid", 15, 2.2, 12),
    ("poi-low", 15.5, 5, 10),
    ("poi-soon", 16, 14, 8),
    ("poi-more", 16.6, 30, 6),
    ("poi-rest", 17.5, None, 2),
]
# Those that come next, and those that find no room for a sign, are dots in the colour of their kind, as in Google Maps: how many from which zoom on
DOTS_SHOW = (15, 8, 16, 30, 17, 500)
DOT_ROOM = 8
STATIONS = ["railway", "airport", "aerialway"]
# A river has one at every other bend: they come later than the stations, and in lighter letters
PIERS = ["ferry_terminal", "harbor"]
STOPS = ["bus", "entrance"]
# From this zoom on the name of a town stands on the town. Further out it stands beside a ring, which tells where the town is
NEAR_TOWNS = 9.5
# The tiles have these in one class with the hospitals and put that class before all others, so that a town was full of them
# before a museum showed: they are everyday places, and late ones
CLINICS = ["clinic", "nursing_home"]
# A place that the app tells is well known has a sign of its own ("poi-known"), and the tiles do without theirs from the zoom where that shows.
# The app writes the numbers of those places in place of this condition, which lets all pass: KnownSigns, EngineHost.readStyle
NOTHING_LEFT_OUT = ["match", ["id"], [0], False, True]
# Subclasses that stay off the map whatever their class
NOT_SHOWN = ["post_box", "artwork", "map", "guidepost", "board", "terminal", "bbq", "dormitory"]

NAME = ["coalesce", ["get", "name:latin"], ["get", "name"]]
# Towns and countries in English where they have such a name
PLACE_NAME = ["coalesce", ["get", "name_en"], ["get", "name:latin"], ["get", "name"]]

LINE = ["match", ["geometry-type"], ["LineString", "MultiLineString"], True, False]
AREA = ["match", ["geometry-type"], ["Polygon", "MultiPolygon"], True, False]
POINT = ["match", ["geometry-type"], ["Point", "MultiPoint"], True, False]
ON_GROUND = ["match", ["get", "brunnel"], ["bridge", "tunnel"], False, True]
IN_TUNNEL = ["==", ["get", "brunnel"], "tunnel"]
ON_BRIDGE = ["==", ["get", "brunnel"], "bridge"]
# Slip roads are narrower than the road they leave
RAMP = ["case", ["==", ["get", "ramp"], 1], 0.6, 1]


def kinds_of_classes():
    """The kind of each class of place that shows on the map."""
    kind_of_class = {}
    for group in (SIGHTS, LANDMARKS, INSTITUTIONS, EVERYDAY, LATE):
        for kind, classes in group.items():
            for name in classes:
                assert name not in kind_of_class, name
                kind_of_class[name] = kind
    for name in STATIONS + PIERS + STOPS:
        assert name not in kind_of_class, name
        kind_of_class[name] = "transit"
    return kind_of_class


def badge_of(kind):
    """The sign of a kind of place as the name of its image has it: its shape and its colour. A station is a square that lies on its
    place, the others are small pins that stand on theirs (EngineImages.place)."""
    return ("s/" if kind == "transit" else "p/") + KINDS[kind][0]


def one_of(key, values):
    return ["match", ["get", key], values, True, False]


def along(to_17, at_18, at_19, at_20):
    """How far apart, in dp, the repeats of a name or a sign along a line stand: [to_17] up to zoom 17, more
    from there. The tiles end at zoom 14: closer up the engine lays the same tile out larger, the whole of it and
    not what the screen shows, and with one distance it made twice as many repeats at each level, thousands in a
    town, each of them moved at each frame."""
    return ["interpolate", ["linear"], ["zoom"], 17, to_17, 18, at_18, 19, at_19, 20, at_20]


def widths(*stops, ramps=False, extra=0.0):
    """A line width in dp that grows with the zoom: zoom, width, zoom, width... [extra] is added to each."""
    out = ["interpolate", ["exponential", 1.5], ["zoom"]]
    for index, value in enumerate(stops):
        if index % 2 == 0:
            out.append(value)
        elif ramps:
            out.append(["+", ["*", RAMP, value], extra] if extra else ["*", RAMP, value])
        else:
            out.append(round(value + extra, 2))
    return out


# The lines of public transport, as thin as Google Maps has them: zoom, width in dp, zoom, width... The width grows evenly between two of these.
# And the edge on each side of a line in the colour of the map's paper, and how much of the map shows between two that run beside each other
TRANSIT = (9, 1.15, 11, 1.4, 16, 2.6, 19, 4)
TRANSIT_EDGE = 0.8
TRANSIT_GAP = 1.7


def transit_width(edge=0.0):
    """The width of a line of public transport, with an [edge] on each side."""
    return ["interpolate", ["linear"], ["zoom"], *[round(value + 2 * edge, 2) if index % 2 else value for index, value in enumerate(TRANSIT)]]


def transit_offset():
    """How far a line lies from the middle of its rails, in dp to the right of the way it runs: the feature's "side" times what a line takes."""
    return ["interpolate", ["linear"], ["zoom"],
            *[["*", ["get", "side"], round(value + TRANSIT_GAP, 2)] if index % 2 else value for index, value in enumerate(TRANSIT)]]


# name, its classes, name of the colour, widths of the road, zoom from which it shows, and its edge shows
ROADS = [
    ("service", ["service", "track"], "service", (15, 1.5, 16, 3, 18, 9, 20, 20), 15, 16),
    ("minor", ["minor", "busway"], "minor", (12, 0.5, 14, 2, 16, 6.5, 18, 18, 20, 40), 12, 14),
    ("tertiary", ["tertiary"], "tertiary", (10, 0.5, 12, 1.4, 14, 3.5, 16, 8.5, 18, 22, 20, 46), 10, 12.5),
    ("secondary", ["secondary"], "secondary", (9, 0.5, 12, 1.8, 14, 4, 16, 9, 18, 23, 20, 48), 9, 11.5),
    ("primary", ["primary"], "primary", (7, 0.6, 10, 1.5, 13, 3.2, 15, 8, 17, 16, 20, 54), 7, 10.5),
    ("trunk", ["trunk"], "trunk", (6, 0.7, 10, 1.8, 13, 3.6, 15, 8.5, 17, 17, 20, 56), 6, 9.5),
    ("motorway", ["motorway"], "motorway", (5, 0.8, 10, 2.2, 13, 4, 15, 9, 17, 18, 20, 60), 5, 9),
]
STREET = (14, 1.5, 16, 5, 18, 14, 20, 30)
FOOTPATH = (14, 0.6, 16, 1.4, 18, 3, 20, 6)
# How far apart the dots of a way on foot are, at the least, and how wide the app draws one (EngineImages), in dp
FOOTSTEP = 17
FOOTSTEP_DOT = 10


def make(night, satellite=False):
    """The style of the light map or of the dark one, or, [satellite], of the map over pictures from above: the
    dark map's names and signs, its roads as faint lines, and no ground, water or houses of its own."""
    def colour(name):
        # Over a picture the roads are faint white lines, whatever their rank
        if satellite and name in ("motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service",
                                  "pedestrian", "path", "rail"):
            return "#ffffff"
        return COLOURS[name][1 if night else 0]

    layers = []

    def add(layer_id, kind, source_layer=None, **parts):
        if satellite:
            # The picture shows the ground, the water and the houses, and the edges of the roads
            if kind in ("fill", "fill-extrusion") or layer_id.endswith("-edge") \
                    or layer_id in ("waterway", "pier-line"):
                return
            if kind == "line" and source_layer == "transportation" and not layer_id.startswith(("transit-", "cycle-")):
                parts["paint"] = {**parts.get("paint", {}), "line-opacity": 0.4}
                # Round ends that lie over each other would show as dots along a line one can see through
                parts["layout"] = {**parts.get("layout", {}), "line-cap": "butt"}
        layer = {"id": layer_id, "type": kind}
        if source_layer:
            layer["source"] = "openmaptiles"
            layer["source-layer"] = source_layer
        for key in ("source", "minzoom", "maxzoom", "filter", "layout", "paint"):
            if parts.get(key) is not None:
                layer[key] = parts[key]
        layers.append(layer)

    def fill(layer_id, source_layer, name, which=None, **parts):
        add(layer_id, "fill", source_layer, filter=which, paint={"fill-color": colour(name)}, **parts)

    def text(size, name, font=REGULAR, halo=1.4):
        return ({"text-font": font, "text-size": size},
                {"text-color": colour(name), "text-halo-color": colour("halo"), "text-halo-width": halo})

    round_line = {"line-cap": "round", "line-join": "round"}

    add("background", "background", paint={"background-color": colour("land")})
    if satellite:
        add("satellite", "raster", source="satellite")

    # ---- Land ----
    fill("landuse-residential", "landuse", "residential", ["==", ["get", "class"], "residential"], maxzoom=13)
    fill("landcover-farm", "landcover", "farm", ["==", ["get", "class"], "farmland"])
    fill("landcover-grass", "landcover", "grass", ["==", ["get", "class"], "grass"])
    fill("landcover-park", "landcover", "park",
         one_of("subclass", ["park", "garden", "recreation_ground", "village_green", "golf_course"]))
    fill("landcover-wood", "landcover", "wood", ["==", ["get", "class"], "wood"])
    fill("landcover-wetland", "landcover", "wetland", ["==", ["get", "class"], "wetland"])
    fill("landcover-ice", "landcover", "ice", ["==", ["get", "class"], "ice"])
    fill("landcover-sand", "landcover", "sand", ["==", ["get", "class"], "sand"])
    fill("landuse-industrial", "landuse", "industrial", one_of("class", ["industrial", "railway", "quarry"]))
    fill("landuse-school", "landuse", "school", one_of("class", ["school", "university", "college", "kindergarten"]))
    fill("landuse-hospital", "landuse", "hospital", ["==", ["get", "class"], "hospital"])
    fill("landuse-cemetery", "landuse", "cemetery", ["==", ["get", "class"], "cemetery"])
    fill("park", "park", "park", AREA)
    add("park-edge", "line", "park", filter=AREA, minzoom=12,
        paint={"line-color": colour("park_edge"), "line-width": 1})
    fill("landuse-pitch", "landuse", "pitch", one_of("class", ["pitch", "track", "playground", "stadium"]))

    # ---- Water ----
    add("waterway", "line", "waterway", filter=["!=", ["get", "brunnel"], "tunnel"], layout=round_line,
        paint={"line-color": colour("water"),
               "line-width": ["interpolate", ["exponential", 1.3], ["zoom"], 8, 0.6, 13, 1.6, 16, 4, 20, 14]})
    fill("water", "water", "water", ["!=", ["get", "brunnel"], "tunnel"])
    fill("pier", "transportation", "land", ["all", AREA, ["==", ["get", "class"], "pier"]])
    add("pier-line", "line", "transportation", filter=["all", LINE, ["==", ["get", "class"], "pier"]],
        paint={"line-color": colour("land"), "line-width": widths(14, 1, 17, 5, 20, 20)})

    # ---- Airports ----
    fill("aeroway-area", "aeroway", "aerodrome", AREA, minzoom=10)
    add("aeroway-runway", "line", "aeroway", minzoom=10, filter=["all", LINE, ["==", ["get", "class"], "runway"]],
        paint={"line-color": colour("runway"), "line-width": widths(10, 1.5, 14, 14, 18, 90)})
    add("aeroway-taxiway", "line", "aeroway", minzoom=12, filter=["all", LINE, ["==", ["get", "class"], "taxiway"]],
        paint={"line-color": colour("runway"), "line-width": widths(12, 0.8, 15, 4, 18, 22)})

    # ---- Buildings, under the roads as Google Maps has them ----
    add("building", "fill", "building", minzoom=14,
        paint={"fill-color": colour("building"), "fill-outline-color": colour("building_edge"),
               "fill-opacity": ["interpolate", ["linear"], ["zoom"], 14, 0, 14.6, 1]})

    # Where the shops and offices are, the ground and the houses are of a warmer tone, as in Google Maps
    add("landuse-busy", "fill", "landuse", filter=one_of("class", ["retail", "commercial"]),
        paint={"fill-color": colour("busy"), "fill-opacity": 0.06 if night else 0.22})

    # ---- Roads: tunnels, the ground, bridges. In each first every edge, then every road ----
    fill("road-area", "transportation", "pedestrian_area", ["all", AREA, ["==", ["get", "class"], "path"]])
    # Streets for people on foot are roads to look at, not paths
    street = ["all", LINE, ["==", ["get", "class"], "path"], ["==", ["get", "subclass"], "pedestrian"]]
    for place, where, opacity in (("tunnel", IN_TUNNEL, 0.55), ("road", ON_GROUND, 1), ("bridge", ON_BRIDGE, 1)):
        edge_layout = {"line-cap": "butt" if place == "bridge" else "round", "line-join": "round"}
        if place != "tunnel":
            add(f"{place}-street-edge", "line", "transportation", minzoom=15, filter=street + [where],
                layout=edge_layout,
                paint={"line-color": colour("pedestrian_edge"), "line-width": widths(*STREET, extra=1.6)})
        for name, classes, colour_name, width, minzoom, edge_zoom in ROADS:
            add(f"{place}-{name}-edge", "line", "transportation", minzoom=edge_zoom,
                filter=["all", LINE, where, one_of("class", classes)], layout=edge_layout,
                paint={"line-color": colour(colour_name + "_edge"), "line-opacity": opacity,
                       "line-width": widths(*width, ramps=True, extra=1.6)})
        if place != "tunnel":
            # Footpaths, steps and cycle paths. Not the ways inside buildings and stations
            add(f"{place}-path", "line", "transportation", minzoom=14,
                filter=["all", LINE, where, ["==", ["get", "class"], "path"],
                        one_of("subclass", ["footway", "path", "steps", "cycleway", "bridleway"]),
                        ["!=", ["get", "indoor"], 1]],
                layout=round_line,
                paint={"line-color": colour("path"), "line-opacity": 0.7, "line-width": widths(*FOOTPATH)})
            add(f"cycle-{place}", "line", "transportation", minzoom=12,
                filter=["all", LINE, where, ["==", ["get", "subclass"], "cycleway"]],
                layout={**round_line, "visibility": "none"},
                paint={"line-color": colour("cycleway"), "line-width": widths(12, 1, 15, 2, 18, 4, 20, 7)})
            add(f"{place}-street", "line", "transportation", minzoom=14, filter=street + [where],
                layout=round_line, paint={"line-color": colour("pedestrian"), "line-width": widths(*STREET)})
        for name, classes, colour_name, width, minzoom, edge_zoom in ROADS:
            add(f"{place}-{name}", "line", "transportation", minzoom=minzoom,
                filter=["all", LINE, where, one_of("class", classes)], layout=round_line,
                paint={"line-color": colour(colour_name), "line-opacity": opacity,
                       "line-width": widths(*width, ramps=True)})
        if place != "tunnel":
            add(f"{place}-rail", "line", "transportation", minzoom=9,
                filter=["all", LINE, where, ["==", ["get", "class"], "rail"]],
                paint={"line-color": colour("rail"), "line-width": widths(9, 0.5, 14, 1.2, 18, 3)})
            add(f"{place}-rail-ties", "line", "transportation", minzoom=15,
                filter=["all", LINE, where, ["==", ["get", "class"], "rail"]],
                paint={"line-color": colour("rail"), "line-dasharray": [0.25, 3],
                       "line-width": widths(15, 4, 18, 9)})
            add(f"{place}-tram", "line", "transportation", minzoom=13,
                filter=["all", LINE, where, ["==", ["get", "class"], "transit"]],
                paint={"line-color": colour("rail"), "line-width": widths(13, 0.5, 16, 1.2, 19, 2.5)})
    add("ferry", "line", "transportation", minzoom=8, filter=["all", LINE, ["==", ["get", "class"], "ferry"]],
        paint={"line-color": colour("ferry"), "line-dasharray": [3, 3], "line-width": 1})

    # ---- One-way streets: small arrows along them from close up, as Google Maps has them. Not on motorways,
    # where every carriageway is one, nor in tunnels, nor on the lanes of yards and car parks. The app draws
    # the arrow, which points the way the line of the tiles runs; "oneway" is -1 where the street runs against
    # that. Down here every name on the map is placed before them, and our lines cover them ----
    one_way = one_of("class", ["minor", "tertiary", "secondary", "primary", "trunk"])
    for layer_id, way, turn in (("road-oneway", 1, 0), ("road-oneway-back", -1, 180)):
        add(layer_id, "symbol", "transportation", minzoom=15,
            filter=["all", LINE, ["==", ["get", "oneway"], way], one_way, ["!", IN_TUNNEL]],
            layout={"symbol-placement": "line", "symbol-spacing": along(130, 170, 230, 300),
                    "icon-image": "oneway/" + colour("oneway")[1:], "icon-rotate": turn,
                    "icon-rotation-alignment": "map", "icon-padding": 6,
                    "icon-size": ["interpolate", ["linear"], ["zoom"], 15, 0.7, 18, 1, 20, 1.4]},
            paint={"icon-opacity": ["interpolate", ["linear"], ["zoom"], 15, 0, 15.4, 1]})

    # ---- The rails of the tiles, also those under the ground, where no map of OsmAnd's on the phone tells the lines: the app
    # shows these layers there when public transport is chosen in the layers sheet. The metro has a colour that tells it from a
    # road, and trams another. The map keeps its colours under them ----
    metro = ["match", ["get", "subclass"], ["subway", "monorail"], colour("metro"),
             ["tram", "light_rail"], colour("tram"), colour("transit")]
    for layer_id, of_class, tint, width in (
            ("transit-tiles-rail", "rail", colour("railway"), widths(8, 0.5, 13, 1, 17, 2)),
            ("transit-tiles-metro-under", "transit", colour("halo"), transit_width(TRANSIT_EDGE)),
            ("transit-tiles-metro", "transit", metro, transit_width())):
        add(layer_id, "line", "transportation", minzoom=8,
            filter=["all", LINE, ["==", ["get", "class"], of_class]],
            layout={**round_line, "visibility": "none"},
            paint={"line-color": tint, "line-width": width})

    # ---- Borders ----
    add("boundary-region", "line", "boundary", minzoom=5,
        filter=["all", ["==", ["typeof", ["get", "admin_level"]], "number"], [">=", ["get", "admin_level"], 3],
                ["<=", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]],
        paint={"line-color": colour("boundary"), "line-dasharray": [2, 2], "line-width": 0.8})
    add("boundary-country", "line", "boundary",
        filter=["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]], layout=round_line,
        paint={"line-color": colour("boundary"), "line-width": widths(1, 0.6, 5, 1.2, 10, 2)})

    # ---- Buildings as they stand, for a map that leans back: the app shows this layer then (EngineHost). Over
    # the roads, and under our lines, so that no house hides the route ----
    add("building-3d", "fill-extrusion", "building", minzoom=15, filter=["!=", ["get", "hide_3d"], True],
        layout={"visibility": "none"},
        paint={"fill-extrusion-color": colour("building_3d"), "fill-extrusion-opacity": 0.8,
               "fill-extrusion-height": ["interpolate", ["linear"], ["zoom"], 15, 0,
                                         15.6, ["coalesce", ["get", "render_height"], 6]],
               "fill-extrusion-base": ["interpolate", ["linear"], ["zoom"], 15, 0,
                                       15.6, ["coalesce", ["get", "render_min_height"], 0]]})

    # ---- The outline of the place that is open, where OsmAnd's maps know its shape, in the red of its pin: over
    # the houses, and under every line and name. A shape that is not closed is a line without an inside ----
    outline = {"source": "mapsand-outline"}
    add("mapsand-outline-inside", "fill", filter=["==", ["geometry-type"], "Polygon"], **outline,
        paint={"fill-color": colour("outline"), "fill-opacity": 0.08})
    add("mapsand-outline", "line", filter=LINE, **outline, layout=round_line,
        paint={"line-color": colour("outline"), "line-width": widths(12, 1, 16, 1.8)})

    # ---- Public transport lines each in its own colour, when chosen in the layers sheet. The tiles know the
    # rails, not whose they are: the app tells these from OsmAnd's maps, each with a colour for the day and one for
    # the night. Railways that are no city's own have none, and are thin and grey under the others ----
    # Lines of one corridor lie side by side: the app gives each its place beside the middle of the track
    # ("side": -0.5 and 0.5 for two lines, -1, 0 and 1 for three), to the right of the way the feature runs
    # (EngineTransit)
    add("transit-lines-rail", "line", source="mapsand-transit", filter=["==", ["get", "kind"], "rail"],
        layout={**round_line, "visibility": "none"},
        paint={"line-color": colour("railway"), "line-width": widths(8, 0.5, 12, 0.9, 15, 1.4, 18, 2.4)})
    for layer_id, tint, width in (("transit-lines-under", colour("halo"), transit_width(TRANSIT_EDGE)),
                                  ("transit-lines", ["to-color", ["get", "night" if night else "colour"]], transit_width())):
        add(layer_id, "line", source="mapsand-transit", filter=["!=", ["get", "kind"], "rail"],
            layout={**round_line, "visibility": "none"},
            paint={"line-color": tint, "line-width": width, "line-offset": transit_offset()})

    # ---- The tracks (GPX) that show, each in the colour and width that OsmAnd's layer of tracks tells
    # ("width": from close up), solid, dashed or dotted, under the routes and the names. With arrows along them
    # where the track asks for some ----
    width = ["get", "width"]
    track = {"source": "mapsand-tracks", "layout": round_line}
    track_line = {"line-color": ["to-color", ["get", "colour"]],
                  "line-width": ["interpolate", ["linear"], ["zoom"], 5, ["max", 1.2, ["*", 0.4, width]],
                                 11, ["max", 1.5, ["*", 0.7, width]], 15, width]}
    add("mapsand-track", "line", filter=["==", ["get", "kind"], "solid"], **track, paint=track_line)
    add("mapsand-track-dashed", "line", filter=["==", ["get", "kind"], "dashed"], **track,
        paint={**track_line, "line-dasharray": [0.75, 1.9]})
    add("mapsand-track-dotted", "line", filter=["==", ["get", "kind"], "dotted"], **track,
        paint={**track_line, "line-dasharray": [0.01, 1.6]})
    add("mapsand-track-arrow", "symbol", source="mapsand-tracks", minzoom=11, filter=["has", "arrow"],
        layout={"symbol-placement": "line", "symbol-spacing": 70, "icon-image": ["concat", "arrow/", ["get", "arrow"]],
                "icon-size": 0.8, "icon-rotation-alignment": "map", "icon-allow-overlap": True,
                "icon-ignore-placement": True})
    add("mapsand-track-end", "symbol", source="mapsand-tracks", minzoom=6, filter=["==", ["get", "kind"], "end"],
        layout={"icon-image": ["get", "image"], "icon-allow-overlap": True, "icon-ignore-placement": True})

    # What is walked is dots, as in Google Maps. Images along the line and not a dashed line: that begins anew in every
    # tile, and has a dot cut in half where two of them meet. The app draws the image (EngineImages)
    # The engine sets them once for each whole step of the zoom, and until the next one they stand up to twice as far apart. So
    # there are three rows of them, closer and closer, and each shows for a third of the step
    def footsteps(layer_id, source, kind, fill):
        for third in range(3):
            apart = FOOTSTEP / 2 ** (third / 3)
            # Where less than a quarter of that would be free between two of them, the engine takes a dot and a quarter of it
            spacing = apart if apart * 3 / 4 >= FOOTSTEP_DOT else 4 * (apart - FOOTSTEP_DOT)
            shows = ["step", ["zoom"], 0]
            for step in range(3, 23):
                shows += [round(step + third / 3, 3), 1] + ([round(step + (third + 1) / 3, 3), 0])
            add(layer_id + ("", "-closer", "-closest")[third], "symbol", source=source, filter=["==", ["get", "kind"], kind],
                layout={"symbol-placement": "line", "symbol-spacing": round(spacing, 1),
                        # Of a constant the engine wants the text itself: it does not take an expression without any data
                        "icon-image": f"step/{fill}/{colour('halo')}" if isinstance(fill, str) else ["concat", "step/", fill, "/" + colour("halo")],
                        "icon-padding": 0,
                        "icon-rotation-alignment": "map", "icon-allow-overlap": True, "icon-ignore-placement": True},
                paint={"icon-opacity": shows})

    # ---- Our lines: the other routes of a trip in a light blue, a public transport journey in its lines' colours ----
    # Under every name on the map, as Google Maps has routes
    lines = {"source": "mapsand-lines", "layout": round_line}

    def by_traffic(part=""):
        """The colour of another way, or of a stretch of one where the cars are held up: those are told after the ways, and so lie over them."""
        held = [value for flow in ("slow", "heavy", "standing") for value in ("other-" + flow, colour(f"other_{flow}{part}"))]
        return ["match", ["get", "kind"], *held, colour("other_route" + part)]

    others = one_of("kind", ["other", "other-slow", "other-heavy", "other-standing"])
    add("mapsand-route-other-edge", "line", filter=others, **lines, paint={"line-color": by_traffic("_edge"), "line-width": 8})
    add("mapsand-route-other", "line", filter=others, **lines, paint={"line-color": by_traffic(), "line-width": 5})
    footsteps("mapsand-route-other-foot", "mapsand-lines", "other-foot", colour("other_walk"))
    footsteps("mapsand-walk", "mapsand-lines", "walk", ["get", "colour"])
    add("mapsand-ride-edge", "line", filter=["==", ["get", "kind"], "ride"], **lines,
        paint={"line-color": ["to-color", ["get", "edge"]], "line-width": widths(13, 7, 15, 10)})
    add("mapsand-ride", "line", filter=["==", ["get", "kind"], "ride"], **lines,
        paint={"line-color": ["to-color", ["get", "colour"]], "line-width": widths(13, 5, 15, 8)})

    # The route itself, over the others. In two sources: what lies far ahead is told once, the stretch the phone
    # is on anew as it moves (EngineRoute). The edges lie under both, so no edge crosses where the two meet
    parts = [("", {"source": "mapsand-route", "layout": round_line}),
             ("-near", {"source": "mapsand-route-near", "layout": round_line})]
    for part, route in parts:
        add("mapsand-route" + part + "-edge", "line", filter=["==", ["get", "kind"], "route"], **route,
            paint={"line-color": ["to-color", ["get", "edge"]], "line-width": widths(8, 7, 12, 9, 16, 11, 20, 15.5)})
    # From the door to the road and from the road to the door: small dots in grey, no part of what one rides
    for part, route in parts:
        add("mapsand-route" + part + "-walk", "line", filter=["==", ["get", "kind"], "walk"], **route,
            paint={"line-color": colour("other_walk"), "line-width": 4, "line-dasharray": [0.01, 2]})
    for part, route in parts:
        add("mapsand-route" + part + "-line", "line", filter=["==", ["get", "kind"], "route"], **route,
            paint={"line-color": ["to-color", ["get", "colour"]], "line-width": widths(8, 3.5, 12, 5.5, 16, 7.5, 20, 12)})
    for part, route in parts:
        footsteps("mapsand-route" + part + "-foot", route["source"], "foot", ["get", "colour"])
    # The arrows at the turns of the route, white on its line: a line through the turn, and a head where it
    # ends, turned the way the route goes on (EngineRoute.showTurns). From near by only: where the map shows all
    # of a way in a town one of them reaches the next, and the route is a white line with a blue edge
    turns = {"source": "mapsand-turns", "minzoom": 14}
    # On foot the way is a row of dots, and white would be lost between them: there the arrow has an edge
    add("mapsand-turn-edge", "line", filter=["all", ["==", ["get", "kind"], "turn"], ["!=", ["get", "edge"], ["get", "colour"]]],
        **turns, layout=round_line, paint={"line-color": ["to-color", ["get", "edge"]], "line-width": widths(8, 3.5, 12, 5.5, 16, 7.5, 20, 12)})
    add("mapsand-turn", "line", filter=["==", ["get", "kind"], "turn"], **turns, layout=round_line,
        paint={"line-color": "#ffffff", "line-width": widths(8, 1.4, 12, 2.2, 16, 3, 20, 4.8)})
    add("mapsand-turn-head", "symbol", filter=["==", ["get", "kind"], "head"], **turns,
        layout={"icon-image": ["get", "image"], "icon-anchor": "bottom", "icon-rotate": ["get", "turn"],
                "icon-rotation-alignment": "map", "icon-allow-overlap": True, "icon-ignore-placement": True,
                "icon-size": ["interpolate", ["exponential", 1.5], ["zoom"], 8, 0.47, 12, 0.73, 16, 1, 20, 1.6]})

    # ---- The kinds of places chosen to show on the map (OsmAnd's "POI overlay", bicycle parking say): every one
    # of them a small dot in its colour, under the names, whatever stands near it. Where the map has room, one
    # is a sign with its icon as well ("mapsand-poi", the least of the names) ----
    add("mapsand-poi-dot", "circle", source="mapsand-pois",
        paint={"circle-color": ["to-color", ["get", "colour"]],
               "circle-radius": ["interpolate", ["linear"], ["zoom"], 10, 1.5, 14, 2.5, 17, 4],
               "circle-stroke-color": "#ffffff",
               "circle-stroke-width": ["interpolate", ["linear"], ["zoom"], 12, 0.5, 16, 1.2]})

    # ---- The single stops of public transport that OsmAnd's layer of them shows (from close up, or those of
    # a line chosen at a stop): each a dot in the colour of the map's own signs of stations. A stop of buses
    # is a small sign as well where there is room ("mapsand-stop", among the names) ----
    add("mapsand-stop-dot", "circle", source="mapsand-stops",
        paint={"circle-color": "#" + KINDS["transit"][0],
               "circle-radius": ["interpolate", ["linear"], ["zoom"], 10, 2, 16, 3, 18, 4.5],
               "circle-stroke-color": "#ffffff",
               "circle-stroke-width": 1})

    # ---- What the signs of places look like, and which place has which ----
    kind_of_class = kinds_of_classes()
    by_kind = {}
    for name, kind in kind_of_class.items():
        by_kind.setdefault(kind, []).append(name)

    def by_class(value):
        """[value] of the kind that a place of the tiles is, by its class."""
        return ["match", ["get", "class"], *[part for kind, classes in by_kind.items() for part in (classes, value(kind))], value("other")]

    def by_known_kind(value):
        """[value] of the kind that the app tells of a place."""
        return ["match", ["get", "class"], *[part for kind in KINDS if kind != "transit" for part in (kind, value(kind))], value("other")]

    def name_of(kind):
        return KINDS[kind][2 if night else 1]

    def dot_of(kind):
        return "dot/" + KINDS[kind][0]

    # No symbol-sort-key on these layers: with one the engine draws the signs of each rank of each tile by
    # themselves, and a tile of a city centre has hundreds of ranks. That made some 2600 drawings of each frame
    # where 24 do. Without it the signs of a layer take their room in the order of the tile, which is the tiles'
    # own order of importance (the kind of place first, then its rank); the layers are the bands of rank.
    # And the lines of a name are set one way, to the left: with "auto" the engine sets every name of more than
    # one line three times over, for the sides it may stand on, and it writes the letters of all the names of a
    # tile anew at each frame. The few landmarks and stations keep "auto"
    poi_layout = {
        "icon-image": ["concat", "poi/", by_class(badge_of), "/", ["coalesce", ["get", "subclass"], ""], "/", ["get", "class"]],
        "text-field": NAME, "text-font": REGULAR, "text-size": 12, "text-max-width": 8,
        "text-justify": "left", "text-optional": True, "text-padding": 2,
    }
    square_layout = {**poi_layout, "text-variable-anchor": ["left", "right", "top", "bottom"], "text-radial-offset": 1.15, "icon-padding": 3}
    # The name stands beside the head of the pin, which is 15.6 dp over the place, or under its foot, or over it. In ems of the text
    pin_layout = {**poi_layout, "icon-anchor": "bottom", "icon-padding": 2,
                  "text-variable-anchor-offset": ["left", [1.24, -1.3], "right", [-1.24, -1.3], "top", [0, 0.15], "bottom", [0, -2.4]]}
    by_side = {"text-justify": "auto"}
    poi_paint = {"text-color": by_class(name_of), "text-halo-color": colour("halo"), "text-halo-width": 1.3}
    shown = ["!", one_of("subclass", NOT_SHOWN)]
    named = ["has", "name"]

    def classes_of(*groups):
        return one_of("class", [name for group in groups for classes in group.values() for name in classes])

    # A place's number in OpenStreetMap is as good as a die: times its rank it is lower than "much" as often as that is to one
    sides = 997
    die = ["*", ["%", ["floor", ["/", ["id"], 10]], sides], ["get", "rank"]]
    lively = one_of("class", LIVELY)

    def by_chance(*much):
        """See EVERYDAY_SHOW. More than one: much, then zoom, much, zoom, much... from which it is that many."""
        def odds(share):
            values = [value if index % 2 else round(value * sides * share) for index, value in enumerate(much)]
            return values[0] if len(values) == 1 else ["step", ["zoom"], *values]
        return ["<", die, ["case", lively, odds(1), odds(0.5)]]

    def poi(layer_id, minzoom, *which, layout=square_layout, **more):
        add(layer_id, "symbol", "poi", minzoom=minzoom, filter=["all", POINT, shown, *which], layout={**layout, **more}, paint=poi_paint)

    def place(layer_id, minzoom, *which, **more):
        poi(layer_id, minzoom, *which, NOTHING_LEFT_OUT, layout=pin_layout, **more)

    def known(layer_id, minzoom, *which):
        """What everybody knows around here, by the app: the kind of each place, OsmAnd's icon for it, and the zoom from which it shows."""
        add(layer_id, "symbol", source="mapsand-known", minzoom=minzoom, filter=["all", *which, ["<=", ["get", "from"], ["zoom"]]],
            layout={**pin_layout, **by_side, "text-field": ["get", "name"],
                    "icon-image": ["concat", "poi/", by_known_kind(badge_of), "/", ["get", "icon"], "/chosen"]},
            paint={**poi_paint, "text-color": by_known_kind(name_of)})

    # ---- Names. A later layer is placed first: the more important a name, the further down this list ----
    # The dots of places have what room all the names leave
    everyday = [classes_of(EVERYDAY), named]
    add("poi-dot", "symbol", "poi", minzoom=DOTS_SHOW[0], filter=["all", POINT, shown, *everyday, by_chance(*DOTS_SHOW[1:]), NOTHING_LEFT_OUT],
        layout={"icon-image": by_class(dot_of), "icon-padding": DOT_ROOM})
    add("poi-known-dot", "symbol", source="mapsand-known", minzoom=DOTS_SHOW[0], filter=[">", ["get", "from"], ["zoom"]],
        layout={"icon-image": by_known_kind(dot_of), "icon-padding": DOT_ROOM})

    layout, paint = text(11, "text_house", halo=1)
    add("housenumber", "symbol", "housenumber", minzoom=17.5,
        layout={**layout, "text-field": ["get", "housenumber"], "text-padding": 4}, paint=paint)

    # The chosen kinds of places as signs with their icons: they take the room that all the map's own names
    # and places leave them, and go before the numbers of houses only. A little smaller than the map's own
    # signs until the map is close. Each is a dot on the map in any case ("mapsand-poi-dot")
    layout, paint = text(11, "text_minor")
    add("mapsand-poi", "symbol", source="mapsand-pois", minzoom=14,
        layout={**layout, "icon-image": ["get", "image"], "icon-padding": 2,
                "icon-size": ["interpolate", ["linear"], ["zoom"], 14, 0.65, 17, 0.86],
                "text-field": ["coalesce", ["get", "name"], ""],
                "text-variable-anchor": ["left", "right", "top", "bottom"], "text-radial-offset": 1.05,
                "text-justify": "left", "text-max-width": 8, "text-optional": True},
        paint=paint)
    # The stops that have an icon (those of buses) as small signs, in the colour and the shape of the map's own
    # signs of stations: they take their room before the chosen kinds of places and after all the map's own
    # names. The app names the icon, and the image is one of the signs it draws (EngineImages).
    # From where OsmAnd's stops begin: at its zoom 16, which it rounds to, so half a zoom before our 15. The
    # map's own signs of bus stops, with their names, come later ("poi-stops") and take the room of these
    add("mapsand-stop", "symbol", source="mapsand-stops", minzoom=14.5, filter=["has", "icon"],
        layout={"icon-image": ["concat", "poi/s/" + KINDS["transit"][0] + "/", ["get", "icon"], "/chosen"],
                "icon-padding": 2,
                "icon-size": ["interpolate", ["linear"], ["zoom"], 14.5, 0.48, 15, 0.52, 16.5, 0.7, 18, 0.78]})

    layout, paint = text(["interpolate", ["linear"], ["zoom"], 10, 11, 16, 13], "water_text", ITALIC)
    add("waterway-name", "symbol", "waterway", minzoom=12, filter=LINE,
        layout={**layout, "text-field": NAME, "symbol-placement": "line", "symbol-spacing": 400,
                "text-letter-spacing": 0.1}, paint=paint)
    add("water-name-line", "symbol", "water_name", filter=LINE,
        layout={**layout, "text-field": PLACE_NAME, "symbol-placement": "line", "symbol-spacing": 400,
                "text-letter-spacing": 0.1}, paint=paint)
    add("water-name", "symbol", "water_name", filter=POINT,
        layout={**layout, "text-field": PLACE_NAME, "text-max-width": 6, "text-letter-spacing": 0.1},
        paint=paint)

    def road_names(layer_id, which, minzoom, size, colour_name):
        layout, paint = text(size, colour_name)
        add(layer_id, "symbol", "transportation_name", minzoom=minzoom, filter=["all", LINE, which],
            layout={**layout, "text-field": NAME, "symbol-placement": "line",
                    "symbol-spacing": along(350, 450, 600, 800),
                    "text-rotation-alignment": "map", "text-letter-spacing": 0.02, "text-max-angle": 30},
            paint=paint)

    road_names("road-name-path", ["all", ["==", ["get", "class"], "path"], ["!=", ["get", "indoor"], 1]],
               16, 11, "text_minor")
    road_names("road-name-minor", one_of("class", ["minor", "service", "track"]), 14.5,
               ["interpolate", ["linear"], ["zoom"], 14.5, 10.5, 17, 13], "text_minor")
    road_names("road-name-major", one_of("class", ["primary", "secondary", "tertiary", "trunk", "motorway"]),
               11.5, ["interpolate", ["linear"], ["zoom"], 11.5, 11, 17, 14], "text_major")

    # Road numbers on a sign that the app draws, as wide as the number is long
    is_motorway = ["any", one_of("network", ["gb-motorway", "ie-motorway", "us-interstate"]),
                   ["all", ["==", ["get", "network"], "road"], ["==", ["get", "class"], "motorway"]]]
    is_trunk = ["any", one_of("network", ["gb-trunk", "ie-national"]),
                ["all", ["==", ["get", "network"], "road"], ["==", ["get", "class"], "trunk"]]]
    plain = (colour("shield")[1:], colour("shield_edge")[1:], colour("shield_text"))

    def by_road(index):
        return ["case", is_motorway, MOTORWAY_SHIELD[index], is_trunk, TRUNK_SHIELD[index], plain[index]]

    add("road-shield", "symbol", "transportation_name", minzoom=8,
        filter=["all", LINE, ["has", "ref"], ["<=", ["get", "ref_length"], 6],
                one_of("class", ["motorway", "trunk", "primary", "secondary"])],
        layout={"icon-image": ["concat", "shield/", by_road(0), "/", by_road(1), "/",
                               ["to-string", ["get", "ref_length"]]],
                "text-field": ["get", "ref"], "text-font": BOLD, "text-size": 10.5,
                "icon-rotation-alignment": "viewport", "text-rotation-alignment": "viewport",
                "symbol-placement": "line", "icon-padding": 8,
                "symbol-spacing": ["interpolate", ["linear"], ["zoom"], 8, 250, 14, 500]},
        paint={"text-color": by_road(2)})

    # The junctions of motorways and trunk roads by their numbers, white on a dark sign: a driver is told to
    # leave at junction 15. Each carriageway has its own, so from further off one of the two makes room
    add("road-junction", "symbol", "transportation_name", minzoom=11,
        filter=["all", POINT, ["==", ["get", "subclass"], "junction"], ["has", "ref"],
                ["<=", ["get", "ref_length"], 4], one_of("class", ["motorway", "trunk"])],
        layout={"icon-image": ["concat", "junction/" + colour("junction")[1:] + "/" + colour("junction_edge")[1:]
                               + "/", ["to-string", ["get", "ref_length"]]],
                "text-field": ["get", "ref"], "text-font": BOLD, "text-size": 10.5, "icon-padding": 10},
        paint={"text-color": "#ffffff"})

    # ---- Places. The least important first: a later layer takes its room on the map before an earlier one ----
    # Summits: those that are high from further out, the rest close up.
    # In the green of the outdoors, and places to tap like the others
    peaks = ["all", POINT, one_of("class", ["peak", "volcano"]), named]
    peak_layout = {**pin_layout,
                   "icon-image": ["concat", "poi/" + badge_of("outdoors") + "//", ["get", "class"]]}
    peak_paint = {**poi_paint, "text-color": KINDS["outdoors"][2 if night else 1]}
    high = [">=", ["coalesce", ["get", "ele"], 0], 150]
    add("poi-peak", "symbol", "mountain_peak", minzoom=15, filter=[*peaks, ["!", high]],
        layout=peak_layout, paint=peak_paint)
    add("poi-peak-top", "symbol", "mountain_peak", minzoom=11.5, filter=[*peaks, high],
        layout=peak_layout, paint=peak_paint)
    place("poi-late", 17, classes_of(LATE))
    clinic = one_of("subclass", CLINICS)
    for index in reversed(range(len(EVERYDAY_SHOW))):
        layer_id, minzoom, much, room = EVERYDAY_SHOW[index]
        which = [by_chance(much)] if much else []
        if index > 0:
            which.append(["!", by_chance(EVERYDAY_SHOW[index - 1][2])])
        place(layer_id, minzoom, *everyday, *which, **{"icon-padding": room})
    # Everyday places too (CLINICS), whatever the tiles say
    place("poi-clinic", 16.5, clinic, named, **{"icon-padding": 8})
    room = {"icon-padding": 12}
    # Hospitals, parks and sights before the everyday places, the first of each square of the map before the others. In a town that is on the phone
    # these are what hardly anybody knows: the app tells of the best-known ones
    hospital, park = ["==", ["get", "subclass"], "hospital"], ["==", ["get", "class"], "park"]
    first = ["<=", ["get", "rank"], ["case", park, 10, hospital, 2, 3]]
    great = classes_of(SIGHTS, LANDMARKS, INSTITUTIONS)
    place("poi-landmark", 15.2, great, named, ["!", clinic], ["!", first], **by_side, **room)
    place("poi-landmark-top", 14, great, named, ["!", clinic], first, **by_side, **room)
    # Stations are small signs from far out, without their names until these have room, as in Google Maps. No tram stops there
    add("poi-stations-small", "symbol", "poi", minzoom=12, maxzoom=14,
        filter=["all", POINT, shown, one_of("class", STATIONS), ["!=", ["get", "subclass"], "tram_stop"]],
        layout={"icon-image": poi_layout["icon-image"], "icon-padding": 0,
                "icon-size": ["interpolate", ["linear"], ["zoom"], 12, 0.5, 14, 0.8]})
    # A stop on each side of the street: small signs at first, and their names close up
    poi("poi-stops", 16, one_of("class", STOPS), **{"text-size": 11, "text-field": ["step", ["zoom"], "", 17, NAME],
        "icon-size": ["interpolate", ["linear"], ["zoom"], 16, 0.65, 17.5, 0.9]})
    poi("poi-stations-pier", 14.5, one_of("class", PIERS), named, **{"icon-padding": 8, "icon-size": ["interpolate", ["linear"], ["zoom"], 14.5, 0.7, 16.5, 1]})
    layout, paint = text(12, "text_major")
    add("airport-name", "symbol", "aerodrome_label", minzoom=9, filter=["has", "iata"],
        layout={**layout, "icon-image": "poi/s/" + KINDS["transit"][0] + "/aerodrome/airport",
                "text-field": PLACE_NAME, "text-max-width": 8, "text-variable-anchor": ["left", "right", "top"],
                "text-radial-offset": 1.05, "text-justify": "auto", "text-optional": True},
        paint=paint)

    def places(layer_id, which, minzoom, maxzoom, size, colour_name, font=REGULAR, **more):
        layout, paint = text(size, colour_name, font, 1.6)
        add(layer_id, "symbol", "place", minzoom=minzoom, maxzoom=maxzoom, filter=which,
            layout={**layout, "text-field": PLACE_NAME, "text-max-width": 8, **more}, paint=paint)

    def towns(layer_id, which, minzoom, maxzoom, *look, **more):
        """Far out the name is beside a ring where the town is, and from [NEAR_TOWNS] on it lies on the town."""
        places(layer_id + "-far", which, minzoom, NEAR_TOWNS, *look, **{
            "icon-image": "town/" + colour("town")[1:] + "/" + colour("town_edge")[1:], "icon-padding": 1,
            "text-variable-anchor": ["left", "right"], "text-radial-offset": 0.5, "text-justify": "auto"}, **more)
        places(layer_id, which, NEAR_TOWNS, maxzoom, *look, **more)

    # The names of countries, states and cities take their room by rank, the same in every tile, so that no
    # lesser town of one tile stands where a capital of the next should: those are a few ranks a tile. The
    # parts of a town have a rank each, some forty in the tile of a city centre, and with a symbol-sort-key the
    # engine draws each rank of each tile by itself, twice (see poi_layout). They, the villages and the towns
    # go by the order of the tile, which is the tiles' own order of importance, as the styles of OpenMapTiles
    # have it
    by_rank = {"symbol-sort-key": ["get", "rank"]}
    # The parts of a town are in small capitals set wide, as in Google Maps, so that they are read as areas and not as one more place. Such a
    # name makes room for a sign that stands in its middle, if there is some beside it
    aside = {"text-variable-anchor": ["center", "top", "bottom", "left", "right"], "text-radial-offset": 1.3,
             "text-padding": ["step", ["zoom"], 16, 12, 6, 14, 2]}
    part_of_town = {"text-transform": "uppercase", "text-letter-spacing": 0.1, **aside}
    places("place-neighbourhood", one_of("class", ["neighbourhood", "quarter"]),
           13, 17, ["interpolate", ["linear"], ["zoom"], 13, 9.5, 16, 11], "text_suburb", BOLD, **part_of_town)
    places("place-hamlet", one_of("class", ["hamlet", "isolated_dwelling"]),
           13, 17, ["interpolate", ["linear"], ["zoom"], 13, 11, 16, 13], "text_suburb", **aside)
    places("place-suburb", ["==", ["get", "class"], "suburb"], 10.5, 16,
           ["interpolate", ["linear"], ["zoom"], 11, 9.5, 15, 12], "text_suburb", BOLD, **part_of_town)
    places("place-village", ["==", ["get", "class"], "village"], 10, 16,
           ["interpolate", ["linear"], ["zoom"], 10, 11, 15, 14], "text_town")
    # The tiles rank a place within its square of the map, by its kind first: the Tower of London came after a clinic there. The app writes the
    # best known first. The engine gives the places of one tile their room, and then those of the next: so the few that all the world knows are a
    # layer of their own, or at the edge of a tile a theatre of one would stand where the British Museum of the other should
    known("poi-known", 13, [">", ["get", "from"], 12])
    known("poi-known-top", 11, ["<=", ["get", "from"], 12])
    # Where metro and railway have a station each under one name, a few steps apart, one of the two is enough until the map is close
    poi("poi-stations", 14, one_of("class", STATIONS), named, **{"text-size": 12.5, "text-font": BOLD, **by_side, "icon-padding": 12})
    towns("place-town", ["==", ["get", "class"], "town"], 7, 15,
          ["interpolate", ["linear"], ["zoom"], 7, 11, 10, 12, 13, 15], "text_town")
    places("place-state", one_of("class", ["state", "province"]), 4, 8, 11.5, "text_country",
           **{"text-transform": "uppercase", "text-letter-spacing": 0.12}, **by_rank)
    # Westminster is a city like London: the tiles rank from 1 to 10 what is known the world over, and the others from there on. Those have the
    # letters of a town. And a large name lies over what stands in the middle of its city, so it goes once the screen is within that
    city, great = ["==", ["get", "class"], "city"], ["<=", ["get", "rank"], 12]
    towns("place-city-lesser", ["all", city, ["!", great]], 5, 15,
          ["interpolate", ["linear"], ["zoom"], 6, 11.5, 10, 14, 12, 15.5], "text_town", BOLD)
    towns("place-city", ["all", city, great], 3, 13.3,
          ["interpolate", ["linear"], ["zoom"], 4, 12, 6, 14, 9, 17, 11, 22], "text_city", BOLD, **by_rank)
    places("place-country", ["==", ["get", "class"], "country"], 1, 8,
           ["interpolate", ["linear"], ["zoom"], 1, 10, 5, 16], "text_country", BOLD,
           **{"text-letter-spacing": 0.08}, **by_rank)
    places("place-continent", ["==", ["get", "class"], "continent"], 0, 2, 13, "text_country", BOLD,
           **{"text-transform": "uppercase", "text-letter-spacing": 0.15})

    # ---- The saved places: small pins like those of the map's own places, in the colour and with the picture of their list, and
    # with their names if the app gives them. They all show, one over the other where they are close; the map's own names make
    # room for them. The places along a track are drawn as they are, and under them. OsmAnd's map markers are such pins too ----
    layout, paint = text(12, "text_major")
    small = {"icon-image": ["get", "image"], "icon-allow-overlap": True, "icon-size": ["interpolate", ["linear"], ["zoom"], 7, 0.6, 12, 1]}
    # Those of a list can be in London, New York and Tokyo, and are to be seen together
    for places_of, least in (("mapsand-track-points", 5), ("mapsand-saved", 0)):
        add(places_of, "symbol", source=places_of, minzoom=least,
            layout={**pin_layout, **layout, **small, "text-field": ["step", ["zoom"], "", 11, ["coalesce", ["get", "name"], ""]]},
            paint=paint)
    add("mapsand-marker", "symbol", source="mapsand-markers", minzoom=2, layout={"icon-anchor": "bottom", **small})

    # ---- The places a search found: pins with names beside them, dots in a crowd. The app says which is which ----
    # They overlap one another as the app arranged them, and the map's own names make room for them. The app
    # writes the best match last, and "source" draws them in the order written, the last on top: a
    # symbol-sort-key would make the engine draw each of up to a thousand dots by itself
    pins = {"source": "mapsand-pins"}
    add("mapsand-pin-dot", "symbol", filter=["==", ["get", "look"], "dot"], **pins,
        layout={"icon-image": "mapsand-dot", "icon-allow-overlap": True, "symbol-z-order": "source"})
    layout, paint = text(13, "pin_name", halo=1.6)
    def on_side(right, left, below):
        """The side of its pin that a name stands on is where the app has found room for it (PinSpace)."""
        return ["match", ["get", "look"], "right", right, "left", left, below]

    add("mapsand-pin", "symbol", filter=one_of("look", ["pin", "right", "left", "below"]), **pins,
        layout={**layout, "icon-image": ["concat", "pin/", ["get", "icon"]], "icon-anchor": "bottom",
                "icon-allow-overlap": True, "text-field": ["get", "name"], "text-anchor": on_side("left", "right", "top"),
                # The middle of the head is 22.3 dp over the place, and its edge 12.5 beside that. In ems of the text
                "text-offset": on_side(["literal", [1.15, -1.72]], ["literal", [-1.15, -1.72]], ["literal", [0, 0]]),
                "text-justify": on_side("left", "right", "center"),
                "text-max-width": 40, "text-allow-overlap": True, "symbol-z-order": "source"},
        paint=paint)

    # ---- A journey by public transport: a ring where one gets on or off, with the name of the stop, a smaller one
    # where one only passes, and on each ride the name of the line, which the app draws ----
    journey = {"source": "mapsand-journey"}
    add("mapsand-journey-pass", "circle", filter=["==", ["get", "kind"], "pass"], minzoom=11, **journey,
        paint={"circle-radius": widths(11, 2.2, 13, 3, 15, 4.6), "circle-color": "#ffffff", "circle-stroke-color": "#1f1f1f",
               "circle-stroke-width": widths(11, 0.7, 15, 1.2)})
    add("mapsand-journey-stop", "circle", filter=["==", ["get", "kind"], "stop"], **journey,
        paint={"circle-radius": widths(13, 4.5, 15, 6.5), "circle-color": "#ffffff", "circle-stroke-color": "#1f1f1f",
               "circle-stroke-width": 2})
    add("mapsand-journey-line", "symbol", filter=["==", ["get", "kind"], "line"], **journey,
        layout={"icon-image": ["get", "image"], "icon-allow-overlap": True})
    layout, paint = text(13, "text_city", font=BOLD, halo=1.8)
    add("mapsand-journey-name", "symbol", filter=["all", ["==", ["get", "kind"], "stop"], ["has", "name"]], **journey,
        layout={**layout, "text-field": ["get", "name"], "text-variable-anchor": ["left", "right", "top", "bottom"],
                "text-radial-offset": 0.8, "text-justify": "auto", "text-max-width": 9},
        paint=paint)
    # Where it goes to, while somebody is on it: the directions have a pin of their own there
    add("mapsand-journey-goal", "symbol", filter=["==", ["get", "kind"], "goal"], **journey,
        layout={"icon-image": "pin/", "icon-anchor": "bottom", "icon-allow-overlap": True})

    # ---- How long each way to go takes, while a trip is planned: a bubble that the app draws, its tip on the
    # way. The app writes that of the route last, so it lies over the others ----
    add("mapsand-time", "symbol", source="mapsand-times",
        layout={"icon-image": ["get", "image"], "icon-anchor": ["get", "anchor"], "icon-allow-overlap": True,
                "symbol-z-order": "source"})

    # ---- Over all else the pin of the open place, where a route ends, which has the same, where it starts and the stops on it.
    # The name of the place is beside the head of its pin, which is 28 dp over it and 15 wide to each side ----
    layout, paint = text(14, "pin_name", halo=1.6)
    add("mapsand-mark", "symbol", source="mapsand-marks",
        layout={**layout, "icon-image": ["get", "icon"], "icon-anchor": ["get", "anchor"], "icon-allow-overlap": True,
                "symbol-sort-key": ["get", "order"],
                "text-field": ["coalesce", ["get", "name"], ""], "text-optional": True, "text-max-width": 9, "text-justify": "auto",
                "text-variable-anchor-offset": ["left", [1.32, -2], "right", [-1.32, -2], "top", [0, 0.2], "bottom", [0, -3.3]]},
        paint=paint)

    empty = {"type": "geojson", "data": {"type": "FeatureCollection", "features": []}}
    imagery = {"satellite": {"type": "raster", "tiles": [IMAGERY], "tileSize": 256, "minzoom": IMAGERY_ZOOMS[0],
                             "maxzoom": IMAGERY_ZOOMS[1]}} if satellite else {}
    return {
        "version": 8,
        "name": "Mapsand satellite" if satellite else "Mapsand dark" if night else "Mapsand light",
        "sources": {
            "openmaptiles": {"type": "vector", "tiles": [TILES], "minzoom": TILES_ZOOMS[0],
                             "maxzoom": TILES_ZOOMS[1]},
            **imagery,
            "mapsand-outline": empty,
            # Its signs find their room tile by tile, those of one tile by how well known they are: with large tiles close up as well there are few of these
            "mapsand-known": {**empty, "maxzoom": 14},
            "mapsand-pois": empty,
            "mapsand-stops": empty,
            "mapsand-lines": empty,
            "mapsand-transit": empty,
            "mapsand-route": empty,
            "mapsand-route-near": empty,
            "mapsand-turns": empty,
            "mapsand-tracks": empty,
            "mapsand-track-points": empty,
            "mapsand-saved": empty,
            "mapsand-markers": empty,
            "mapsand-pins": empty,
            "mapsand-journey": empty,
            "mapsand-times": empty,
            "mapsand-marks": empty,
        },
        "glyphs": GLYPHS,
        # For the buildings that stand: little between the sides in the light and those in the shade
        "light": {"anchor": "viewport", "intensity": 0.3},
        "layers": layers,
    }


def is_expression(value):
    return isinstance(value, list) and value and isinstance(value[0], str) and value[0] in (
        "concat", "case", "match", "get", "coalesce", "interpolate", "step", "to-color", "to-string", "+", "-", "*", "/", "min", "max")


def needs_data(value):
    if isinstance(value, list):
        return bool(value) and value[0] in ("get", "has", "id", "zoom", "geometry-type", "line-progress", "feature-state") or any(map(needs_data, value))
    return False


def check(style):
    """What a typing mistake here most likely breaks."""
    ids = [layer["id"] for layer in style["layers"]]
    assert len(ids) == len(set(ids)), "a layer id is there twice"
    for layer in style["layers"]:
        assert layer["type"] == "background" or layer["source"] in style["sources"], layer["id"]
        # See poi_layout: the engine draws each value of such a key in each tile by itself
        assert "symbol-sort-key" not in layer.get("layout", {}) \
            or layer["id"] in ("place-city", "place-city-far", "place-state", "place-country", "mapsand-mark"), layer["id"]
        # The engine drops a property that is an expression of constants alone, and tells it in the phone's log only
        for part in ("layout", "paint"):
            for name, value in layer.get(part, {}).items():
                assert not is_expression(value) or needs_data(value), f"{layer['id']}: {name} is an expression without data"
    assert "null" not in json.dumps(style), "a value is missing"


def signs():
    """The names of the images the app draws at its start, before the map asks for them (EngineSigns): the signs
    of the commonest kinds of places, which signs.tsv lists, and those behind the numbers of roads. The map asks
    for an image when a tile first needs it, a tile's worth at once, and the app draws them on its main thread:
    without these the first zoom into a town after the app was put on the phone stood still for some frames."""
    kind_of_class = kinds_of_classes()
    names = []
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "signs.tsv"), encoding="utf-8") as file:
        for line in file:
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            subclass, name = line.split("\t")
            assert name in kind_of_class, name
            names.append("poi/" + badge_of(kind_of_class[name]) + "/" + subclass + "/" + name)
    shields = [MOTORWAY_SHIELD[:2], TRUNK_SHIELD[:2]]
    for night in (0, 1):
        shields.append((COLOURS["shield"][night][1:], COLOURS["shield_edge"][night][1:]))
    for sign, edge in shields:
        for letters in range(1, 7):
            names.append(f"shield/{sign}/{edge}/{letters}")
    names += ["dot/" + sign for kind, (sign, *_) in KINDS.items() if kind != "transit"]
    assert len(names) == len(set(names)), "a name is there twice"
    return names


def main():
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "OsmAnd", "res-mine", "raw")
    if len(sys.argv) > 1:
        out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    for night, satellite, name in ((False, False, "mapsand_light.json"), (True, False, "mapsand_dark.json"),
                                   (True, True, "mapsand_satellite.json")):
        style = make(night, satellite)
        check(style)
        text = json.dumps(style, separators=(",", ":"), ensure_ascii=False)
        # The app looks for it by these letters (EngineHost.NOTHING_LEFT_OUT), in every layer of places but those of stations, stops and summits
        places = [layer for layer in style["layers"] if layer["id"].startswith("poi-") and layer.get("source-layer") == "poi"
                  and not layer["id"].startswith(("poi-stations", "poi-stops"))]
        assert text.count('["match",["id"],[0],false,true]') == len(places), "the app cannot leave the best-known places out of the tiles"
        with open(os.path.join(out, name), "w", encoding="utf-8") as file:
            file.write(text + "\n")
        print(f"{name}: {len(style['layers'])} layers")
    names = signs()
    with open(os.path.join(out, "mapsand_signs.txt"), "w", encoding="utf-8") as file:
        file.write("\n".join(names) + "\n")
    print(f"mapsand_signs.txt: {len(names)} names")


if __name__ == "__main__":
    main()
