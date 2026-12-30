package net.osmand.plus.mine.search

import kotlin.math.abs

/**
 * The words by which a text can say where a place is. [streets]: its street, in each of the languages that are known. [near]: the town, its
 * parts and the postcode. [wide]: the county and the state around it. [lands]: the country.
 */
class Whereabouts(val address: OnlineAddress, val streets: Set<String>, val near: Set<String>, val wide: Set<String>, val lands: Set<String>) {

	/** Each way to write them, word for word. */
	internal val streetWays: List<List<String>> by lazy { streets.flatMap(::waysToWrite) }
	internal val nearWays: List<List<String>> by lazy { near.flatMap(::waysToSay) }
	internal val wideWays: List<List<String>> by lazy { wide.flatMap(::waysToWrite) }
	internal val landWays: List<List<String>> by lazy { lands.flatMap(::waysToWrite) }

	/** With the words of another language as well. */
	fun with(other: Whereabouts?): Whereabouts =
		if (other == null) this else Whereabouts(address, streets + other.streets, near + other.near, wide + other.wide, lands + other.lands)
}

/** How well a place goes by all that was typed, the best first. */
internal enum class Fit {
	/** It is called just that, but for the words that say where it is: "trattoria mario firenze". Or it is that address: "via toledo 256 napoli". */
	NAMED,
	/** There is more to its name than was typed, or the text only says in which county it is. */
	MORE,
	/** All of it is there but the number of the house. */
	WITHOUT_NUMBER,
	/** It is that address in another town of the county, which is called as the first town in it: Via Roma in Empoli, for Florence. */
	IN_COUNTY,
	/** It looks as if a word of the text was misspelt, or if it is not much more than the beginning of one: "campo" of "Camporegio". */
	MISSPELT,
	/** A word of the text is not among its names, or it is no "trattoria" but a shop. It may have another name that nobody has told. */
	OTHERWISE,
	/** It is something else in that street, or has its name from what is meant, as a bus stop has. */
	THERE;

	/** Nobody has to guess that it is meant. */
	val isSure: Boolean get() = this <= IN_COUNTY
}

/**
 * [more]: how much there is to it that was not typed, less for better, and how much of that is only the number of the house. [isAddress]: the text says where
 * it is, down to the number, and nothing else. [isPlaced]: some of the text says nothing but where it is: "wien" of "hotel sacher wien".
 */
internal class Match(val fit: Fit, val more: Int, val isAddress: Boolean = false, val isPlaced: Boolean = false, private val moreByNumber: Int = 0) : Comparable<Match> {

	override fun compareTo(other: Match): Int = compareValuesBy(this, other, { it.fit }, { it.more })

	/** Nobody can tell which of the two is meant. The number of a house may also have a little more to it: "10-12" for 12. */
	fun isAsGoodAs(other: Match): Boolean = compareTo(other) == 0 || isAddress && other.isAddress && maxOf(fit, other.fit) <= Fit.MORE
		&& more - moreByNumber == other.more - other.moreByNumber && abs(moreByNumber - other.moreByNumber) <= 1
}

/**
 * All of a [text], read as the name of a place together with where that is: "trattoria mario firenze", "via toledo 256 napoli", "goldenes dachl inns".
 * That is how one looks for what is far away, and none of the words is there for nothing. [isComplete]: the last one is not on its way to a longer one.
 * [kinds]: those of them that may only say what kind of place is meant, and which that is: "hotel sacher wien".
 */
internal class WholeText(val text: String, private val isComplete: Boolean, private val kinds: Map<String, PlaceKind> = emptyMap()) {

	private val words = withLetters(wordsOf(inLatinLetters(text)))
	private val asked = words.map(::NameRanking)
	private val misspelt = words.map { word -> lazy { Misspelling(listOf(word), emptySet()) } }
	private val hasMore = words.any { it !in LINKING }

	/** As it was typed, between the spaces. */
	private val typed = text.split(' ').filter { it.isNotEmpty() }

	/** The same without the number of the house and the postcode. Null if it has none, or nothing else. */
	val withoutNumbers: WholeText? by lazy {
		// But of "350 w 34th st" the second is the street
		val others = typed.filterNot { hasDigit(it) && !ORDINAL.matches(it) }
		if (others.none { it.any(Char::isLetter) && !hasDigit(it) }) null else without(others, true)
	}

