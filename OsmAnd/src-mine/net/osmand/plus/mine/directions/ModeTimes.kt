package net.osmand.plus.mine.directions

import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * How long a trip that is planned takes by each mode, for the tabs of the directions sheet to say it, as Google
 * Maps' do. The route of the chosen mode says it for that one. The others are worked out after it, one at a time,
 * by the phone's native router, and given up at once when the trip needs a route itself. Only for the UI thread.
 */
class ModeTimes(private val app: OsmandApplication) {

	/** Seconds, by the key of the mode: none for a mode whose time is not known yet or that finds no way. */
	val seconds = mutableStateMapOf<String, Int>()

	private val routing: RoutingHelper get() = app.routingHelper

	private var start: Location? = null
	private var end: LatLon? = null
	private var stops = emptyList<LatLon>()

	/** The modes that find no way for this trip. */
	private val without = HashSet<String>()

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
		}
		val route = routing.route
		if (route.isCalculated && !route.isInitialCalculation) {
			seconds[(route.appMode ?: routing.appMode).stringKey] = route.getLeftTime(null)
		}
		if (!underWay && (route.isCalculated || routing.isPublicTransportMode)) {
			askNext()
		}
	}

	fun forget() {
		if (underWay) {
			routing.stopAsides()
			underWay = false
		}
		if (seconds.isNotEmpty()) {
			seconds.clear()
		}
		without.clear()
		start = null
		end = null
		trip++
	}

	private fun askNext() {
		val from = start ?: return
		val to = end ?: return
		val mode = ApplicationMode.getModesForRouting(app).firstOrNull { canAsk(it, from, to) } ?: return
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
		routing.calculateAside(params) { route: RouteCalculationResult? ->
			val took = SystemClock.elapsedRealtime() - began
			// Given up for a route of the trip's own: that one calls update() when it is there
			val givenUp = params.calculationProgress.isCancelled
			app.runInUIThread {
				if (asking == trip) {
					underWay = false
					if (!givenUp) {
						if (route != null && route.isCalculated) {
							seconds[key] = route.getLeftTime(null)
						} else {
							without.add(key)
						}
						LOG.info("The trip by $key: ${seconds[key]} s, found in $took ms")
						askNext()
					}
				}
			}
			true
		}
	}

	private fun canAsk(mode: ApplicationMode, from: Location, to: LatLon): Boolean {
		val key = mode.stringKey
		if (key in seconds || key in without || mode.routeService != RouteService.OSMAND
			|| mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)) {
			return false
		}
		// Walks are found by the slow router, and a longer one is of no use to anybody
		val most = if (mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN)) MOST_METRES_ON_FOOT else MOST_METRES
		return from.distanceTo(Location("", to.latitude, to.longitude)) < most
	}

	private companion object {
		val LOG = PlatformUtil.getLog(ModeTimes::class.java)
		/** The start of a trip from the phone's own place may move so far with the numbers still good. */
		const val MOVED_METRES = 150f
		const val MOST_METRES_ON_FOOT = 20_000f
		const val MOST_METRES = 400_000f
	}
}
