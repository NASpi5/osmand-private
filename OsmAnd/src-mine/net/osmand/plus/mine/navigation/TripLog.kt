package net.osmand.plus.mine.navigation

import android.os.SystemClock
import net.osmand.Location
import net.osmand.data.ValueHolder
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.IRouteInformationListener

/** How long a trip has taken by now and how far it went, for the page at its end. It is written down nowhere. */
class TripLog(private val app: OsmandApplication) : OsmAndLocationListener, IRouteInformationListener {

	/** So many [seconds] and [metres]. */
	class Trip(val seconds: Int, val metres: Int)

	private var isOn = false
	private var beganAt = 0L
	private var metres = 0f
	private var last: Location? = null

	/** The trip that is under way or was the last one. Null before there was any. */
	val trip: Trip? get() = if (beganAt == 0L) null else Trip(((endedAt.takeIf { it > 0 } ?: SystemClock.elapsedRealtime()) - beganAt).toInt() / 1000, metres.toInt())
	private var endedAt = 0L

	fun attach() {
		app.locationProvider.addLocationListener(this)
		app.routingHelper.addListener(this)
	}

	fun detach() {
		app.locationProvider.removeLocationListener(this)
		app.routingHelper.removeListener(this)
	}

	override fun updateLocation(location: Location?) {
		if (location == null || !app.routingHelper.isFollowingMode) {
			return
		}
		if (!isOn) {
			isOn = true
			beganAt = SystemClock.elapsedRealtime()
			endedAt = 0L
			metres = 0f
			last = null
		}
		val before = last
		val step = before?.distanceTo(location) ?: 0f
		// A phone that lies still wanders by some metres
		if (before == null || step >= LEAST_STEP_METRES) {
			metres += step
			last = location
		}
	}

	private fun end() {
		if (isOn) {
			isOn = false
			endedAt = SystemClock.elapsedRealtime()
		}
	}

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>) = Unit

	/** Also said when the trip only gets another stop. */
	override fun routeWasCancelled() {
		if (!app.routingHelper.isFollowingMode) {
			end()
		}
	}

	override fun routeWasFinished() = end()

	private companion object {
		const val LEAST_STEP_METRES = 10f
	}
}
