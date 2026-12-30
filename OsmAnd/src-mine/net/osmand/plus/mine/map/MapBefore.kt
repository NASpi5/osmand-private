package net.osmand.plus.mine.map

import net.osmand.data.RotatedTileBox
import net.osmand.plus.activities.MapActivity

/**
 * The part of the map that a list of places is about, while the sheet of one of them is open: with the list the map is there again, as in Google Maps,
 * unless a finger or the button for the location has moved it on from the place.
 */
class MapBefore(private val activity: MapActivity) {

	private val map get() = activity.mapView

	/** Where the map is to go back to. For the screen after this one, if the phone is turned. */
	var left: Left? = null
		private set

	private val fingers = MapFingers(activity) {
		if (left?.isOver == true) {
			forget()
		}
	}

	/** A place of the list is opened, and the map goes there. */
	fun leave() = restore(Left(map.rotatedTileBox))

	fun restore(before: Left?) {
		left = before
		if (before != null) {
			map.addTouchListener(fingers)
		}
	}

	/** The map stays where it is from now on. */
	fun forget() {
		left = null
		map.removeTouchListener(fingers)
	}

	/** Called as the map's controls come and go. [hasRoom]: nothing but the list is on the map. [onBack]: before the map goes back there. */
	fun follow(hasRoom: Boolean, onBack: () -> Unit = {}) {
		val from = left ?: return
		if (!hasRoom) {
			from.isOver = true
		} else if (from.isOver) {
			forget()
			// It may still be on its way to the place
			if (!activity.app.mapViewTrackingUtilities.isMapLinkedToLocation) {
				onBack()
				from.box.run { map.animatedDraggingThread.startMoving(latitude, longitude, zoom, zoomFloatPart.toFloat()) }
			}
		}
	}

	/** [box]: what the map showed then. [isOver]: the place is on the map now. */
	class Left internal constructor(internal val box: RotatedTileBox) {
		internal var isOver = false
	}
}
