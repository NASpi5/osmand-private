package net.osmand.plus.mine.search

import kotlin.math.abs

/**
 * The words by which a text can say where a place is. [streets]: its street, in each of the languages that are known. [near]: the town, its
 * parts, the postcode and the country. [wide]: the county and the state around it.
 */
class Whereabouts(val address: OnlineAddress, val streets: Set<String>, val near: Set<String>, val wide: Set<String>) {

	/** With the words of another language as well. */
	fun with(other: Whereabouts?): Whereabouts =
		if (other == null) this else Whereabouts(address, streets + other.streets, near + other.near, wide + other.wide)
}

/** How well a place goes by all that was typed, the best first. */
internal enum class Fit {
	/** It is called just that, but for the words that say where it is: "trattoria mario firenze". Or it is that address: "via toledo 256 napoli". */
	NAMED,
	/** There is more to its name than was typed, or the text only says in which county it is. */
	MORE,
	/** All of it is there but the number of the house. */
	WITHOUT_NUMBER,
	/** It looks as if a word of the text was misspelt, or if it is not much more than the beginning of one: "campo" of "Camporegio". */
	MISSPELT,
	/** One word of the text is not among its names, or it is no "trattoria" but a shop. It may have another name that nobody has told. */
	OTHERWISE,
	/** It is something else in that street, or has its name from what is meant, as a bus stop has. */
	THERE;

	/** Nobody has to guess that it is meant. */
	val isSure: Boolean get() = this <= WITHOUT_NUMBER
}

/** [more]: how much there is to it that was not typed, less for better. [isAddress]: the text says where it is, down to the number, and nothing else. */
internal class Match(val fit: Fit, val more: Int, val isAddress: Boolean = false) : Comparable<Match> {

	override fun compareTo(other: Match): Int = compareValuesBy(this, other, { it.fit }, { it.more })

	/** Nobody can tell which of the two is meant. An address may also have a little more to it: "10-12" for 12. */
	fun isAsGoodAs(other: Match): Boolean = compareTo(other) == 0 || isAddress && other.isAddress && fit.isSure && abs(more - other.more) <= 1
}

/**
 * All of a [text], read as the name of a place together with where that is: "trattoria mario firenze", "via toledo 256 napoli", "goldenes dachl inns".
 * That is how one looks for what is far away, and none of the words is there for nothing. [isComplete]: the last one is not on its way to a longer one.
 * [kinds]: those of them that may only say what kind of place is meant, and which that is: "hotel sacher wien".
 */
internal class WholeText(val text: String, private val isComplete: Boolean, private val kinds: Map<String, PlaceKind> = emptyMap()) {

	private val words = wordsOf(inLatinLetters(text))
	private val asked = words.map(::NameRanking)
	private val misspelt = words.map { word -> lazy { Misspelling(listOf(word), emptySet()) } }
	private val hasMore = words.any { it !in LINKING }

	/** The same without the number of the house and the postcode. Null if it has none, or nothing else. */
	val withoutNumbers: WholeText? by lazy {
		val all = text.split(' ').filter { it.isNotEmpty() }
		val others = all.filterNot(::hasDigit)
		if (others.size == all.size || others.none { it.any(Char::isLetter) }) null else WholeText(others.joinToString(" "), true, kinds)
	}

	/** The same without what kind of place it is: the "hotel danieli venezia" has only "Danieli" for its name. Null if that is not said, or if too little is left. */
	val withoutKind: WholeText? by lazy {
		val all = text.split(' ').filter { it.isNotEmpty() }
		val others = all.filter { word -> wordsOf(word).none { it in kinds } }
		if (others.size == all.size || others.size < 2) null else WholeText(others.joinToString(" "), isComplete, kinds)
	}

