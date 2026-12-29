package net.osmand.plus.mine.directions

import net.osmand.LocationsHolder
import net.osmand.data.LatLon
import net.osmand.router.GpxRouteApproximation
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Finds the roads of the phone's maps that a line goes along: a way that a service has worked out on a map of its own becomes one of ours, with turns and names.
 * [context] is for this alone: what it has of the maps is read by readers of its own.
 */
internal class RoadsAlong(private val router: RoutePlannerFrontEnd, private val context: RoutingContext) {

	/** The roads, one after the other. Null if the maps have none for a part of the line, or if what was found is another way. */
	fun find(line: List<LatLon>): List<RouteSegmentResult>? {
		router.setUseNativeApproximation(false)
		router.setUseGeometryBasedApproximation(true)
		val places = close(line)
		val found = GpxRouteApproximation(context)
		router.searchGpxRoute(found, router.generateGpxPoints(found, LocationsHolder(places)), null, false)
		if (context.calculationProgress?.isCancelled == true) {
			return null
		}
		val roads = found.fullRoute
		// Where no road was found the line itself stands in for one
		val missing = roads.filter { it.getObject().getId() == NO_ROAD }.sumOf { it.distance.toDouble() }
		val length = roads.sumOf { it.distance.toDouble() }
		val wanted = places.zipWithNext().sumOf { (a, b) -> MapUtils.getDistance(a, b) }
		return roads.takeIf { it.isNotEmpty() && missing <= MOST_MISSING && abs(length - wanted) <= wanted * MOST_LONGER + ENDS_METRES }
	}

	/** On a long straight road a line has few points, and its roads are looked for from point to point. */
	private fun close(line: List<LatLon>): List<LatLon> {
		val places = ArrayList<LatLon>()
		for (i in line.indices) {
			if (i > 0) {
				val a = line[i - 1]
				val b = line[i]
				val steps = ceil(MapUtils.getDistance(a, b) / APART_METRES).toInt()
				for (step in 1 until steps) {
					val share = step.toDouble() / steps
					places += LatLon(a.latitude + (b.latitude - a.latitude) * share, a.longitude + (b.longitude - a.longitude) * share)
				}
			}
			places += line[i]
		}
		return places
	}

	private companion object {
		const val NO_ROAD = -1L
		const val APART_METRES = 40.0
		const val MOST_MISSING = 60.0
		const val MOST_LONGER = 0.06
		const val ENDS_METRES = 80.0
	}
}
