package net.osmand.plus.mine.search

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * How much longer a trip takes with a stop at a place, for the list of the places along its route to say it, as Google Maps' does. The phone's router works out the way by the place,
 * from some minutes before it to some minutes after it, and what the trip takes for that piece of its route is taken off. One after the other, and each only for as long as
 * somebody wants to know it: the row is on the screen. Only for the UI thread.
 */
class StopCosts(private val app: OsmandApplication) {

	private val turn = Mutex()

	/** In seconds, without what one does there. Null where that cannot be told. */
	suspend fun of(place: LatLon): Int? = turn.withLock {
		var longer: Int? = null
		var tries = 0
		while (longer == null && tries < MOST_TRIES) {
			tries++
			val detour = detour(place) ?: break
			val params = params(detour, place)
			val began = SystemClock.elapsedRealtime()
			val way = ask(params)
			if (params.calculationProgress.run { isCancelled && !memoryLimitExceeded }) {
				// The trip needed a route of its own
				continue
			}
			if (way == null || !way.isCalculated) {
				break
			}
			longer = max(0, way.getLeftTime(null) - detour.seconds.roundToInt())
			LOG.info("Route search: a stop takes $longer s more, by ${way.wholeDistance} m in place of ${detour.seconds.roundToInt()} s, found in ${SystemClock.elapsedRealtime() - began} ms")
		}
		longer
	}

	private suspend fun detour(place: LatLon): Detour? {
		val routing = app.routingHelper
		while (routing.isRouteBeingCalculated) {
			delay(LATER_MILLIS)
		}
		// Along a track the trip goes by that, whatever the router would do
		if (routing.appMode.routeService != RouteService.OSMAND || routing.isPublicTransportMode || routing.currentGPXRoute != null) {
			return null
		}
		// A server has other speeds than the phone: what is less by the one and more by the other would say nothing
		if (PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.onlineWays?.hasTold(routing.route) == true) {
			return null
		}
		val stops = app.targetPointsHelper.intermediatePoints.map { it.latLon }
		return withContext(Dispatchers.Default) { wayAhead(app)?.detour(place, stops) }
	}

	private fun params(detour: Detour, place: LatLon) = RouteCalculationParams().apply {
		ctx = app
		mode = app.routingHelper.appMode
		start = detour.from
		end = detour.to
		intermediates = listOf(place)
		// No trip that anybody has asked for: KnownRoutes keeps none of these
		extraIntermediates = true
		RoutingHelper.applyApplicationSettings(this, app.settings, mode)
	}

	private suspend fun ask(params: RouteCalculationParams): RouteCalculationResult? = suspendCancellableCoroutine { waiting ->
		app.routingHelper.calculateAside(params, false) { route: RouteCalculationResult? ->
			waiting.resume(route)
			true
		}
		waiting.invokeOnCancellation { params.calculationProgress.isCancelled = true }
	}

	private companion object {
		val LOG = PlatformUtil.getLog(StopCosts::class.java)
		const val LATER_MILLIS = 300L
		const val MOST_TRIES = 5
	}
}

/** "+4 min", or that a stop there makes next to no difference. */
internal fun costOnWay(app: OsmandApplication, seconds: Int): String =
	if (seconds < LEAST_SECONDS) app.getString(R.string.mine_way_no_longer) else app.getString(R.string.mine_way_longer, tripTime(app, seconds))

private const val LEAST_SECONDS = 60
