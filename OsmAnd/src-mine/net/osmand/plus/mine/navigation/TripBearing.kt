package net.osmand.plus.mine.navigation

import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.util.MapUtils
import kotlin.math.abs

/**
 * Which way it goes on a trip while the phone stands still and tells no bearing. OsmAnd has a disc for its place then, which says nothing
 * of where to go, and a map that stays as it was, with north up at the start of a trip. In Google Maps there is an arrow all the time,
 * and it points up the screen along the route from the start.
 */
class TripBearing(private val app: OsmandApplication) {

	private var byCompass = Float.NaN

	/** For the arrow at the phone's place. On foot it turns with the phone, for somebody who looks which way to set off. Null without a trip. */
	fun ofArrow(): Float? {
		val routing = app.routingHelper
		if (!routing.isFollowingMode) {
			return null
		}
		val heading = app.locationProvider.heading
		if (heading == null || !routing.appMode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN)) {
			return ofRoute()
		}
		// The compass is never at rest, and each turn of the arrow makes the engine draw the map again
		if (byCompass.isNaN() || abs(MapUtils.degreesDiff(heading.toDouble(), byCompass.toDouble())) >= COMPASS_NOISE) {
			byCompass = heading
		}
		return byCompass
	}

	/** For the map, and for the arrow: the way of the route where the phone is on it. Null without a trip, or without a route. */
	fun ofRoute(): Float? {
		val routing = app.routingHelper
		if (!routing.isFollowingMode) {
			return null
		}
		val route = routing.route
		val points = route.immutableAllLocations
		if (points.size < 2) {
			return null
		}
		val from = points[(route.currentRoute - 1).coerceIn(0, points.size - 2)]
		// The first pieces of a route can be a stride long and lead across the road
		val to = (route.currentRoute.coerceIn(1, points.size - 1) until points.size).firstOrNull { from.distanceTo(points[it]) >= LEAST_METRES }
			?: (points.size - 1)
		return MapUtils.normalizeDegrees360(from.bearingTo(points[to]))
	}

	private companion object {
		const val LEAST_METRES = 12f
		const val COMPASS_NOISE = 3.0
	}
}
