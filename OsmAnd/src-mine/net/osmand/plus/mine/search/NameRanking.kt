package net.osmand.plus.mine.search

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import net.osmand.data.Amenity
import net.osmand.data.MapObject
import net.osmand.data.Street
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/**
 * Orders results the way Google's suggestions do: first the names that start with what was typed,
 * then the names in which every typed word starts a word, then the rest. OsmAnd ranks by kind of
 * place and distance only, and also finds places through their brand, street or other tags, so "kin"
 * put a Greene King pub above King's Cross. Its order still holds within each group.
 */
internal class NameRanking(query: String) {

	private val typed = coreOf(query)
	private val phrase = typed.joinToString(" ")
	private val joined = typed.joinToString("")

	/** It has more than one word. */
	val isLong: Boolean get() = typed.size > 1

	/** The word of it that tells most. Empty for a text without words. */
	val longest: String get() = typed.maxByOrNull { it.length }.orEmpty()

	/**
	 * The results with those first that have the name, how many these are, and how many of them begin with it. [likely]:
	 * these and what the engine itself would show first.
	 */
	class Ranked(val results: List<SearchResult>, val fitting: Int, val beginning: Int, val likely: Int)

	fun rank(results: List<SearchResult>): Ranked {
		if (typed.isEmpty()) {
			return Ranked(results, 0, 0, results.count { it.spatialSearchVisibleLevel == 0 })
		}
		val groups = results.map { it to group(it) }.sortedBy { it.second }
		return Ranked(groups.map { it.first }, groups.count { it.second != REST },
			groups.count { it.second == STARTS && it.first.objectType != ObjectType.SUGGESTION },
			groups.count { it.second != REST || it.first.spatialSearchVisibleLevel == 0 })
	}

	/** True for a result whose name holds every typed word, at the start of a word of its own. */
	fun fits(result: SearchResult): Boolean = typed.isNotEmpty() && group(result) != REST

	/** The same for a name alone. */
	fun fits(name: String): Boolean = typed.isNotEmpty() && group(coreOf(name)) != REST

	/** True for a result whose name, or that of whose company, does so: the engine also knows a place by its street, or by what is said of it. */
	fun fitsByName(result: SearchResult): Boolean = fits(nameOf(result)) || otherNames(result).any(::fits)
		|| (result.`object` as? Amenity)?.let { place -> COMPANY_KEYS.any { fits(place.getAdditionalInfo(it).orEmpty()) } } == true

	/** True for a result whose name begins with what was typed. */
	fun begins(result: SearchResult): Boolean =
		typed.isNotEmpty() && result.objectType != ObjectType.SUGGESTION && group(result) == STARTS

	/** The same for a name alone. */
	fun begins(name: String): Boolean = begins(coreOf(name))

	/** The same for the words of a name: see [coreOf]. */
	fun begins(words: List<String>): Boolean = typed.isNotEmpty() && group(words) == STARTS

	/** And as [fits]. */
	fun fits(words: List<String>): Boolean = typed.isNotEmpty() && group(words) != REST

	/** True for a result whose name has more to it, but begins with the very words: "British Museum" with "british", and not "Greenwich" with "green". */
	fun leads(result: SearchResult): Boolean = (listOf(nameOf(result)) + otherNames(result)).any { leads(it) }

	/** The same for a name alone. */
	fun leads(name: String): Boolean = typed.isNotEmpty() && coreOf(name).let { it.size > typed.size && isWhole(it.take(typed.size)) }

	/** The other way round, what was typed has more to it than the [name]: "30 St Mary Axe" with "30 st mary axe, london". One word is the beginning of too many texts for that. */
	fun isLedBy(name: String): Boolean = coreOf(name).let { it.size in 2 until typed.size && it.indices.all { i -> isWord(typed[i], it[i]) } }

	/** True for a result with nothing more to its name than what was typed is on its way to: Hackney with "hackn", and not Hackney Wick. */
	fun almostNames(result: SearchResult): Boolean =
		coreOf(nameOf(result)).let { typed.isNotEmpty() && it.size == typed.size && group(it) == STARTS }

