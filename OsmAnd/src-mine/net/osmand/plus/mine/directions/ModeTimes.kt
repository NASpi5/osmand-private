package net.osmand.plus.mine.directions

import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * How long a trip that is planned takes by each mode, for the tabs of the directions sheet to say it, as Google
 * Maps' do. The route of the chosen mode says it for that one. The others are worked out after it, one at a time,
 * by the phone's native router, and given up at once when the trip needs a route itself. A car takes as long as the
 * [traffic] has it, once that is known, or as it will at the time that the trip is [planned] for. Only for the UI thread.
 */
class ModeTimes(private val app: OsmandApplication, private val traffic: TrafficTimes, private val planned: PlannedTimes) {

	/** Seconds, by the key of the mode: none for a mode whose time is not known yet or that finds no way. For who sets off now. */
	private val seconds = mutableStateMapOf<String, Int>()

	private val routing: RoutingHelper get() = app.routingHelper

	private var start: Location? = null
	private var end: LatLon? = null
	private var stops = emptyList<LatLon>()

	/** The ways that have these times, by the same keys. */
	private val routes = HashMap<String, RouteCalculationResult>()

	/** The modes whose time is still to be found, by their keys. */
	private val coming = mutableStateMapOf<String, Boolean>()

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
		val before = start
		if (before == null || before.distanceTo(from) > MOVED_METRES || to != end || via != stops) {
			forget()
			start = from
			end = to
			stops = ArrayList(via)
			ApplicationMode.getModesForRouting(app).filter { isUseful(it, from, to) }.forEach { coming[it.stringKey] = true }
		}
		val route = routing.route
		if (route.isCalculated && !route.isInitialCalculation) {
			val key = (route.appMode ?: routing.appMode).stringKey
			take(key, route)
			coming.remove(key)
		}
		// Where there is no way by the chosen mode the others are worth the more
		val isSettled = route.isCalculated || routing.isPublicTransportMode
			|| !routing.isRouteBeingCalculated && routing.lastRouteCalcErrorShort != null
		if (!underWay && isSettled) {
			askNext()
		}
	}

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
		const val MOST_METRES_ON_FOOT = 20_000f
		const val MOST_METRES_BY_BICYCLE = 400_000f
		const val MOST_METRES = 1_500_000f
	}
}
