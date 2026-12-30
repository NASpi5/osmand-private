#!/bin/bash
# Compiles what finds the roads along a line, tells how long a way takes and what a stop beside it costs, when a place is open on holidays, the files of letters of the map, where a sheet goes that a finger lets go, and what a server is asked for a way and what the app makes of its answer, and the labs around them, for a computer: build.sh <folder with OsmAnd's jars> <jar to write>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../../OsmAnd/src-mine/net/osmand/plus/mine"
kotlinc -nowarn -jvm-target 17 -include-runtime -cp "$(printf '%s:' "$1"/*.jar)" -d "$2" "$APP/directions/RoadsAlong.kt" "$APP/directions/Pace.kt" "$APP/traffic/MeasuredWay.kt" "$APP/search/WayAhead.kt" "$APP/place/BankHolidays.kt" "$APP/place/PlaceHours.kt" "$APP/place/OpenTimes.kt" "$APP/place/SunTimes.kt" "$APP/engine/LetterFile.kt" "$APP/map/SheetStops.kt" "$APP/map/Settling.kt" "$APP/Polyline.kt" "$APP/traffic/TrafficQuestion.kt" "$APP/ways/WayQuestion.kt" "$APP/ways/WayReader.kt" "$HERE/SheetLab.kt" "$HERE/OnlineWaysLab.kt" "$HERE/HoursLab.kt" "$HERE/LettersLab.kt" "$HERE/RoadsLab.kt"
