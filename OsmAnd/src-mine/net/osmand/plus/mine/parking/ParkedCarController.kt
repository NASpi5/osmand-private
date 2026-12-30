package net.osmand.plus.mine.parking

import android.text.format.DateUtils
import net.osmand.data.FavouritePoint
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.plugins.parking.ParkingPositionMenuController
import java.util.Date

/** The head of the sheet of the parked car: since when it stands there, and where, and how long it still may. The button that takes it away is among those of the sheet. */
class ParkedCarController(activity: MapActivity, description: PointDescription, private val car: FavouritePoint) : ParkingPositionMenuController(activity, description, car) {

	private val spot = ParkingSpot(activity.app)

	init {
		leftTitleButtonController = null
	}

	override fun getNameStr(): String = string(R.string.mine_car)

	/** "Since 3:45 PM · Whitcomb Street" */
	override fun getTypeStr(): String = listOfNotNull(spot.since.takeIf { it > 0 }?.let { string(R.string.mine_car_since, time(it)) }, car.address?.ifBlank { null }).joinToString(" · ")

	/** "Until 5:30 PM · 1 hr 20 min left" */
	override fun getAdditionalInfoStr(): CharSequence {
		val until = spot.until
		val left = until - System.currentTimeMillis()
		return when {
			until == 0L -> ""
			left <= 0 -> string(R.string.mine_parking_over, time(until))
			else -> string(R.string.mine_car_until, time(until)) + " · " + string(R.string.mine_parking_left, tripTime(mapActivity ?: return "", (left / DateUtils.SECOND_IN_MILLIS).toInt() + 59))
		}
	}

	override fun getAdditionalInfoIconRes(): Int = 0

	private fun time(at: Long): String = mapActivity?.let { timeAndDay(it, Date(at)) }.orEmpty()

	private fun string(id: Int, vararg with: Any): String = mapActivity?.getString(id, *with).orEmpty()
}
