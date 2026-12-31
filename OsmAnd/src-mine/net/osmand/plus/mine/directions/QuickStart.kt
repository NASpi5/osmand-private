package net.osmand.plus.mine.directions

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.util.MapUtils

/**
 * "Start" on the sheet of a place: the trip begins with that one tap, as in Google Maps. The sheet stays until the route is
 * there, which is a moment on a phone. Where that takes longer, or no way is found, the sheet of the directions comes up
 * meanwhile: it shows how far the search for the route is, or what is missing.
 */
class QuickStart(private val activity: MapActivity) {

	/** The route is on its way, and the trip begins with it. */
	var isWaiting by mutableStateOf(false)
		private set

	private val app = activity.getApp()
	private val routing = app.routingHelper
	private val handler = Handler(Looper.getMainLooper())
	private var destination: LatLon? = null
	private var stops = emptyList<LatLon>()
	private var mode: ApplicationMode? = null

	/** When somebody has tapped for it. Of the clock that goes on while the phone sleeps. */
	private var askedAt = 0L

	private val late = Runnable {
		if (isWaiting && isPlanned() && isOnScreen) {
			LOG.info("Quick start: no route yet, the directions come up")
			activity.mapRouteInfoMenu.show()
		}
	}
	private val tooLate = Runnable {
		// Else [onResume] does it: a sheet cannot come while the app is away
		if (isOnScreen) {
			giveUpLate()
		}
	}

	/** The trip that somebody waits for. */
	class Kept internal constructor(internal val destination: LatLon, internal val stops: List<LatLon>, internal val mode: ApplicationMode?, internal val askedAt: Long)

	private val isOnScreen: Boolean get() = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

	/** Whether a trip there can begin at once: the phone knows where it is, and nobody would first have to look how to come so far. */
	fun isPossible(to: LatLon?): Boolean {
		val here = app.locationProvider.lastKnownLocation ?: return false
		return to != null && !routing.isFollowingMode && !routing.isPauseNavigation && MapUtils.getDistance(to, here.latitude, here.longitude) < FARTHEST_METRES
	}

	/** The trip to that place is about to begin. */
	fun isWaitingFor(to: LatLon?): Boolean = isWaiting && to != null && to == destination

	/** The trip begins as the last one did, or by [chosen] and by way of the [stops]. */
	fun start(to: LatLon, description: PointDescription?, chosen: ApplicationMode? = null, stops: List<AskedStop> = emptyList()) {
		if (isWaitingFor(to)) {
			return
		}
		// It may be another place that somebody has tapped it for before
		giveUp()
		LOG.info("Quick start: the route is asked for")
		destination = to
		askedAt = SystemClock.elapsedRealtime()
		val mode = chosen ?: activity.leadingMode
		this.mode = mode
		this.stops = stops.map { it.at }
		val targets = app.targetPointsHelper
		targets.removeAllWayPoints(false, true)
		stops.forEachIndexed { index, stop -> targets.navigateToPoint(stop.at, false, index, stop.name) }
		targets.navigateToPoint(to, true, -1, description)
		activity.mapActions.enterRoutePlanningModeGivenGpx(null, mode, null, null, true, false, MenuState.HEADER_ONLY, null)
		isWaiting = true
		handler.postDelayed(late, LATE_MILLIS)
		handler.postDelayed(tooLate, TOO_LATE_MILLIS)
	}

	/** For the screen that comes once the phone is turned. Null if nobody waits. */
	fun keep(): Kept? = destination?.takeIf { isWaiting }?.let { Kept(it, stops, mode, askedAt) }

	fun restore(kept: Kept) {
		destination = kept.destination
		stops = kept.stops
		mode = kept.mode
		askedAt = kept.askedAt
		isWaiting = true
		val gone = SystemClock.elapsedRealtime() - askedAt
		handler.postDelayed(late, (LATE_MILLIS - gone).coerceAtLeast(0))
		handler.postDelayed(tooLate, (TOO_LATE_MILLIS - gone).coerceAtLeast(0))
	}

	/** Called when a route has come. */
	fun routeFound() {
		if (!isWaiting || !routing.isRouteCalculated) {
			return
		}
		val isPlanned = isPlanned()
		giveUp()
		if (isPlanned) {
			LOG.info("Quick start: the trip begins with its route")
			activity.contextMenu.close()
			if (activity.mapRouteInfoMenu.isVisible) {
				activity.mapRouteInfoMenu.hide()
			}
			activity.mapActions.startNavigation()
		}
	}

	/** The app is on the screen again. While it was not, nobody was told of a route, and nobody looks at a trip that would begin much later. */
	fun onResume() {
		if (isWaiting) {
			if (SystemClock.elapsedRealtime() - askedAt < TOO_LATE_MILLIS) routeFound() else giveUpLate()
		}
	}

	/** The trip does not begin by itself any more, but the directions are there for it. */
	private fun giveUpLate() {
		val isPlanned = isWaiting && isPlanned()
		giveUp()
		if (isPlanned && !activity.mapRouteInfoMenu.isVisible) {
			activity.mapRouteInfoMenu.show()
		}
	}

	/** Called as the map's controls come and go: nothing begins by itself once the directions were left or changed. */
	fun follow() {
		if (isWaiting && !isPlanned()) {
			giveUp()
		}
	}

	fun giveUp() {
		isWaiting = false
		handler.removeCallbacks(late)
		handler.removeCallbacks(tooLate)
	}

	/** Whether it is still that trip which is planned. */
	private fun isPlanned(): Boolean = routing.isRoutePlanningMode && !routing.isFollowingMode && routing.appMode == mode
		&& app.targetPointsHelper.run { pointToNavigate?.latLon == destination && pointToStart == null && intermediatePoints.map { it.latLon } == stops }

	private companion object {
		val LOG = PlatformUtil.getLog(QuickStart::class.java)
		const val LATE_MILLIS = 2500L
		/** After that it would come as a surprise. */
		const val TOO_LATE_MILLIS = 30_000L
		const val FARTHEST_METRES = 600_000.0
	}
}