	/**
	 * True for a result that is what was typed: its name holds every word, or the engine took each word for
	 * something, as a type and a part of town in "cafes in camden". A map to download is no place yet.
	 */
	fun answers(result: SearchResult): Boolean = when (result.objectType) {
		ObjectType.SUGGESTION, ObjectType.INDEX_ITEM -> false
		else -> fits(result) || !isJoined(result) && result.spatialResult?.let { it.matchedTokens() >= typed.count { word -> word !in JOINING } }
			?: (result.objectType == ObjectType.POI_TYPE)
	}

	/**
	 * Something else than the address that was typed, though each of the words stands for something there: 12 Oxford Street is not "12 high street oxford", and nor is an
	 * embassy next to it that is called a High Commission. A shop for baths near the Royal Crescent of London is not "10 royal crescent bath".
	 */
	fun isOtherAddress(result: SearchResult): Boolean {
		val streets = (listOfNotNull(result.relatedObject) + result.spatialResult?.objects.orEmpty()).filterIsInstance<Street>().map { wordsOf(it.name.orEmpty()) }
		if (streets.isEmpty() || fits(result)) {
			return false
		}
		val names = streets + listOf(wordsOf(nameOf(result)))
		return result.objectType == ObjectType.POI && typed.firstOrNull()?.any(Char::isDigit) == true || typed.zipWithNext().any { (word, road) ->
			road in ROAD_WORDS && word !in ROAD_WORDS && word.none(Char::isDigit) && names.none { name -> name.any { isBegun(word, it) } && name.any { isBegun(road, it) } } }
	}

	/** A house and another street or place near it, with a word from each: "30" in London and "St Mary Axe" is no "30 St Mary Axe". */
	private fun isJoined(result: SearchResult): Boolean = result.objectType == ObjectType.HOUSE
		&& result.spatialResult?.objects.orEmpty().let { all -> all.any { it is Amenity } || all.count { it is Street } > 1 }

	/** True for a result called just what was typed. */
	fun isNamed(result: SearchResult): Boolean =
		typed.isNotEmpty() && (isWhole(nameOf(result)) || otherNames(result).any { isWhole(it) })

	/** The same for a name alone. */
	fun isNamed(name: String): Boolean = typed.isNotEmpty() && isWhole(name)

	/** The same for the words of a name: see [coreOf]. */
	fun isNamed(words: List<String>): Boolean = typed.isNotEmpty() && isWhole(words)

	/** True for a result with a name that begins with each letter of what was typed: not for the London Museum with "london museums". */
	fun beginsToTheLetter(result: SearchResult): Boolean = typed.isNotEmpty() && (listOf(nameOf(result)) + otherNames(result)).any { name ->
		isToTheLetter(name) || coreOf(name).joinToString(" ").startsWith(phrase) }

	/** True for a result that has that for its first name, and not for one of its others. */
	fun isCalled(result: SearchResult): Boolean = typed.isNotEmpty() && isWhole(nameOf(result))

	/** True for a result that goes by that name in some other language, and by none that people have for it here: "Lond" for London. */
	fun isNamedAbroad(result: SearchResult): Boolean = isNamed(result) && !isCalled(result) && namesHere(result).none { isWhole(it) }

	/** How close the name is to what was typed, less for closer: to the letter, but for an "s", by another name, or not at all. */
	fun distance(result: SearchResult): Int {
		val name = nameOf(result)
		return when {
			isToTheLetter(name) || name.endsWith(')') && isToTheLetter(name.substringBeforeLast('(')) -> 0
			isWhole(name) -> 1
			isNamed(result) -> 2
			else -> 3
		}
	}

	private fun isToTheLetter(name: String): Boolean = coreOf(name).joinToString("") == joined

	private fun isWhole(name: String): Boolean =
		// "High Street (Camden Town)" is a High Street
		isWhole(coreOf(name)) || name.endsWith(')') && isWhole(coreOf(name.substringBeforeLast('(')))

	private fun isWhole(name: List<String>): Boolean = name.isNotEmpty() && (name.joinToString("") == joined
		|| name.size == typed.size && typed.indices.all { isWord(typed[it], name[it]) })

