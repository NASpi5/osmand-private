package net.osmand.plus.mine.directions

import android.content.SharedPreferences
import android.os.SystemClock
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.util.MapUtils
import kotlin.math.abs

/**
 * The routes of a trip that is only planned, as they were worked out a short while ago: to the place whose sheet is open
 * (mine.place.PlaceTime), and by each mode for the tabs of the directions ([ModeTimes]). When the directions open, and
 * when another tab is tapped, such a route is there at once, as in Google Maps. OsmAnd works each of them out anew, which
 * is a moment to look at the way before it.
 *
 * The thread of the routes asks, and so does the main thread.
 */
class KnownRoutes(private val app: OsmandApplication) {

	/** All that a route goes by. [profile], [maps]: made of what is set for the mode, and of the names and days of the phone's maps. */
	private class Trip(val mode: String, val start: Location, val end: LatLon, val stops: List<LatLon>, val fast: Boolean,
		val leftSide: Boolean, val profile: Int, val avoided: Long, val maps: Int)

	private class Known(val trip: Trip, val route: RouteCalculationResult, val at: Long)

	private val all = ArrayList<Known>()

	/** The route of such a trip; null if none is known. */
	@Synchronized
	fun find(params: RouteCalculationParams): RouteCalculationResult? {
		if (all.isEmpty()) {
			return null
		}
		val trip = read(params) ?: return null
		val now = SystemClock.elapsedRealtime()
		all.removeAll { now - it.at > KEPT_MILLIS }
		val route = all.lastOrNull { isSame(it.trip, trip) }?.route ?: return null
		LOG.info("The route by ${trip.mode} is known already")
		return route
	}

	/** Keeps a route that has just been worked out, if it is one to be asked for again. */
	@Synchronized
	fun keep(params: RouteCalculationParams, route: RouteCalculationResult) {
		if (!route.isCalculated || route.isInitialCalculation || route.hasMissingMaps() || app.routingHelper.isFollowingMode) {
			return
		}
		val trip = read(params) ?: return
		all.removeAll { isSame(it.trip, trip) }
		if (all.size == MOST) {
			all.removeAt(0)
		}
		all.add(Known(trip, route, SystemClock.elapsedRealtime()))
	}

	/** A trip begins: its route changes as it goes. */
	@Synchronized
	fun forget() = all.clear()

	/** Whether both are after the same route: one of them is enough then. */
	fun isSame(a: RouteCalculationParams, b: RouteCalculationParams): Boolean {
		val one = read(a) ?: return false
		val other = read(b) ?: return false
		return isSame(one, other)
	}

	private fun isSame(a: Trip, b: Trip): Boolean = a.mode == b.mode && a.end == b.end && a.stops == b.stops && a.fast == b.fast
		&& a.leftSide == b.leftSide && a.profile == b.profile && a.avoided == b.avoided && a.maps == b.maps && isSameStart(a.start, b.start)

	/** Who drives sets off the way the car goes: after a turn that is another route, from the same spot as well. */
	private fun isSameStart(a: Location, b: Location): Boolean {
		if (a.distanceTo(b) > SAME_START_METRES) {
			return false
		}
		val isMoving = a.hasSpeed() && a.speed > STILL_SPEED || b.hasSpeed() && b.speed > STILL_SPEED
		return !isMoving || a.hasBearing() && b.hasBearing()
				&& abs(MapUtils.degreesDiff(a.bearing.toDouble(), b.bearing.toDouble())) < SAME_WAY_DEGREES
	}

	/** Null for what is no trip of its own from a place to a place: along a track, a walk between two trains. */
	private fun read(params: RouteCalculationParams): Trip? {
		val start = params.start ?: return null
		val end = params.end ?: return null
		val mode = params.mode ?: return null
		if (params.gpxRoute != null || params.gpxFile != null || params.inPublicTransportMode || params.startTransportStop
			|| params.targetTransportStop || params.extraIntermediates || mode.routeService != RouteService.OSMAND) {
			return null
		}
		val settings = app.settings
		val profile = (settings.getProfilePreferences(mode) as? SharedPreferences)?.all.orEmpty()
			// These say how the map was last looked at
			.filterKeys { !it.startsWith("last_") }.hashCode()
		return Trip(mode.stringKey, start, end, params.intermediates.orEmpty().toList(), params.fast, params.leftSide, profile,
			settings.impassableRoadsLastModifiedTime, app.resourceManager.indexFileNames.hashCode())
	}

	private companion object {
		val LOG = PlatformUtil.getLog(KnownRoutes::class.java)
		/** By four modes to some places, and back. A route takes little room next to a picture. */
		const val MOST = 24
		const val KEPT_MILLIS = 5 * 60_000L
		/** The phone's own idea of where it is wanders so far while it lies on the table. */
		const val SAME_START_METRES = 40f
		const val STILL_SPEED = 2.5f
		const val SAME_WAY_DEGREES = 45.0
	}
}
