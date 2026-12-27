package net.osmand.plus.mine.directions

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.settings.backend.ApplicationMode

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
	private var mode: ApplicationMode? = null

	private val late = Runnable {
		if (isWaiting && isPlanned()) {
			LOG.info("Quick start: no route yet, the directions come up")
			activity.mapRouteInfoMenu.show()
		}
	}
	private val tooLate = Runnable { giveUp() }

	/** Whether a trip can begin from here at once: the phone knows where it is, and goes by a mode that it finds ways for. */
	val isPossible: Boolean
		get() = app.locationProvider.lastKnownLocation != null && !routing.isFollowingMode && !routing.isPauseNavigation
			&& !activity.mapActions.routeMode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)

	fun start(to: LatLon, description: PointDescription?) {
		if (isWaiting) {
			return
		}
		LOG.info("Quick start: the route is asked for")
		destination = to
		mode = activity.mapActions.routeMode
		val targets = app.targetPointsHelper
		targets.removeAllWayPoints(false, true)
		targets.navigateToPoint(to, true, -1, description)
		activity.mapActions.enterRoutePlanningModeGivenGpx(null, null, null, true, false, MenuState.HEADER_ONLY)
		isWaiting = true
		handler.postDelayed(late, LATE_MILLIS)
		handler.postDelayed(tooLate, TOO_LATE_MILLIS)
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
		&& app.targetPointsHelper.pointToNavigate?.latLon == destination && app.targetPointsHelper.intermediatePoints.isEmpty()

	private companion object {
		val LOG = PlatformUtil.getLog(QuickStart::class.java)
		const val LATE_MILLIS = 2500L
		/** After that it would come as a surprise. */
		const val TOO_LATE_MILLIS = 30_000L
	}
}
