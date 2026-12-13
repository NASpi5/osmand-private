package net.osmand.plus.mine.directions

import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.IRouteInformationListener
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.RouteCalculationProgress
import net.osmand.router.RoutePlannerFrontEnd.RouteCalculationMode
import net.osmand.router.RouteSegmentResult
import net.osmand.util.MapUtils
import java.io.RandomAccessFile
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Other ways to go, next to the route in the directions sheet, for car and bicycle. OsmAnd's native router
 * returns one route; its Java router can find more (HHAlternativeRoutes), so that one searches once the
 * route is there, and the route itself comes as fast as before.
 */
class OtherRoutes(private val app: OsmandApplication) : IRouteInformationListener {

	private val routing: RoutingHelper get() = app.routingHelper
	private val executor: ExecutorService = Executors.newSingleThreadExecutor { task ->
		Thread(task, "Other routes").apply { priority = Thread.NORM_PRIORITY - 1 }
	}

	// The route that was found first and the others, whichever of them is chosen. Only for the UI thread
	private var all = emptyList<RouteCalculationResult>()
	private var underWay: RouteCalculationProgress? = null

	@Volatile
	private var others = emptyList<RouteCalculationResult>()

	/** The routes beside the chosen one, while a trip is planned. The same list until they change. */
	val shown: List<RouteCalculationResult>
		get() = if (isPlanning()) others else emptyList()

	fun attach() = routing.addListener(this)

	fun detach() {
		routing.removeListener(this)
		forget()
	}

	/** The route shown at the point, at most so many metres away, unless the chosen route is as close. */
	fun at(point: LatLon, metres: Double): RouteCalculationResult? {
		val nearest = shown.minByOrNull { distance(it, point) } ?: return null
		val away = distance(nearest, point)
		return nearest.takeIf { away <= metres && away < distance(routing.route, point) }
	}

	/** Makes one of them the route: the sheet shows it, and Start follows it. */
	fun choose(route: RouteCalculationResult) {
		// Not on the UI thread: OsmAnd looks up the points along the route
		executor.execute {
			if (routing.chooseRoute(route)) {
				LOG.info("Other route chosen")
			}
		}
	}

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>?) {
		val route = routing.route
		if (all.any { it === route }) {
			others = all.filter { it !== route }
			app.osmandMap.refreshMap()
			return
		}
		forget()
		val end = routing.finalLocation
		if (end != null && isPlanning() && canHaveOthers(route)) {
			val progress = RouteCalculationProgress()
			underWay = progress
			val mode = routing.appMode
			executor.execute { search(route, mode, end, progress) }
		}
	}

	override fun routeWasCancelled() = forget()

	override fun routeWasFinished() = forget()

	private fun forget() {
		underWay?.isCancelled = true
		underWay = null
		all = emptyList()
		if (others.isNotEmpty()) {
			others = emptyList()
			app.osmandMap.refreshMap()
		}
	}

	private fun isPlanning(): Boolean =
		routing.isRoutePlanningMode && !routing.isFollowingMode && !routing.isPublicTransportMode

	/** Not with stops on the way or along a track: the router finds no others then. */
	private fun canHaveOthers(route: RouteCalculationResult): Boolean =
		route.isCalculated && !route.isInitialCalculation
			&& routing.appMode.routeService == RouteService.OSMAND
			&& routing.intermediatePoints.isNullOrEmpty() && routing.currentGPXRoute == null

	private fun search(route: RouteCalculationResult, mode: ApplicationMode, end: LatLon,
		progress: RouteCalculationProgress) {
		if (progress.isCancelled) {
			return
		}
		val began = System.currentTimeMillis()
		val found = try {
			find(route, mode, end, progress)
		} catch (e: Exception) {
			LOG.error("No other routes", e)
			return
		} catch (e: OutOfMemoryError) {
			LOG.error("No other routes: out of memory")
			return
		}
		LOG.info("Other routes: ${found.size} in ${System.currentTimeMillis() - began} ms")
		app.runInUIThread {
			// The trip may have changed since
			if (!progress.isCancelled && found.isNotEmpty() && routing.route === route) {
				all = listOf(route) + found
				others = found
				app.osmandMap.refreshMap()
			}
		}
	}

	private fun find(route: RouteCalculationResult, mode: ApplicationMode, end: LatLon,
		progress: RouteCalculationProgress): List<RouteCalculationResult> {
		val from: Location = route.immutableAllLocations.first()
		val start = LatLon(from.latitude, from.longitude)
		if (MapUtils.getDistance(start, end) > MAX_DISTANCE_M) {
			return emptyList()
		}
		// The profile's own settings: roads to avoid, vehicle size and so on
		val environment = routing.getRoutingEnvironment(app, mode, start, end) ?: return emptyList()
		val router = environment.router
		// None for walks, which only the slow router plans
		val config = router.getHHRoutingConfig() ?: return emptyList()
		config.calcAlternative(MAX_OTHERS)
		router.setHHRouteCpp(false)
		router.setUseOnlyHHRouting(true)
		val leftSide = app.settings.DRIVING_REGION.get().leftHandDriving
		val readers = ArrayList<BinaryMapIndexReader>()
		try {
			// Readers of its own: a reader has one place in its file, and the next route may need the app's
			for (reader in environment.ctx.maps) {
				readers.add(BinaryMapIndexReader(RandomAccessFile(reader.file, "r"), reader))
			}
			val context = router.buildRoutingContext(environment.ctx.config, null, readers.toTypedArray(),
				RouteCalculationMode.NORMAL)
			context.leftSideNavigation = leftSide
			context.calculationProgress = progress
			val result = router.searchRoute(context, start, end, emptyList())
			if (result == null || !result.isCorrect || progress.isCancelled) {
				return emptyList()
			}
			val params = RouteCalculationParams()
			params.ctx = app
			params.mode = mode
			params.start = from
			params.end = end
			params.leftSide = leftSide
			val roads = route.immutableAllSegments.mapTo(HashSet()) { it.getObject().getId() }
			// The Java router's best route as well, in case it is not the native one's
			val ways = ArrayList<List<RouteSegmentResult>>()
			ways.add(result.list)
			ways.addAll(result.alternatives)
			return ways.filter { it.isNotEmpty() && share(it, roads) < MAX_SHARED }
				.take(MAX_OTHERS)
				.map { RouteCalculationResult(it, params, null, null, true) }
				.filter { it.isCalculated }
		} finally {
			readers.forEach { it.close() }
		}
	}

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

	private fun distance(route: RouteCalculationResult, point: LatLon): Double {
		val line = route.immutableAllLocations
		var least = Double.MAX_VALUE
		for (i in 1 until line.size) {
			val a = line[i - 1]
			val b = line[i]
			least = minOf(least, MapUtils.getOrthogonalDistance(point.latitude, point.longitude,
				a.latitude, a.longitude, b.latitude, b.longitude))
		}
		return least
	}

	private companion object {
		val LOG = PlatformUtil.getLog(OtherRoutes::class.java)
		const val MAX_OTHERS = 2
		/** A route that has more of its way in common with the chosen one is the same route. */
		const val MAX_SHARED = 0.8
		/** As the crow flies. The Java router needs far more time and memory than the native one. */
		const val MAX_DISTANCE_M = 150_000.0
	}
}
