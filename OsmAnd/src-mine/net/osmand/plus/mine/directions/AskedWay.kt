package net.osmand.plus.mine.directions

import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.search.Travel
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * Directions as somebody asked for them. [from]: null for where the phone is. How to go is said in words, [travel], or by a profile that
 * was [chosen]; both null for as it was the last time. [stops]: where the way goes by, in their order.
 */
class AskedWay(val to: LatLon, val name: PointDescription, val from: LatLon? = null, val fromName: PointDescription? = null,
	private val travel: Travel? = null, private val chosen: ApplicationMode? = null, val stops: List<AskedStop> = emptyList()) {

	/** The profile for it. */
	fun mode(app: OsmandApplication): ApplicationMode? = chosen ?: travel?.mode(app)
}

class AskedStop(val at: LatLon, val name: PointDescription)

private val Travel.base: ApplicationMode
	get() = when (this) {
		Travel.WALK -> ApplicationMode.PEDESTRIAN
		Travel.CYCLE -> ApplicationMode.BICYCLE
		Travel.DRIVE -> ApplicationMode.CAR
		Travel.TRANSIT -> ApplicationMode.PUBLIC_TRANSPORT
	}

/** The first of the profiles in use that goes that way. */
fun Travel.mode(app: OsmandApplication): ApplicationMode? = ApplicationMode.getModesForRouting(app).firstOrNull { it.isDerivedRoutingFrom(base) }

/** The way that a profile goes. Null for a boat, a horse and the like. */
fun ApplicationMode.travel(): Travel? = Travel.entries.firstOrNull { isDerivedRoutingFrom(it.base) }
