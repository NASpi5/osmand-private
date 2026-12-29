#!/bin/bash
# Compiles what the app knows of TfL's stops, and the lab around it, for a computer: build.sh <folder with OsmAnd's jars> <jar to write>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../../OsmAnd/src-mine/net/osmand/plus/mine/transit"
FILES=()
for name in Journey JourneySource Kept LineFit LinePlaces Run Tfl TflStops TransitWish; do FILES+=("$APP/$name.kt"); done
kotlinc -nowarn -jvm-target 17 -include-runtime -cp "$(printf '%s:' "$1"/*.jar)" -d "$2" "${FILES[@]}" "$HERE"/*.kt "$HERE"/stubs/*.kt \
	"$HERE/../search/stubs/SystemClock.kt"
