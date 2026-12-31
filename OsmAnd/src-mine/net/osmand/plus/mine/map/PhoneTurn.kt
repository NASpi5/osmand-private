package net.osmand.plus.mine.map

import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.map.IMapLocationListener
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.CompassMode
import java.util.Locale

/**
 * The map that turns with the phone, as in Google Maps: a tap on the location button of a map that is at the
 * location turns the map so that the way the phone points is up, leans it back and brings it near; one more tap
 * sets it north up and level again, a little farther off. A finger that takes the map away or turns it ends this
 * and leaves the map as it is, and so does anything else that takes the map from the location.
 *
 * It is OsmAnd's own way of turning the map by the compass (CompassMode.COMPASS_DIRECTION), which OsmAnd keeps
 * for each profile and through every drag: a map that turns under the finger that looks around. Here it is
 * entered and left as above, whoever turned it on. All of it on the main thread.
 */
internal class PhoneTurn(private val activity: MapActivity) {

	private val app = activity.getApp()
	private val settings = app.settings
	private val tracking = app.mapViewTrackingUtilities

	/** The profile for which the button turned this on, and how its map turned before. Null: not the button. */
	private var profile: ApplicationMode? = null
	private var before = CompassMode.MANUALLY_ROTATED

	// A drag takes the map from the location, or OsmAnd puts it somewhere else
	private val taken = IMapLocationListener { _, _, _ -> byHand() }
	private val turned: () -> Unit = { byHand() }

	private val routed: Boolean
		get() = app.routingHelper.isFollowingMode || app.routingHelper.isRoutePlanningMode

	/** Whether the map turns with the phone now. */
	val isOn: Boolean
		get() = settings.isCompassMode(CompassMode.COMPASS_DIRECTION)

	fun attach() {
		// A map found turning with the phone and no route: taken as the button's, which a map screen made anew
		// (or the app, started again) no longer knows of, so that a route ends it as it says
		if (profile == null && isOn && !routed) {
			profile = settings.applicationMode
		}
		activity.mapView.addMapLocationListener(taken)
		MapEngine.onTurnedByHand = turned
	}

	fun detach() {
		activity.mapView.removeMapLocationListener(taken)
		if (MapEngine.onTurnedByHand === turned) {
			MapEngine.onTurnedByHand = null
		}
	}

	/** Fingers took or turned the map. On a route whose profile turns its map by the compass, that is not ours to end. */
	private fun byHand() {
		if (profile != null || !routed) {
			end(keepTurn = true)
		}
	}

	/** A tap on the location button of a map that is at the location. */
	fun toggle() {
		if (isOn) {
			end(keepTurn = false)
		} else {
			begin()
		}
		val zoom = zoomWithPhone(isOn, circleZoom(app.locationProvider.lastKnownLocation))
		val base = zoom.toInt()
		tell(zoom)
		activity.mapView.animatedDraggingThread.startZooming(base, zoom - base, null, false)
	}

	/** The first tap: the map goes to the [location]. It turns and leans as it did, and is only nearer or farther where it would be of no use there. */
	fun goTo(location: Location) {
		val view = activity.mapView
		val zoom = zoomAtLocation(view.zoom + view.zoomFloatPart.toDouble(), circleZoom(location))
		val base = zoom.toInt()
		tell(zoom)
		tracking.backToLocationAt(base, (zoom - base).toFloat())
	}

	private fun tell(zoom: Double) = LOG.info(String.format(Locale.US, "Map screen: at the location, zoom %.1f", zoom))

	/** The zoom at which all of the circle fits on the map in which the phone is. */
	private fun circleZoom(location: Location?): Double {
		val box = activity.mapView.currentRotatedTileBox
		return if (location == null || !location.hasAccuracy()) Double.POSITIVE_INFINITY
		else zoomOfCircle(location.accuracy, location.latitude, minOf(box.pixWidth, box.pixHeight), box.mapDensity)
	}

	/** A tap on the compass: north up and level again, whoever had turned the map. On a trip its profile goes on turning it after a while. */
	fun setNorthUp() {
		if (isOn && !app.routingHelper.isFollowingMode) {
			end(keepTurn = false)
			return
		}
		MapEngine.setLevel()
		activity.mapView.resetRotation()
		tracking.setLastResetRotationToNorth(System.currentTimeMillis())
		if (settings.isCompassMode(CompassMode.MANUALLY_ROTATED)) {
			settings.setManuallyMapRotation(0f)
		}
	}

	private fun begin() {
		val mode = settings.applicationMode
		before = settings.getCompassMode(mode)
		profile = mode
		settings.setCompassMode(CompassMode.COMPASS_DIRECTION, mode)
		// The compass is listened to from here on, and turns the map (MapViewTrackingUtilities.updateCompassValue)
		tracking.updateSettings()
		MapEngine.leanBack()
		activity.mapView.refreshMap()
		LOG.info("Map screen: the map turns with the phone")
	}

	/**
	 * The map turns with the phone no longer. It stays as it is turned and leant ([keepTurn]: fingers took it,
	 * and the compass button sets it right, as after any turn by hand), or goes north up and level.
	 */
	private fun end(keepTurn: Boolean) {
		val mode = profile ?: settings.applicationMode
		profile = null
		if (settings.getCompassMode(mode) != CompassMode.COMPASS_DIRECTION) {
			return
		}
		val view = activity.mapView
		if (keepTurn && before == CompassMode.MOVEMENT_DIRECTION) {
			// The profile turned its map the way of travel before the button: it does so again
			settings.setCompassMode(before, mode)
		} else if (keepTurn) {
			settings.setCompassMode(CompassMode.MANUALLY_ROTATED, mode)
			settings.setManuallyMapRotation(mode, view.rotate)
		} else {
			val back = before.takeIf { it != CompassMode.COMPASS_DIRECTION } ?: CompassMode.MANUALLY_ROTATED
			settings.setCompassMode(back, mode)
			if (back == CompassMode.MANUALLY_ROTATED) {
				settings.setManuallyMapRotation(mode, 0f)
			}
			MapEngine.setLevel()
			view.resetRotation()
			tracking.setLastResetRotationToNorth(System.currentTimeMillis())
		}
		before = CompassMode.MANUALLY_ROTATED
		view.refreshMap()
		LOG.info("Map screen: the map turns with the phone no longer, and "
				+ if (keepTurn) "stays as it is" else "is north up again")
	}

	/**
	 * A route is planned or followed: its map is OsmAnd's to turn, north up for the whole route and the way of
	 * travel up on the trip. What the button turned on ends, so that it is not back after the trip.
	 */
	fun onRoute() {
		if (profile != null) {
			end(keepTurn = false)
		}
	}

	/** The map is not at the location: something took it away of which no listener heard. */
	fun onAway() {
		if (isOn) {
			end(keepTurn = true)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PhoneTurn::class.java)
	}
}
