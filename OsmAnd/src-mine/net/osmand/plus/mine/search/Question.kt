package net.osmand.plus.mine.search

/** What somebody asks for in plain words: "nearest petrol station", "pubs near King's Cross", "Tesco in Camden", "coffee open now". */
class Question(
	/** What is left of the text without the words around it: "where is the British Museum" is "the British Museum". */
	val name: String,
	/** The kind of places that is meant, if the words are for one. */
	val kind: PlaceKind? = null,
	/** Where the places of that kind, or of the name [what], are to be, if that is said: "King's Cross". */
	val where: String = "",
	/** They are to be in there, and not near to it: "in Soho". */
	val isInside: Boolean = false,
	/** The text may be a name all the same: "Pub on the Park". */
	val isMaybeName: Boolean = false,
	/** Those around the phone are meant, wherever the map is. */
	val isNearMe: Boolean = false,
	/** What they are to have: "open now", "with wifi". */
	val wishes: Set<Wish> = emptySet(),
	/** The way there is asked for: "directions to the British Museum", "take me home". */
	val isRoute: Boolean = false,
	/** What is looked for there, if that is no kind of places but a name: "Tesco". The text is [isMaybeName] then: "The Inn in the Park". */
	val what: String = "",
	/** A comma stands between the two: "Nando's, Camden". */
	val isByComma: Boolean = false,
	/**
	 * The text is an address as on a letter, with a postcode of the United Kingdom: then that is [where], and [what] the first of
	 * these lines, each of which may be the name or the address of the place: "The Shard", "32 London Bridge Street".
	 */
	val isAddress: Boolean = false,
	val lines: List<String> = listOf(what),
	/** The text is a postcode or most of one, and nothing else. */
	val isPostcode: Boolean = false,
	/**
	 * What such a place is called, and what it is, if the name ends with a kind of places: "Leicester Square station" is a station
	 * called "Leicester Square", and the maps have only that for its name. "Bank station" begins with one as well.
	 */
	val called: String = "",
	val calledKind: PlaceKind? = null,
	/** What follows the kind, if that is on its way to say what the places are to have: "with a gar". */
	val halfWish: String = ""
) {
	/**
	 * What the phone is to be asked for. Its maps have "Bank" and that this is a station, and nobody there calls it a tube station:
	 * what they found for "bank tube station" was a bank by another one.
	 */
	val asked: String get() = if (calledKind == null) name else name.replace(RAIL_STATION, " station")

	/**
	 * The same text once it turned out to be no name, and its words from there on to say where: "Tesco Camden" is the Tesco in
	 * Camden. Null if there is nothing left for that.
	 */
	fun split(at: Int): Question? {
		val words = name.split(' ')
		return if (at !in 1 until words.size) null else Question(name, where = words.drop(at).joinToString(" "), isInside = true,
			isMaybeName = true, isNearMe = isNearMe, wishes = wishes, isRoute = isRoute, what = words.take(at).joinToString(" "))
	}

	private companion object {
		val RAIL_STATION = Regex(" (tube|underground|train|railway|rail|metro|subway|overground|dlr) station$", RegexOption.IGNORE_CASE)
	}
}

/** Takes a typed text apart as somebody would who listens: what is asked for, where, and which words are only said along. */
class Questions(private val kinds: PlaceKinds) {

	/** A kind of places, and what these are to have: "dog friendly pubs with a garden". */
	private class Asked(val kind: PlaceKind, val wishes: Set<Wish> = emptySet())

