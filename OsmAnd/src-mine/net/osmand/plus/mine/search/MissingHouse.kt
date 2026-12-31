package net.osmand.plus.mine.search

import net.osmand.data.Building
import net.osmand.data.City
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchCoreFactory
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import kotlin.math.abs

/** A number of a street. One building can have several: "37-39". */
internal class HouseNumber(val number: Int, val at: LatLon, val building: Building, val street: Street)

/**
 * The house of an address that the maps do not have, though they have its street and other houses there: 33 Gerrard Street is
 * between 31 and 35. London lacks many of its houses, and what the engine finds instead is a 33 on some other street. Where the
 * numbers around it are missing as well, the street is the answer.
 */
internal class MissingHouse(text: String, private val around: LatLon, typing: Boolean) {

	/** The parts of one street that the text may be for: a long one is there once for each part of the town. */
	private class Road(val name: String, first: SearchResult, val after: List<String>?) {
		val parts = arrayListOf(first)

		/** The text has all of its name. */
		val isNamed: Boolean get() = after != null
	}

	private val whole = NameRanking(text)
	private val words = text.trim().split(' ').filter { it.isNotEmpty() }
	private val at = when {
		words.size < 2 -> -1
		NUMBER.matches(words[0]) -> 0
		NUMBER.matches(words.last()) -> words.lastIndex
		else -> -1
	}
	private val rest = words.filterIndexed { i, _ -> i != at }

	/** What the street may be called: all of the words, or all but the last ones, which can be the town. */
	private val names = if (at < 0) emptyList() else rest.indices.map { NameRanking(rest.dropLast(it).joinToString(" ")) }

	/** There may be more to come of the name of the street, or of the town. */
	private val isBegun = at == 0 && (typing || !text.endsWith(' '))

	/** The [results], and what the text is for if none of them is. */
	fun with(results: List<SearchResult>): List<SearchResult> {
		val roads = if (at < 0) emptyList() else roadsOf(results)
		if (roads.isEmpty()) {
			return results
		}
		val said = words[at]
		val number = said.takeWhile { it.isDigit() }.toInt()
		val found = results.filter { it.objectType == ObjectType.HOUSE && it.location != null && isNumber(it.localeName, said) }
			.groupBy { nameOf(it.localeRelatedObjectName) }
		// With the town behind it "30 St Mary Axe" has not all of the words any more, and it is the house all the same
		val fitting = results.filter { it.location != null && (whole.fitsByName(it) || at == 0 && it.objectType == ObjectType.POI && whole.isLedBy(it.localeName.orEmpty())) }
		// What goes before the houses that are on the map, and what is only for the end of the list
		val first = ArrayList<SearchResult>()
		val last = ArrayList<SearchResult>()
		for (road in roads) {
			val same = found[road.name].orEmpty()
			val isThere = same.any { house -> road.parts.any { MapUtils.getDistance(it.location, house.location) <= ROAD_METRES } }
			val isFirst = isMeant(road, same.ifEmpty { fitting.filter { it.objectType == ObjectType.HOUSE } })
			if (first.size + last.size == MOST || isThere || same.isNotEmpty() && !isFirst) {
				continue
			}
			val spot = spotOf(number, road.parts.flatMap { numbersOf(it) }) ?: continue
			// A house with a name of its own is there as a place: 10 Downing Street
			if (fitting.none { MapUtils.getDistance(it.location, spot.at) <= SAME_METRES }) {
				(if (isFirst) first else last).add(house(said, spot, road))
			}
		}
		if (first.isEmpty() && last.isEmpty() && fitting.isEmpty() && roads.none { it.name in found }) {
			roads.firstOrNull { it.isNamed }?.let { last.add(answering(it, said)) }
		}
		return first + results + last
	}

	/** "37" is in "37-39" and in "37A", but "37a" is no "37". */
	private fun isNumber(name: String?, said: String): Boolean = wordsOf(said).all { number -> wordsOf(name.orEmpty()).any { word ->
		word == number || number.all { it.isDigit() } && word.takeWhile { it.isDigit() } == number } }

