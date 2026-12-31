package net.osmand.plus.mine.directions

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import java.util.WeakHashMap
import kotlin.math.abs

/** The hills on the way: in a word, up and down in all, and the heights along it from 0 (lowest) to 1. [metresUp]: for who holds it against another. */
class RouteClimb(@StringRes val about: Int, val up: String, val down: String, val metresUp: Double, val heights: List<Float>) {

	/** How high it is after a [part] of the way, from 0 to 1. */
	fun heightAt(part: Float): Float {
		val at = part.coerceIn(0f, 1f) * heights.lastIndex
		val before = at.toInt()
		return heights[before] + (heights[minOf(before + 1, heights.lastIndex)] - heights[before]) * (at - before)
	}
}

@get:StringRes
internal val WayMark.title: Int
	get() = when (this) {
		WayMark.LANES -> R.string.mine_way_more_lanes
		WayMark.MAIN_ROADS -> R.string.mine_way_fewer_main_roads
		WayMark.FLATTER -> R.string.mine_way_flatter
		WayMark.STAIRS -> R.string.mine_way_no_stairs
	}

/**
 * What the phone's maps know of a way beside how long it takes. [roads]: null where a server has told the way, which says no more of them than which are motorways.
 * [lanes]: where a bicycle has a lane or a path, from which point of the route to which.
 */
class WayFacts(val roads: WayRoads?, val climb: RouteClimb?, val lanes: List<IntRange>)

internal fun isByBicycle(mode: ApplicationMode?): Boolean = mode?.isDerivedRoutingFrom(ApplicationMode.BICYCLE) == true

/** Looks that up road by road, and keeps it as long as the way is there. */
class FactsOfWays(private val app: OsmandApplication, private val online: OnlineWays) {

	private val all = WeakHashMap<RouteCalculationResult, WayFacts>()

	/** Null until somebody has looked. */
	fun known(route: RouteCalculationResult): WayFacts? = synchronized(all) { all[route] }

	/** Not for the UI thread. */
	fun of(route: RouteCalculationResult): WayFacts {
		known(route)?.let { return it }
		val isRidden = isByBicycle(route.appMode)
		val roads = if (online.hasTold(route)) null else route.originalRoute?.let(WayRoads::of)
		val lanes = if (roads == null || !isRidden) emptyList() else
			WayRoads.lanesAlong(route.immutableAllSegments) { (route.wholeDistance - route.getDistanceFromPoint(it)).toDouble() }
		val facts = WayFacts(roads, if (isRidden || route.appMode?.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) == true) climbOf(route) else null, lanes)
		synchronized(all) { all[route] = facts }
		return facts
	}

	/** As OsmAnd counts what goes up and down; null where its maps know no heights. */
	private fun climbOf(route: RouteCalculationResult): RouteClimb? {
		// All of it: OsmAnd's own track of a route has what is still ahead on a trip only
		val track = GpxUiHelper.makeGpxFromLocations(route.immutableAllLocations, app)
		val analysis = track.getAnalysis(0)
		val points = track.tracks.firstOrNull()?.segments?.firstOrNull()?.points
		if (!analysis.hasElevationData() || points == null || route.wholeDistance < LEAST_METRES) {
			return null
		}
		// How far along the way each point is whose height is known, and that height
		val known = ArrayList<Pair<Double, Double>>()
		var metres = 0.0
		points.forEachIndexed { index, point ->
			if (index > 0) {
				metres += MapUtils.getDistance(points[index - 1].lat, points[index - 1].lon, point.lat, point.lon)
			}
			if (!point.ele.isNaN()) {
				known.add(metres to point.ele)
			}
		}
		if (known.size < 2) {
			return null
		}
		val lowest = known.minOf { it.second }
		// A street that rises by a step is not to look like a mountain
		val range = maxOf(known.maxOf { it.second } - lowest, LEAST_RANGE_METRES)
		val heights = atEqualSteps(known, metres).map { ((it - lowest) / range).toFloat() }
		val upPerKm = analysis.diffElevationUp / (route.wholeDistance / 1000.0)
		val downPerKm = abs(analysis.diffElevationDown) / (route.wholeDistance / 1000.0)
		val steepness = maxOf(upPerKm, downPerKm)
		val about = when {
			steepness < FLAT_PER_KM -> R.string.mine_way_flat
			steepness < HILLY_PER_KM -> R.string.mine_way_some_hills
			else -> R.string.mine_way_hilly
		}
		return RouteClimb(about, OsmAndFormatter.getFormattedAlt(analysis.diffElevationUp, app),
			OsmAndFormatter.getFormattedAlt(analysis.diffElevationDown, app), analysis.diffElevationUp, heights)
	}

	/** So that a place on the chart is as far along it as on the way: a bend has many points, and a straight road two. */
	private fun atEqualSteps(known: List<Pair<Double, Double>>, metres: Double): List<Double> {
		var next = 1
		return List(CHART_POINTS + 1) { index ->
			val at = metres * index / CHART_POINTS
			while (next < known.lastIndex && known[next].first < at) {
				next++
			}
			val (from, low) = known[next - 1]
			val (to, high) = known[next]
			low + (high - low) * if (to > from) ((at - from) / (to - from)).coerceIn(0.0, 1.0) else 1.0
		}
	}

	private companion object {
		const val CHART_POINTS = 80
		const val LEAST_METRES = 200
		const val LEAST_RANGE_METRES = 20.0
		/** Metres up (or down) for each kilometre, on the whole way: one in a hundred is still flat to most. */
		const val FLAT_PER_KM = 8.0
		const val HILLY_PER_KM = 18.0
	}
}
