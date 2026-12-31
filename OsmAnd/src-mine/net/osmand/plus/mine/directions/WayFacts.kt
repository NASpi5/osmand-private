package net.osmand.plus.mine.directions

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.plus.utils.OsmAndFormatter
import java.util.WeakHashMap
import kotlin.math.abs

/** The hills on the way: in a word, up and down in all, and the heights along it from 0 (lowest) to 1. [metresUp]: for who holds it against another. */
class RouteClimb(@StringRes val about: Int, val up: String, val down: String, val metresUp: Double, val heights: List<Float>)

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
		val track = GpxUiHelper.makeGpxFromRoute(route, app)
		val analysis = track.getAnalysis(0)
		val points = track.tracks.firstOrNull()?.segments?.firstOrNull()?.points
		if (!analysis.hasElevationData() || points == null || route.wholeDistance < LEAST_METRES) {
			return null
		}
		val known = points.filter { !it.ele.isNaN() }
		if (known.size < 2) {
			return null
		}
		val lowest = known.minOf { it.ele }
		// A street that rises by a step is not to look like a mountain
		val range = maxOf(known.maxOf { it.ele } - lowest, LEAST_RANGE_METRES)
		val every = maxOf(1, known.size / CHART_POINTS)
		val heights = known.filterIndexed { index, _ -> index % every == 0 || index == known.lastIndex }
			.map { ((it.ele - lowest) / range).toFloat() }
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

	private companion object {
		const val CHART_POINTS = 80
		const val LEAST_METRES = 200
		const val LEAST_RANGE_METRES = 20.0
		/** Metres up (or down) for each kilometre, on the whole way: one in a hundred is still flat to most. */
		const val FLAT_PER_KM = 8.0
		const val HILLY_PER_KM = 18.0
	}
}