	/** Those that the text may be for, the best known first, then the nearest. */
	private fun roadsOf(results: List<SearchResult>): List<Road> {
		val roads = ArrayList<Road>()
		results.filter { it.objectType == ObjectType.STREET && it.`object` is Street && it.location != null && !it.localeName.isNullOrEmpty()
			&& !it.localeName.startsWith('<') }.sortedBy(::distanceTo).forEach { street ->
			val after = restAfter(street)
			if (after != null || isBegun && rest.sumOf { it.length } >= LEAST_BEGUN && names[0].begins(street)) {
				val name = nameOf(street.localeName)
				val road = roads.firstOrNull { it.name == name && it.parts.any { part ->
					MapUtils.getDistance(part.location, street.location) <= PART_METRES } }
				if (road != null) road.parts.add(street) else roads.add(Road(name, street, after))
			}
		}
		return roads.sortedWith(compareBy({ !it.isNamed }, { !isKnown(it) }))
	}

	/** The words of the text that follow the name of the street and are of the town it is in. Null for a street of another name. */
	private fun restAfter(street: SearchResult): List<String>? {
		val count = names.indexOfFirst { it.isNamed(street) }
		if (count < 0) {
			return null
		}
		val after = rest.takeLast(count)
		val towns = (street.spatialResult?.objects.orEmpty().filterIsInstance<City>() + listOfNotNull((street.`object` as Street).city))
			.flatMap { wordsOf(it.name) } + wordsOf(street.localeRelatedObjectName.orEmpty())
		return after.takeIf { it.flatMap(::wordsOf).all { word -> towns.any { town -> if (isBegun) town.startsWith(word) else town == word } } }
	}

	private fun isKnown(road: Road): Boolean = road.parts.any { fameOf(it) >= KNOWN_FAME }

	/** Though the map has [others] that it may be: people know this street, or those are farther away. */
	private fun isMeant(road: Road, others: List<SearchResult>): Boolean = others.isEmpty() || isKnown(road)
		|| others.minOf(::distanceTo) > maxOf(NEAR_METRES, road.parts.minOf(::distanceTo) * FARTHER)

	private fun distanceTo(place: SearchResult): Double = MapUtils.getDistance(place.location, around)

	private fun house(said: String, spot: Spot, road: Road): SearchResult = SearchResult(road.parts[0].requiredSearchPhrase).apply {
		objectType = ObjectType.HOUSE
		`object` = Building().also {
			it.name = said
			it.location = spot.at
			// Two of them would be one without a number: below zero there are none of OpenStreetMap's
			it.id = -(MapUtils.get31TileNumberX(spot.at.longitude).toLong() shl 31 or MapUtils.get31TileNumberY(spot.at.latitude).toLong())
		}
		localeName = said
		otherNames = emptyList()
		alternateName = (if (spot.isSure && said.all { it.isDigit() }) "" else ABOUT) + called(road, said)
		localeRelatedObjectName = requiredSearchPhrase.settings.let { spot.street.getName(it.lang, it.isTransliterate) }
		relatedObject = spot.street
		cityName = road.parts[0].cityName
		spatialResult = road.parts[0].spatialResult
		file = road.parts[0].file
		location = spot.at
		preferredZoom = SearchCoreFactory.PREFERRED_BUILDING_ZOOM
	}

	/** The street, as what goes by the whole of the text. */
	private fun answering(road: Road, said: String): SearchResult = road.parts[0].let { street ->
		SearchResult(street.requiredSearchPhrase).apply {
			objectType = street.objectType
			`object` = street.`object`
			localeName = street.localeName
			otherNames = street.otherNames
			alternateName = called(road, said)
			localeRelatedObjectName = street.localeRelatedObjectName
			relatedObject = street.relatedObject
			cityName = street.cityName
			spatialResult = street.spatialResult
			file = street.file
			location = street.location
			preferredZoom = street.preferredZoom
		}
	}

	/** The words of the text as the map has them: what is found by its number has that for a name as well. */
	private fun called(road: Road, said: String): String =
		(listOf(said, road.parts[0].localeName.substringBefore(" (")) + road.after.orEmpty()).joinToString(" ")

	/** Where a house may be. [isSure]: it is a part of a building that is on the map. */
	class Spot(val at: LatLon, val street: Street, val isSure: Boolean)

