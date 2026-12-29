package net.osmand.plus.mine.navigation

import android.text.format.DateFormat
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.binary.RouteDataObject
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.traffic.Load
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.CurrentStreetName
import net.osmand.plus.routing.NextDirectionInfo
import net.osmand.plus.routing.data.AnnounceTimeDistances
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.TurnType
import java.util.Date

/** What the navigation panels show. */
class NavigationState {
	var shown by mutableStateOf(false)
	var night by mutableStateOf(false)
	var turn by mutableStateOf<TurnType?>(null)
	/** OsmAnd's lane values for the next turn, null when there are none or the turn is far. */
	var lanes by mutableStateOf<IntArray?>(null)
	var leftSide by mutableStateOf(false)
	var distance by mutableStateOf("")
	var street by mutableStateOf("")
	var timeLeft by mutableStateOf("")
	/** How full the way ahead is; null where nobody knows. */
	var load by mutableStateOf<Load?>(null)
	var distanceLeft by mutableStateOf("")
	var arrival by mutableStateOf("")
	var muted by mutableStateOf(false)
	/** Current speed without its unit; empty when the location has none. */
	var speed by mutableStateOf("")
	var speedUnit by mutableStateOf("")
	/** The road's limit without its unit; null when unknown or there is none. */
	var limit by mutableStateOf<String?>(null)
	var overLimit by mutableStateOf(false)
	var americanSigns by mutableStateOf(false)

	/** Places along the route are looked at: their list lies where the rest of the trip stands. */
	var searching by mutableStateOf(false)
}

/** While a route is followed: the next turn at the top of the map, the rest of the trip at the bottom, and over that another way if [ahead] has one to offer. */
class NavigationPanels(private val activity: MapActivity, private val traffic: TrafficTimes, val ahead: TripTraffic) {

	val state = NavigationState()

	private val app = activity.getApp()
	private var announce: AnnounceTimeDistances? = null
	private val turnPanel = ComposeView(activity).apply {
		setContent { TurnPanel(this@NavigationPanels) }
	}
	private val tripPanel = ComposeView(activity).apply {
		setContent { TripPanel(this@NavigationPanels) }
	}

	/** How much of the map's top the next turn covers, in pixels. */
	val covered: Int get() = if (state.shown) turnPanel.height else 0

	fun attach(parent: ViewGroup, index: Int) {
		parent.addView(turnPanel, index, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
		parent.addView(tripPanel, index + 1, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
	}

	fun show(shown: Boolean, night: Boolean) {
		if (shown && !state.shown) {
			refresh()
		}
		state.shown = shown
		state.night = night
	}

	/** The panels call this twice a second while they are on screen. */
	fun refresh() {
		// A trial drive that was asked for goes with the trip that has begun
		MapEngine.onTrip(app)
		val routing = app.routingHelper
		val next = if (routing.isRouteCalculated) routing.getNextRouteDirectionInfo(NextDirectionInfo(), true) else null
		val direction = next?.directionInfo
		val lanes = next?.let { lanesOf(it) }
		if (!(lanes contentEquals state.lanes)) {
			state.lanes = lanes
		}
		state.leftSide = app.settings.DRIVING_REGION.get().leftHandDriving
		if (next != null && direction != null) {
			state.turn = direction.turnType
			state.distance = if (next.distanceTo > 0) format(next.distanceTo) else ""
			state.street = CurrentStreetName(next, true).text.orEmpty()
				.ifEmpty { direction.getDescriptionRoutePart(activity, true).orEmpty() }
		} else {
			state.turn = null
			state.distance = ""
			state.street = app.getString(
				if (routing.isRouteCalculated) R.string.mine_follow_route else R.string.mine_rerouting)
		}
		val seconds = routing.leftTime
		state.load = traffic.of(routing.route)?.load
		state.timeLeft = OsmAndFormatter.getFormattedDuration(seconds.toLong(), app)
		state.distanceLeft = format(routing.leftDistance)
		state.arrival = DateFormat.getTimeFormat(activity).format(Date(System.currentTimeMillis() + seconds * 1000L))
		state.muted = routing.voiceRouter.isMute
		refreshSpeed()
	}

	/** Speed and limit as Google shows them at the bottom left; the limit as OsmAnd's max speed widget finds it. */
	private fun refreshSpeed() {
		val routing = app.routingHelper
		val location = app.locationProvider.lastKnownLocation
		val speed = if (location != null && location.hasSpeed()) location.speed else -1f
		val limit = if (routing.isFollowingMode && !routing.isDeviatedFromRoute) {
			routing.currentMaxSpeed
		} else {
			val segment = app.locationProvider.lastKnownRouteSegment
			if (segment != null && location != null) {
				segment.getMaximumSpeed(segment.bearingVsRouteDirection(location), app.settings.applicationMode.routeTypeProfile)
			} else {
				0f
			}
		}
		val known = limit > 0f && limit != RouteDataObject.NONE_MAX_SPEED
		state.speed = if (speed >= 0f) OsmAndFormatter.getFormattedSpeedValue(speed, app).value else ""
		state.speedUnit = OsmAndFormatter.getFormattedSpeedValue(speed.coerceAtLeast(0f), app).unit
		state.limit = if (known) OsmAndFormatter.getFormattedSpeedValue(limit, app).value else null
		state.overLimit = known && speed > limit + OVER_LIMIT_MPS
		state.americanSigns = app.settings.DRIVING_REGION.get().isAmericanTypeSigns
	}

	/** As OsmAnd's lanes widget: only when the turn is close enough to matter. */
	private fun lanesOf(next: NextDirectionInfo): IntArray? {
		val turn = next.directionInfo?.turnType ?: return null
		val lanes = turn.lanes
		if (lanes == null || lanes.isEmpty()) {
			return null
		}
		val mode = app.routingHelper.appMode
		val distances = announce?.takeIf { it.appMode == mode } ?: AnnounceTimeDistances(mode, app).also { announce = it }
		return if (distances.tooFarToDisplayLanes(turn, next.distanceTo)) null else lanes
	}

	private fun format(meters: Int): String = OsmAndFormatter.getFormattedDistance(meters.toFloat(), app)

	fun toggleVoice() {
		val voice = app.routingHelper.voiceRouter
		voice.isMute = !voice.isMute
		state.muted = voice.isMute
	}

	fun stop() = activity.mapActions.stopNavigationWithoutConfirm()

	fun openRoute() = activity.mapRouteInfoMenu.showHideMenu()

	private companion object {
		/** About 1 mph or 2 km/h over before the speed turns red. */
		const val OVER_LIMIT_MPS = 0.5f
	}
}
