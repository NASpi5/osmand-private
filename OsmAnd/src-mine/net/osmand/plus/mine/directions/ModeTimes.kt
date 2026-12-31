package net.osmand.plus.mine.directions

import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * How long a trip that is planned takes by each mode, for the tabs of the directions sheet to say it, as Google
 * Maps' do. The route of the chosen mode says it for that one. The others are worked out after it, one at a time,
 * by the phone's native router, and given up at once when the trip needs a route itself. A car takes as long as the
 * [traffic] has it, once that is known, or as it will at the time that the trip is [planned] for. [online]: who finds
 * the ways that the phone does not. Only for the UI thread.
 */
class ModeTimes(private val app: OsmandApplication, private val traffic: TrafficTimes, private val planned: PlannedTimes, private val online: OnlineWays) {

	/** Seconds, by the key of the mode: none for a mode whose time is not known yet or that finds no way. For who sets off now. */
	private val seconds = mutableStateMapOf<String, Int>()

	private val routing: RoutingHelper get() = app.routingHelper

	private var start: Location? = null
	private var end: LatLon? = null
	private var stops = emptyList<LatLon>()

	/** What there was to find the ways with, the phone's maps and perhaps a server, and when that began. */
	private var means = 0
	private var beganAt = 0L

	/** The ways that have these times, by the same keys. */
	private val routes = HashMap<String, RouteCalculationResult>()

	/** The modes whose time is still to be found, by their keys. */
	private val coming = mutableStateMapOf<String, Boolean>()

	/** Those whose way a server was to be asked for, and could not be. */
	private val missed = HashSet<String>()

	/** Those that there is no way by. */
	private val none = mutableStateMapOf<String, Boolean>()

	/** Counts the trips: an answer for one before says nothing about this one. */
	private var trip = 0
	private var underWay = false

	/** To be called when the sheet is drawn up anew and when a route has come. Does little when nothing is new. */
	fun update() {
		val from = routing.lastFixedLocation
		val to = routing.finalLocation
		if (from == null || to == null || !routing.isRoutePlanningMode || routing.isFollowingMode
			|| routing.currentGPXRoute != null) {
			forget()
			return
		}
		val via = routing.intermediatePoints.orEmpty()
		val now = 31 * app.resourceManager.indexFileNames.hashCode() + if (online.isOn) 1 else 0
		val before = start
		if (before == null || to != end || via != stops || now != means || before.distanceTo(from) > MOVED_METRES && mayBeginAnew()) {
			forget()
			start = from
			end = to
			stops = ArrayList(via)
			means = now
			beganAt = SystemClock.elapsedRealtime()
			ApplicationMode.getModesForRouting(app).filter { isUseful(it, from, to) }.forEach { coming[it.stringKey] = true }
		}
		val route = routing.route
		if (route.isCalculated && !route.isInitialCalculation) {
			val key = (route.appMode ?: routing.appMode).stringKey
			take(key, route)
			coming.remove(key)
			none.remove(key)
			missed.remove(key)
			if (missed.isNotEmpty() && online.hasTold(route)) {
				// It answers again
				missed.forEach { coming[it] = true }
				missed.clear()
			}
		}
		// Where there is no way by the chosen mode the others are worth the more
		val hasNone = !route.isCalculated && !routing.isPublicTransportMode && !routing.isRouteBeingCalculated
			&& (routing.lastRouteCalcErrorShort != null || route.hasMissingMaps())
		if (hasNone) {
			// That was looked for as well as it could be
			val key = routing.appMode.stringKey
			coming.remove(key)
			if (routes.remove(key) != null) {
				// There was one before something was to be avoided
				seconds.remove(key)
				planned.look(this, routes.values.toList())
			}
			if (isSurelyNone(routing.appMode, route, to)) {
				none[key] = true
			}
		}
		if (!underWay && (hasNone || route.isCalculated || routing.isPublicTransportMode)) {
			askNext()
		}
	}

	/** Who looks at a far trip from the seat of a train has the server asked for all the modes again only now and then. */
	private fun mayBeginAnew(): Boolean = routes.values.none(online::hasTold) || SystemClock.elapsedRealtime() - beganAt > ANEW_MILLIS

