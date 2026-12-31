package net.osmand.plus.mine.place

import java.net.URLDecoder
import java.util.Locale
import net.osmand.data.LatLon
import net.osmand.util.MapUtils

/** The parts of a link to a page of the web: "https://www.google.com/maps/dir/?api=1&destination=1+Strand". Those of one that is none of these are empty. */
internal class LinkParts(link: String) {

	val host: String
	val path: String
	private val asked: List<Pair<String, String>>
	private val behind: String

	init {
		val parts = LINK.find(link.trim())?.groupValues
		host = parts?.get(1).orEmpty().lowercase(Locale.ROOT)
		path = parts?.get(2).orEmpty()
		asked = pairsOf(parts?.get(3).orEmpty())
		behind = parts?.get(4).orEmpty()
	}

	/** Google has its maps under each country's own address, with "maps." before it or not. */
	val isGoogle: Boolean get() = GOOGLE.matches(host)
	val isOpenStreetMap: Boolean get() = host == "osm.org" || host == "openstreetmap.org" || host.endsWith(".openstreetmap.org")
	val isApple: Boolean get() = host == "maps.apple.com"

	/** What is asked for by one of those names, the first that the link has. */
	fun asked(vararg names: String): String? = names.firstNotNullOfOrNull { name -> asked.lastOrNull { it.first == name } }?.second?.trim()?.ifEmpty { null }

	/** Each of that name, where a link can have several. */
	fun all(name: String): List<String> = asked.filter { it.first == name }.map { it.second }

	/** The parts of the path that come after [start], without the spot and the numbers that Google puts behind them. Null if the link does not lead there. */
	fun after(start: String): List<String>? {
		val from = path.indexOf(start).takeIf { it >= 0 } ?: return null
		val rest = path.substring(from + start.length)
		if (rest.isNotEmpty() && !rest.startsWith('/')) {
			return null
		}
		return rest.removePrefix("/").split('/').takeWhile { !it.startsWith('@') && !it.startsWith("data=") }.map { decoded(it).trim() }
	}

	/** The middle of the map that the link shows: ".../@51.5,-0.12,15z" or "...#map=15/51.5/-0.12". */
	val middle: LatLon?
		get() = MIDDLE.find(path)?.let { spotOf(it.groupValues[1]) } ?: MAP.find(behind)?.let { spotOf(it.groupValues[1] + "," + it.groupValues[2]) }

	companion object {
		private val LINK = Regex("^https?://([^/?#]+)([^?#]*)(?:\\?([^#]*))?(?:#(.*))?$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
		private val GOOGLE = Regex("(www\\.)?(maps\\.)?google\\.[a-z.]{2,6}")
		private val MIDDLE = Regex("/@([+-]?\\d+(?:\\.\\d+)?,[+-]?\\d+(?:\\.\\d+)?)")
		private val MAP = Regex("map=\\d+(?:\\.\\d+)?/([+-]?\\d+(?:\\.\\d+)?)/([+-]?\\d+(?:\\.\\d+)?)")

		/** An "&" that no name comes after is one of the words. */
		private val NEXT = Regex("&(?=[a-z_-]+=)", RegexOption.IGNORE_CASE)

		private fun pairsOf(asked: String): List<Pair<String, String>> = asked.split(NEXT).filter { '=' in it }
			.map { decoded(it.substringBefore('=')).lowercase(Locale.ROOT) to decoded(it.substringAfter('=')) }

		/** "a=1&b=2" by the names. */
		fun valuesOf(asked: String): Map<String, String> = pairsOf(asked).toMap()

		/** A percent sign that stands for nothing but itself is left as it is. */
		fun decoded(text: String): String = try {
			URLDecoder.decode(text, "UTF-8")
		} catch (e: IllegalArgumentException) {
			text.replace('+', ' ')
		}
	}
}

/**
 * The spot that a text is: "51.5, -0.12", with a height behind it or not. Some apps write their numbers as the language of the phone has them: "51,5,-0,12".
 * Not 0,0, by which an app says that it knows none.
 */
fun spotOf(text: String): LatLon? {
	val said = text.trim()
	val numbers = WITH_COMMAS.matchEntire(said)?.destructured?.let { (a, b, c, d) -> "$a.$b" to "$c.$d" }
		?: SPOT.matchEntire(said)?.destructured?.let { (a, b) -> a to b } ?: return null
	val latitude = numbers.first.toDouble()
	val longitude = numbers.second.toDouble()
	return if ((latitude != 0.0 || longitude != 0.0) && MapUtils.isValidLatLon(latitude, longitude)) LatLon(latitude, longitude) else null
}

private val SPOT = Regex("(?:loc:)?\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*,\\s*([+-]?\\d+(?:\\.\\d+)?)(?:\\s*,\\s*[+-]?\\d+(?:\\.\\d+)?)?")
private val WITH_COMMAS = Regex("([+-]?\\d+),(\\d+)\\s*,\\s*([+-]?\\d+),(\\d+)")
