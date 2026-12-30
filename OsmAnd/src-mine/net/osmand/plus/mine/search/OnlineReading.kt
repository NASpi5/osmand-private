package net.osmand.plus.mine.search

import java.util.Locale
import net.osmand.binary.ObfConstants
import net.osmand.osm.edit.Entity.EntityType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2

/**
 * Where a place is, by the parts that the services online tell of it. [part]: which part of the town. [land]: the country as people write it,
 * and [landCode] the two letters for it.
 */
class OnlineAddress(val number: String, val road: String, val part: String, val code: String, val town: String, val land: String, landCode: String) {

	private val landCode = landCode.lowercase(Locale.ROOT)

	/** "10 Downing Street", but "Via Toledo 256". Empty where there is no street. */
	val street: String = if (road.isEmpty()) "" else (if (this.landCode in NUMBER_FIRST) listOf(number, road) else listOf(road, number)).joinToString(" ").trim()

	/** For a row of the list: "Via San Carlo 98, Napoli, Italy", and of that house itself "San Ferdinando, Napoli, Italy". [name]: what stands over it already. */
	fun inShort(name: String): String = joined(listOf(if (street.equals(name, ignoreCase = true)) part else street.ifEmpty { part }, town, land), name)

	/** "221B Baker Street, London NW1 6XE, United Kingdom", or "Carrer de Mallorca 401, 08013 Barcelona, Spain". */
	fun inFull(name: String): String {
		// A town has all of its postcodes there
		val code = code.takeIf { ';' !in it && ',' !in it }.orEmpty()
		return joined(listOf(street, (if (landCode in CODE_LAST) listOf(town, code) else listOf(code, town)).joinToString(" ").trim(), land), name)
	}

	private fun joined(parts: List<String>, name: String): String =
		parts.filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }.distinct().joinToString(", ")

	private companion object {
		/** Where the number of a house goes before its street, and where a postcode goes after its town. */
		val NUMBER_FIRST = setOf("gb", "ie", "us", "ca", "au", "nz", "fr", "lu", "mc", "za", "in", "sg", "hk", "my", "ph")
		val CODE_LAST = setOf("gb", "ie", "us", "ca", "au", "nz", "in", "sg", "hk", "ph")
	}
}

/**
 * OpenStreetMap's word for what a place is, as a person would write it: "bus_stop" is "Bus stop". [level]: what it is if it is a part of the
 * world: "city". Empty for a house.
 */
internal fun kindInWords(category: String, type: String, level: String): String {
	val word = when {
		category == "highway" && type != "bus_stop" -> "street"
		category == "boundary" || category == "place" -> level
		category == "building" && type in PLAIN_BUILDINGS -> ""
		type == "yes" -> category
		else -> type
	}
	return if (word == "house" || word == "house_number") ""
		else word.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
}

/** What nobody calls a building that has a name. */
private val PLAIN_BUILDINGS = setOf("yes", "retail", "commercial", "residential", "house", "detached", "semidetached_house", "terrace", "apartments", "office",
	"industrial", "public", "civic")

/** The zoom for a place by Nominatim's ranks: 4 is a country, 8 a state, 12 a county, 16 a town, 19 a part of one, 26 a street, 30 a house. */
internal fun zoomOfRank(rank: Int): Int = when {
	rank <= 5 -> 5
	rank <= 9 -> 7
	rank <= 13 -> 10
	rank <= 16 -> 12
	rank <= 21 -> 14
	rank <= 25 -> 15
	rank <= 27 -> 16
	else -> 17
}

/** The zoom that has so many metres of the world side by side on a phone, from one that shows a country to the [closest]. */
internal fun zoomOfSize(metres: Double, latitude: Double, closest: Int): Int =
	log2((SCREEN_TILES * EARTH_METRES * cos(latitude * PI / 180) / metres.coerceAtLeast(1.0)).coerceAtLeast(1.0)).toInt().coerceIn(4, closest)

private const val EARTH_METRES = 40_075_017.0

/** How many tiles are side by side on a phone. */
private const val SCREEN_TILES = 1.6

/** OpenStreetMap numbers points, lines and areas apart, and OsmAnd puts that into the number. [type]: "node", or only its first letter. */
internal fun osmNumber(type: String, id: Long): Long? {
	val kind = when (type.firstOrNull()?.lowercaseChar()) {
		'n' -> EntityType.NODE
		'w' -> EntityType.WAY
		'r' -> EntityType.RELATION
		else -> return null
	}
	return if (id > 0) ObfConstants.createMapObjectIdFromCleanOsmId(id, kind) else null
}
