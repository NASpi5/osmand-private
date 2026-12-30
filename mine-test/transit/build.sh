#!/bin/bash
# Compiles what the app knows of the stops of TfL and National Rail and of the traffic, and the labs around it, for a computer: build.sh <folder with OsmAnd's jars> <jar to write>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../../OsmAnd/src-mine/net/osmand/plus/mine/transit"
FILES=("$APP/../Patience.kt")
for name in Drives FollowedJourney Journey JourneyEnd JourneySearch JourneySource JourneyTracker Kept LineFit LineNames LinePlaces LineWays LiveTrains Progress RailReader RailStations RailStops Retiming Run StopsWithTrains Tfl TflStops TransitWish; do FILES+=("$APP/$name.kt"); done
for name in HoursAround MeasuredWay RouteTraffic TrafficQuestion TrafficReader; do FILES+=("$APP/../traffic/$name.kt"); done
kotlinc -nowarn -jvm-target 17 -include-runtime -cp "$(printf '%s:' "$1"/*.jar)" -d "$2" "${FILES[@]}" "$HERE"/*.kt "$HERE"/stubs/*.kt \
	"$HERE/../search/stubs/SystemClock.kt"
