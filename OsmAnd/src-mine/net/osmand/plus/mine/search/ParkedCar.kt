package net.osmand.plus.mine.search

import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.parking.ParkingPositionPlugin
import java.util.Date

/** The car that was left somewhere: a place to go back to. [text]: "Since 3:45 PM · Whitcomb Street". */
class ParkedCar(val shortcut: Shortcut, val text: String)

/** Where it stands, as OsmAnd keeps it. Null if it was not left anywhere. */
fun parkedCar(app: OsmandApplication): ParkedCar? {
	val point = app.favoritesHelper.getSpecialPoint(SpecialPointType.PARKING) ?: return null
	val parking = PluginsHelper.getPlugin(ParkingPositionPlugin::class.java)
	val until = parking?.takeIf { it.parkingType }?.parkingTime ?: 0L
	val since = parking?.startParkingTime ?: 0L
	val time = when {
		until > 0 -> app.getString(R.string.mine_car_until, timeAndDay(app, Date(until)))
		since > 0 -> app.getString(R.string.mine_car_since, timeAndDay(app, Date(since)))
		else -> null
	}
	return ParkedCar(Shortcut(SpecialPointType.PARKING, app.getString(R.string.mine_car), "", R.drawable.ic_action_parking_dark, point),
		listOfNotNull(time, point.address?.ifBlank { null }).joinToString(" · "))
}
