package net.osmand.plus.mine.navigation

import android.content.Intent
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.binary.RouteDataObject
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.RouteStep
import net.osmand.plus.mine.directions.RouteSteps
import net.osmand.plus.mine.distanceText
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.NextDirectionInfo
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteDirectionInfo
import net.osmand.plus.routing.data.AnnounceTimeDistances
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.shared.settings.enums.SpeedConstants
import java.util.Date
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * While a route is followed: the next turn at the top of the map, and a sheet at its foot with the rest of the trip. The card at the top has the turns after that one
 * as well, one beside the other; pulled up, the sheet has what else there is to do on a trip, and all of its turns in a list. Over its edge stand the speed, and another
 * way if [ahead] has one to offer.
 *
 * [onSearch]: places along the way are to be looked for. [onLayers]: what the map shows is to be chosen.
 */
class NavigationPanels(private val activity: MapActivity, private val traffic: TrafficTimes, val ahead: TripTraffic, private val voice: TripVoice,
	val onSearch: () -> Unit, val onLayers: () -> Unit) {

	val state = NavigationState()
	val sheet: RisingSheet = RisingSheet { tripPanel.visibility = View.GONE }

	private val app = activity.getApp()
	private val steps = RouteSteps(app)
	private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "Turns of a trip") }
	private val view = TripView(activity, ::freeRows)
	private val spot = IntArray(2)

	/** How far down the screen the card at the top reaches, in pixels. */
	var turnFoot by mutableIntStateOf(0)

	/** How high the card is that asks something over the edge of the sheet, in pixels. 0 without one. All of the way is shown above it. */
	var answerHeight = 0
		set(value) {
			if (field != value) {
				field = value
				if (view.isWhole) {
					view.showWhole()
				}
			}
		}

	// The route whose turns are on the card, or on their way there, and the turn that was the next one
	private var told: RouteCalculationResult? = null
	private var all = emptyList<RouteStep>()
	private var next: RouteDirectionInfo? = null
	private var after: RouteDirectionInfo? = null
	private var announce: AnnounceTimeDistances? = null

	// Android goes on giving the last fix for a while when there are no new ones
	private var fix: Location? = null
	private var fixedAt = 0L

	private val turnPanel = ComposeView(activity).apply {
		setContent { TurnPanel(this@NavigationPanels) }
	}
	private val tripPanel: ComposeView = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { TripPanel(this@NavigationPanels) }
	}

	/** How much of the map's top the next turn covers, in pixels. */
	val covered: Int get() = if (state.shown) turnPanel.height else 0

	/** There is something that Back takes away before all else. */
	val hasBack: Boolean get() = state.shown && (state.asking || sheet.height != SheetHeight.LOW || view.isHeld)

	/** The map shows all of the way that is left. */
	val isWhole: Boolean get() = view.isWhole

	init {
		sheet.moveTo(SheetHeight.LOW)
	}

	fun attach(parent: ViewGroup, index: Int) {
		parent.addView(turnPanel, index, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
		parent.addView(tripPanel, index + 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
		view.attach()
	}

	fun detach() {
		view.detach()
		// Android may take seconds to end a map that was left: until then nothing on it is to ask for anything
		state.shown = false
		worker.shutdownNow()
	}

	/** Called as the map's controls come and go. [hasPlace]: the sheet of a place is open. */
	fun show(shown: Boolean, searching: Boolean, hasPlace: Boolean, night: Boolean) {
		if (shown && !state.shown) {
			sheet.moveTo(SheetHeight.LOW)
			state.asking = false
			state.choosingVoice = false
			state.looked = null
			refresh()
		}
		state.shown = shown
		state.searching = searching
		state.night = night
		if (searching) {
			// The map goes to the places, and from there back to the phone
			state.looked = null
		}
		if (hasPlace || searching) {
			sheet.moveTo(SheetHeight.LOW)
		}
		if (shown && !searching) {
			if (!sheet.isShown) {
				tripPanel.visibility = View.VISIBLE
				sheet.show()
			}
		} else {
			sheet.hide()
		}
		view.follow(shown, searching)
		tellPlace()
	}

	/** Where in the window the upper edge of the sheet is, or of the card that asks something over it, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (tripPanel.visibility != View.VISIBLE || !sheet.isShown || tripPanel.height == 0) {
			return null
		}
		tripPanel.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, tripPanel.height.toFloat()).toInt() - answerHeight
	}

	private fun freeRows(): IntRange {
		turnPanel.getLocationInWindow(spot)
		val top = spot[1] + turnPanel.height
		// As the sheet will be, not as it is on its way there, and over the pill that leads back: the phone would be under that
		val low = sheet.stopOf(SheetHeight.LOW).toInt() - answerHeight - AndroidUtils.dpToPx(activity, FOLLOW_DP)
		return if (low > top) top..low else 0..activity.mapView.currentRotatedTileBox.pixHeight
	}

	/** The panels call this twice a second while they are on screen. */
	fun refresh() {
		// A trial drive that was asked for goes with the trip that has begun
		MapEngine.onTrip(app)
		val routing = app.routingHelper
		val route = routing.route
		if (route !== told) {
			onRoute(route)
		}
		val next = if (routing.isRouteCalculated) routing.getNextRouteDirectionInfo(NextDirectionInfo(), true) else null
		val direction = next?.directionInfo
		val lanes = next?.let { lanesOf(it) }
		if (!(lanes contentEquals state.lanes)) {
			state.lanes = lanes
		}
		state.leftSide = app.settings.DRIVING_REGION.get().leftHandDriving
		state.waiting = whyWaiting()
		if (next != null && direction != null) {
			state.turn = direction.turnType
			state.distance = if (next.distanceTo > 0) format(next.distanceTo) else ""
			state.street = steps.sign(direction, route, app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty())
		} else {
			state.turn = null
			state.distance = ""
			state.street = if (routing.isRouteCalculated || routing.isPublicTransportMode) app.getString(R.string.mine_follow_route) else ""
		}
		if (direction !== this.next) {
			this.next = direction
			state.index = if (direction == null) -1 else route.immutableAllDirections.indexOfFirst { it === direction }
			state.isEnd = direction != null && isEnd(direction, route)
			tellLater()
		}
		tellThen(next, route)
		state.metresLeft = routing.leftDistance
		state.load = traffic.of(route)?.load
		if (routing.isPublicTransportMode) tellRide() else {
			val seconds = routing.leftTime
			state.timeLeft = OsmAndFormatter.getFormattedDuration(seconds.toLong(), app)
			state.arrival = DateFormat.getTimeFormat(activity).format(Date(System.currentTimeMillis() + seconds * 1000L))
			state.about = "${format(routing.leftDistance)} · ${state.arrival}"
		}
		state.stop = app.targetPointsHelper.intermediatePoints.firstOrNull()?.onlyName
		if (state.stop == null) {
			state.asking = false
		}
		state.said = voice.said
		tellPlace()
		refreshSpeed()
	}

	/** By one of the phone's own public transport lines there is no way that OsmAnd leads along, and nobody knows when one is there: the lines are told, and where they lead to. */
	private fun tellRide() {
		val lines = app.transportRoutingHelper.activeRoute?.segments.orEmpty().mapNotNull { it.route?.ref }.filter { it.isNotEmpty() }.distinct()
		state.timeLeft = lines.joinToString(", ").ifEmpty { app.routingHelper.appMode.toHumanString() }
		state.arrival = ""
		state.about = app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty()
	}

	/** Another route is followed from now on. */
	private fun onRoute(route: RouteCalculationResult) {
		told = route
		next = null
		state.index = -1
		state.isEnd = false
		after = null
		all = emptyList()
		state.then = null
		state.later = emptyList()
		state.route++
		if (state.looked != null) {
			// That turn may not be on it
			goBack()
		} else if (view.isWhole && route.isCalculated) {
			view.showWhole()
		}
		if (!route.isCalculated || worker.isShutdown) {
			return
		}
		val destination = app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty()
		worker.execute {
			val found = try {
				steps.of(route, destination)
			} catch (e: RuntimeException) {
				LOG.error("No turns for the trip", e)
				emptyList()
			}
			app.runInUIThread {
				if (told === route) {
					all = found
					tellLater()
				}
			}
		}
	}

	private fun tellLater() {
		val index = state.index
		state.later = if (index < 0) emptyList() else all.filter { it.index > index }
	}

	private fun isEnd(direction: RouteDirectionInfo, route: RouteCalculationResult) =
		direction.distance == 0 && direction === route.immutableAllDirections.lastOrNull()

	/** The turn that follows on the next one before there is time to look at the phone again. */
	private fun tellThen(next: NextDirectionInfo?, route: RouteCalculationResult) {
		val direction = next?.let { soonAfter(it) }
		if (direction !== after) {
			after = direction
			state.then = direction?.let { NavigationState.Then(if (isEnd(it, route)) null else it.turnType) }
		}
	}

	private fun soonAfter(next: NextDirectionInfo): RouteDirectionInfo? {
		val first = next.directionInfo ?: return null
		val second = app.routingHelper.getNextRouteDirectionInfoAfter(next, NextDirectionInfo(), true) ?: return null
		val isSoon = second.distanceTo / first.averageSpeed <= SOON_SECONDS || second.distanceTo <= SOON_METRES && isByCar()
		return if (isSoon) second.directionInfo else null
	}

	/** What there is to wait for, or null. The next turn stays to be read meanwhile. */
	private fun whyWaiting(): String? {
		val location = app.locationProvider.lastKnownLocation
		val now = SystemClock.elapsedRealtime()
		if (location !== fix) {
			fix = location
			fixedAt = now
		}
		return when {
			!app.routingHelper.isRouteCalculated && !app.routingHelper.isPublicTransportMode -> app.getString(R.string.mine_rerouting)
			location == null || now - fixedAt > LOST_MS -> app.getString(R.string.mine_notice_no_location)
			app.routingHelper.isRouteBeingCalculated && app.routingHelper.isDeviatedFromRoute -> app.getString(R.string.mine_rerouting)
			else -> null
		}
	}

	private fun tellPlace() {
		state.isAway = !app.mapViewTrackingUtilities.isMapLinkedToLocation && app.locationProvider.lastStaleKnownLocation != null
	}

	private fun isByCar(): Boolean = app.routingHelper.appMode.isDerivedRoutingFrom(ApplicationMode.CAR)

	/** Speed and limit as OsmAnd's max speed widget finds them: the limit is of interest by car only, and the speed not on foot. */
	private fun refreshSpeed() {
		val routing = app.routingHelper
		val location = app.locationProvider.lastKnownLocation
		val isOnFoot = routing.appMode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN)
		val speed = if (location != null && location.hasSpeed() && !isOnFoot) location.speed else -1f
		val limit = if (!isByCar()) {
			0f
		} else if (routing.isFollowingMode && !routing.isDeviatedFromRoute) {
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
		state.speeding = if (known) speedingAt(speed, limit) else NavigationState.Speeding.NO
		state.americanSigns = app.settings.DRIVING_REGION.get().isAmericanTypeSigns
	}

	/** By the numbers that are on the screen: 30 where 30 is the limit is not too fast. */
	private fun speedingAt(speed: Float, limit: Float): NavigationState.Speeding {
		val shown = state.speed.toFloatOrNull()
		val most = state.limit?.toFloatOrNull()
		if (shown == null || most == null) {
			// The speed is told as the time for a mile
			return if (speed > limit + LEAST_ABOVE_MPS) NavigationState.Speeding.SOME else NavigationState.Speeding.NO
		}
		val much = if (app.settings.SPEED_SYSTEM.get() == SpeedConstants.KILOMETERS_PER_HOUR) MUCH_KMH else MUCH_MPH
		return when {
			shown <= most -> NavigationState.Speeding.NO
			shown < most + much -> NavigationState.Speeding.SOME
			else -> NavigationState.Speeding.MUCH
		}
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

	fun format(metres: Int): String = distanceText(app, metres)

	/** The card at the top has come to rest at one of its pages: the first is the next turn, and each of the others one after that. */
	fun turnedTo(page: Int) {
		val step = state.later.getOrNull(page - 1)
		if (state.searching || page > 0 && step == null || step?.index == state.looked) {
			return
		}
		if (step == null) goBack() else look(step)
	}

	/** The map goes to that turn, and the card at the top too. */
	fun look(step: RouteStep) {
		state.looked = step.index
		sheet.moveTo(SheetHeight.LOW)
		view.showTurn(step)
	}

	/** The map goes along with the phone again, and the card has the next turn. */
	fun goBack() {
		state.looked = null
		view.goBack()
		tellPlace()
		activity.refreshMap()
	}

	/** The next turn, in the list of all of them. */
	fun showNext() {
		sheet.moveTo(SheetHeight.LOW)
		goBack()
	}

	/** All of the way that is left, or back to the phone. */
	fun toggleWhole() {
		if (view.isWhole) {
			goBack()
			return
		}
		state.looked = null
		sheet.moveTo(SheetHeight.LOW)
		view.showWhole()
		activity.refreshMap()
	}

	/** Takes away what Back is to take away, see [hasBack]. */
	fun back() {
		when {
			state.asking -> state.asking = false
			sheet.height != SheetHeight.LOW -> sheet.moveTo(SheetHeight.LOW)
			else -> goBack()
		}
	}

	fun say(said: Said) {
		voice.said = said
		state.said = said
		state.choosingVoice = false
	}

	/** The cross: with a stop ahead it may be that alone which is not wanted any more. */
	fun close() {
		if (state.stop == null) {
			stop()
			return
		}
		state.asking = !state.asking
		if (state.asking) {
			// It is asked over the edge of the sheet, which would lie over it
			sheet.moveTo(SheetHeight.LOW)
		}
	}

	fun leaveOutStop() {
		state.asking = false
		sheet.moveTo(SheetHeight.LOW)
		app.targetPointsHelper.removeWayPoint(true, 0)
		LOG.info("Trip: the next stop is left out")
	}

	fun stop() {
		state.asking = false
		activity.mapActions.stopNavigationWithoutConfirm()
	}

	/** Where somebody is going and when they are there, for whoever waits for them. */
	fun share() {
		val name = app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty()
		val text = if (name.isEmpty()) app.getString(R.string.mine_trip_share_time, state.arrival) else app.getString(R.string.mine_trip_share_text, name, state.arrival)
		val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
		AndroidUtils.startActivityIfSafe(activity, Intent.createChooser(send, app.getString(R.string.mine_trip_share)))
	}

	/** OsmAnd's sheet of the route: other kinds of roads, stops, other ways to go. */
	fun openRoute() = activity.mapRouteInfoMenu.showHideMenu()

	private companion object {
		val LOG = PlatformUtil.getLog(NavigationPanels::class.java)
		/** How high the pill "Follow again" is, with what is free under it. */
		const val FOLLOW_DP = 64f
		/** A second turn is told with the first one if it comes so soon after it, by car also if it is no further than that. */
		const val SOON_SECONDS = 60f
		const val SOON_METRES = 500
		/** After so long without a new fix OsmAnd says that the signal is lost. */
		const val LOST_MS = 18_000L
		/** About 1 mph or 2 km/h. */
		const val LEAST_ABOVE_MPS = 0.5f
		/** So much over the limit is much. */
		const val MUCH_KMH = 10f
		const val MUCH_MPH = 5f
	}
}
