package net.osmand.plus.mine.directions

import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.traffic.ToldWay
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routing.IRouteInformationListener
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.RouteCalculationProgress
import net.osmand.util.MapUtils
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * The ways to go for a trip that is being planned: the route, and next to it others, for car and bicycle. On a
 * trip there is one at most, which is offered for a while (mine.navigation.TripTraffic).
 * OsmAnd's native router returns one route; its Java router can find more ([PhoneRoutes]), so that one searches
 * once the route is there, and the route itself comes as fast as before. A server that is asked for a way ([OnlineWays]) has told the others with it. Where the [traffic] is known each of
 * them takes as long as it does now, and one that is faster than the route by that is among them. What they take
 * at the time that the trip is [planned] for is what is said of them.
 */
class OtherRoutes(private val app: OsmandApplication, private val traffic: TrafficTimes, private val planned: PlannedTimes, private val online: OnlineWays) :
	IRouteInformationListener, TrafficTimes.Listener {

	/** A trip that is planned, by the [route] that was found first. Only for the UI thread, but for what stops a search. */
	private class Trip(val route: RouteCalculationResult) {
		val search = RouteCalculationProgress()
		var matching: RouteCalculationProgress? = null

		/** What was found beside it: by the traffic, and on the phone's maps. */
		var faster: RouteCalculationResult? = null
		var more = emptyList<RouteCalculationResult>()

		/** Those of them that are shown, the route at the head, and what tells them apart. */
		var ways = listOf(RouteWay.of(route))

		/** Counts what was found: of two answers to what tells the ways apart the later one holds. */
		var count = 0

		/** When somebody saw it first, and whether one of the ways was chosen since: by a finger, or as the fastest by far. */
		var beganAt = SystemClock.elapsedRealtime()
			private set
		val isChosen: Boolean get() = chosen != null

		/** The one that was, which stays among them whatever else is found. */
		var chosen: RouteCalculationResult? = null

		/** A faster way was asked for. */
		var isAsked = false

		fun has(route: RouteCalculationResult) = ways.any { it.route === route }

		fun beginAnew() {
			beganAt = SystemClock.elapsedRealtime()
			chosen = null
		}

		fun stop() {
			search.isCancelled = true
			matching?.isCancelled = true
		}
	}

	private val routing: RoutingHelper get() = app.routingHelper
	private val phone = PhoneRoutes(app)
	private val facts = FactsOfWays(app, online)
	private val searcher = workerNamed("Other routes")

	/** For what takes a moment only: it does not wait until the others are found. */
	private val worker = workerNamed("Ways to go")

	/** For the way that the traffic tells of as a faster one: all of it is looked up on the phone's maps, road by road. */
	private val matcher = workerNamed("Faster way")

	@Volatile
	private var trip: Trip? = null

	/** The last few trips with all their ways, for a route that is taken up again (KnownRoutes): they are there with it. */
	private val before = ArrayList<Trip>()

	private var told = emptyList<RouteWay>()

	@Volatile
	private var others = emptyList<RouteCalculationResult>()

	/** Called when [ways] are others than before, or another of them is the route now. On the UI thread. */
	var onChange: () -> Unit = {}

	/**
	 * The route and the others while a trip is planned, the one that was found first at the head, whichever is
	 * the route now. What tells them apart comes a moment after the route, the others some time after that. The
	 * same list until they change. Only for the UI thread.
	 */
	val ways: List<RouteWay>
		get() = if (isPlanning()) told else emptyList()

	/** On a trip: another way than the one that is followed, and what its bubble says. */
	private class Offered(val way: RouteWay, val label: String) {
		val ways = listOf(way)
		val routes = listOf(way.route)
	}

	@Volatile
	private var offered: Offered? = null

	/** The map is to have the chosen one alone: its steps are gone through one by one ([StepPage]). */
	@Volatile
	var isAlone = false

	/** The routes beside the chosen one, on the map. The same list until they change. */
	val shown: List<RouteCalculationResult>
		get() = if (isAlone) emptyList() else if (isPlanning()) others else if (routing.isFollowingMode) offered?.routes ?: emptyList() else emptyList()

	/** The ways with a bubble on the map. The same list until they change. */
	val marked: List<RouteWay>
		get() = if (isAlone) emptyList() else if (routing.isFollowingMode) offered?.ways ?: emptyList() else ways

	/** What the bubble of a way says: how long it takes, and in a second line what sets it apart. */
	fun labelOf(way: RouteWay): String {
		offered?.takeIf { it.way === way }?.let { return it.label }
		val word = when {
			told.size < 2 -> null
			way.hasTolls -> R.string.mine_way_tolls
			way.hasFerry -> R.string.mine_way_ferry
			else -> way.mark?.title
		}
		return listOfNotNull(tripTime(app, planned.secondsOf(way.route)), word?.let(app::getString)).joinToString("\n")
	}

	/** What the phone's maps know of a way that is listed. Not for the UI thread. */
	fun factsOf(route: RouteCalculationResult): WayFacts = facts.of(route)

	/** The last route of which the map had to ask that, planned or on a trip. */
	private var lookedUp: RouteCalculationResult? = null

	/**
	 * Where a bicycle has a lane or a path on the route, from which of its points to which: for the map, which asks each time it draws. None as long as nobody knows; the map is
	 * drawn once more then. On the UI thread.
	 */
	fun lanesOn(route: RouteCalculationResult): List<IntRange> {
		if (!isByBicycle(route.appMode)) {
			return emptyList()
		}
		val known = facts.known(route)
		if (known == null && route !== lookedUp) {
			lookedUp = route
			worker.execute {
				facts.of(route)
				app.runInUIThread { app.osmandMap.refreshMap() }
			}
		}
		return known?.lanes ?: emptyList()
	}

	/** Shows a way beside the one that is followed on a trip, or none any more. */
	fun offer(way: RouteWay?, label: String) {
		if (way !== offered?.way) {
			offered = way?.let { Offered(it, label) }
			app.osmandMap.refreshMap()
		}
	}

	/** One of them is touched on the map: what that does on a trip. */
	var onTakeOffered: () -> Unit = {}

	fun attach() {
		routing.addListener(this)
		traffic.addListener(this)
	}

	fun detach() {
		routing.removeListener(this)
		traffic.removeListener(this)
		forget()
	}

	private fun workerNamed(name: String): ExecutorService = Executors.newSingleThreadExecutor { task ->
		Thread(task, name).apply { priority = Thread.NORM_PRIORITY - 1 }
	}

	/** The route shown at the point, at most so many metres away, unless the chosen route is as close. */
	fun at(point: LatLon, metres: Double): RouteCalculationResult? {
		val nearest = shown.minByOrNull { distance(it, point) } ?: return null
		val away = distance(nearest, point)
		return nearest.takeIf { away <= metres && away < distance(routing.route, point) }
	}

	/** Makes one of them the route: the sheet shows it, and Start follows it. */
	fun choose(route: RouteCalculationResult) {
		if (routing.isFollowingMode) {
			onTakeOffered()
			return
		}
		val trip = trip
		trip?.chosen = route
		// Not on the UI thread: OsmAnd looks up the points along the route
		worker.execute {
			// Something else may be planned by now
			if (trip === this.trip && routing.chooseRoute(route)) {
				LOG.info("Other route chosen")
			} else {
				app.runInUIThread { onChange() }
			}
		}
	}

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>?) {
		val route = routing.route
		val same = trip
		if (same != null && same.has(route)) {
			show(same)
			return
		}
		forget()
		if (routing.isFollowingMode) {
			before.clear()
			offer(null, "")
		}
		val end = routing.finalLocation
		if (end == null || !isPlanning() || !route.isCalculated || route.isInitialCalculation) {
			return
		}
		val known = before.lastOrNull { it.has(route) }
		if (known != null) {
			known.beginAnew()
			look(known)
			show(known)
			takeFastest(known)
			return
		}
		val trip = Trip(route)
		// The question first: until it is answered nobody says that there is no traffic
		look(trip)
		show(trip)
		tellApart(trip)
		if (canHaveOthers()) {
			val mode = routing.appMode
			searcher.execute { search(trip, mode, end) }
		} else {
			keep(trip)
		}
	}

	override fun routeWasCancelled() {
		offer(null, "")
		forget()
		lookedUp = null
	}

	override fun routeWasFinished() = routeWasCancelled()

	private fun forget() {
		trip?.stop()
		trip = null
		traffic.watch(emptyList())
		planned.look(this, emptyList())
		others = emptyList()
		if (told.isNotEmpty()) {
			told = emptyList()
			changed()
		}
	}

	/** Its ways are what is shown from now on. In lists of their own each time: who shows them looks whether they are the same ones. */
	private fun show(trip: Trip) {
		this.trip = trip
		val route = routing.route
		others = trip.ways.map { it.route }.filter { it !== route }
		told = ArrayList(trip.ways)
		changed()
	}

	private fun changed() {
		app.osmandMap.refreshMap()
		onChange()
	}

	/** The ways take another time than before: the trip is planned for another hour, or it is known by now what they take then. */
	fun timesChanged() {
		trip?.takeIf { isPlanning() }?.let(::show)
	}

	private fun isPlanning(): Boolean =
		routing.isRoutePlanningMode && !routing.isFollowingMode && !routing.isPublicTransportMode

	/** Not with stops on the way or along a track: the router finds no others then. */
	private fun canHaveOthers(): Boolean = routing.appMode.routeService == RouteService.OSMAND
		&& routing.intermediatePoints.isNullOrEmpty() && routing.currentGPXRoute == null

	private fun search(trip: Trip, mode: ApplicationMode, end: LatLon) {
		if (trip.search.isCancelled) {
			return
		}
		val began = System.currentTimeMillis()
		val found = try {
			online.others(trip.route, end, MAX_OTHERS)?.filterNot { phone.isAlike(it, trip.route) } ?: phone.others(trip.route, mode, end, MAX_OTHERS, trip.search)
		} catch (e: Exception) {
			LOG.error("No other routes", e)
			return
		} catch (e: OutOfMemoryError) {
			LOG.error("No other routes: out of memory")
			return
		}
		LOG.info("Other routes: ${found.size} in ${System.currentTimeMillis() - began} ms")
		app.runInUIThread {
			if (!trip.search.isCancelled) {
				trip.more = found
				keep(trip)
				tellApart(trip)
			}
		}
	}

	/** No more is looked for: it is there with all its ways when it is planned again. */
	private fun keep(trip: Trip) {
		if (before.size == MOST_BEFORE) {
			before.removeAt(0)
		}
		before.add(trip)
	}

	/** Finds out what tells the ways of a trip apart, now that there is another one, and has them shown. */
	private fun tellApart(trip: Trip) {
		val count = ++trip.count
		val faster = trip.faster
		val more = trip.more
		val chosen = trip.chosen
		val language = app.settings.MAP_PREFERRED_LOCALE.get()
		val latin = app.settings.MAP_TRANSLITERATE_NAMES.get()
		worker.execute {
			val routes = listOf(trip.route) + beside(trip.route, faster, more, chosen)
			val apart = try {
				RouteWay.tellApart(routes, language, latin, facts::of)
			} catch (e: RuntimeException) {
				LOG.error("The ways are not told apart", e)
				routes.map { RouteWay.of(it) }
			}
			app.runInUIThread {
				if (count == trip.count && trip.chosen.let { it != null && it !== chosen && apart.none { way -> way.route === it } }) {
					// It was chosen in the meantime
					tellApart(trip)
				} else if (count == trip.count) {
					trip.ways = apart
					// Another trip may be planned by now
					if (this.trip === trip) {
						look(trip)
						show(trip)
						takeFastest(trip)
					}
				}
			}
		}
	}

	/** The ways next to the [first]: the one that is [chosen], the [faster] one unless it is much like that, and then those that are not like either. */
	private fun beside(first: RouteCalculationResult, faster: RouteCalculationResult?, more: List<RouteCalculationResult>, chosen: RouteCalculationResult?): List<RouteCalculationResult> {
		val kept = chosen?.takeIf { it !== first }
		val new = faster?.takeIf { it !== kept && (kept == null || !phone.isAlike(it, kept)) }
		return (listOfNotNull(kept, new) + more.filter { it !== kept && (faster == null || !phone.isAlike(it, faster)) }).take(MAX_OTHERS)
	}

	/** The traffic on all its ways is asked about, now and as long as they are looked at. */
	private fun look(trip: Trip) {
		val routes = trip.ways.map { it.route }
		askFaster(trip)
		traffic.watch(routes)
		planned.look(this, routes)
	}

	/** Once for each trip. Not with stops on the way, of which such a way would know nothing. */
	private fun askFaster(trip: Trip) {
		if (!trip.isAsked && isPlanning() && canHaveOthers()) {
			trip.isAsked = traffic.ask(trip.route, fasterAfter = 0) { told -> if (told != null) match(trip, told) }
		}
	}

	/** A faster way was told: it becomes one of the ways to go if the phone's maps have its roads. */
	private fun match(trip: Trip, told: ToldWay) {
		val end = routing.finalLocation
		val mode = trip.route.appMode
		if (this.trip !== trip || end == null || mode == null) {
			// For when it is planned again
			trip.isAsked = false
			return
		}
		val progress = RouteCalculationProgress()
		trip.matching = progress
		matcher.execute {
			val route = phone.along(told.points, trip.route.immutableAllLocations.first(), end, mode, progress)
			app.runInUIThread {
				if (progress.isCancelled) {
					// Something else was planned meanwhile, and perhaps this one is again by now
					trip.isAsked = false
					if (this.trip === trip) {
						askFaster(trip)
					}
					return@runInUIThread
				}
				val saved = if (route != null && traffic.lay(route, told) != null) traffic.costOf(trip.route) - traffic.costOf(route) else null
				LOG.info("Faster way: ${if (saved == null) "not on the phone's maps" else "$saved s less"}")
				if (saved != null && saved > 0) {
					trip.faster = route
					tellApart(trip)
				}
			}
		}
	}

	override fun trafficChanged(route: RouteCalculationResult) {
		val trip = trip ?: return
		if (!isPlanning() || !trip.has(route)) {
			return
		}
		if (route === trip.route) {
			// It may have been asked about for something else before
			askFaster(trip)
		}
		show(trip)
		takeFastest(trip)
	}

	/** The ways have only just come and nobody has chosen one: if one is faster by far with the traffic as it is, that is the one to take. */
	private fun takeFastest(trip: Trip) {
		val route = routing.route
		if (trip.isChosen || !isPlanning() || planned.time != null || SystemClock.elapsedRealtime() - trip.beganAt > CHOOSE_MS || traffic.of(route) == null) {
			return
		}
		val best = trip.ways.map { it.route }.filter { traffic.of(it) != null }.minByOrNull(traffic::costOf) ?: return
		val seconds = traffic.costOf(route)
		if (best !== route && seconds - traffic.costOf(best) >= max(LEAST_SAVED_S, seconds * LEAST_SAVED)) {
			LOG.info("The fastest way with the traffic is taken")
			choose(best)
		}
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
		const val MOST_BEFORE = 8
		/** After that somebody has read what is there. */
		const val CHOOSE_MS = 6000L
		const val LEAST_SAVED_S = 60.0
		const val LEAST_SAVED = 0.04
	}
}
