package net.osmand.plus.mine.directions

import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.search.Travel
import net.osmand.plus.settings.backend.ApplicationMode

/** Directions as somebody asked for them. [from]: null for where the phone is. [travel]: null for as it was the last time. */
class AskedWay(val to: LatLon, val name: PointDescription, val from: LatLon? = null, val fromName: PointDescription? = null,
	private val travel: Travel? = null) {

	/** The first of the profiles in use that goes that way. */
	fun mode(app: OsmandApplication): ApplicationMode? {
		val base = when (travel) {
			Travel.WALK -> ApplicationMode.PEDESTRIAN
			Travel.CYCLE -> ApplicationMode.BICYCLE
			Travel.DRIVE -> ApplicationMode.CAR
			Travel.TRANSIT -> ApplicationMode.PUBLIC_TRANSPORT
			null -> return null
		}
		return ApplicationMode.getModesForRouting(app).firstOrNull { it.isDerivedRoutingFrom(base) }
	}
}
