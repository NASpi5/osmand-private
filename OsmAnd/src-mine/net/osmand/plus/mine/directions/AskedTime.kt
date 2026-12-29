package net.osmand.plus.mine.directions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.data.LatLon
import net.osmand.plus.mine.transit.TripTime
import net.osmand.util.MapUtils

/**
 * When the trip that is planned is to be made: now, or at a time that somebody has chosen in the [TimeWindow]. One for all the ways to travel, as in Google Maps. It is gone with its trip: for
 * another destination, and once the directions are left, it is now again. Only for the UI thread, but for reading it.
 */
class AskedTime {

	/** Hears of another time. [isAsked]: somebody has chosen it. If not, the one of before has gone with its trip. */
	fun interface Listener {
		fun timeChanged(isAsked: Boolean)
	}

	var time by mutableStateOf(TripTime.NOW)
		private set

	/** The time for who goes by car, by bicycle or on foot; null for now. The last connection is nothing to them. */
	val own: TripTime? get() = time.takeIf { it.at != null && !it.isLast }

	private val listeners = ArrayList<Listener>()
	private var place: LatLon? = null

	fun addListener(listener: Listener) {
		if (listener !in listeners) {
			listeners += listener
		}
	}

	fun removeListener(listener: Listener) {
		listeners -= listener
	}

	fun ask(time: TripTime) {
		this.time = time
		tell(true)
	}

	/** A trip to that [place] is planned. */
	fun goTo(place: LatLon) {
		val before = this.place
		this.place = place
		if (before != null && MapUtils.getDistance(before, place) > MOVED_METRES) {
			forget()
		}
	}

	/** The directions are left. */
	fun reset() {
		place = null
		forget()
	}

	private fun forget() {
		if (time.at != null) {
			time = TripTime.NOW
			tell(false)
		}
	}

	private fun tell(isAsked: Boolean) = ArrayList(listeners).forEach { it.timeChanged(isAsked) }

	private companion object {
		/** So little further on, the trip is still the same one. */
		const val MOVED_METRES = 150.0
	}
}
