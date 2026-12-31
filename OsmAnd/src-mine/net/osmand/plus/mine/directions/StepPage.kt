package net.osmand.plus.mine.directions

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.map.MapFingers
import net.osmand.plus.mine.map.MapScreenState
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.layers.RouteActionPoint
import net.osmand.util.MapUtils

/** What [StepPageUi] shows. */
internal class StepPageState {
	var isOpen by mutableStateOf(false)
	var isNight by mutableStateOf(false)
	var steps by mutableStateOf(emptyList<RouteStep>())

	/** Which of them one looks at. */
	var index by mutableIntStateOf(0)

	/** A finger moves the words: they lead, until they are at rest, and else they go where [index] has them. */
	var isSwiped by mutableStateOf(false)

	/** The hills on the way; null by car, and where there are hardly any. */
	var climb by mutableStateOf<RouteClimb?>(null)

	/** Where a finger on the heights has taken the map, as a part of the way from 0 to 1. Null once the map is elsewhere. */
	var along by mutableStateOf<Float?>(null)

	/** Where on the screen that is: in the middle of the map that is left. */
	var middle by mutableStateOf(IntOffset.Zero)

	/** How high the bar with the step is, and what stands at the foot, in pixels; -1 until that is known. */
	var head = -1
	var foot = -1
}

/**
 * Goes through the steps of a way before anybody sets off, as Google Maps does: they stand at the top one by one, and the map goes to each from close by, with an arrow through the turn. A swipe
 * leads to the next one, and so does a button. On foot and by bicycle the heights of the way are at the foot, where a finger takes the map along it.
 *
 * It lies over the sheet of the directions, which comes back as it was left, the list where it was. [onLocation]: the phone's place is to be seen.
 */