	private fun take(key: String, route: RouteCalculationResult) {
		routes[key] = route
		seconds[key] = route.getLeftTime(null)
		planned.look(this, routes.values.toList())
	}

	/** How long the trip takes by this mode; null while that is not known, or if it finds no way. */
	fun secondsBy(mode: ApplicationMode): Int? = seconds[mode.stringKey]?.let { now -> routes[mode.stringKey]?.let(planned::secondsOf) ?: now }

	/** One of the ways takes another time than before. */
	fun trafficChanged(route: RouteCalculationResult) {
		routes.filterValues { it === route }.keys.forEach { seconds[it] = route.getLeftTime(null) }
	}

	/** The time by this mode is not known yet, but it will be, or that there is no way. */
	fun isComing(mode: ApplicationMode): Boolean = mode.stringKey in coming

	/** There is no way by this mode: it was looked for, on all the maps that it takes. */
	fun hasNone(mode: ApplicationMode): Boolean = mode.stringKey in none

	/** Not because a map is missing, and a server that was asked has said so, too. */
	private fun isSurelyNone(mode: ApplicationMode, route: RouteCalculationResult?, to: LatLon): Boolean =
		online.failureOf(mode, to)?.let { it == OnlineWays.Failure.NO_WAY } ?: (route?.hasMissingMaps() != true)

	/** The directions are left: no more is worked out for them. What is known stays on the tabs while their sheet goes. */
	fun stop() {
		if (underWay) {
			routing.stopAsides()
			underWay = false
		}
		start = null
		trip++
		planned.look(this, emptyList())
	}

	private fun forget() {
		stop()
		end = null
		missed.clear()
		none.clear()
		routes.clear()
		if (seconds.isNotEmpty()) {
			seconds.clear()
		}
		if (coming.isNotEmpty()) {
			coming.clear()
		}
	}

	private fun askNext() {
		val from = start ?: return
		val to = end ?: return
		val mode = ApplicationMode.getModesForRouting(app).firstOrNull { it.stringKey in coming } ?: return
		val key = mode.stringKey
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = mode
		params.start = from
		params.end = to
		params.intermediates = stops.ifEmpty { null }
		RoutingHelper.applyApplicationSettings(params, app.settings, mode)
		underWay = true
		val asking = trip
		val began = SystemClock.elapsedRealtime()
		routing.calculateAside(params, true) { route: RouteCalculationResult? ->
			val took = SystemClock.elapsedRealtime() - began
			// Given up for a route of the trip's own: that one calls update() when it is there
			val givenUp = params.calculationProgress.isCancelled
			app.runInUIThread {
				if (asking == trip) {
					underWay = false
					if (!givenUp) {
						if (route != null && route.isCalculated) {
							take(key, route)
							traffic.ask(route)
						} else if (online.failureOf(mode, to)?.isPassing == true) {
							missed.add(key)
						} else if (isSurelyNone(mode, route, to)) {
							none[key] = true
						}
						coming.remove(key)
						LOG.info("The trip by $key: ${seconds[key]} s, found in $took ms")
						askNext()
					}
				}
			}
			true
		}
	}

	private fun isUseful(mode: ApplicationMode, from: Location, to: LatLon): Boolean {
		if (mode.routeService != RouteService.OSMAND || mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)) {
			return false
		}
		// Walks are found by the slow router, and a longer one is of no use to anybody
		val most = when {
			mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> MOST_METRES_ON_FOOT
			mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> MOST_METRES_BY_BICYCLE
			else -> MOST_METRES
		}
		return from.distanceTo(Location("", to.latitude, to.longitude)) < most
	}

	private companion object {
		val LOG = PlatformUtil.getLog(ModeTimes::class.java)
		/** The start of a trip from the phone's own place may move so far with the numbers still good. */
		const val MOVED_METRES = 150f
		const val ANEW_MILLIS = 60_000L
		const val MOST_METRES_ON_FOOT = 20_000f
		const val MOST_METRES_BY_BICYCLE = 400_000f
		const val MOST_METRES = 1_500_000f
	}
}
