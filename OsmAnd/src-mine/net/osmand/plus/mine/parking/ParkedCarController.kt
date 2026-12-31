package net.osmand.plus.mine.parking

import android.text.format.DateUtils
import net.osmand.data.FavouritePoint
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.mine.place.RisingHead
import net.osmand.plus.plugins.parking.ParkingPositionMenuController
import java.util.Date

/** The head of the sheet of the parked car: since when it stands there, where, and until when it may. What takes it away is among the buttons of the sheet. */
class ParkedCarController(activity: MapActivity, description: PointDescription, private val car: FavouritePoint) : ParkingPositionMenuController(activity, description, car),
	RisingHead {

	override val cameHalfUp: Boolean = initialMenuState == MenuState.HALF_SCREEN
	private val spot = ParkingSpot(activity.app)

	init {
		leftTitleButtonController = null
	}

	/** What there is to note down is in view at once. On a trip the map comes first. Asked before anything of this class is there. */
	override fun getInitialMenuStatePortrait(): Int =
		if (mapActivity?.app?.routingHelper?.isFollowingMode == true) MenuState.HEADER_ONLY else MenuState.HALF_SCREEN

	override fun getNameStr(): String = string(R.string.mine_car)

	/** "Since 3:45 PM · Whitcomb Street" */
	override fun getTypeStr(): String = listOfNotNull(spot.since.takeIf { it > 0 }?.let { string(R.string.mine_car_since, time(it)) }, car.address?.ifBlank { null }).joinToString(" · ")

	/** "Until 5:30 PM". How long that is still, the card under the buttons counts. */
	override fun getAdditionalInfoStr(): CharSequence {
		val until = spot.until
		return if (until == 0L) "" else string(if (isOver(until)) R.string.mine_parking_over else R.string.mine_car_until, time(until))
	}

	override fun getAdditionalInfoIconRes(): Int = 0

	override fun getAdditionalInfoColorId(): Int =
		if (spot.until.let { it > 0 && isOver(it - ParkingCard.FEW_MINUTES * DateUtils.MINUTE_IN_MILLIS) }) R.color.text_color_negative else R.color.icon_color_default_light

	private fun isOver(until: Long): Boolean = until <= System.currentTimeMillis()

	private fun time(at: Long): String = mapActivity?.let { timeAndDay(it, Date(at)) }.orEmpty()

	private fun string(id: Int, vararg with: Any): String = mapActivity?.getString(id, *with).orEmpty()
}