	fun read(text: String): Question {
		if ("://" in text) {
			// A link has commas and numbers in it, and none of them says where
			return Question(text.trim())
		}
		var words = text.trim().split(' ').filter { it.isNotEmpty() }
		var isNearMe = false
		var wishes = emptySet<Wish>()
		var isRoute = false
		var isStripped: Boolean
		do {
			isStripped = true
			val near = ending(words, NEAR_ENDS)
			val wish = Wish.entries.firstOrNull { ending(words, it.afterAll) > 0 }
			when {
				near > 0 -> {
					isNearMe = true
					words = words.dropLast(near)
				}
				wish != null -> {
					wishes = wishes + wish
					words = words.dropLast(ending(words, wish.afterAll))
				}
				beginning(words, ROUTE_LEADS) > 0 -> {
					isRoute = true
					words = words.drop(beginning(words, ROUTE_LEADS))
				}
				beginning(words, LEADS) > 0 -> words = words.drop(beginning(words, LEADS))
				beginning(words, NEAR_LEADS) > 0 -> {
					isNearMe = true
					words = words.drop(beginning(words, NEAR_LEADS))
				}
				// "open pharmacies", but not "open air theatre"
				words.size > 1 && words[0].equals(OPEN, ignoreCase = true) && named(words.drop(1)) != null -> {
					wishes = wishes + Wish.OPEN_NOW
					words = words.drop(1)
				}
				else -> isStripped = false
			}
		} while (isStripped)
		words = withNumberFirst(asWritten(words))
		val typed = words.joinToString(" ")
		address(typed, isRoute)?.let { return it }
		val lines = lines(typed)
		// "London, UK" is London
		val name = if (lines.size == 1) lines[0] else typed
		words = name.split(' ')
		asked(words)?.let { return Question(name, it.kind, isNearMe = isNearMe, wishes = wishes + it.wishes) }
		for (i in 1 until words.size) {
			val joint = JOINTS.firstOrNull { it.first.size + i < words.size && isAt(words, i, it.first) } ?: continue
			val asked = asked(words.take(i)) ?: continue
			val where = words.drop(i + joint.first.size).joinToString(" ")
			return Question(name, asked.kind, where, words[i].equals(IN, ignoreCase = true), joint.second, isNearMe, wishes + asked.wishes)
		}
		// As many of the last words as are a kind: "tube station" rather than "station"
		val at = (1 until words.size).firstOrNull { named(words.drop(it)) != null } ?: words.size
		val called = if (at < words.size) words.take(at).joinToString(" ") else ""
		val calledKind = if (at < words.size) named(words.drop(at)) else null
		// "pizza soho": as many of the first words as are a kind, and the rest is where, if the whole is no name
		for (i in words.size - 1 downTo 1) {
			val asked = asked(words.take(i)) ?: continue
			if (i < words.lastIndex && words[i].lowercase() in IN_NAMES) {
				// "Museum of London", "Café de Flore". But "pizza la" may be on its way to Lambeth
				break
			}
			if (words[i].lowercase() in WITH) {
				// "pubs with a view" are pubs
				return Question(name, asked.kind, isNearMe = isNearMe, wishes = wishes + asked.wishes, halfWish = words.drop(i).joinToString(" "))
			}
			return Question(name, asked.kind, words.drop(i).joinToString(" "), isMaybeName = true, isNearMe = isNearMe,
				wishes = wishes + asked.wishes, called = called, calledKind = calledKind)
		}
		// The last of these words, as a name may have one as well
		for (i in words.size - 2 downTo 1) {
			val joint = JOINTS.firstOrNull { it.first.size + i < words.size && isAt(words, i, it.first) } ?: continue
			return Question(name, where = words.drop(i + joint.first.size).joinToString(" "), isInside = words[i].equals(IN, ignoreCase = true),
				isMaybeName = true, isNearMe = isNearMe, wishes = wishes, isRoute = isRoute, what = words.take(i).joinToString(" "))
		}
		// "The Shard, 32 London Bridge Street, London", but not "51.5007, -0.1246"
		if (lines.size > 1 && lines[0].any { it.isLetter() }) {
			return Question(name, where = lines.last(), isInside = true, isMaybeName = true, isNearMe = isNearMe, wishes = wishes,
				isRoute = isRoute, what = lines[0], isByComma = true, lines = withNumbers(lines.dropLast(1)))
		}
		return Question(name, isNearMe = isNearMe, wishes = wishes, isRoute = isRoute, called = called, calledKind = calledKind,
			isPostcode = POSTCODE_BEGINNING.matches(name))
	}

	/** Null for a text without a postcode, or with nothing else. */
	private fun address(text: String, isRoute: Boolean): Question? {
		val code = POSTCODE.findAll(text).lastOrNull() ?: return null
		val lines = lines(text.removeRange(code.range))
		if (lines.isEmpty()) {
			return null
		}
		// The last of several is the town
		val asked = withNumbers(if (lines.size > 1) lines.dropLast(1) else lines)
		return Question(text, where = code.value, isMaybeName = true, isRoute = isRoute, what = asked[0], isAddress = true, lines = asked)
	}

	/** What stands between the commas, without the country, and without the number of a flat: no map has that. */
	private fun lines(text: String): List<String> =
		text.split(',').map { line -> line.split(' ').filter { it.isNotEmpty() }.joinToString(" ") }
			.filter { it.isNotEmpty() && it.lowercase() !in HOME_COUNTRIES && !FLAT.matches(it) }

	/** An address copied without its commas is one line: from the number of the house on, it is an address all the same. */
	private fun withNumbers(lines: List<String>): List<String> = lines.flatMap { line ->
		val words = line.split(' ')
		val number = words.dropLast(1).indexOfLast { it[0].isDigit() }
		if (number > 0) listOf(line, words.drop(number).joinToString(" ")) else listOf(line)
	}

