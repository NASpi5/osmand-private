package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import net.osmand.plus.mine.search.Travel

/** One end of a way in a link: a spot, or [words] that say where it is. With both of them the words are what is there. [isName]: they are what we call it ourselves. */
class LinkedEnd internal constructor(val at: LatLon?, val words: String?, private val isName: Boolean = false) {

	/** "British Museum" of "British Museum, Great Russell St, London". */
	val name: String? get() = if (isName) words else words?.substringBefore(',')?.trim()?.ifEmpty { null }

	internal val asName: LinkedEnd get() = LinkedEnd(at, words, isName = true)
}

/**
 * The way that a link asks for: "Directions" on the page of a shop, a trip that somebody shares, or the navigation of another app. OsmAnd's parser has such a way only by its
 * numbers, and a link was opened as the place where it starts. [from]: null for where the phone is. [stops]: those on the way whose spots are known.
 * [by]: null if the link leaves it open.
 */
class WayLink private constructor(val from: LinkedEnd?, val to: LinkedEnd, val stops: List<LinkedEnd>, val by: Travel?) {

	/** The key of the profile to go by, in a link of our own ([net.osmand.plus.mine.directions.TripIcon]). */
	var profile: String? = null
		private set

	/** The trip is to begin with that one tap. */
	var goes = false
		private set

	companion object {

		/** Null for any other link. */
		@JvmStatic
		fun of(link: String): WayLink? {
			NAVIGATION.matchEntire(link.trim())?.let { return ofNavigation(it.groupValues[1]) }
			val parts = LinkParts(link)
			return when {
				parts.isGoogle -> ofGoogle(parts, link)
				parts.isOpenStreetMap -> if (parts.after("/directions") == null) null else ofOpenStreetMap(parts)
				parts.isApple -> between(parts.asked("saddr", "source"), parts.asked("daddr", "destination"), parts.all("waypoint"), byName(parts.asked("dirflg", "mode")))
				else -> null
			}
		}

		/** "google.navigation:q=1+Strand&mode=w". Those on the home screen say more, see [net.osmand.plus.mine.directions.WayToShare.own]. */
		private fun ofNavigation(text: String): WayLink? {
			val asked = if ('=' in text) LinkParts.valuesOf(text) else mapOf("q" to LinkParts.decoded(text))
			val way = between(asked["origin"], asked["q"] ?: asked["ll"], asked["waypoints"]?.split('|').orEmpty(), byName(asked["mode"])) ?: return null
			val profile = asked["profile"] ?: return way
			return WayLink(way.from?.asName, way.to.asName, way.stops.map { it.asName }, way.by).also {
				it.profile = profile
				it.goes = asked["go"] == "1"
			}
		}

		private fun ofGoogle(parts: LinkParts, link: String): WayLink? {
			// "A to:B to:C" of old links leads by A and B to C
			parts.asked("daddr")?.split("to:")?.let { return between(parts.asked("saddr"), it.last(), it.dropLast(1), byName(parts.asked("dirflg"))) }
			val all = parts.after("/maps/dir") ?: return null
			parts.asked("destination")?.let { to ->
				return between(parts.asked("origin"), to, parts.asked("waypoints")?.split('|').orEmpty(), byName(parts.asked("travelmode")))
			}
			val stops = if (all.size > 2 && all.last().isEmpty()) all.dropLast(1) else all
			if (stops.size < 2) {
				return between(null, stops.firstOrNull())
			}
			// Behind the names of the stops come their spots, each in its turn. A stop may have none
			val spots = STOP.findAll(link).map { spotOf(it.groupValues[2] + "," + it.groupValues[1]) }.toList()
			val named = stops.indices.filter { stops[it].isNotEmpty() }
			val unknown = named.filter { spotOf(stops[it]) == null }
			val known = listOf(named, unknown).firstOrNull { it.size == spots.size }?.zip(spots)?.toMap().orEmpty()
			val by = when (MEANS.find(link)?.groupValues?.get(1)) {
				"0" -> Travel.DRIVE
				"1" -> Travel.CYCLE
				"2" -> Travel.WALK
				"3" -> Travel.TRANSIT
				else -> null
			}
			val ends = stops.mapIndexed { index, text -> endOf(text, known[index]) }
			return ends.last()?.let { WayLink(ends.first(), it, onWay(ends.subList(1, ends.lastIndex)), by) }
		}

		private fun ofOpenStreetMap(parts: LinkParts): WayLink? {
			val stops = parts.asked("route")?.split(';')
			val by = parts.asked("engine").orEmpty().let { engine ->
				when {
					"foot" in engine -> Travel.WALK
					"bi" in engine -> Travel.CYCLE
					"car" in engine -> Travel.DRIVE
					else -> null
				}
			}
			return if (stops != null && stops.size > 1) between(stops.first(), stops.last(), stops.subList(1, stops.lastIndex), by)
				else between(parts.asked("from"), parts.asked("to"), by = by)
		}

		private fun between(from: String?, to: String?, stops: List<String> = emptyList(), by: Travel? = null): WayLink? =
			endOf(to)?.let { WayLink(endOf(from), it, onWay(stops.map { stop -> endOf(stop) }), by) }

		private fun onWay(stops: List<LinkedEnd?>): List<LinkedEnd> = stops.filterNotNull().filter { it.at != null }

		/** Null for where the phone is, and for what only Google's own list of places can tell. */
		private fun endOf(text: String?, spot: LatLon? = null): LinkedEnd? {
			val said = text?.trim().orEmpty()
			// "51.5080,-0.1281 (Trafalgar Square)"
			val label = if (said.endsWith(')')) said.indexOf('(') else -1
			val at = spotOf(if (label < 0) said else said.substring(0, label))
			return when {
				at != null -> LinkedEnd(at, if (label < 0) null else said.substring(label + 1, said.length - 1).trim().ifEmpty { null })
				said.isEmpty() || said.lowercase() in HERE || said.startsWith("place_id:") -> null
				else -> LinkedEnd(spot, said)
			}
		}

		private fun byName(means: String?): Travel? = when (means?.lowercase()) {
			"d", "l", "driving", "two-wheeler" -> Travel.DRIVE
			"w", "walking" -> Travel.WALK
			"b", "c", "bicycling", "cycling" -> Travel.CYCLE
			"r", "transit" -> Travel.TRANSIT
			else -> null
		}

		private val NAVIGATION = Regex("(?:google|osmand)\\.navigation:/*\\??(.*)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
		private val STOP = Regex("!2m2!1d(-?\\d+(?:\\.\\d+)?)!2d(-?\\d+(?:\\.\\d+)?)")
		private val MEANS = Regex("!3e(\\d)")
		private val HERE = setOf("my location", "my+location", "your location", "current location", "here")
	}
}
