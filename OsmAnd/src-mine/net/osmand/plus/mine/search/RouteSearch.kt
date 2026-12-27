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
import kotlin.math.sqrt

/** A place by the route of a trip: the trip comes by it in [ahead] metres, and it is [off] metres away from the route there. */
class PlaceOnWay(val place: Amenity, val ahead: Int, val off: Int)

/** "3 mi ahead · 200 yd off your route". */
internal fun whereOnWay(app: OsmandApplication, found: PlaceOnWay): String {
	val ahead = app.getString(R.string.mine_way_ahead, OsmAndFormatter.getFormattedDistance(found.ahead.toFloat(), app))
	val off = if (found.off <= BY_ROUTE_METRES) app.getString(R.string.mine_way_on)
		else app.getString(R.string.mine_way_off, OsmAndFormatter.getFormattedDistance(found.off.toFloat(), app))
	return "$ahead · $off"
}

/** The other side of a road, or the forecourt beside it. */
private const val BY_ROUTE_METRES = 60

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

	/** What is left of the route, as a line. */
	private class Way(val points: List<Location>) {
		private val travelled = DoubleArray(points.size)
		val metres: Double get() = travelled.last()

		init {
			for (i in 1 until points.size) {
				travelled[i] = travelled[i - 1] + points[i - 1].distanceTo(points[i])
			}
		}

		/** Where the way is nearest to that spot: how far ahead, and how far from there. */
		fun nearest(at: LatLon): Pair<Double, Double> {
			var least = Double.MAX_VALUE
			var ahead = 0.0
			for (i in 1 until points.size) {
				// From one point of a route to the next the earth is flat
				val east = METRES_IN_DEGREE * cos(Math.toRadians(points[i].latitude))
				val x = (points[i - 1].longitude - at.longitude) * east
				val y = (points[i - 1].latitude - at.latitude) * METRES_IN_DEGREE
				val dx = (points[i].longitude - points[i - 1].longitude) * east
				val dy = (points[i].latitude - points[i - 1].latitude) * METRES_IN_DEGREE
				val square = dx * dx + dy * dy
				val share = if (square == 0.0) 0.0 else (-(x * dx + y * dy) / square).coerceIn(0.0, 1.0)
				val off = (x + dx * share).let { it * it } + (y + dy * share).let { it * it }
				if (off < least) {
					least = off
					ahead = travelled[i - 1] + (travelled[i] - travelled[i - 1]) * share
				}
			}
			return ahead to sqrt(least)
		}
	}

	private var current: Search? = null

	/** Whether a trip is under way. */
	val isOnTrip: Boolean get() = app.routingHelper.let { it.isFollowingMode && !it.isRoutePlanningMode }

	/** Whether there is a route to look along, of a trip that is planned or under way. */
	val hasRoute: Boolean get() = app.routingHelper.let { (it.isRoutePlanningMode || it.isFollowingMode) && it.isRouteCalculated }

	/** Calls [onFound] on the UI thread with the places of the kind along the route, in their order. */
	fun ofKind(kind: PlaceKind, onFound: (List<PlaceOnWay>) -> Unit) = find(onFound) { search, way, reach ->
		val filter = KindFilter(kind, app)
		app.resourceManager.amenitySearcher.searchAmenitiesOnThePath(way.points, reach.toDouble(), filter, filter.wrapResultMatcher(search))
	}

	/** The same with the places of a name: "Tesco". */
	fun named(name: String, onFound: (List<PlaceOnWay>) -> Unit) = find(onFound) { search, way, reach ->
		val ranking = NameRanking(name)
		val north = way.points.maxOf { it.latitude }
		val south = way.points.minOf { it.latitude }
		val west = way.points.minOf { it.longitude }
		val east = way.points.maxOf { it.longitude }
		val high = reach / METRES_IN_DEGREE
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
		val way = way() ?: return 0
		val ahead = way.nearest(at).first
		return app.targetPointsHelper.intermediatePoints.count { way.nearest(it.latLon).first <= ahead }
	}

	private fun find(onFound: (List<PlaceOnWay>) -> Unit, read: (Search, Way, Int) -> List<Amenity>) {
		cancel()
		val search = Search()
		current = search
		val way = way()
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
	private fun look(search: Search, way: Way, reaches: List<Int>, read: (Search, Way, Int) -> List<Amenity>): List<PlaceOnWay> {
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
				.map { place -> way.nearest(place.location).let { (ahead, off) -> PlaceOnWay(place, ahead.roundToInt(), off.roundToInt()) } }
				.filter { it.off <= reach }
			if (found.size >= ENOUGH) {
				break
			}
		}
		// Through a town there is a restaurant at every corner: those right by the route are meant
		return found.sortedBy { it.off }.take(MOST).sortedBy { it.ahead }
	}

	/** What is left of the route, from where the phone is on. Null without a route. */
	private fun way(): Way? {
		val route = app.routingHelper.route
		val all = route.immutableAllLocations
		val next = route.currentRoute.coerceAtLeast(0)
		if (next >= all.size) {
			return null
		}
		val here = app.locationProvider.lastKnownLocation?.takeIf { MapUtils.getDistance(it, all[next]) <= FAR_METRES }
			?: if (next > 0) all[next - 1] else null
		val points = ArrayList<Location>(all.size - next + 1)
		here?.let(points::add)
		var metres = 0.0
		for (i in next until all.size) {
			if (points.isNotEmpty()) {
				metres += points.last().distanceTo(all[i])
			}
			points.add(all[i])
			if (metres > LONGEST_METRES) {
				break
			}
		}
		return if (points.size < 2) null else Way(points)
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
		const val METRES_IN_DEGREE = 111_195.0
		/** With so many right by the route, those further off are not looked for. */
		const val ENOUGH = 8
		const val MOST = 150
		/** Two hours on a motorway, or so. */
		const val LONGEST_METRES = 200_000.0
		/** A location this far from the route is not on it. */
		const val FAR_METRES = 5000.0
	}
}
