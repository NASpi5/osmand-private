#!/bin/bash
# Compiles the search of the app, and the lab around it, for a computer: build.sh <folder with OsmAnd's jars> <jar to write>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../../OsmAnd/src-mine/net/osmand/plus/mine/search"
# All of these are in the app as they are here. OnlineAnswers is the lab's own: it asks nobody
SEARCH="Fame KindPart KindSearch KnownPlaceReader KnownPlaces KnownStore MissingHouse Misspelling NameRanking OnlinePlace OnlineReading OnlineSearch Photon PlaceKinds PlaceSearch Question SearchHost SearchList Spelling StartSearch Things Travel TypedSearch Ways WholeText Wish WorldPlaces"
# And of its public transport only what knows the lines by their names
FILES=("$APP/../transit/LineNames.kt" "$APP/../transit/TflLines.kt")
for name in $SEARCH; do FILES+=("$APP/$name.kt"); done
kotlinc -nowarn -jvm-target 17 -include-runtime -cp "$(printf '%s:' "$1"/*.jar)" -d "$2" "${FILES[@]}" "$HERE"/*.kt "$HERE"/stubs/*.kt