	/** Null if the place does not go by it, or if nobody knows where it is. */
	fun matchOf(place: OnlinePlace): Match? {
		val where = place.whereabouts ?: return null
		val names = (listOf(place.name) + place.otherNames).flatMap(::waysToWrite)
		val name = names.flatten().toSet()
		val kind = wordsOf(place.kind)
		val street = where.streets.flatMap(::waysToWrite).flatten().toSet()
		val parts = where.near.flatMap(::waysToWrite)
		// But Korea is said for South Korea
		val land = wordsOf(inLatinLetters(where.address.land))
		val near = parts.flatMap { part -> if (part == land) part else part.filterIndexed { i, _ -> !isOfAnother(part, i) } }.toSet()
		val alike = parts.flatten().toSet() - near
		val wide = where.wide.flatMap(::waysToWrite).flatten().toSet()
		// How much is not quite as it was typed, and how many of the words are there: at all, and in its name
		var more = 0
		var there = 0
		var inName = 0
		var missing = 0
		// More than "hotel" of its name was typed
		var isTold = false
		var isMisspelt = false
		var isAtNumber = false
		var isNumberMissing = false
		var isInStreet = false
		// Whether all that was typed is in its name, and whether all of it is in its address
		var isAllName = true
		var isAllAddress = true
		for ((i, word) in words.withIndex()) {
			val isOpen = i == words.lastIndex && !isComplete
			if (word in LINKING && hasMore || word.length == 1 && i > 0 && hasDigit(words[i - 1])) {
				// "di", and the "b" of "256 b"
				continue
			}
			if (hasDigit(word)) {
				val isNamed = word in name
				val isWhere = word in street || near.any { it == word || isOpen && it.startsWith(word) }
				val slips = if (isAtNumber) null else slipsToNumber(word, where.address.number, isOpen)
				if (slips != null && (slips == 0 || !isWhere)) {
					isAtNumber = true
					more += slips
				} else if (isNamed) {
					isAllAddress = false
				} else if (!isWhere) {
					isNumberMissing = true
					continue
				}
				there++
				if (isNamed) inName++ else isAllName = false
				continue
			}
			val named = slips(i, name, isOpen)
			val isThisRoad = word !in ROAD_WORDS || isThatRoad(i, street)
			val road = if (isThisRoad) slips(i, street, isOpen) else null
			val close = listOfNotNull(road, slips(i, near, isOpen), if (word in alike) NOT_QUITE else null).minOrNull()
			val best = listOfNotNull(named, close).minOrNull()
			// The county tells less than the town, and more than a word that is only like one
			val far = if (best == null || best == NOT_QUITE) slips(i, wide, isOpen) else null
			if (best != null && (far == null || far == NOT_QUITE)) {
				there++
				more += best
				isMisspelt = isMisspelt || best == NOT_QUITE
				if (named == null && road == null && best < NOT_QUITE && parts.none { slips(i, it.toSet(), isOpen) == best && (it == land || leftOf(it) == 0) }) {
					// Berlin is meant before Rüdersdorf bei Berlin
					more += OUTSIDE
				}
				if (named == best) inName++ else isAllName = false
				if (named == best && word !in ROAD_WORDS && word !in kinds) isTold = true
				if (close != best) isAllAddress = false
				isInStreet = isInStreet || road == best
			} else if (far != null) {
				there++
				more += far + OUTSIDE
				isMisspelt = isMisspelt || far == NOT_QUITE
				isAllName = false
			} else if (word in kind || kinds[word]?.let(place::isOf) == true) {
				// The "hotel danieli" is one, though it has just "Danieli" for its name on the map
				continue
			} else if (word in ROAD_WORDS && (isThisRoad || place.isRoad) || word in kinds && place.kind.isEmpty()) {
				// "Calle Mallorca" is the Carrer de Mallorca, and the Piazza del Campo is called "Il Campo" there
				more++
			} else {
				missing++
			}
		}
		if (there == 0 || missing > 1 || missing == 1 && !(isTold && there > 1)) {
			return null
		}
		if (isAtNumber && isNumberMissing) {
			// With the number of the house right, the postcode may be another one
			more++
		}
		if (isAtNumber && isInStreet && isAllAddress && !isAllName && missing == 0) {
			val left = where.streets.flatMap(::waysToWrite).minOfOrNull { road -> leftOf(road.filter { it !in ROAD_WORDS }) } ?: 0
			val all = more + left * 2
			return Match(if (isMisspelt) Fit.MISSPELT else if (all > 0) Fit.MORE else Fit.NAMED, all, isAddress = true)
		}
		if (inName == 0 && (isNumberMissing || missing > 0)) {
			return null
		}
		val isAfter = place.kind in NAMED_AFTER && kind.none { it in words }
		val all = more + (names.minOfOrNull(::leftOf) ?: 0) + if (isAfter) FAR_DOWN else 0
		return Match(when {
			inName == 0 || isAfter -> Fit.THERE
			missing > 0 -> Fit.OTHERWISE
			isMisspelt -> Fit.MISSPELT
			isNumberMissing && !isAtNumber -> Fit.WITHOUT_NUMBER
			all > 0 -> Fit.MORE
			else -> Fit.NAMED
		}, all)
	}

