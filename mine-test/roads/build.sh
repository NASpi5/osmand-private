#!/bin/bash
# Compiles what finds the roads along a line and tells how long a way takes, and the lab around it, for a computer: build.sh <folder with OsmAnd's jars> <jar to write>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$HERE/../../OsmAnd/src-mine/net/osmand/plus/mine"
kotlinc -nowarn -jvm-target 17 -include-runtime -cp "$(printf '%s:' "$1"/*.jar)" -d "$2" "$APP/directions/RoadsAlong.kt" "$APP/directions/Pace.kt" "$APP/traffic/MeasuredWay.kt" "$HERE/RoadsLab.kt"
