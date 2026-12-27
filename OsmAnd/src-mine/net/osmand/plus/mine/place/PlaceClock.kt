@file:JvmName("PlaceClock")

package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils

/** The clocks of two places this near each other show the same time, but at the border of a time zone. */
private const val NEAR_M = 300_000.0

/**
 * Whether the phone's clock tells if a place is open now. OpenStreetMap writes hours by the clock of the place: a café in
 * New York is not open at nine in the morning in London.
 */
fun isClockOurs(app: OsmandApplication, at: LatLon?): Boolean {
	val locations = app.locationProvider
	val here = locations.lastKnownLocation ?: locations.lastStaleKnownLocation
	return at == null || here == null || MapUtils.getDistance(at, here.latitude, here.longitude) <= NEAR_M
}