	/** What was typed next to the word for a road is in the name of the [street] as well: the "via" of "via toledo" is not that of the Via Goethe. */
	private fun isThatRoad(at: Int, street: Set<String>): Boolean {
		val beside = listOfNotNull((at - 1 downTo 0).firstOrNull { words[it] !in LINKING }, (at + 1..words.lastIndex).firstOrNull { words[it] !in LINKING })
		return beside.isEmpty() || beside.any { slips(it, street, false) != null }
	}

	/** How many words of a name were not typed. */
	private fun leftOf(name: List<String>): Int = name.toSet().count { word -> word !in LINKING && asked.none { it.isBegunBy(word) } }

	private fun NameRanking.isBegunBy(word: String): Boolean = fits(listOf(word))

	/** 0 if the word is among those, 1 if one of them begins or ends with it, [NOT_QUITE] if one is much like it, and null if none is. */
	private fun slips(at: Int, among: Set<String>, isOpen: Boolean): Int? {
		val word = words[at]
		return when {
			among.isEmpty() -> null
			among.any { asked[at].isNamed(listOf(it)) } -> 0
			isOpen && among.any { asked[at].isBegunBy(it) } -> 0
			among.any { asked[at].isBegunBy(it) && isAllOf(it, word) } -> 1
			// "Bahnhof Strasse"
			word.length >= LEAST_END && among.any { it.endsWith(word) } -> 1
			among.any { asked[at].isBegunBy(it) || misspelt[at].value.slipsTo(listOf(it)) != null } -> NOT_QUITE
			else -> null
		}
	}

	/** What a word of a name has more than the typed one is an ending, "Wiener" of "wien", or was typed as well: the "strasse" of "Bahnhofstrasse". */
	private fun isAllOf(whole: String, word: String): Boolean =
		whole.length - word.length <= LONGEST_ENDING || whole.startsWith(word) && whole.drop(word.length).let { rest -> words.any(rest::startsWith) }

	/** It only has its name from another one: Little Tokyo is not in Tokyo, and New London not in London. */
	private fun isOfAnother(name: List<String>, at: Int): Boolean = at > 0 && name[at - 1] in NEW_ONES && name[at - 1] !in words

	/** The same for the number of a house: "10-12" is 10 and 12, "7-15" is 9 as well, and "2r" is 2. */
	private fun slipsToNumber(word: String, number: String, isOpen: Boolean): Int? {
		val numbers = wordsOf(number).filter(::hasDigit)
		val typed = digitsOf(word)
		val all = numbers.mapNotNull(::digitsOf)
		return when {
			word in numbers -> 0
			typed != null && typed in all || isOpen && numbers.any { it.startsWith(word) } -> 1
			// One side of a road has only every other number
			typed != null && all.size == 2 && typed in all[0]..all[1] && all[1] - all[0] <= LONGEST_ROW && abs(typed - all[0]) % 2 == 0 -> 1
			else -> null
		}
	}

	private fun digitsOf(number: String): Int? = number.takeWhile(Char::isDigit).toIntOrNull()