	companion object {
		private const val ABOUT = "~"
		private const val MOST = 3
		private const val LEAST_BEGUN = 4
		private const val KNOWN_FAME = 1000

		/** The next part of the same street is no farther than this, and this is as far as a house of it can be from its middle. */
		private const val PART_METRES = 1500.0
		private const val ROAD_METRES = 2500.0
		private const val SAME_METRES = 200.0
		/** With another so near, or not so many times farther away, this one is not the first that is meant. */
		private const val NEAR_METRES = 1000.0
		private const val FARTHER = 1.5

		/** So many numbers between two houses are a gap to look into, and so far next to one is close to it. */
		private const val MOST_BETWEEN = 80
		private const val MOST_NEXT = 10
		private const val MOST_NEXT_ANY = 4
		/** The front of a house for each number, at most, and what the middles of two buildings may be off. */
		private const val METRES_A_NUMBER = 12
		private const val METRES_OFF = 60

		private const val MOST_IN_ONE = 60
		private val NUMBER = Regex("[1-9]\\d{0,3}[a-zA-Z]?([-/]\\d{1,4}[a-zA-Z]?)?")
		private val DIGITS = Regex("\\d{1,4}")

		/** The number is not on the map: the house was given its place by those around it. */
		fun isAbout(result: SearchResult): Boolean = result.objectType == ObjectType.HOUSE && result.alternateName.orEmpty().startsWith(ABOUT)

		/** "Regent Street (Soho)" is one street with the Regent Street in the next part of the town. */
		private fun nameOf(street: String?): String = wordsOf(street.orEmpty().substringBefore(" (")).let { words ->
			(if (words.size > 1 && words[0] == "the") words.drop(1) else words).joinToString(" ")
		}

		/** The numbers that the map has of the street, in all of its parts that the engine takes for one. */
		fun numbersOf(street: SearchResult): List<HouseNumber> = (listOf(street.`object`) + street.spatialResult?.otherParts.orEmpty() +
			street.spatialResult?.unitedObject?.objects.orEmpty()).filterIsInstance<Street>().distinct().flatMap { housesOf(it) }

		private fun housesOf(street: Street): List<HouseNumber> = street.buildings.flatMap { building ->
			val name = building.name
			val at = building.location
			when {
				at == null || name.isEmpty() || name[0] !in '0'..'9' -> emptyList()
				building.isInterpolation -> listOf(name to at, building.name2.orEmpty() to building.latLon2).mapNotNull { (number, spot) ->
					if (spot == null) null else DIGITS.find(number)?.let { HouseNumber(it.value.toInt(), spot, building, street) } }
				else -> DIGITS.findAll(name).map { it.value.toInt() }.toList().let { all ->
					// "37-39" is one side of the street, "1-4" all of the houses there
					val first = all.first()
					val more = all.last() - first
					if (more !in 1..MOST_IN_ONE) listOf(first) else List(if (more % 2 == 0) more / 2 + 1 else more + 1) { first + if (more % 2 == 0) it * 2 else it }
				}.map { HouseNumber(it, at, building, street) }
			}
		}

		/**
		 * Where the house with the number is, if the street has only these: in one of them, between two, or next to one. The odd
		 * numbers have a side of their own in most streets, so those tell more than what is nearer by its number.
		 */
		fun spotOf(number: Int, houses: List<HouseNumber>): Spot? {
			houses.firstOrNull { it.number == number }?.let { return Spot(it.at, it.street, true) }
			val side = houses.filter { (it.number - number) % 2 == 0 }
			return between(number, side) ?: nextTo(number, side, MOST_NEXT) ?: between(number, houses) ?: nextTo(number, houses, MOST_NEXT_ANY)
		}

		private fun between(number: Int, houses: List<HouseNumber>): Spot? {
			val below = houses.filter { it.number in number - MOST_BETWEEN until number }.sortedByDescending { it.number }
			val above = houses.filter { it.number in number + 1..number + MOST_BETWEEN }.sortedBy { it.number }
			var least = MOST_BETWEEN + 1
			var best: Spot? = null
			for (low in below) {
				for (high in above) {
					val gap = high.number - low.number
					if (gap >= least) {
						break
					}
					// Two streets of one name are not far apart everywhere, nor does each street count in one direction
					if (MapUtils.getDistance(low.at, high.at) <= gap * METRES_A_NUMBER + METRES_OFF) {
						least = gap
						val part = (number - low.number).toDouble() / gap
						best = Spot(LatLon(low.at.latitude + (high.at.latitude - low.at.latitude) * part,
							low.at.longitude + (high.at.longitude - low.at.longitude) * part), low.street, false)
					}
				}
			}
			return best
		}

		private fun nextTo(number: Int, houses: List<HouseNumber>, most: Int): Spot? =
			houses.minByOrNull { abs(it.number - number) }?.takeIf { abs(it.number - number) <= most }?.let { Spot(it.at, it.street, false) }
	}
}
