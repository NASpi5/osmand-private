package net.osmand.plus.mine.place

import net.osmand.plus.resources.BinaryMapReaderResource

/** How the names of the maps begin where the number of a house goes before its street: "10 Downing Street", but "Via Roma 10". */
private val NUMBER_FIRST = listOf("gb_", "ireland_", "isle-of-man_", "us_", "canada_", "australia", "new-zealand_", "france_", "luxembourg_")

fun isNumberFirst(map: String): Boolean = NUMBER_FIRST.any { map.startsWith(it, ignoreCase = true) }

/** A house as people there write it. [maps]: those that it was found in. It can have a name for a number. */
fun houseOn(street: String, number: String, maps: List<BinaryMapReaderResource>): String = when {
	maps.none { isNumberFirst(it.fileName) } -> "$street $number"
	number.any(Char::isDigit) -> "$number $street"
	else -> "$number, $street"
}
