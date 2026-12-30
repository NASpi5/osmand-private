package net.osmand.plus.mine.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.data.QuadRect
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.RouteStep
import net.osmand.plus.mine.directions.fitNorthUp
import net.osmand.plus.mine.directions.withRoom
import net.osmand.plus.mine.map.MapFingers
import net.osmand.plus.settings.enums.CompassMode
import net.osmand.plus.views.Zoom
import net.osmand.util.MapUtils

/**
 * Where the map of a trip is. As a rule that is with whoever is on it. A finger takes the map elsewhere, and OsmAnd takes it back after some seconds, so that nobody
 * has to do that at the wheel. A map that is to show something, all of the way that is left or one of its turns, stays there until it is told to go back.
 *
 * [free]: between which rows of pixels of the window nothing lies over the map.
 */
class TripView(private val activity: MapActivity, private val free: () -> IntRange) {

	private val app = activity.getApp()
	private val map get() = activity.mapView
	private val tracking get() = app.mapViewTrackingUtilities

	/** All of the way that is left is on it. */
	var isWhole by mutableStateOf(false)
		private set

	/** It shows something, and does not go back by itself. */
	var isHeld = false
		private set

	/** How near it was when it was with the phone last: a whole zoom, and what is over or missing. */
	private var zoom = 0
	private var zoomPart = 0f
	private val fingers = MapFingers(activity) { isWhole = false }

	fun attach() = map.addTouchListener(fingers)

	fun detach() {
		map.removeTouchListener(fingers)
		val wasHeld = isHeld
		release()
		if (wasHeld) {
			// The next screen knows nothing of that. It begins where OsmAnd has noted that this one was, and goes with the phone from there
			tracking.isMapLinkedToLocation = true
			app.settings.setLastKnownMapZoom(maxOf(zoom, LEAST_ZOOM))
			app.settings.setLastKnownMapZoomFloatPart(0f)
		}
	}

	/**
	 * Called as the map's controls come and go. [isShown]: the trip has the screen. [isSearching]: with the list of places along the way, which moves the map itself
	 * and brings it back.
	 */
	fun follow(isShown: Boolean, isSearching: Boolean) {
		val isLinked = tracking.isMapLinkedToLocation
		if (isShown && isLinked && !tracking.isMovingToMyLocation) {
			zoom = map.zoom
			zoomPart = map.zoomFloatPart
		}
		if (isSearching) {
			isHeld = false
			isWhole = false
		} else if (isHeld && (!isShown || isLinked)) {
			release()
		}
	}

	/** All of the way that is left, from where the phone is, with north up. */
	fun showWhole() {
		val route = app.routingHelper.route
		val points = route.immutableAllLocations
		if (points.isEmpty()) {
			return
		}
		val first = route.currentRoute.coerceIn(points.indices)
		val part = QuadRect(0.0, 0.0, 0.0, 0.0)
		for (index in first until points.size) {
			MapUtils.insetLatLonRect(part, points[index].latitude, points[index].longitude)
		}
		app.locationProvider.lastStaleKnownLocation?.takeIf { points[first].distanceTo(it) < NEAR_METRES }?.let {
			MapUtils.insetLatLonRect(part, it.latitude, it.longitude)
		}
		hold()
		isWhole = true
		val rows = free()
		activity.fitNorthUp(part.withRoom(LEAST_METRES), rows.first, rows.last)
		LOG.info("Trip: the map shows all of the way that is left")
	}

	/** One of the turns from near by, with the way that leads there from below. */
	fun showTurn(step: RouteStep) {
		hold()
		isWhole = false
		val turn = -bearingTo(step)
		val box = map.currentRotatedTileBox.copy()
		box.setLatLonCenter(step.place.latitude, step.place.longitude)
		box.setZoomAndAnimation(TURN_ZOOM, 0.0, 0.0)
		box.rotate = turn
		// The map's own middle is where the phone would be, further down
		val rows = free()
		val x = box.centerPixelX.toFloat()
		val y = box.centerPixelY * 2f - (rows.first + rows.last) / 2
		map.animateToState(box.getLatFromPixel(x, y), box.getLonFromPixel(x, y), Zoom(TURN_ZOOM, 0f, map.minZoom, map.maxZoom), turn, LEVEL, TURN_MILLIS, false)
		LOG.info("Trip: the map shows a turn, ${step.left} m before the end")
	}

	/** In which direction one comes there. */
	private fun bearingTo(step: RouteStep): Float {
		val route = app.routingHelper.route
		val points = route.immutableAllLocations
		val index = route.immutableAllDirections.getOrNull(step.index)?.routePointOffset ?: return 0f
		val at = points.getOrNull(index) ?: return 0f
		// The last points before it may lie within a stride of it
		val before = (index - 1 downTo 0).firstOrNull { points[it].distanceTo(at) > BEFORE_METRES }
		return if (before != null) points[before].bearingTo(at) else points.getOrNull(index + 1)?.let { at.bearingTo(it) } ?: 0f
	}

	/** Back to whoever is on the trip. From something that was shown the map comes back as it was, as near and turned the same way. */
	fun goBack() {
		if (!isHeld || zoom == 0) {
			release()
			tracking.backToLocationImpl(maxOf(zoom, LEAST_ZOOM), true)
			return
		}
		release()
		if (app.settings.compassMode == CompassMode.NORTH_IS_UP || app.settings.compassMode == CompassMode.MANUALLY_ROTATED) {
			// The others turn it with the next fix. First of all: OsmAnd's own renderer would break off the move for that
			map.initMapRotationByCompassMode()
		}
		tracking.backToLocationAt(zoom, zoomPart)
	}

	private fun hold() {
		isHeld = true
		tracking.setTrackingPaused(true)
		tracking.isMapLinkedToLocation = false
	}

	private fun release() {
		if (isHeld) {
			isHeld = false
			isWhole = false
			tracking.setTrackingPaused(false)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TripView::class.java)
		/** Further from the way than this the phone is not on it. */
		const val NEAR_METRES = 2000f
		const val LEAST_METRES = 150.0
		const val BEFORE_METRES = 20f
		const val TURN_ZOOM = 17
		const val TURN_MILLIS = 700L
		const val LEAST_ZOOM = 15
		/** The map is not tilted, in OsmAnd's degrees. */
		const val LEVEL = 90f
	}
}