	/**
	 * What a text on its way to one of these may become: "coffee n" is "coffee near me", "pharmacy op" is "pharmacy open now", and
	 * "pubs with" are those with outdoor seating or with live music.
	 */
	fun completions(question: Question): List<Question> {
		val kind = question.kind ?: return emptyList()
		val rest = question.halfWish.ifEmpty { if (question.isMaybeName) question.where else "" }.lowercase()
		if (rest.isEmpty()) {
			return emptyList()
		}
		val near = if (NEAR_ME.startsWith(rest)) Question(question.name, kind, isNearMe = true, wishes = question.wishes) else null
		val isFood = FOOD.any(kind::mayBe)
		// "coffee o" is on its way to be open now, and nobody can tell more from one letter
		return listOfNotNull(near) + Wish.entries.filter { wish -> wish !in question.wishes && (isFood || !wish.isOfFood)
			&& (rest.length >= LEAST_WISH || wish == Wish.OPEN_NOW) && wish.after.any { it.joinToString(" ").startsWith(rest) } }
			.take(MOST_WISHES).map { Question(question.name, kind, isNearMe = question.isNearMe, wishes = question.wishes + it) }
	}

	/** The kind of places that the words are for, with what is said of them before it and behind it. */
	private fun asked(words: List<String>): Asked? {
		named(words)?.let { return Asked(it) }
		val from = words.indexOfFirst { it.lowercase() !in PRAISE }
		if (from > 0) {
			// "the best dog friendly pubs"
			return asked(words.drop(from))
		}
		for (wish in Wish.entries) {
			val rest = when {
				beginning(words, wish.before) > 0 -> words.drop(beginning(words, wish.before))
				ending(words, wish.after) > 0 -> words.dropLast(ending(words, wish.after))
				else -> continue
			}
			asked(rest)?.let { return Asked(it.kind, it.wishes + wish) }
		}
		return null
	}

	/** "the best coffee" is coffee. */
	private fun named(words: List<String>): PlaceKind? {
		val from = words.indexOfFirst { it.lowercase() !in PRAISE }
		return if (from < 0) null else kinds.named(words.joinToString(" "))
			?: if (from > 0) kinds.named(words.drop(from).joinToString(" ")) else null
	}

	/** How many of the last words are one of the phrases. Not all of them: "open" alone is a name. */
	private fun ending(words: List<String>, phrases: List<List<String>>): Int =
		phrases.firstOrNull { it.size < words.size && isAt(words, words.size - it.size, it) }?.size ?: 0

	private fun beginning(words: List<String>, phrases: List<List<String>>): Int =
		phrases.firstOrNull { it.size < words.size && isAt(words, 0, it) }?.size ?: 0

	private fun isAt(words: List<String>, at: Int, phrase: List<String>): Boolean =
		phrase.indices.all { words[at + it].replace("'", "").replace("’", "").equals(phrase[it], ignoreCase = true) }

	private companion object {
		fun phrases(vararg all: String): List<List<String>> = all.map { it.split(' ') }.sortedByDescending { it.size }

		val NEAR_ENDS = phrases(NEAR_ME, "nearby", "near by", "near here", "near to me", "nearest to me", "closest to me",
			"close to me", "close by", "around me", "around here", "in my area", "in the area", "near my location")
		val LEADS = phrases("find", "find me", "show me", "search for", "look for", "looking for", "where is", "wheres",
			"where are", "where can i", "where can i find", "where can i get", "where can i buy", "where to", "i need", "i want")
		val ROUTE_LEADS = phrases("directions to", "direction to", "navigate to", "navigation to", "take me to", "take me",
			"how do i get to", "how to get to", "way to", "route to", "go to", "drive to", "walk to", "cycle to")
		val NEAR_LEADS = phrases("nearest", "closest", "the nearest", "the closest")
		const val IN = "in"
		const val OPEN = "open"
		const val LEAST_WISH = 4
		const val MOST_WISHES = 3
		val FOOD = listOf("cafe", "restaurant", "pub", "bar", "fast_food")
		const val NEAR_ME = "near me"
		val POSTCODE = Regex("\\b[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2}\\b", RegexOption.IGNORE_CASE)
		val POSTCODE_BEGINNING = Regex("[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{0,2}", RegexOption.IGNORE_CASE)
		val FLAT = Regex("(flat|apartment|apt\\.?|unit|suite|studio|room|floor) \\w+|\\w+ floor", RegexOption.IGNORE_CASE)
		val HOME_COUNTRIES = setOf("uk", "united kingdom", "great britain", "gb", "england", "scotland", "wales")
		/** What follows a kind of places in a name, and does not say where it is: "bank of", "hotel de", "bar and". */
		val IN_NAMES = setOf("of", "de", "du", "des", "del", "della", "di", "da", "do", "dos", "la", "le", "les", "el", "al", "il", "lo", "los",
			"las", "der", "die", "das", "zum", "zur", "am", "van", "and", "&")
		val WITH = setOf("with", "without", "for", "that", "which", "serving")
		val PRAISE = setOf("a", "an", "any", "best", "cheap", "good", "great", "local", "nice", "some", "the", "top")

		/** What stands between a kind and where it is to be, and whether that is found in names as well. */
		val JOINTS = phrases("close to", "next to").map { it to false } + phrases(IN, "near", "around", "nearby").map { it to false } +
			phrases("at", "by", "on").map { it to true }
	}
}