	private companion object {
		const val NOT_QUITE = 2
		/** How much farther down something stands that is only in the county of that name, or in a place that has it from there. */
		const val OUTSIDE = 2
		const val LEAST_END = 4
		const val LONGEST_ENDING = 2
		/** How much farther down something stands that has its name from what is meant. */
		const val FAR_DOWN = 10
		const val LONGEST_ROW = 60

		/** Words that nobody has to type, and that some put in: "Teatro San Carlo" is the Teatro di San Carlo. */
		val LINKING = setOf("a", "an", "the", "of", "in", "at", "on", "near", "by", "and", "de", "di", "da", "del", "dei", "dal", "della", "delle", "degli",
			"dello", "dell", "d", "l", "s", "du", "des", "la", "le", "les", "il", "lo", "gli", "i", "el", "los", "las", "als", "der", "die", "das", "dem", "den",
			"am", "im", "zu", "zum", "zur", "von", "vom", "bei", "auf", "y", "e", "et", "und", "en", "sur", "sous", "aux", "au", "do", "dos", "van", "het", "op")

		val NEW_ONES = setOf("new", "little", "north", "east", "south", "west", "port", "fort", "nuova", "nova", "nueva", "nouvelle", "neu", "neue")

		/** Kinds of places, by [kindInWords], that have their name from what is next to them. */
		val NAMED_AFTER = setOf("Luggage locker", "Parcel locker", "Bus stop", "Tram stop", "Platform", "Stop position", "Atm", "Parking", "Parking entrance",
			"Parking space", "Bicycle parking", "Bicycle rental", "Charging station", "Post box", "Vending machine", "Information", "Board", "Toilets", "Taxi", "Bench",
			"Clock", "Subway entrance", "Entrance", "Car sharing", "Surveillance", "Recycling", "Stop area")
	}
}

/** What a road is called, which people do not always know. */
internal val ROAD_WORDS = setOf("street", "st", "road", "rd", "avenue", "ave", "lane", "square", "via", "viale", "corso", "piazza", "piazzale", "largo", "vicolo",
	"rue", "boulevard", "bd", "place", "quai", "strasse", "str", "platz", "weg", "gasse", "allee", "calle", "carrer", "avenida", "avinguda", "plaza",
	"placa", "paseo", "passeig", "rua", "praca", "straat", "plein", "gracht", "gade", "gata", "ulica", "ul", "utca", "crescent", "terrace", "drive", "mews")

/** The same without what only joins its parts: a service that looks for each word finds less with "in" than without: "trattoria mario in firenze". */
internal fun withoutJoints(text: String): String = text.split(' ').filter { it.isNotEmpty() }.let { all ->
	all.filterIndexed { i, word -> i == 0 || i == all.lastIndex || word.lowercase() !in JOINTS }.joinToString(" ") }

private val JOINTS = setOf("in", "at", "near", "by", "bei", "vicino", "dans")

/** "256", "2r". "SW1A" has one too. */
private fun hasDigit(word: String): Boolean = word.any(Char::isDigit)

/** The words of a name. "Via dell'Arte" can be two of them, or three. */
private fun waysToWrite(name: String): List<List<String>> = inLatinLetters(name).let { text ->
	listOfNotNull(wordsOf(text), if (APOSTROPHE in text) wordsOf(text.replace(APOSTROPHE, ' ')) else null) }.filter { it.isNotEmpty() }

private const val APOSTROPHE = '\''

/** Who has no key for a letter types others: "Friedrichstrasse". */
private fun inLatinLetters(text: String): String = if (text.all { it.code < 128 }) text
	else buildString { text.forEach { letter -> append(PLAIN_LETTERS[letter.lowercaseChar()] ?: letter.toString()) } }

private val PLAIN_LETTERS = mapOf('ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'đ' to "d", 'ð' to "d", 'ł' to "l", 'þ' to "th", 'ı' to "i",
	'’' to "'", 'ʼ' to "'", '‘' to "'")