	private fun isWord(typed: String, word: String): Boolean = typed == word || isShort(typed, word) || isButForAnS(typed, word)

	/**
	 * The place whose full name was typed ("10 Downing Street"), or null if there is none, or if there are
	 * several in different spots ("Starbucks"). One that has it for its first name goes before those with others.
	 */
	fun onlyMatch(results: List<SearchResult>): SearchResult? {
		val named = results.filter { result ->
			result.objectType != ObjectType.SUGGESTION && result.location != null && isNamed(result)
		}
		val matches = named.filter { isWhole(nameOf(it)) }.ifEmpty { named }
		// Trafalgar Square is the square, and also the road around it
		return (matches.firstOrNull { it.objectType != ObjectType.STREET } ?: matches.firstOrNull())?.takeIf { first ->
			matches.all { MapUtils.getDistance(it.location, first.location) <= SAME_SPOT_M }
		}
	}

	private fun group(result: SearchResult): Int {
		if (result.objectType == ObjectType.SUGGESTION) {
			return STARTS
		}
		// London Waterloo is Waterloo as well
		val byName = (namesWithoutTown(result) + nameOf(result)).minOf { group(coreOf(it)) }
		// A place can have a hundred names in as many languages: those it is not shown by are for what the engine shows first
		if (byName == STARTS || result.spatialSearchVisibleLevel > 0 && result.alternateName == null) {
			return byName
		}
		val best = minOf(byName, otherNames(result).minOfOrNull { group(coreOf(it)) } ?: REST)
		return if (best == REST && result.alternateName?.let { group(coreOf(it)) != REST } == true) WORDS else best
	}

	/** A house is its number on a street: "10 Downing Street". */
	private fun nameOf(result: SearchResult): String =
		if (result.objectType == ObjectType.HOUSE) "${result.localeName} ${result.localeRelatedObjectName.orEmpty()}"
		else result.localeName.orEmpty()

	/**
	 * What else it is called. The engine tells by which other word of a place it was found, and that may be its brand, what it
	 * was once called, or the name of the house it is in: the café in the National Gallery is not the National Gallery.
	 */
	private fun otherNames(result: SearchResult): List<String> = result.otherNames.orEmpty() + namesHere(result)

	/** Those of them that are not its names in other languages. */
	private fun namesHere(result: SearchResult): List<String> {
		val alternate = result.alternateName
		val thing = result.`object`
		val isName = alternate != null && when (thing) {
			is Amenity -> thing.additionalInfoKeys.any { it.substringBefore(':') in NAME_KEYS && thing.getAdditionalInfo(it) == alternate }
			is MapObject -> thing.getNamesMap(false).none { (language, name) -> name == alternate && LANGUAGE.matches(language) }
			else -> true
		}
		return (if (isName) alternate!!.split(';') else emptyList()) + namesWithoutTown(result)
	}

	private fun group(name: List<String>): Int = when {
		name.isEmpty() -> REST
		name.joinToString(" ").startsWith(phrase) -> STARTS
		name.size >= typed.size && typed.indices.all { isBegun(typed[it], name[it]) } -> STARTS
		// Written as one word: "PizzaExpress" for "pizza express", "Covent Garden" for "coventgarden"
		typed.size > 1 && name.first().startsWith(joined) || typed.size == 1 && name.size > 1 && name[0] + name[1] == joined -> STARTS
		typed.all { word -> name.any { isBegun(word, it) } } -> WORDS
		else -> REST
	}

	private fun isBegun(typed: String, word: String): Boolean = word.startsWith(typed) || isShort(typed, word) || isButForAnS(typed, word)

	/** "Kings Rd" is the King's Road. */
	private fun isShort(typed: String, word: String): Boolean = SHORT[typed]?.contains(word) == true

	/** Nobody is sure of it: "kew garden" is Kew Gardens, and "st james park" St James's Park. */
	private fun isButForAnS(typed: String, word: String): Boolean = when (word.length - typed.length) {
		1 -> typed.length >= LEAST_BUT_S && word.endsWith('s') && word.startsWith(typed)
		-1 -> word.length >= LEAST_BUT_S && typed.endsWith('s') && typed.startsWith(word)
		else -> false
	}

