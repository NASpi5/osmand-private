package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.ResultMatcher
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.roundToInt

/** A place by the route of a trip: the trip comes by it in [ahead] metres, and it is [off] metres away from the route there. [part]: of a longer trip. */
class PlaceOnWay(val place: Amenity, val ahead: Int, val off: Int, val part: TripPart?)

/** "3 mi ahead". */
internal fun aheadOnWay(app: OsmandApplication, found: PlaceOnWay): String =
	app.getString(R.string.mine_way_ahead, OsmAndFormatter.getFormattedDistance(found.ahead.toFloat(), app))

/** "200 yd off your route". */
internal fun offWay(app: OsmandApplication, found: PlaceOnWay): String =
	if (found.off <= BY_ROUTE_METRES) app.getString(R.string.mine_way_on)
	else app.getString(R.string.mine_way_off, OsmAndFormatter.getFormattedDistance(found.off.toFloat(), app))

/** The other side of a road, or the forecourt beside it. */
private const val BY_ROUTE_METRES = 60

/** What is left of the route, from where the phone is on it. Null without a route. */
internal fun wayAhead(app: OsmandApplication): WayAhead? {
	val route = app.routingHelper.route
	val all = route.immutableAllLocations
	val pieces = route.immutableAllSegments
	val next = route.currentRoute.coerceAtLeast(0)
	if (next >= all.size) {
		return null
	}
	// A trip that is only planned can begin somewhere else
	val here = app.locationProvider.lastKnownLocation?.takeIf { app.routingHelper.isFollowingMode && MapUtils.getDistance(it, all[next]) <= FAR_METRES }
		?: if (next > 0) all[next - 1] else null
	val points = ArrayList<Location>(all.size - next + 1)
	val speeds = ArrayList<Double>(all.size - next)
	here?.let(points::add)
	var metres = 0.0
	var i = next
	while (i < all.size && metres <= LONGEST_METRES) {
		if (points.isNotEmpty()) {
			metres += points.last().distanceTo(all[i])
			speeds += WayAhead.speedOf(pieces.getOrNull(maxOf(0, i - 1)))
		}
		points.add(all[i])
		i++
	}
	return if (points.size < 2) null else WayAhead(points, speeds, if (i < all.size) route.getDistanceFromPoint(i - 1).toDouble() else 0.0)
}

/** Two hours on a motorway, or so. */
private const val LONGEST_METRES = 200_000.0
/** A location this far from the route is not on it. */
private const val FAR_METRES = 5000.0

/**
 * Finds places along a route, or what is left of it on a trip, in the order in which that comes by them, as the search on a
 * trip in Google Maps does: right by the route, and further off where there are few. A new search stops the one before it.
 */
class RouteSearch(private val app: OsmandApplication) {

	private class Search : ResultMatcher<Amenity> {
		@Volatile
		var cancelled = false

		override fun publish(place: Amenity): Boolean = !cancelled

		override fun isCancelled(): Boolean = cancelled
	}

	private var current: Search? = null

	/** Whether a trip is under way. */
	val isOnTrip: Boolean get() = app.routingHelper.let { it.isFollowingMode && !it.isRoutePlanningMode }

	/** Whether there is a route to look along, of a trip that is planned or under way. */
	val hasRoute: Boolean get() = app.routingHelper.let { (it.isRoutePlanningMode || it.isFollowingMode) && it.isRouteCalculated }

	/** Calls [onFound] on the UI thread with the places of the kind along the route, in their order: those that only may have it if there are no others. */
	fun ofKind(kind: PlaceKind, onFound: (List<PlaceOnWay>) -> Unit) {
		val farthest = reaches().last()
		// Those that only may have it, as close to the route as there are enough of them
		var doubtful = emptyList<Amenity>()
		find(onFound) { search, way, reach ->
			val filter = KindFilter(kind, app)
			val places = app.resourceManager.amenitySearcher.searchAmenitiesOnThePath(way.points, reach.toDouble(), filter, filter.wrapResultMatcher(search))
			if (doubtful.size < ENOUGH) {
				doubtful = places
			}
			val sure = if (kind.isMixed) places.filter { kind.rankOf(it) != PlaceKind.MAYBE } else places
			if (sure.isEmpty() && reach == farthest) doubtful else sure
		}
	}

	/** The same with the places of a name: "Tesco". */
	fun named(name: String, onFound: (List<PlaceOnWay>) -> Unit) = find(onFound) { search, way, reach ->
		val ranking = NameRanking(name)
		val north = way.points.maxOf { it.latitude }
		val south = way.points.minOf { it.latitude }
		val west = way.points.minOf { it.longitude }
		val east = way.points.maxOf { it.longitude }
		val high = reach / WayAhead.METRES_IN_DEGREE
		val wide = high / cos(Math.toRadians((north + south) / 2))
		val here = way.points[0]
		app.resourceManager.amenitySearcher.searchAmenitiesByName(name.trim(), north + high, west - wide, south - high, east + wide,
			here.latitude, here.longitude, search)
			.filter { place -> (listOf(shownName(app, place)) + place.otherNames).any(ranking::fits) }
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	/** By how many of its stops the trip comes before that place. */
	fun stopsBefore(at: LatLon): Int {
		val way = wayAhead(app) ?: return 0
		val ahead = way.nearest(at).first
		return app.targetPointsHelper.intermediatePoints.count { way.nearest(it.latLon).first <= ahead }
	}

	private fun find(onFound: (List<PlaceOnWay>) -> Unit, read: (Search, WayAhead, Int) -> List<Amenity>) {
		cancel()
		val search = Search()
		current = search
		val way = wayAhead(app)
		val reaches = reaches()
		thread(name = "Route search") {
			val began = System.nanoTime()
			val found = if (way == null) emptyList() else look(search, way, reaches, read)
			LOG.info("Route search: ${found.size} places along ${((way?.metres ?: 0.0) / 1000).roundToInt()} km in " +
				"${(System.nanoTime() - began) / 1_000_000} ms")
			app.runInUIThread {
				if (!search.cancelled) {
					onFound(found)
				}
			}
		}
	}

	@WorkerThread
	private fun look(search: Search, way: WayAhead, reaches: List<Int>, read: (Search, WayAhead, Int) -> List<Amenity>): List<PlaceOnWay> {
		var found = emptyList<PlaceOnWay>()
		for (reach in reaches) {
			val places = try {
				read(search, way, reach)
			} catch (e: RuntimeException) {
				LOG.error("Route search: a map could not be read", e)
				emptyList()
			}
			if (search.cancelled) {
				return emptyList()
			}
			found = places.filter { it.location != null && !it.isClosed }.distinctBy { it.id ?: it.location }
				.map { place -> way.nearest(place.location).let { (ahead, off) -> PlaceOnWay(place, ahead.roundToInt(), off.roundToInt(), way.partAt(ahead)) } }
				.filter { it.off <= reach }
			if (found.size >= ENOUGH) {
				break
			}
		}
		// Through a town there is a restaurant at every corner: those right by the route are meant
		return found.sortedBy { it.off }.take(MOST).sortedBy { it.ahead }
	}

	/** How far off the route a place may be, first and where there are few: who walks does not go round by a mile. */
	private fun reaches(): List<Int> {
		val mode = app.routingHelper.appMode
		return when {
			mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> listOf(150, 400, 1000)
			mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> listOf(200, 500, 1500)
			else -> listOf(300, 1000, 3000)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(RouteSearch::class.java)
		/** With so many right by the route, those further off are not looked for. */
		const val ENOUGH = 8
		const val MOST = 150
	}
}
