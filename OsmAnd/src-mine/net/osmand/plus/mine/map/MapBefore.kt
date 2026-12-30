package net.osmand.plus.mine.map

import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.activities.MapActivity
import kotlin.math.abs

/**
 * The part of the map that a list of places is about, while the sheet of one of them is open: with the list the map is there again, as in Google Maps,
 * unless a finger has moved it on from the place.
 */
class MapBefore(private val activity: MapActivity) {

	private val map get() = activity.mapView
	private var left: Left? = null

	/** A place of the list is opened, and the map goes there. */
	fun leave(place: LatLon) {
		left = Left(map.rotatedTileBox, place)
	}

	/** The map stays where it is from now on. */
	fun forget() {
		left = null
	}

	/** Called as the map's controls come and go. [hasRoom]: nothing but the list is on the map. [onBack]: before the map goes back there. */
	fun follow(hasRoom: Boolean, onBack: () -> Unit = {}) {
		val from = left ?: return
		if (!hasRoom) {
			from.isOver = true
		} else if (from.isOver) {
			left = null
			if (from.isAtPlace(map.currentRotatedTileBox)) {
				onBack()
				from.box.run { map.animatedDraggingThread.startMoving(latitude, longitude, zoom, zoomFloatPart.toFloat()) }
			}
		}
	}

	/** [box]: what the map showed then. [isOver]: the place is on the map now. */
	private class Left(val box: RotatedTileBox, private val place: LatLon) {
		var isOver = false

		/** The sheet of the place has put it in the middle between the edges. */
		fun isAtPlace(now: RotatedTileBox): Boolean =
			abs(now.getPixXFromLatLon(place.latitude, place.longitude) - now.centerPixelX) < now.pixWidth * ASIDE
	}

	private companion object {
		/** So far from the middle, in screens, the map was moved by hand. */
		const val ASIDE = 0.08f
	}
}