	private companion object {
		const val STARTS = 0
		const val WORDS = 1
		const val REST = 2
		const val SAME_SPOT_M = 200
		const val LEAST_BUT_S = 4
		val COMPANY_KEYS = listOf(Amenity.BRAND, Amenity.OPERATOR)

		val SHORT = LONG_WORDS.mapValues { setOf(it.value) } + mapOf("st" to setOf("street", "saint"), "dr" to setOf("drive", "doctor"),
			"av" to setOf("avenue"), "ln" to setOf("lane"), "blvd" to setOf("boulevard"), "saint" to setOf("st"),
			"street" to setOf("st"), "road" to setOf("rd"), "square" to setOf("sq"), "cross" to setOf("x"), "x" to setOf("cross"),
			// Burton upon Trent, Stratford-upon-Avon
			"on" to setOf("upon"), "upon" to setOf("on"))

		val JOINING = setOf("a", "an", "and", "around", "at", "by", "in", "me", "near", "nearby", "of", "on", "the", "to")
	}
}

/** The keys that OsmAnd's maps have the other names of a place under. */
internal val NAME_KEYS = setOf("alt_name", "short_name", "official_name", "loc_name")

/** The key of a name in another language. */
internal val LANGUAGE = Regex("[a-z]{2,3}([-_].+)?")

/**
 * "London Heathrow Airport" is Heathrow Airport to those who are there, and Heathrow to most. "London Victoria" is Victoria, and what
 * the map calls "Imperial College London" is the Imperial College.
 */
internal fun namesWithoutTown(result: SearchResult): List<String> {
	val name = result.localeName.orEmpty()
	if (' ' !in name || result.`object` !is Amenity) {
		return emptyList()
	}
	val first = name.substringBefore(' ')
	val last = name.substringAfterLast(' ')
	val isAirport = isAirport(result)
	val here = if ((isAirport || isStation(result)) && isTown(first, result)) name.drop(first.length + 1) else name
	val before = name.dropLast(last.length + 1).trimEnd(',')
	return listOfNotNull(here.takeIf { it != name },
		here.removeSuffix(AIRPORT).takeIf { isAirport && it != here && it.length >= LEAST_OF_AIRPORT },
		// But the Museum of London is no "Museum of"
		before.takeIf { isTown(last, result) && ' ' in it && it.substringAfterLast(' ').lowercase() !in BEFORE_TOWN })
}

private fun isTown(word: String, result: SearchResult): Boolean =
	word == LONDON || word.length >= LEAST_OF_TOWN && result.cityName.orEmpty().startsWith(word)

private const val LONDON = "London"
private const val AIRPORT = " Airport"

/** London City Airport is not "City". */
private const val LEAST_OF_AIRPORT = 5
private const val LEAST_OF_TOWN = 3
private val BEFORE_TOWN = setOf("of", "in", "at", "for", "from", "near", "to", "by", "and", "&", "the", "-", "|", "greater", "central")

/** The words that tell a name from others: "Marks and Spencer" is written "Marks & Spencer", and nobody types "The". */
internal fun coreOf(text: String): List<String> {
	val words = wordsOf(text)
	val core = words.filterIndexed { i, word -> word != "and" && !(i == 0 && word == "the") }
	return core.ifEmpty { words }
}

/** "King's Cross St. Pancras" and "kings cross st pancras" give the same words. */
internal fun wordsOf(text: String): List<String> = WORDS[text] ?: wordsAnew(text).also { words ->
	if (WORDS.size >= MOST_KEPT) {
		WORDS.clear()
	}
	WORDS[text] = words
}

/** The same, for texts that come up only once. */
internal fun wordsAnew(text: String): List<String> =
	Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
		.replace(APOSTROPHES, "").split(SEPARATORS).filter { it.isNotEmpty() }

/** The same names come again with each key, hundreds of them. */
private val WORDS = ConcurrentHashMap<String, List<String>>()
private const val MOST_KEPT = 5000

private val MARKS = Regex("\\p{M}+")
private val APOSTROPHES = Regex("['’ʼ]")
private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