internal class StepPage(private val activity: MapActivity, private val list: RouteList, private val others: OtherRoutes, private val points: RoutePoints, private val mapFit: MapFit,
	val map: MapScreenState, val onLocation: () -> Unit) {

	val state = StepPageState()

	private val app = activity.app
	private var view: ComposeView? = null
	private val away = Runnable { view?.visibility = View.GONE }
	private val onBack = object : OnBackPressedCallback(true) {
		override fun handleOnBackPressed() = close()
	}

	/** The step that is to be looked at once the steps are known, or the directions are there again on a phone that was turned. */
	private var waiting: Int? = null
	private var waitingUntil = 0L

	/** The map is to go to the step once it is known how much of it is free. */
	private var isLookDue = false

	/** How much of it was not when it last went to one: the heights can come later than all else. */
	private var looked: Pair<Int, Int>? = null

	/** Since then it has been taken elsewhere, and stays there. */
	private var isMoved = false
	private val fingers = MapFingers(activity) { isMoved = true }

	/** So many pages of OsmAnd's were there when it opened: one more has the screen for itself. */
	private var screens = 0

	/** Where a finger on the heights has taken the map. */
	private var taken: LatLon? = null

	val isOpen: Boolean get() = state.isOpen

	/** The way that is gone through, in words for somebody else. */
	fun share() = list.share()

	/** How far along the way one looks, from 0 to 1. */
	val part: Float
		get() {
			val steps = state.steps
			val whole = steps.firstOrNull()?.left ?: 0
			return state.along ?: if (whole > 0) 1f - steps[state.index].left.toFloat() / whole else 0f
		}

	/** Opens at one of the steps in the list. */
	fun open(index: Int) {
		val steps = list.state.steps
		if (isOpen) {
			return
		}
		if (steps.isEmpty() || !activity.mapRouteInfoMenu.isVisible) {
			restore(index)
			return
		}
		waiting = null
		LOG.info("Directions: the steps one by one, ${steps.size} of them")
		val view = view ?: ComposeView(activity).also {
			view = it
			it.setContent { StepPageUi(this) }
			(activity.findViewById<View>(R.id.map_hud_container).parent as ViewGroup).addView(it, MATCH_PARENT, MATCH_PARENT)
		}
		view.removeCallbacks(away)
		view.visibility = View.VISIBLE
		state.steps = steps
		state.index = index.coerceIn(0, steps.lastIndex)
		state.isSwiped = false
		state.along = null
		state.isNight = list.state.night
		state.isOpen = true
		screens = screens()
		cover(true)
		// The last one that comes is asked first, and OsmAnd's sheet has one of its own
		onBack.remove()
		activity.onBackPressedDispatcher.addCallback(activity, onBack)
		activity.mapView.addTouchListener(fingers)
		isLookDue = true
	}

	/** Back to the directions. */
	fun close() {
		waiting = null
		if (!isOpen) {
			return
		}
		LOG.info("Directions: the steps one by one are over")
		leave()
		cover(false)
		// It is the ways again that the map is to show, over a sheet that is low
		mapFit.release()
		list.wantsFit = true
		view?.postDelayed(away, AWAY_MILLIS)
		activity.refreshMap()
	}

	/** The sheet, the card with the two ends and the other ways are not there while this is. */
	private fun cover(isCovered: Boolean) {
		points.isCovered = isCovered
		others.isAlone = isCovered
		mapFit.isTaken = isCovered
		val sheet = activity.findViewById<View>(R.id.routeMenuContainer)
		sheet.animate().cancel()
		if (isCovered) {
			sheet.animate().alpha(0f).setDuration(FADE_MILLIS).withEndAction { if (isOpen) sheet.visibility = View.INVISIBLE }.start()
		} else {
			sheet.alpha = 1f
			sheet.visibility = View.VISIBLE
		}
	}

	/** The step to come back to on the next screen, that of a phone which was turned. */
	fun keep(): Int? = if (isOpen) state.index else waiting

	fun restore(index: Int) {
		waiting = index
		waitingUntil = SystemClock.uptimeMillis() + WAIT_MILLIS
	}

	fun detach() {
		view?.removeCallbacks(away)
		if (isOpen) {
			leave()
			others.isAlone = false
		}
	}

	private fun leave() {
		state.isOpen = false
		onBack.remove()
		activity.mapView.removeTouchListener(fingers)
		EngineOverlays.setStep(null)
	}

	private fun screens(): Int = activity.supportFragmentManager.backStackEntryCount

	/** Something else has the screen by now, or there are no directions any more: a trip can be ended by its notification. */
	private fun isLeft(): Boolean = !activity.mapRouteInfoMenu.isVisible || activity.contextMenu.isVisible || activity.dashboard.isVisible || screens() > screens
			|| list.state.trouble != null || app.routingHelper.isPublicTransportMode || app.routingHelper.finalLocation == null

	/** Called before each frame of the window. */
	fun follow(isNight: Boolean) {
		if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
			// The window has a last frame while another app comes, and OsmAnd takes its sheet for closed by then
			return
		}
		waiting?.let {
			if (list.state.finding) {
				// Somebody waits for the way itself, which may take long
				restore(it)
			}
			if (SystemClock.uptimeMillis() > waitingUntil || app.routingHelper.finalLocation == null) {
				waiting = null
			} else if (list.state.steps.isNotEmpty() && activity.mapRouteInfoMenu.isVisible) {
				open(it)
			}
		}
		if (!isOpen) {
			return
		}
		if (isLeft()) {
			close()
			return
		}
		state.isNight = isNight
		val steps = list.state.steps
		if (steps !== state.steps && steps.isNotEmpty()) {
			// It is another way by now, by the traffic or from where the phone has got to. The turn that one looks at may well be on it, as another step
			val place = state.steps[state.index].place
			val index = steps.indices.minBy { MapUtils.getDistance(steps[it].place, place) }
			state.steps = steps
			state.index = index
			mark(steps[index])
			isLookDue = isLookDue || !isMoved && MapUtils.getDistance(steps[index].place, place) > ELSEWHERE_METRES
		}
		state.climb = list.state.climb?.takeIf { it.about != R.string.mine_way_flat }
		if (state.head >= 0 && state.foot >= 0 && (isLookDue || !isMoved && looked != state.head to state.foot)) {
			look()
		}
		taken?.let {
			if (state.along != null && MapUtils.getDistance(it, activity.mapView.latitude, activity.mapView.longitude) > ELSEWHERE_METRES) {
				state.along = null
			}
		}
	}

	/** The step before this one or after it, by a button. */
	fun turnTo(index: Int) {
		state.isSwiped = false
		goTo(index)
	}

	/** The same by a finger, which has the words there already. */
	fun swipedTo(index: Int) = goTo(index)

	private fun goTo(index: Int) {
		if (isOpen && index != state.index && index in state.steps.indices) {
			state.index = index
			look()
		}
	}

	/** The map goes to the step. A tap can still come while the page goes. */
	fun look() {
		if (!isOpen) {
			return
		}
		val step = state.steps[state.index]
		LOG.info("Directions: step ${state.index + 1} of ${state.steps.size}")
		mark(step)
		lookAt(step.place, STEP_METRES)
		isLookDue = false
		isMoved = false
		looked = state.head to state.foot
	}

	private fun mark(step: RouteStep) = EngineOverlays.setStep(throughTurn(app.routingHelper.route, step))

	/** That place comes into the middle of the map that is left, with so many [metres] around it to each side. */
	fun lookAt(at: LatLon, metres: Double) {
		val view = view ?: return
		isMoved = true
		state.along = null
		app.mapViewTrackingUtilities.isMapLinkedToLocation = false
		activity.fitBetween(QuadRect(at.longitude, at.latitude, at.longitude, at.latitude).withRoom(metres), maxOf(state.head, 0), view.height - maxOf(state.foot, 0))
		activity.refreshMap()
	}

	/** A finger on the heights, at a [part] of the way from 0 to 1. The map is there at once, as near as it is, and the step is the one that one is on there. They are there until the page has gone. */
	fun goAlong(part: Float) {
		val view = view.takeIf { isOpen } ?: return
		val steps = state.steps
		val there = part.coerceIn(0f, 1f)
		val left = (1f - there) * steps.first().left
		val at = placeOn(app.routingHelper.route, left) ?: return
		val map = activity.mapView
		app.mapViewTrackingUtilities.isMapLinkedToLocation = false
		val middle = (state.head + view.height - state.foot) / 2
		val box = map.currentRotatedTileBox.copy()
		box.setLatLonCenter(at.latitude, at.longitude)
		val x = box.centerPixelX.toFloat()
		val y = (2 * box.centerPixelY - middle).toFloat()
		val centre = LatLon(box.getLatFromPixel(x, y), box.getLonFromPixel(x, y))
		map.setLatLon(centre.latitude, centre.longitude)
		taken = centre
		isMoved = true
		state.middle = IntOffset(box.centerPixelX, middle)
		state.isSwiped = false
		state.along = there
		val index = steps.indexOfLast { it.left >= left }.coerceAtLeast(0)
		if (index != state.index) {
			state.index = index
			mark(steps[index])
		}
		activity.refreshMap()
	}

	/** Where in the window what stands at the foot begins. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		val view = view
		if (!isOpen || view == null || state.foot < 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + view.height - state.foot
	}

	/** How much further from the side of the screen its buttons reach than the one that stands there as a rule, in pixels: the map's scale is beside them. */
	val aside: Int get() = if (isOpen) AndroidUtils.dpToPx(activity, ASIDE_DP) else 0

	private companion object {
		val LOG = PlatformUtil.getLog(StepPage::class.java)
		const val ASIDE_DP = 49f
		/** The directions come again by then, or it is about something else. */
		const val WAIT_MILLIS = 15_000L
		/** After the bars have gone. */
		const val AWAY_MILLIS = 400L
		const val FADE_MILLIS = 120L
		/** So much of the map around a step is shown, to each side. */
		const val STEP_METRES = 110.0
		/** The map has moved since a finger on the heights took it somewhere. */
		const val ELSEWHERE_METRES = 2.0
	}
}

