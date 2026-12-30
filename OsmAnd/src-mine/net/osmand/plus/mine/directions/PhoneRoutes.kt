package net.osmand.plus.mine.directions

import android.os.SystemClock
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RoutingEnvironment
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.GeneralRouter
import net.osmand.router.RouteCalculationProgress
import net.osmand.router.RoutePlannerFrontEnd.RouteCalculationMode
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import java.io.RandomAccessFile

/**
 * Routes on the roads of the phone's maps that OsmAnd itself does not work out: the other ways to go beside a route, and the one along a line that a service has told. By the Java router,
 * which can do both, while the native one finds the route of a trip. Not on the UI thread.
 */
internal class PhoneRoutes(private val app: OsmandApplication) {

	/** At most so many ways beside the [route] to that [end]. None for walks, which only the slow router plans. */
	fun others(route: RouteCalculationResult, mode: ApplicationMode, end: LatLon, most: Int, progress: RouteCalculationProgress): List<RouteCalculationResult> {
		val from = route.immutableAllLocations.first()
		val start = LatLon(from.latitude, from.longitude)
		if (MapUtils.getDistance(start, end) > MAX_DISTANCE_M) {
			return emptyList()
		}
		val environment = environment(mode, start, end) ?: return emptyList()
		val router = environment.router
		val config = router.getHHRoutingConfig() ?: return emptyList()
		config.calcAlternative(most)
		router.setHHRouteCpp(false)
		router.setUseOnlyHHRouting(true)
		return withMaps(environment, progress) { context ->
			val result = router.searchRoute(context, start, end, emptyList())
			if (result == null || !result.isCorrect || progress.isCancelled) {
				return@withMaps emptyList()
			}
			val roads = roadsOf(route)
			// The Java router's best route as well, in case it is not the native one's
			val ways = ArrayList<List<RouteSegmentResult>>()
			ways.add(result.list)
			ways.addAll(result.alternatives)
			ways.filter { it.isNotEmpty() && share(it, roads) < MAX_SHARED }.take(most).map { made(it, context, from, end, mode) }.filter { it.isCalculated }
		}
	}

	/** The route from [start] to [end] that goes where the [line] does. Null if the phone's maps have no roads for all of it. */
	fun along(line: List<LatLon>, start: Location, end: LatLon, mode: ApplicationMode, progress: RouteCalculationProgress): RouteCalculationResult? {
		val began = SystemClock.elapsedRealtime()
		val route = try {
			environment(mode, LatLon(start.latitude, start.longitude), end)?.let { environment ->
				withMaps(environment, progress) { context ->
					RoadsAlong(environment.router, context).find(line)?.let { made(it, context, start, end, mode) }?.takeIf { it.isCalculated }
				}
			}
		} catch (e: Exception) {
			LOG.error("No route along a line", e)
			null
		} catch (e: OutOfMemoryError) {
			LOG.error("No route along a line: out of memory")
			null
		}
		LOG.info("Route along a line: ${if (route == null) "none" else "found"} in ${SystemClock.elapsedRealtime() - began} ms")
		return route
	}

	/** Where the [other] of two routes from one place on leaves the first: the last place that is on both. Null if they have nothing in common. */
	fun partingOf(route: RouteCalculationResult, other: RouteCalculationResult): LatLon? {
		val steps = HashSet<Pair<LatLonKey, LatLonKey>>()
		roads(route).forEach { road -> eachStep(road) { from, to -> steps.add(LatLonKey(road, from) to LatLonKey(road, to)) } }
		var last: LatLon? = null
		for (road in roads(other)) {
			eachStep(road) { from, to ->
				if (LatLonKey(road, from) to LatLonKey(road, to) in steps) {
					last = road.getPoint(to)
				} else if (last != null) {
					return last
				}
			}
		}
		return last
	}

	/** A point of a road as the maps have it: where two roads meet both have the same. */
	private data class LatLonKey(val x: Int, val y: Int) {
		constructor(road: RouteSegmentResult, index: Int) : this(road.getObject().getPoint31XTile(index), road.getObject().getPoint31YTile(index))
	}

	private inline fun eachStep(road: RouteSegmentResult, act: (Int, Int) -> Unit) {
		val on = if (road.startPointIndex < road.endPointIndex) 1 else -1
		var i = road.startPointIndex
		while (i != road.endPointIndex) {
			act(i, i + on)
			i += on
		}
	}

	/** Whether most of a route runs on the roads of another. */
	fun isAlike(route: RouteCalculationResult, other: RouteCalculationResult): Boolean = share(roads(route), roadsOf(other)) >= MAX_SHARED

	/** The profile's own settings: roads to avoid, vehicle size and so on. */
	private fun environment(mode: ApplicationMode, start: LatLon, end: LatLon): RoutingEnvironment? = app.routingHelper.getRoutingEnvironment(app, mode, start, end)

	/** With readers of its own: a reader has one place in its file, and the next route may need the app's. */
	private fun <T> withMaps(environment: RoutingEnvironment, progress: RouteCalculationProgress, act: (RoutingContext) -> T): T {
		val readers = ArrayList<BinaryMapIndexReader>()
		try {
			for (reader in environment.ctx.maps) {
				readers.add(BinaryMapIndexReader(RandomAccessFile(reader.file, "r"), reader))
			}
			val context = environment.router.buildRoutingContext(environment.ctx.config, null, readers.toTypedArray(), RouteCalculationMode.NORMAL)
			context.leftSideNavigation = isLeftSide
			context.calculationProgress = progress
			return act(context)
		} finally {
			readers.forEach { it.close() }
		}
	}

	private val isLeftSide: Boolean get() = app.settings.DRIVING_REGION.get().leftHandDriving

	private fun made(roads: List<RouteSegmentResult>, context: RoutingContext, start: Location, end: LatLon, mode: ApplicationMode): RouteCalculationResult {
		// By the same pace as the route itself, see RouteProvider
		val speed = app.settings.DEFAULT_SPEED
		Pace.of(context.router as GeneralRouter, if (speed.isSetForMode(mode)) speed.getModeValue(mode) else null)?.tell(roads)
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = mode
		params.start = start
		params.end = end
		params.leftSide = isLeftSide
		return RouteCalculationResult(roads, params, null, null, true)
	}

	private fun roadsOf(route: RouteCalculationResult): Set<Long> = roads(route).mapTo(HashSet()) { it.getObject().getId() }

	/** Each of them once. */
	private fun roads(route: RouteCalculationResult): List<RouteSegmentResult> = route.originalRoute.orEmpty().filterNotNull()

	/** How much of the route's length runs on the roads. */
	private fun share(route: List<RouteSegmentResult>, roads: Set<Long>): Double {
		var length = 0.0
		var shared = 0.0
		for (segment in route) {
			length += segment.distance
			if (segment.getObject().getId() in roads) {
				shared += segment.distance
			}
		}
		return if (length > 0) shared / length else 1.0
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PhoneRoutes::class.java)
		/** A route that has more of its way in common with the chosen one is the same route. */
		const val MAX_SHARED = 0.8
		/** As the crow flies. The Java router needs far more time and memory than the native one. */
		const val MAX_DISTANCE_M = 150_000.0
	}
}
