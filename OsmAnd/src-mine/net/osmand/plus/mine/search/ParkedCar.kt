package net.osmand.plus.mine.search

import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.mine.parking.ParkingSpot
import java.util.Date

/** The car that was left somewhere: a place to go back to. [text]: "Since 3:45 PM · Whitcomb Street". */
class ParkedCar(val shortcut: Shortcut, val text: String)

/** Where it stands, as OsmAnd keeps it. Null if it was not left anywhere. */
fun parkedCar(app: OsmandApplication): ParkedCar? {
	val spot = ParkingSpot(app)
	val point = spot.point ?: return null
	val time = when {
		spot.until > 0 -> app.getString(if (spot.until > System.currentTimeMillis()) R.string.mine_car_until else R.string.mine_parking_over, timeAndDay(app, Date(spot.until)))
		spot.since > 0 -> app.getString(R.string.mine_car_since, timeAndDay(app, Date(spot.since)))
		else -> null
	}
	return ParkedCar(Shortcut(SpecialPointType.PARKING, app.getString(R.string.mine_car), "", R.drawable.mine_ic_parking, point),
		listOfNotNull(time, point.address?.ifBlank { null }).joinToString(" · "))
}