	/** The same without what kind of place it is: the "hotel danieli venezia" has only "Danieli" for its name. Null if that is not said, or if too little is left. */
	val withoutKind: WholeText? by lazy { typed.filter { word -> wordsOf(word).none { it in kinds } }.let { if (it.size < 2) null else without(it, isComplete) } }

	/**
	 * The same without what the map may not have of an address: a word for the road, as the "Calle Gran Vía" is just "Gran Vía" there, and the postcode. Null if there is
	 * nothing of that.
	 */
	val inShort: WholeText? by lazy {
		val at = typed.indices.firstOrNull { i ->
			val word = wordsOf(typed[i]).singleOrNull()
			word in SPANISH_ROADS || word in ROAD_WORDS && wordsOf(typed.getOrElse(i + 1) { "" }).firstOrNull() in ROAD_WORDS
		}
		val code = typed.indices.lastOrNull { POSTCODE.matches(typed[it]) && typed.indices.any { i -> i != it && hasDigit(typed[i]) } }
		typed.filterIndexed { i, _ -> i != at && i != code }.let { if (it.size < 2) null else without(it, isComplete) }
	}

	/** The same without the two letters for a county or a state behind the town: "80132 napoli na", "zürich zh". Null if there are none. */
	val withoutCodes: WholeText? by lazy {
		without(typed.filterIndexed { i, word -> i < 2 || i < typed.size - 3 || wordsOf(word).singleOrNull()?.let { it.length != 2 || hasDigit(it) || it in LINKING || it in ROAD_WORDS } != false },
			true)
	}

	/** The same with "5th" for "fifth", or the other way round: a street is found by one of them only. Null if there is no such word. */
	val inOtherOrdinals: WholeText? by lazy {
		without(typed.map { word -> OTHER_ORDINALS[word.lowercase().trimEnd(',')]?.let { if (word.endsWith(',')) "$it," else it } ?: word }, isComplete) }

	/** A town is called so in English, and not on the spot: then those that are called so in America are found first. */
	val hasEnglishTown: Boolean = words.any { it in ENGLISH_TOWNS }

	/** Null if that is the same. */
	private fun without(others: List<String>, isComplete: Boolean): WholeText? = if (others == typed) null else WholeText(others.joinToString(" "), isComplete, kinds)

