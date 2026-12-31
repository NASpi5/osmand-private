package net.osmand.plus.mine.directions

import net.osmand.data.LatLon
import net.osmand.plus.mine.search.Travel
import java.net.URLEncoder
import java.util.Locale

/**
 * A way as a link. [from]: null for where the phone is. Nobody else is told that in numbers: the link leaves the start open then, and whoever opens it says where it is to be.
 */
class WayToShare(val from: Point?, val to: Point, val stops: List<Point>, private val by: Travel?) {

	/** A place without a [name] goes by its numbers. */
	class Point(val at: LatLon, name: String) {
		internal val numbers: String = at.latitude.toMetre() + "," + at.longitude.toMetre()
		internal val label: String = name.trim()
		val name: String = label.ifEmpty { numbers.replace(",", ", ") }
	}

	/**
	 * Shows the way on a map in any browser. OpenStreetMap's page knows a start and an end: of a way with stops it has the direct one. Our own app finds them all in the link,
	 * see [net.osmand.plus.mine.place.WayLink].
	 */
	val link: String = buildString {
		append("https://www.openstreetmap.org/directions?")
		ENGINES[by]?.let { append("engine=").append(it).append('&') }
		if (stops.isNotEmpty()) {
			from?.let { append("from=").append(it.numbers).append('&') }
			append("to=").append(to.numbers).append('&')
		}
		append("route=").append((listOf(from) + stops + to).joinToString(";") { it?.numbers.orEmpty() })
	}

	/** The same for this phone alone, with all the names and by the [profile] with that key. [goes]: the trip is to begin at once. */
	fun own(profile: String, goes: Boolean): String = buildString {
		append("osmand.navigation:q=").append(coded(to))
		append("&profile=").append(coded(profile))
		from?.let { append("&origin=").append(coded(it)) }
		if (stops.isNotEmpty()) {
			append("&waypoints=").append(coded(stops.joinToString("|") { said(it).replace('|', '/') }))
		}
		if (goes) {
			append("&go=1")
		}
	}

	private fun said(point: Point) = if (point.label.isEmpty()) point.numbers else "${point.numbers} (${point.label})"

	private fun coded(point: Point) = coded(said(point))

	private fun coded(text: String): String = URLEncoder.encode(text, "UTF-8")

	private companion object {
		/** OpenStreetMap's names for who finds the way. For public transport there is nobody. */
		val ENGINES = mapOf(Travel.DRIVE to "fossgis_osrm_car", Travel.CYCLE to "fossgis_osrm_bike", Travel.WALK to "fossgis_osrm_foot")

		fun Double.toMetre(): String = String.format(Locale.US, "%.5f", this)
	}
}