/** The way through the turn of a [step], from a bit before it to a bit after. Null at the end, where one does not turn. */
private fun throughTurn(route: RouteCalculationResult, step: RouteStep): List<RouteActionPoint>? {
	val direction = route.immutableAllDirections.getOrNull(step.index) ?: return null
	val places = route.immutableAllLocations
	// From a door to the road, and from there to the next door, it is not the route that leads
	val from = (direction.routePointOffset..places.lastIndex).firstOrNull { !isOffRoad(places[it]) }
	if (step.turn == null || from == null) {
		return null
	}
	// A roundabout ends somewhere else than it begins
	val to = direction.routeEndPointOffset.coerceIn(from, places.lastIndex)
	val way = goOn(places, from, -1).reversed() + places.subList(from, to + 1) + goOn(places, to, 1)
	return way.map { RouteActionPoint(it, 0, 0.0) }
}

private fun isOffRoad(place: Location): Boolean = place.provider == RouteCalculationResult.FIRST_LAST_LOCATION_PROVIDER

/** The points of the way after one of them ([by] 1) or before it (-1), as far as an arrow reaches. */
private fun goOn(places: List<Location>, start: Int, by: Int): List<Location> {
	val found = ArrayList<Location>()
	var left = ARROW_METRES
	var at = start
	while (left > 0f && at + by in places.indices && !isOffRoad(places[at + by])) {
		val here = places[at]
		val next = places[at + by]
		val metres = here.distanceTo(next)
		if (metres > left) {
			val part = left / metres
			found.add(Location("", here.latitude + (next.latitude - here.latitude) * part, here.longitude + (next.longitude - here.longitude) * part))
			break
		}
		found.add(next)
		left -= metres
		at += by
	}
	return found
}

/** The place on the way from which it is so many metres to its end. */
private fun placeOn(route: RouteCalculationResult, left: Float): LatLon? {
	val places = route.immutableAllLocations
	if (places.size < 2) {
		return null
	}
	var low = 0
	var high = places.lastIndex
	while (high - low > 1) {
		val middle = (low + high) / 2
		if (route.getDistanceFromPoint(middle) >= left) low = middle else high = middle
	}
	val from = route.getDistanceFromPoint(low)
	val to = route.getDistanceFromPoint(high)
	val part = if (from > to) ((from - left) / (from - to)).coerceIn(0f, 1f) else 0f
	return LatLon(places[low].latitude + (places[high].latitude - places[low].latitude) * part, places[low].longitude + (places[high].longitude - places[low].longitude) * part)
}

/** An arrow begins so far before a turn, and ends so far after it. */
private const val ARROW_METRES = 32f