	/** Null if the place does not go by it, or if nobody knows where it is. */
	fun matchOf(place: OnlinePlace): Match? {
		val where = place.whereabouts ?: return null
		val names = place.nameWays
		val name = names.flatten().toSet()
		val kind = wordsOf(place.kind)
		val street = where.streetWays.flatten().toSet()
		val parts = where.nearWays
		// But Korea is said for South Korea
		val land = where.landWays.flatten().toSet()
		val town = parts.flatMap { part -> part.filterIndexed { i, _ -> !isOfAnother(part, i) } }.toSet()
		val near = town + land
		val alike = parts.flatten().toSet() - near
		val wide = where.wideWays.flatten().toSet()
		// How much is not quite as it was typed, how much of that is the number, and how many of the words are there: at all, and in its name
		var more = 0
		var moreByNumber = 0
		var there = 0
		var inName = 0
		var missing = 0
		// Letters for a county that nobody here knows
		var codes = 0
		// More than "hotel" of its name was typed
		var isTold = false
		// Which of the words is the number of the house
		var numberAt = -1
		var isMisspelt = false
		var isAtNumber = false
		var isNumberMissing = false
		var isInStreet = false
		// Whether the text names its town, or only what is around that, and whether the word before was one of those
		var isInTown = false
		var isAround = false
		var isPlaced = false
		var isAfterTown = false
		// Whether all that was typed is in its name, and whether all of it is in its address
		var isAllName = true
		var isAllAddress = true
		for ((i, word) in words.withIndex()) {
			val isOpen = i == words.lastIndex && !isComplete
			if (word in LINKING && hasMore || isSaidOfNumber(i) && (word !in DIRECTIONS || street.none { it in DIRECTIONS })) {
				// "di", and the "w" of "350 w 34th st" where the street has no side
				continue
			}
			if (hasDigit(word)) {
				val isNamed = word in name
				val isRoad = word in street
				val isWhere = isRoad || near.any { it == word || isOpen && it.startsWith(word) }
				val slips = if (isAtNumber) null else slipsToNumber(word, where.address.number, isOpen)
				if (slips != null && (slips == 0 || !isWhere)) {
					isAtNumber = true
					numberAt = i
					more += slips
					moreByNumber = slips
				} else if (isNamed && !isWhere) {
					isAllAddress = false
				} else if (!isWhere) {
					if (ORDINAL.matches(word)) {
						// Not this street: the one in West 72nd Street is no "1 west 73rd street"
						return null
					}
					isNumberMissing = true
					isAfterTown = true
					if (numberAt < 0) numberAt = i
					continue
				} else if (isRoad) {
					// "5th" of the avenue
					isInStreet = true
				} else {
					// The postcode
					isInTown = true
					isPlaced = isPlaced || !isNamed
				}
				isAfterTown = true
				there++
				if (isNamed) inName++ else isAllName = false
				continue
			}
			val named = slips(i, name, isOpen)
			val isThisRoad = word !in ROAD_WORDS || isThatRoad(i, street)
			val road = if (isThisRoad) slips(i, street, isOpen) else null
			val inTown = slips(i, near, isOpen) ?: if (word in alike) NOT_QUITE else null
			val close = listOfNotNull(road, inTown).minOrNull()
			val best = listOfNotNull(named, close).minOrNull()
			// The county tells less than the town, and more than a word that is only like one
			val far = if (best == null || best == NOT_QUITE) slips(i, wide, isOpen) else null
			val wasAfterTown = isAfterTown
			isAfterTown = false
			if (best != null && (far == null || far == NOT_QUITE)) {
				there++
				more += best
				isMisspelt = isMisspelt || best == NOT_QUITE
				if (inTown == best && best < NOT_QUITE) {
					isAfterTown = true
					if (parts.any { slips(i, it.toSet(), isOpen) == best && leftOf(it) == 0 }) {
						isInTown = true
					} else if (named == null && road == null && slips(i, land, isOpen) != best) {
						// Berlin is meant before Rüdersdorf bei Berlin
						isAround = true
					}
				}
				isPlaced = isPlaced || named == null && road == null
				if (named == best) inName++ else isAllName = false
				if (named == best && word !in ROAD_WORDS && word !in kinds) isTold = true
				if (close != best) isAllAddress = false
				isInStreet = isInStreet || road == best
			} else if (far != null) {
				there++
				more += far
				isAround = true
				isPlaced = true
				isAfterTown = true
				isMisspelt = isMisspelt || far == NOT_QUITE
				isAllName = false
			} else if (word.length == CODE_LETTERS && wasAfterTown) {
				isAfterTown = true
				if ((where.nearWays + where.wideWays).none { isCodeOf(word, it) }) codes++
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
		val isOutside = isAround && !isInTown
		if (isOutside) {
			more += OUTSIDE
		}
		if (isAtNumber && isNumberMissing) {
			// With the number of the house right, the postcode may be another one
			more++
		}
		if (there == 0) {
			return null
		}
		if (numberAt >= 0 && (place.isRoad || isInStreet) && isOtherWay(numberAt, if (place.isRoad) name else street)) {
			more++
		}
		if (isAtNumber && isInStreet && isAllAddress && !isAllName && missing <= (if (isInTown) MOST_UNKNOWN else 0)) {
			val all = more + codes + leftOf(where.streetWays.map { road -> road.filter { it !in ROAD_WORDS } }, street) * 2
			return Match(when {
				missing > 0 -> Fit.OTHERWISE
				isMisspelt -> Fit.MISSPELT
				isOutside -> Fit.IN_COUNTY
				all > 0 -> Fit.MORE
				else -> Fit.NAMED
			}, all + missing, isAddress = true, isPlaced, moreByNumber)
		}
		missing += codes
		if (missing > 1 || missing == 1 && !(isTold && there > 1) || inName == 0 && (isNumberMissing || missing > 0)) {
			return null
		}
		val isAfter = place.kind in NAMED_AFTER && kind.none { it in words }
		val isNumberLost = isNumberMissing && !isAtNumber
		val fit = when {
			inName == 0 || isAfter -> Fit.THERE
			missing > 0 -> Fit.OTHERWISE
			isMisspelt -> Fit.MISSPELT
			// The station Gran Vía is no "gran vía 28"
			isNumberLost && !place.isRoad && !isInStreet -> Fit.OTHERWISE
			isNumberLost && isOutside -> Fit.IN_COUNTY
			isNumberLost -> Fit.WITHOUT_NUMBER
			else -> Fit.NAMED
		}
		val all = more + leftOf(names, name) + (if (isAfter) FAR_DOWN else 0) + (if (place.kind in NOWHERE && kind.none { it in words }) FAR_FROM_ALL else 0) +
			if (isNumberLost && fit > Fit.WITHOUT_NUMBER) NUMBER_LOST else 0
		return Match(if (fit == Fit.NAMED && all > 0) Fit.MORE else fit, all, isPlaced = isPlaced)
	}

	/**
	 * Nothing of the text is in what is known of the place, but the town that it is in. If a service that knows more names thinks of it first, that is because the rest is one
	 * of these: Cloud Gate is "the bean" to all of Chicago.
	 */
	fun isCalledOtherwise(place: OnlinePlace): Boolean {
		val where = place.whereabouts
		if (where == null || place.isRoad || place.isArea || place.kind.isEmpty()) {
			return false
		}
		val others = (place.nameWays + where.streetWays + where.wideWays + where.landWays + listOf(wordsOf(place.kind))).flatten().toSet()
		var isInTown = false
		var isMore = false
		for ((i, word) in words.withIndex()) {
			if (word in LINKING && hasMore) {
				continue
			}
			when {
				hasDigit(word) || word in kinds -> return false
				where.nearWays.any { slips(i, it.toSet(), false) == 0 && leftOf(it) == 0 } -> isInTown = true
				slips(i, others, false) != null -> return false
				else -> isMore = true
			}
		}
		return isInTown && isMore
	}

	/** The one letter behind the number of the house, but for those that are a part of it already: see [withLetters]. */
	private fun isSaidOfNumber(at: Int): Boolean = words[at].length == 1 && at > 0 && hasDigit(words[at - 1])

	/** What was typed next to the word for a road is in the name of the [street] as well: the "via" of "via toledo" is not that of the Via Goethe. */
	private fun isThatRoad(at: Int, street: Set<String>): Boolean {
		val beside = listOfNotNull((at - 1 downTo 0).firstOrNull { words[it] !in LINKING }, (at + 1..words.lastIndex).firstOrNull { words[it] !in LINKING })
		return beside.isEmpty() || beside.any { slips(it, street, false) != null }
	}

	/**
	 * The words of that street stand where the town is written: after the number of the house [at] where something else is before that, or not right after it. "Via Roma 10 Firenze"
	 * is not the Via Firenze in Rome.
	 */
	private fun isOtherWay(at: Int, street: Set<String>): Boolean {
		fun isOwn(i: Int) = words[i].let { it !in LINKING && it !in ROAD_WORDS && it !in DIRECTIONS && (!hasDigit(it) || ORDINAL.matches(it)) }
		val before = (0 until at).filter(::isOwn)
		val own = before.ifEmpty { listOfNotNull((at + 1..words.lastIndex).firstOrNull(::isOwn)) }
		return own.isNotEmpty() && own.none { slips(it, street, it == words.lastIndex && !isComplete) != null }
	}

	/** How many words of a name were not typed. */
	private fun leftOf(name: List<String>): Int = name.toSet().count { word -> word !in LINKING && asked.none { it.isBegunBy(word) } }

	/** The same for the way to write it that has the fewest, if that has all that was typed of the name: of [all] the words of each of these. */
	private fun leftOf(ways: List<List<String>>, all: Set<String>): Int {
		val typed = words.indices.filter { words[it] !in LINKING && words[it] !in ROAD_WORDS && slips(it, all, false) != null }
		return ways.filter { way -> way.toSet().let { those -> typed.all { slips(it, those, false) != null } } }.ifEmpty { ways }.minOfOrNull { leftOf(it) } ?: 0
	}

	private fun NameRanking.isBegunBy(word: String): Boolean = fits(listOf(word))

	/** 0 if the word is among those, 1 if one of them begins or ends with it, [NOT_QUITE] if one is much like it, and null if none is. */
	private fun slips(at: Int, among: Set<String>, isOpen: Boolean): Int? {
		val word = words[at]
		return when {
			among.isEmpty() -> null
			among.any { asked[at].isNamed(listOf(it)) } -> 0
			isOpen && among.any { asked[at].isBegunBy(it) } -> 0
			// Two letters are the beginning of anything
			word.length < LEAST_BEGUN && !isDense(word[0]) -> null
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

	/** Two letters for a county, a canton or a state: "na" is Napoli, "zh" Zürich, "ny" New York and "pa" Pennsylvania. */
	private fun isCodeOf(code: String, name: List<String>): Boolean =
		name.joinToString("").let { all -> all.length > CODE_LETTERS && all[0] == code[0] && code[1] in all.drop(1) } || code in name

	/** The same for the number of a house: "10-12" is 10 and 12, "7-15" is 9 as well, and "2r" is 2. */
	private fun slipsToNumber(word: String, number: String, isOpen: Boolean): Int? {
		val numbers = withLetters(wordsOf(number)).filter(::hasDigit)
		val typed = digitsOf(word)
		val all = numbers.mapNotNull(::digitsOf)
		return when {
			word in numbers -> if (numbers.size == 1) 0 else 1
			isOpen && numbers.any { it.startsWith(word) } -> 1
			// 43 for "43a", and the other way round. But 43b is another door
			typed != null && typed in all -> if (numbers.any { digitsOf(it) == typed && (it.all(Char::isDigit) || word.all(Char::isDigit)) }) 1 else 2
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
		const val LEAST_BEGUN = 3
		const val LEAST_END = 4
		const val LONGEST_ENDING = 2
		const val CODE_LETTERS = 2
		/** So many words of an address may be something that no map tells of a house. */
		const val MOST_UNKNOWN = 2
		/** How much farther down something stands that has its name from what is meant, or that is no place to go to, or that has not the number. */
		const val FAR_DOWN = 10
		const val FAR_FROM_ALL = 3
		const val NUMBER_LOST = 2
		const val LONGEST_ROW = 60

		val NEW_ONES = setOf("new", "little", "north", "east", "south", "west", "port", "fort", "nuova", "nova", "nueva", "nouvelle", "neu", "neue")

		/** Kinds of places, by [kindInWords], that have their name from what is next to them. */
		val NAMED_AFTER = setOf("Luggage locker", "Parcel locker", "Bus stop", "Tram stop", "Platform", "Stop position", "Atm", "Parking", "Parking entrance",
			"Parking space", "Bicycle parking", "Bicycle rental", "Charging station", "Post box", "Vending machine", "Information", "Board", "Toilets", "Taxi", "Bench",
			"Clock", "Subway entrance", "Entrance", "Car sharing", "Surveillance", "Recycling", "Stop area")

		/** And those that have a name on the map, and nothing that anybody goes there for. */
		val NOWHERE = setOf("Greenfield", "Brownfield", "Construction", "Farmland", "Farmyard", "Meadow", "Grass", "Scrub", "Plot", "Locality", "Logging")

		/** In Spanish names the word for the road is left out where the name says it already. */
		val SPANISH_ROADS = setOf("calle", "carrer", "avenida", "avda", "avinguda", "paseo", "passeig", "plaza", "placa", "rua")

		/** What towns are called in English and not where they are, but for those that nobody took to another part of the world. */
		val ENGLISH_TOWNS = setOf("florence", "venice", "rome", "milan", "naples", "turin", "genoa", "padua", "mantua", "syracuse", "munich", "cologne", "nuremberg",
			"hanover", "brunswick", "vienna", "geneva", "lucerne", "basle", "brussels", "antwerp", "ghent", "bruges", "hague", "copenhagen", "elsinore", "gothenburg",
			"warsaw", "cracow", "krakow", "prague", "pilsen", "bucharest", "belgrade", "athens", "corinth", "sparta", "corfu", "crete", "rhodes", "thessaloniki",
			"moscow", "petersburg", "kyiv", "kiev", "odessa", "odesa", "sofia", "cairo", "alexandria", "luxor", "jerusalem", "bethlehem", "nazareth", "beirut", "damascus",
			"baghdad", "tehran", "tangier", "marrakesh", "marrakech", "tunis", "beijing", "shanghai", "tokyo", "kyoto", "osaka", "seoul", "bangkok", "lisbon", "oporto",
			"seville", "saragossa", "corunna", "majorca", "minorca", "marseilles", "lyons", "rheims", "dunkirk", "corsica", "sardinia", "sicily", "tuscany", "bavaria")
	}
}

/** Words that nobody has to type, and that some put in: "Teatro San Carlo" is the Teatro di San Carlo. */
private val LINKING = setOf("a", "an", "the", "of", "in", "at", "on", "near", "by", "and", "de", "di", "da", "del", "dei", "dal", "della", "delle", "degli",
	"dello", "dell", "d", "l", "s", "du", "des", "la", "le", "les", "il", "lo", "gli", "i", "el", "los", "las", "als", "der", "die", "das", "dem", "den",
	"am", "im", "zu", "zum", "zur", "von", "vom", "bei", "auf", "y", "e", "et", "und", "en", "sur", "sous", "aux", "au", "do", "dos", "van", "het", "op")

/** What a road is called, which people do not always know. */
internal val ROAD_WORDS = setOf("street", "st", "road", "rd", "avenue", "ave", "lane", "square", "via", "viale", "corso", "piazza", "piazzale", "largo", "vicolo",
	"rue", "boulevard", "bd", "place", "quai", "strasse", "str", "platz", "weg", "gasse", "allee", "calle", "carrer", "avenida", "avinguda", "plaza",
	"placa", "paseo", "passeig", "rua", "praca", "straat", "plein", "gracht", "gade", "gata", "ulica", "ul", "utca", "crescent", "terrace", "drive", "mews")

/** On which side of the town a street is: "West 34th Street", "Pennsylvania Avenue NW". */
private val SIDES = mapOf("n" to "north", "s" to "south", "e" to "east", "w" to "west", "ne" to "northeast", "nw" to "northwest", "se" to "southeast", "sw" to "southwest")
private val DIRECTIONS = SIDES.keys + SIDES.values
private val SHORT_SIDES = SIDES.entries.associate { (short, long) -> long to short }

/** Fifth Avenue has a number on the map of New York, and First Avenue has none on that of Hove. */
private val ORDINALS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "eleventh", "twelfth")
	.mapIndexed { i, word -> word to "${i + 1}" + (listOf("st", "nd", "rd").getOrNull(i) ?: "th") }.toMap()
private val WRITTEN_ORDINALS = ORDINALS.entries.associate { (word, number) -> number to word }
private val OTHER_ORDINALS = ORDINALS + WRITTEN_ORDINALS
private val ORDINAL = Regex("\\d+(st|nd|rd|th),?", RegexOption.IGNORE_CASE)
private val POSTCODE = Regex("\\d{4,6},?")

/**
 * The text as a service wants it that looks for each of the words. Without what only joins them, "trattoria mario in firenze". Of an address without what is on the bell and
 * not on the map, as long as it has another number: "34th floor", "apt 4b", and the "nº" of "calle gran vía nº 28". And the country is never "Great Britain" there.
 */
internal fun toBeFound(text: String): String {
	val words = ArrayList((if (hasDigit(text)) text.replace(GREAT_BRITAIN, "") else text).split(' ').filter { it.isNotEmpty() })
	var i = 0
	while (i < words.size) {
		val word = plain(words[i])
		val next = words.getOrNull(i + 1)?.let(::plain).orEmpty()
		val before = words.getOrNull(i - 1)?.let(::plain).orEmpty()
		val count = when {
			i in 1 until words.lastIndex && word in JOINTS -> 1
			word in NUMBER_SIGNS && HOUSE.matches(next) -> 1
			word in ON_THE_BELL && isOnBell(next) && hasNumber(words, i, i + 1) -> 2
			word in ON_THE_BELL && hasDigit(before) && FLOOR.matches(before) && hasNumber(words, i - 1, i) -> {
				i--
				2
			}
			else -> 0
		}
		if (count == 0) i++ else repeat(count) { words.removeAt(i) }
	}
	return words.joinToString(" ").trimEnd(',').ifBlank { text }
}

private fun plain(word: String): String = word.lowercase().trim(',', '.', ':', ';', '#')

/** There is another number for the house. */
private fun hasNumber(words: List<String>, from: Int, to: Int): Boolean = words.indices.any { it !in from..to && plain(words[it]).firstOrNull()?.isDigit() == true }

/** "4b", "12", or the one letter of a stair. */
private fun isOnBell(word: String): Boolean = word.length <= 4 && hasDigit(word) || word.length == 1

private val JOINTS = setOf("in", "at", "near", "by", "bei", "vicino", "dans")
private val GREAT_BRITAIN = Regex(",?\\s*\\bgreat britain$", RegexOption.IGNORE_CASE)
private val HOUSE = Regex("\\d+[a-z]?")
private val NUMBER_SIGNS = setOf("n", "nº", "n°", "no", "nr", "num", "numero", "número", "number", "№")
private val ON_THE_BELL = setOf("flat", "apt", "apartment", "unit", "suite", "ste", "room", "floor", "fl", "level", "piso", "planta", "puerta", "apto", "interno", "int", "scala", "piano",
	"etage", "étage", "stock", "stiege", "top", "escalier", "appt", "appartement", "apartamento", "appartamento")
private val FLOOR = Regex("\\d{1,3}(st|nd|rd|th|º|ª|°|e|er|ème|o|a)?")

/** "43 a" and "49/r" are written "43a" as well. But the "w" of "350 w 34th st" is no part of the number. */
private fun withLetters(words: List<String>): List<String> {
	val all = ArrayList<String>(words.size)
	for ((i, word) in words.withIndex()) {
		val before = all.lastOrNull()
		if (before != null && before.all(Char::isDigit) && (word.length == 1 && word[0].isLetter() || word in NUMBER_ENDS) && !(i == 1 && word in SIDES)) {
			all[all.lastIndex] = before + word
		} else {
			all.add(word)
		}
	}
	return all
}

private val NUMBER_ENDS = setOf("bis", "ter")

/** "256", "2r". "SW1A" has one too. */
private fun hasDigit(word: String): Boolean = word.any(Char::isDigit)

/** One of the letters that are a word each: Chinese and Japanese has them, and Korean writes a syllable with one. */
internal fun isDense(letter: Char): Boolean = letter.code in 0x2E80..0x9FFF || letter.code in 0xAC00..0xD7FF || letter.code in 0xF900..0xFAFF

/**
 * The words of a name, in each way that people write it. "Via dell'Arte" can be two of them, or three. West 5th Street is "W Fifth Street" as well. And what
 * has a line in the middle has two names: "La Pedrera - Casa Milà".
 */
internal fun waysToWrite(name: String): List<List<String>> {
	val text = inLatinLetters(name)
	val parts = text.split(BETWEEN_NAMES).filter { it.isNotBlank() }
	return (listOf(text) + if (parts.size > 1) parts else emptyList())
		.flatMap { part -> listOfNotNull(wordsOf(part), if (APOSTROPHE in part) wordsOf(part.replace(APOSTROPHE, ' ')) else null) }
		.flatMap { words ->
			if (words.none { it in DIRECTIONS || it in OTHER_ORDINALS }) listOf(words)
			else listOf(SIDES, SHORT_SIDES).flatMap { sides -> listOf(ORDINALS, WRITTEN_ORDINALS).map { ordinals -> words.map { sides[it] ?: ordinals[it] ?: it } } } + listOf(words)
		}.filter { it.isNotEmpty() }.distinct()
}

/** The same for a town, which nobody calls by all of its name: Newcastle upon Tyne, Frankfurt am Main. */
private fun waysToSay(town: String): List<List<String>> = waysToWrite(town).flatMap { words ->
	val end = words.indexOfFirst { it in BEFORE_RIVER }
	listOfNotNull(words, if (end > 0 && words.take(end).any { it !in LINKING }) words.take(end) else null, SHORT_TOWNS[words.joinToString(" ")]?.let { listOf(it) })
}

private val BEFORE_RIVER = setOf("upon", "on", "under", "in", "im", "am", "an", "bei", "ob", "sur", "sous", "sul", "sulla", "sull", "sui", "al", "alla", "nell", "nella",
	"de", "di", "del", "della", "do", "da")
private val SHORT_TOWNS = mapOf("new york" to "nyc")

private const val APOSTROPHE = '\''
private val BETWEEN_NAMES = Regex("\\s[-–|]\\s|\\s?/\\s?")

/** Who has no key for a letter types others: "Friedrichstrasse". */
private fun inLatinLetters(text: String): String = if (text.all { it.code < 128 }) text
	else buildString { text.forEach { letter -> append(PLAIN_LETTERS[letter.lowercaseChar()] ?: letter.toString()) } }

private val PLAIN_LETTERS = mapOf('ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'đ' to "d", 'ð' to "d", 'ł' to "l", 'þ' to "th", 'ı' to "i",
	'’' to "'", 'ʼ' to "'", '‘' to "'")
