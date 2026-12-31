package net.osmand.plus.mine.search

/** What somebody asks for in plain words: "nearest petrol station", "pubs near King's Cross", "Tesco in Camden", "coffee open now". */
data class Question(
	/** What is left of the text without the words around it: "where is the British Museum" is "the British Museum". */
	val name: String,
	/** The kind of places that is meant, if the words are for one. */
	val kind: PlaceKind? = null,
	/** Where the places of that kind, or of the name [what], are to be, if that is said: "King's Cross". */
	val where: String = "",
	/** They are to be in there: "in Soho". */
	val isInside: Boolean = false,
	/** Or not in there, but next to it: "near Soho". With "Soho restaurants" nobody says which. */
	val isBeside: Boolean = false,
	/** The text may be a name all the same: "Pub on the Park", "cheese bar". */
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
	 * called "Leicester Square", and the maps have only that for its name. "Bank station" begins with one as well. Half of the kind is
	 * enough: "Soho resta".
	 */
	val called: String = "",
	val calledKind: PlaceKind? = null,
	/** That is only half of the word for the kind, or most of it, and so no plural: with "dishoom kings cross" nobody asks for crossrail. */
	val isHalfKind: Boolean = false,
	/** The same before half of the kind is there: "Soho r" may be on its way to the restaurants there. Good for a row, and for nothing else. */
	val begun: String = "",
	val begunKind: PlaceKind? = null,
	/** The kind stands behind where it is to be: "Soho restaurants". See [asKindAt]. */
	val isKindLast: Boolean = false,
	/** What follows the kind, if that is on its way to say what the places are to have: "with a gar". */
	val halfWish: String = "",
	/**
	 * Where the way begins and ends, if the text has both: "King's Cross to Heathrow", "directions to Heathrow from Camden". If it
	 * [isRoute], a way is surely meant, and the question is that for its end. Else all of it may be a name: "Farm to Fork". Of
	 * "Camden to" there is no end yet, and it may become Camden Town.
	 */
	val from: String = "",
	val to: String = "",
	val travel: Travel? = null,
	/** Nothing goes by the text, and this is what may be meant by it: see [Questions.guess]. */
	val isGuess: Boolean = false,
	/** But before that is taken for granted, somebody online is to be asked for the name: "Katz's Delicatessen" is not any deli. */
	val isNameFirst: Boolean = false,
	/** The same where only the word for the kind tells it, and the rest of the text says nothing: "hotel miramonti corvara". */
	val isUnsure: Boolean = false,
	/**
	 * As it was typed, if the [name] has more to it: "nero vaniglia roma" is no Caffè Nero. Empty where that is the same, or where nothing goes by what was typed: nobody but
	 * those who say it knows a "maccies".
	 */
	val typed: String = ""
) {
	/**
	 * What the phone is to be asked for. Its maps have "Bank" and that this is a station, and nobody there calls it a tube station:
	 * what they found for "bank tube station" was a bank by another one.
	 */
	val asked: String get() = if (calledKind == null) name else name.replace(RAIL_STATION, " station")

	/** Many of a kind are asked for: "Covent Garden hotels" are not the Covent Garden Hotel. */
	val isMany: Boolean get() = (calledKind ?: kind) != null && !isHalfKind && name.endsWith('s', ignoreCase = true)

	/** The same with the place behind the kind: "pubs Victoria Park". */
	val isManyFirst: Boolean get() = kind != null && name.removeSuffix(where).trimEnd().endsWith('s', ignoreCase = true)

	/** But who says "Camden markets" may well mean Camden Market. */
	val isManyAsOne: Boolean get() = (calledKind ?: kind)?.let { kind -> AS_ONE.any(kind::mayBe) } == true

	/** There are many of the kind in each town: a "Paris hotel" is any one there, where the "University of Paris" is that one. */
	val isAnyOfMany: Boolean get() = (calledKind ?: kind)?.let { it.isSold || it.mayBe(HOTEL) } == true

	/** What stands before the kind, without what only praises it: "Soho" of "best Soho restaurants". */
	val calledPlainly: String get() = praiseOf(name.split(' ')).let { if (it < 0) "" else called.split(' ').drop(it).joinToString(" ") }

	/** The same text once it turned out that what stands before the kind is a [place]: "Soho restaurants" are the restaurants in Soho. */
	fun asKindAt(place: String): Question =
		copy(kind = calledKind, where = place, isMaybeName = true, isKindLast = true, called = "", calledKind = null, halfWish = "")

	/**
	 * The same text once it turned out to be no name, and its words from there on to say where: "Tesco Camden" is the Tesco in
	 * Camden. Null if there is nothing left for that: a "store" is no place.
	 */
	fun split(at: Int): Question? {
		val words = name.split(' ')
		return if (at !in 1 until words.size || calledKind != null && at == called.split(' ').size) null else Question(name, where = words.drop(at).joinToString(" "), isInside = true,
			isMaybeName = true, isNearMe = isNearMe, wishes = wishes, isRoute = isRoute, what = words.take(at).joinToString(" "),
			from = from, to = to, travel = travel, typed = typed)
	}

	private companion object {
		val RAIL_STATION = Regex(" (tube|underground|train|railway|rail|metro|subway|overground|dlr) station$", RegexOption.IGNORE_CASE)
		const val HOTEL = "hotel"
		/** Who puts an "s" to one of these means it all the same. */
		val AS_ONE = setOf("marketplace", "park", "garden")
	}
}

/** Says nothing on what is looked for: "the best coffee" is coffee. */
internal fun isPraise(word: String): Boolean = word.lowercase() in PRAISE

private val PRAISE = setOf("a", "an", "any", "best", "cheap", "good", "great", "local", "nice", "some", "the", "top")

/** How many words of that the text begins with, -1 if it has nothing else. But the "nice" of "nice airport" is the town: nobody calls an airport nice. */
internal fun praiseOf(words: List<String>): Int = words.indices.indexOfFirst { i ->
	!isPraise(words[i]) || words[i].equals(NICE, ignoreCase = true) && words.getOrNull(i + 1)?.lowercase() in ONCE_IN_TOWN }

private const val NICE = "nice"
private val ONCE_IN_TOWN = setOf("airport", "station", "train", "railway", "port", "university", "stadium", "tram", "trams", "cathedral", "opera", "ville", "france")

/** Takes a typed text apart as somebody would who listens: what is asked for, where, and which words are only said along. */
class Questions(private val kinds: PlaceKinds) {

	/** A kind of places, and what these are to have: "dog friendly pubs with a garden". [isMaybeName]: the words may be a name all the same. */
	private class Asked(val kind: PlaceKind, val wishes: Set<Wish> = emptySet(), val isMaybeName: Boolean = false)

	/** A kind of places, and behind it what says where they are to be. [isInNames]: that is found in names as well. */
	private class Placed(val asked: Asked, val where: List<String>, val isInside: Boolean, val isInNames: Boolean)

	/** Words that ask for the way, before a place or behind it. */
	private class WayWords(val words: List<String>, val travel: Travel?)

	/** More than OsmAnd's search can take at once: only a part of it is looked for. */
	fun isLetter(text: String): Boolean = text.length > MOST_LETTERS || lengthOf(text) > MOST_WORDS

	fun read(text: String): Question {
		if ("://" in text && lengthOf(text) <= MOST_WORDS) {
			// A link has commas and numbers in it, and none of them says where
			return Question(text.trim())
		}
		if (isLetter(text)) {
			return readLetter(text.trim())
		}
		var words = text.trim().split(' ').filter { it.isNotEmpty() }
		val all = words.size
		// "go home" is the way there
		if (words.size > 1 && words.last().lowercase() in OWN
			&& (words.dropLast(1) + TO).let { asked -> WAY_LEADS.any { it.words.size == asked.size && isAt(asked, 0, it.words) } }) {
			words = words.dropLast(1) + TO + words.last()
		}
		var isNearMe = false
		var wishes = emptySet<Wish>()
		var isRoute = false
		var travel: Travel? = null
		var isStripped: Boolean
		do {
			isStripped = true
			val near = ending(words, NEAR_ENDS)
			val wish = Wish.entries.firstOrNull { ending(words, it.afterAll) > 0 }
			val lead = WAY_LEADS.firstOrNull { it.words.size < words.size && isAt(words, 0, it.words) }
			val sold = afterLead(words)
			when {
				near > 0 -> {
					isNearMe = true
					words = words.dropLast(near)
				}
				wish != null -> {
					wishes = wishes + wish
					words = words.dropLast(ending(words, wish.afterAll))
				}
				lead != null -> {
					isRoute = true
					travel = travel ?: lead.travel
					// The "from" of "directions from" is still to be read
					words = words.drop(lead.words.size - if (lead.words.last() == FROM) 1 else 0)
				}
				beginning(words, LEADS) > 0 -> {
					val lead = beginning(words, LEADS)
					// Who asks where to park looks for no green one
					words = if (words.size == lead + 1 && isWord(words[lead], PARK) && words[lead - 1].lowercase() in DOERS) listOf(PARKING) else words.drop(lead)
				}
				sold != null -> words = sold
				beginning(words, NEAR_LEADS) > 0 -> {
					words = words.drop(beginning(words, NEAR_LEADS))
					// "nearest tube to Buckingham Palace" is one near there
					val to = words.indexOfFirst { it.equals(TO, ignoreCase = true) }
					if (to > 0 && to < words.lastIndex && asked(words.take(to)) != null) {
						words = words.take(to) + NEAR + words.drop(to + 1)
					} else {
						isNearMe = true
					}
				}
				// "open pharmacies", but not "open air theatre"
				words.size > 1 && words[0].equals(OPEN, ignoreCase = true) && named(words.drop(1), kinds::named) != null -> {
					wishes = wishes + Wish.OPEN_NOW
					words = words.drop(1)
				}
				else -> isStripped = false
			}
		} while (isStripped)
		val end = WAY_ENDS.firstOrNull { it.words.size < words.size && isAt(words, words.size - it.words.size, it.words) }
		if (end != null) {
			val rest = words.dropLast(end.words.size)
			// There is a shop called "Bespoke Cycling"
			if (end.words.size > 1 || isRoute || wayIn(rest, false) != null) {
				isRoute = true
				travel = end.travel
				words = rest
			}
		}
		val way = wayIn(words, isRoute)
		if (way != null) {
			val from = way.first.joinToString(" ")
			val asked = Question("", isNearMe = isNearMe, wishes = wishes, from = if (from.lowercase() in HERE) "" else from,
				to = way.second.joinToString(" "), travel = travel)
			if (isRoute || asked.from.isEmpty() || isWord(words[0], FROM)) {
				return endOf(asked)
			}
			val whole = read(words, isNearMe, wishes)
			// "places to eat" are called so, and "coffee to go" leads nowhere
			val isNone = whole.kind != null && (whole.where.split(' ').none { isWord(it, TO) }
				|| way.second.singleOrNull()?.lowercase() in NOWHERE && asked(way.first) != null)
			return if (isNone) whole else whole.copy(from = asked.from, to = asked.to, travel = travel)
		}
		// On its way to be one: "from King's Cross" and "from King's Cross to" are King's Cross still
		val isAsked = isRoute || isWord(words.firstOrNull().orEmpty(), FROM)
		if (words.size > 1 && isWord(words[0], FROM)) {
			isRoute = false
			words = words.drop(1)
		}
		var from = ""
		if (words.size > 1 && (isWord(words.last(), TO) && words[words.size - 2].lowercase() !in BEFORE_TO || isRoute && isWord(words.last(), FROM))) {
			val start = words.dropLast(1)
			if (isAsked || asked(start) != null) words = start else from = start.joinToString(" ")
		}
		return read(words, isNearMe, wishes, isAll = words.size == all).copy(isRoute = isRoute, travel = travel, from = from)
	}

	/** What is asked for at the end of a way: "nearest Tesco" of "King's Cross to the nearest Tesco". */
	fun endOf(way: Question): Question = read(way.to).let { end ->
		end.copy(isNearMe = end.isNearMe || way.isNearMe, wishes = end.wishes + way.wishes, isRoute = true, from = way.from, to = way.to,
			travel = way.travel ?: end.travel)
	}

	/** Where a way begins and where it ends: "Camden to Soho", "from Camden to Soho", and "Soho from Camden" if one [isAsked] for. */
	private fun wayIn(words: List<String>, isAsked: Boolean): Pair<List<String>, List<String>>? {
		val isFromFirst = words.isNotEmpty() && isWord(words[0], FROM)
		val all = if (isFromFirst) words.drop(1) else words
		val to = (1 until all.lastIndex).firstOrNull { isWord(all[it], TO) && all[it - 1].lowercase() !in BEFORE_TO }
		val from = if (isAsked && !isFromFirst) (1 until all.lastIndex).firstOrNull { isWord(all[it], FROM) } else null
		return when {
			to != null -> all.take(to) to all.drop(to + 1)
			from != null -> all.drop(from + 1) to all.take(from)
			else -> null
		}?.takeIf { (start, end) -> start.sumOf { it.count(Char::isLetterOrDigit) } >= LEAST_START && end.any { it.any(Char::isLetterOrDigit) } }
	}

	private fun isWord(word: String, wanted: String): Boolean = word.equals(wanted, ignoreCase = true)

	/** The question without the words around it. [isAll]: there were none. */
	private fun read(asked: List<String>, isNearMe: Boolean, wishes: Set<Wish>, isAll: Boolean = false): Question {
		val written = asWritten(asked)
		return readWritten(written, isNearMe, wishes, isAll).let { if (isPartOf(asked, written)) it.copy(typed = asked.joinToString(" ")) else it }
	}

	/** The words that gave way to the name of a brand are in that name as well, and there are more behind them. */
	private fun isPartOf(asked: List<String>, written: List<String>): Boolean {
		val same = asked.asReversed().zip(written.asReversed()).takeWhile { (typed, name) -> typed == name }.size
		val said = wordsOf(asked.dropLast(same).joinToString(" "))
		return same > 0 && said.isNotEmpty() && wordsOf(written.dropLast(same).joinToString(" ")).containsAll(said)
	}

	private fun readWritten(asked: List<String>, isNearMe: Boolean, wishes: Set<Wish>, isAll: Boolean): Question {
		var words = withNumberFirst(asked)
		val typed = words.joinToString(" ")
		address(typed)?.let { return it }
		val lines = lines(typed)
		// "London, UK" is London
		val name = if (lines.size == 1) lines[0] else typed
		words = name.split(' ')
		val whole = if (isAll && kinds.isShort(name)) null else asked(words)
		if (whole != null && !whole.isMaybeName) {
			return Question(name, whole.kind, isNearMe = isNearMe, wishes = wishes + whole.wishes)
		}
		placed(words)?.let { return Question(name, it.asked.kind, it.where.joinToString(" "), it.isInside, !it.isInside && !it.isInNames, it.isInNames,
			isNearMe, wishes + it.asked.wishes) }
		// As many of the last words as are a kind: "tube station" rather than "station", "hat shop" rather than "shop". But there is a "Cheese Bar"
		val end = kindAtEnd(words) { named(it, kinds::sold) ?: if (praiseOf(words) !in 0 until words.size - it.size) null else both(it)?.kind }
		val halfEnd = if (end == null) halfKindAtEnd(words) else null
		val isHalfKind = halfEnd != null
		val (at, calledKind) = end ?: halfEnd ?: (words.size to null)
		val called = if (calledKind != null) words.take(at).joinToString(" ") else ""
		if (whole != null) {
			return Question(name, whole.kind, isMaybeName = true, isNearMe = isNearMe, wishes = wishes + whole.wishes, called = called, calledKind = calledKind, isHalfKind = isHalfKind)
		}
		// "pizza soho": as many of the first words as are a kind, and the rest is where, if the whole is no name
		for (i in words.size - 1 downTo 1) {
			if (words[i - 1].lowercase() in AND) {
				// "bacon and" of "bacon and eggs"
				continue
			}
			val asked = asked(words.take(i), kinds::sold) ?: continue
			if (i < words.lastIndex && words[i].lowercase() in IN_NAMES) {
				// "Museum of London", "Café de Flore". But "pizza la" may be on its way to Lambeth
				break
			}
			if (words[i].lowercase() in WITH) {
				// "pubs with a view" are pubs
				return Question(name, asked.kind, isNearMe = isNearMe, wishes = wishes + asked.wishes, halfWish = words.drop(i).joinToString(" "))
			}
			if (i == words.lastIndex && isStore(words[i])) {
				if (!asked.kind.isSold) break
				return Question(name, asked.kind, isNearMe = isNearMe, wishes = wishes + asked.wishes)
			}
			return Question(name, asked.kind, words.drop(i).joinToString(" "), isMaybeName = true, isNearMe = isNearMe,
				wishes = wishes + asked.wishes, called = called, calledKind = calledKind, isHalfKind = isHalfKind)
		}
		// The last of these words, as a name may have one as well
		for (i in words.size - 2 downTo 1) {
			val joint = JOINTS.firstOrNull { it.first.size + i < words.size && isAt(words, i, it.first) } ?: continue
			val isInside = isWord(words[i], IN)
			return Question(name, where = words.drop(i + joint.first.size).joinToString(" "), isInside = isInside,
				isBeside = !isInside && !joint.second, isMaybeName = true, isNearMe = isNearMe, wishes = wishes, what = words.take(i).joinToString(" "))
		}
		// "The Shard, 32 London Bridge Street, London", but not "51.5007, -0.1246"
		if (lines.size > 1 && lines[0].any { it.isLetter() }) {
			return Question(name, where = lines.last(), isInside = true, isMaybeName = true, isNearMe = isNearMe, wishes = wishes,
				what = lines[0], isByComma = true, lines = withNumbers(lines.dropLast(1)))
		}
		val (begunAt, begunKind) = (if (calledKind == null) begunKindAtEnd(words) else null) ?: (0 to null)
		return Question(name, isNearMe = isNearMe, wishes = wishes, called = called, calledKind = calledKind, isHalfKind = isHalfKind,
			begun = words.take(begunAt).joinToString(" "), begunKind = begunKind, isPostcode = POSTCODE_BEGINNING.matches(name))
	}

	/**
	 * What follows words that only lead to it, if that is a kind of places or what one gets in some, and maybe where: "carne a Milano" of "dove
	 * comprare la carne a Milano". Who wants to eat that looks for a table.
	 */
	private fun afterLead(words: List<String>): List<String>? {
		val from = beginning(words, KIND_LEADS)
		// A "book shop" is one itself
		if (from == 0 || (from + 1..words.size).any { named(words.take(it), kinds::named) != null }) {
			return null
		}
		val rest = words.drop(from)
		val told = listOf(rest, withoutArticle(rest)).firstOrNull { kindFirst(it) != null } ?: return null
		val atTable = listOf(TABLES, WITH_IT) + told
		return if (words[from - 1].lowercase() in EATING && kindFirst(told)?.soldAt?.isNotEmpty() == true && kindFirst(atTable) != null) atTable else told
	}

	/** The kind of places that the words begin with, if they say nothing more than where these are to be. */
	private fun kindFirst(words: List<String>): PlaceKind? = (asked(words) ?: placed(words)?.asked)?.kind

	/** "la carne", "du fromage", "l'olio". */
	private fun withoutArticle(words: List<String>): List<String> =
		words.dropWhile { it.lowercase() in ARTICLES }.mapIndexed { i, word -> if (i == 0) word.replace(ELIDED, "") else word }

	/** "Pubs near King's Cross", "park a car in Camden", "farmacia vicino a Bank". */
	private fun placed(words: List<String>): Placed? = placed(words, JOINTS) ?: placed(words, OTHER_JOINTS)

	private fun placed(words: List<String>, joints: List<Pair<List<String>, Boolean>>): Placed? = (1 until words.size).firstNotNullOfOrNull { i ->
		val (joint, isInNames) = joints.firstOrNull { it.first.size + i < words.size && isAt(words, i, it.first) } ?: return@firstNotNullOfOrNull null
		val where = words.drop(i + joint.size)
		val told = (if (joint == JOINT_A && isEnglish(where)) null else asked(words.take(i))) ?: return@firstNotNullOfOrNull null
		// There may be a restaurant called "Pie in the Sky"
		val isTitle = told.kind.soldAt.isNotEmpty() && !words[i - 1].endsWith('s') && where[0].lowercase() in THE
		Placed(told, where, joint[0] in INS, isInNames || isTitle)
	}

	/** What follows an "a" that is no Italian one: "a hotel in Camden" of "book a hotel in Camden". */
	private fun isEnglish(rest: List<String>): Boolean = kinds.named(rest.joinToString(" ")) != null
		|| rest.any { word -> JOINTS.any { it.first.singleOrNull() == word.lowercase() } }

	private fun kindAtEnd(words: List<String>, kindOf: (List<String>) -> PlaceKind?): Pair<Int, PlaceKind>? =
		(1 until words.size).firstNotNullOfOrNull { i -> if (words[i].lowercase() in AND) null else kindOf(words.drop(i))?.let { i to it } }

	/** "Soho resta" is on its way to be restaurants in Soho, but "42 Oxford Street" to no street food. */
	private fun halfKindAtEnd(words: List<String>): Pair<Int, PlaceKind>? =
		if (isInStreet(words)) null else kindAtEnd(words) { kinds.halfSaid(it.joinToString(" ")) }

	private fun begunKindAtEnd(words: List<String>): Pair<Int, PlaceKind>? =
		if (isInStreet(words)) null else kindAtEnd(words) { kinds.likely(it.joinToString(" ")) }

	private fun isInStreet(words: List<String>): Boolean = isRoad(words.last()) || words.any { word -> word.any(Char::isDigit) }

	/**
	 * A whole letter, as another app hands it over when somebody shares a message. OsmAnd's search tries all words with each other, and for fifty of them no phone has the memory. But an
	 * address may be in it: the number of a house, and what follows that up to the last postcode. Else it is its first words.
	 */
	private fun readLetter(text: String): Question {
		val code = POSTCODE.findAll(text).lastOrNull() ?: return Question(beginningOf(text))
		val words = text.substring(0, code.range.first).split(' ').filter { it.isNotEmpty() }.takeLast(LETTER_WORDS)
		// That of a house has its street behind it, unlike that of a floor or a flat: "22 Bishopsgate, Floor 14", "10 High Street, 2nd Floor"
		val number = words.dropLast(1).indices.lastOrNull { i -> words[i][0].isDigit() && !words[i].endsWith(',')
			&& !FLAT.matches("${words[i]} ${words[i + 1].trimEnd(',')}") && (i == 0 || !FLAT.matches("${words[i - 1]} ${words[i]}")) }
		val part = (words.drop(number ?: 0) + code.value).joinToString(" ")
		return address(part) ?: Question(part)
	}

	/** In words as OsmAnd's search takes them: a web address of one word for us has a dozen there. */
	private fun lengthOf(text: String): Int = WORD.findAll(text).count()

	private fun beginningOf(text: String): String =
		WORD.findAll(text).elementAtOrNull(LETTER_WORDS)?.let { text.substring(0, it.range.first).trim() } ?: text

	/** Null for a text without a postcode, or with nothing else. */
	private fun address(text: String): Question? {
		val code = POSTCODE.findAll(text).lastOrNull() ?: return null
		val lines = lines(text.removeRange(code.range))
		if (lines.isEmpty()) {
			return null
		}
		// The last of several is the town
		val asked = withNumbers(if (lines.size > 1) lines.dropLast(1) else lines)
		return Question(text, where = code.value, isMaybeName = true, what = asked[0], isAddress = true, lines = asked)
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

	/**
	 * What may be meant by a text that nothing goes by: what one gets in some kind of places, also if it is misspelt, in another language, or if
	 * where that is to be follows it: "cargo pants", "choclate", "scarpe da trekking", "benzinaio milano". Null if nobody can tell.
	 */
	fun guess(question: Question): Question? {
		val name = question.name
		val kind = question.kind
		val guess = question.copy(isGuess = true, isMaybeName = false, called = "", calledKind = null, isHalfKind = false, begun = "", begunKind = null, halfWish = "")
		if (kind != null) {
			if (question.where.isEmpty() || !question.isMaybeName && !question.isGuess) {
				return null
			}
			// Nobody knows where that would be: "meat feast", "restaurant viande". But who asks for restaurants in a town wants none around here
			val told = had(question.where.split(' '), kind)?.kind
			if (told == null && question.isManyFirst && kind.soldAt.isEmpty()) {
				return null
			}
			return guess.copy(kind = told ?: kind.calledSo(name), where = "", isInside = false, isBeside = false, isUnsure = told == null)
		}
		if (question.where.isNotEmpty()) {
			return if (question.isAddress || question.isByComma) null else kinds.about(question.what)?.let { guess.copy(kind = it, what = "", isUnsure = it.isByName) }
		}
		val words = name.split(' ')
		for (i in words.size - 1 downTo 1) {
			if (words.drop(i).joinToString(" ").length >= LEAST_WHERE && words[i].lowercase() !in IN_NAMES) {
				val there = kinds.inOtherWords(words.take(i).joinToString(" ")) ?: continue
				return guess.copy(kind = there, where = words.drop(i).joinToString(" "))
			}
		}
		// "Pizzeria da michele napoli" may be the name of one, more than "scarpe da trekking" is that of a shoe shop. And so may "osteria francescana", but not "farmacia notturna"
		val others = words.drop(1).filter { it.lowercase() !in IN_NAMES }
		val isMaybeCalled = kinds.inOtherWords(words[0])?.let { others.size > 1 || it.soldAt.isEmpty() && others.any { word -> word.lowercase() !in SAID_OF_PLACES } } == true
		return kinds.about(name)?.let { guess.copy(kind = it, isUnsure = isMaybeCalled) }
			?: kindAtEnd(words) { named(it, kinds::named) ?: both(it)?.kind }?.second?.takeIf { it.isSold }?.let { guess.copy(kind = it.calledSo(name), isNameFirst = true, isUnsure = true) }
	}

	/** The kind of places that the words are for, by what [kindOf] makes of them, with what is said of it before it and behind it. */
	private fun asked(words: List<String>, kindOf: (String) -> PlaceKind? = kinds::wanted): Asked? {
		named(words, kindOf)?.let { return Asked(it) }
		val from = praiseOf(words)
		if (from > 0) {
			// "the best dog friendly pubs"
			return asked(words.drop(from), kindOf)
		}
		for (wish in Wish.entries) {
			val before = beginning(words, wish.before)
			val after = if (before > 0) 0 else ending(words, wish.after)
			val other = if (before + after > 0) 0 else ending(words, wish.other)
			if (before + after + other > 0) {
				// "farmacia aperta". But there may be a "Bar Aperto"
				asked(words.drop(before).dropLast(after + other), kindOf)?.let { return Asked(it.kind, it.wishes + wish, it.isMaybeName || other > 0) }
			}
		}
		return both(words)
	}

	/** A kind of places for what one gets there, if the words have both: "restaurants with meat", "pubs that do pies", "steak restaurant". */
	private fun both(words: List<String>): Asked? {
		for (i in 1 until words.size) {
			val with = beginning(words.drop(i), HAVING)
			if (with > 0) {
				// There may be a "Bar di Vino"
				return named(words.take(i), ::placesNamed)?.let { had(words.drop(i + with), it, words[i].lowercase() in OF) }
			}
		}
		for (i in words.size - 1 downTo 1) {
			if (words[i].lowercase() in AND || words[i - 1].lowercase() in AND) {
				// "bars and restaurants" are no restaurants with bars
				continue
			}
			val thing = named(words.take(i), kinds::sold)?.takeIf { it.isSold } ?: continue
			if (i == words.lastIndex && isStore(words[i])) {
				// A "meat shop" is no restaurant
				return Asked(thing.inShops(saidFor(thing, words.take(i).dropWhile(::isPraise))))
			}
			val kind = placesNamed(words.drop(i).joinToString(" ")) ?: continue
			// A "fish bar" is no bar. And there is a restaurant called "The Cheese Bar"
			return (thing.among(kind, saidFor(thing, words.take(i).dropWhile(::isPraise))) ?: thing.takeIf { it.isServed && kind.isWide })
				?.let { Asked(it, isMaybeName = true) }
		}
		// "ristorante carne": where the places come first, but for "pubs Sandwich"
		return (1 until words.size).firstNotNullOfOrNull { i ->
			val places = words.take(i).joinToString(" ")
			if (kinds.named(places) != null) null else placesNamed(places)?.let { had(words.drop(i), it, isMaybeName = true) } } ?: pair(words)
	}

	/**
	 * "steak and chips": where one gets the first, there is the second as well. Of two kinds of places both are meant: "bars and restaurants". All of it
	 * may be a name: there is a pub called "Bread & Roses".
	 */
	private fun pair(words: List<String>): Asked? {
		val at = words.indexOfFirst { it.lowercase() in AND }
		if (at !in 1 until words.lastIndex) {
			return null
		}
		val first = named(words.take(at), kinds::sold)?.takeIf { it.isSold } ?: return null
		val second = named(words.drop(at + 1), kinds::sold)?.takeIf { it.isSold } ?: return null
		val text = words.joinToString(" ")
		return Asked(if (first.soldAt.isEmpty() && second.soldAt.isEmpty()) first.or(second, text) else first.calledSo(text), isMaybeName = true)
	}

	/** Those of the [kind] that have what the [words] are for. "restaurants for dinner" are restaurants, and of "steak and chips" steak is enough. */
	private fun had(words: List<String>, kind: PlaceKind, isMaybeName: Boolean = false): Asked? {
		val said = words.dropWhile(::isPraise)
		if (kind.isAnyShop) {
			// "shops selling food" are the food shops
			kinds.named((said + "shop").joinToString(" "))?.let { return Asked(it, isMaybeName = isMaybeName) }
		}
		return listOf(said, withoutArticle(said), said.takeWhile { it.lowercase() !in AND }).firstNotNullOfOrNull { all ->
			named(all, kinds::wanted)?.takeIf { it != kind }?.let { it.among(kind, saidFor(it, all)) } }?.let { Asked(it, isMaybeName = isMaybeName) }
	}

	/** A kind of places by its name in any language, "ristoranti" as well, and nothing that one gets there. */
	private fun placesNamed(text: String): PlaceKind? = kinds.named(text) ?: kinds.inOtherWords(text)?.takeIf { it.soldAt.isEmpty() }

	/** The [words] for a kind of places that has another title: who asks for restaurants with "steak" means no "Steakhouses". */
	private fun saidFor(kind: PlaceKind, words: List<String>): String? = words.joinToString(" ").lowercase()
		.takeIf { kinds.named(it) == kind && stemOf(it) != stemOf(kind.title) }

	/** "the best coffee" is coffee. */
	private fun named(words: List<String>, kindOf: (String) -> PlaceKind?): PlaceKind? {
		val from = praiseOf(words)
		return if (from < 0) null else kindOf(words.joinToString(" "))
			?: if (from > 0) kindOf(words.drop(from).joinToString(" ")) else null
	}

	/** How many of the last words are one of the phrases. Not all of them: "open" alone is a name. */
	private fun ending(words: List<String>, phrases: List<List<String>>): Int =
		phrases.firstOrNull { it.size < words.size && isAt(words, words.size - it.size, it) }?.size ?: 0

	private fun beginning(words: List<String>, phrases: List<List<String>>): Int =
		phrases.firstOrNull { it.size < words.size && isAt(words, 0, it) }?.size ?: 0

	private fun isAt(words: List<String>, at: Int, phrase: List<String>): Boolean =
		phrase.indices.all { words[at + it].replace("'", "").replace("’", "").equals(phrase[it], ignoreCase = true) }

	private companion object {
		/** More than that is no question any more. */
		const val MOST_LETTERS = 300
		const val MOST_WORDS = 24
		const val LETTER_WORDS = 12
		val WORD = Regex("[\\p{L}\\p{N}'.]+")

		fun phrases(vararg all: String): List<List<String>> = all.map { it.split(' ') }.sortedByDescending { it.size }

		val NEAR_ENDS = phrases(NEAR_ME, "nearby", "near by", "near here", "near to me", "nearest to me", "closest to me",
			"close to me", "close by", "around me", "around here", "in my area", "in the area", "near my location",
			"vicino a me", "qui vicino", "vicino", "nelle vicinanze", "nei dintorni", "in zona", "cerca de mi", "cerca de mí", "cerca de aqui",
			"cerca de aquí", "cerca", "pres de moi", "près de moi", "pres dici", "près dici", "a proximite", "à proximité", "autour de moi",
			"in der nahe", "in der nähe", "in meiner nahe", "in meiner nähe", "perto de mim", "aqui perto", "perto")
		val LEADS = phrases("find", "find me", "show me", "search for", "look for", "looking for", "where is", "wheres",
			"where are", "where can i", "where can i find", "where can i get", "where can i buy", "where to", "where to find", "where to get",
			"where to buy", "where can we", "i need", "i want", "what is", "whats", "what are")

		/** Before a kind of places alone: "Places for People" builds houses. */
		val KIND_LEADS = phrases("somewhere for", "somewhere to get", "somewhere to buy", "place for", "a place for", "place to get", "place to buy",
			"places for", "places to get", "places to buy", "where do i get", "where do i find", "where do they sell", "im looking for", "i am looking for",
			"can you find", "find a", "is there a", "are there any", "buy", "to buy", "to eat", "to get", "eat", "want to buy", "want to eat",
			"where to eat", "where can i eat", "where can we eat", "who sells", "who has", "who does", "places that sell", "places that serve", "places that have",
			"places that do", "places selling", "places serving", "places with", "place that sells", "place that serves", "place that does",
			"somewhere that sells", "somewhere that serves", "somewhere that does", "somewhere with", "anywhere that sells", "book", "dove comprare",
			"dove posso comprare", "dove si compra", "dove trovare", "dove trovo", "dove mangiare", "dove si mangia", "mangiare", "comprare", "cerco",
			"donde comprar", "dónde comprar", "donde puedo comprar", "dónde puedo comprar", "donde comer", "dónde comer", "comprar", "busco",
			"ou acheter", "où acheter", "ou trouver", "où trouver", "ou manger", "où manger", "acheter", "wo gibt es", "wo bekomme ich", "wo kann ich",
			"onde comprar", "onde comer")

		/** The last word of those of them that are about food. */
		val EATING = setOf("eat", "mangiare", "mangia", "comer", "manger")
		const val TABLES = "restaurants"
		const val WITH_IT = "with"

		/** Before what is wanted, in the languages of those. */
		val ARTICLES = setOf("il", "lo", "la", "i", "gli", "le", "un", "uno", "una", "del", "dello", "della", "dei", "degli", "delle", "di", "el", "los", "las",
			"unos", "unas", "de", "du", "des", "les", "une", "der", "die", "das", "den", "ein", "eine", "einen", "o", "os", "as", "um", "uma")
		val ELIDED = Regex("^(l|d|un|dell)['’](?=\\p{L})", RegexOption.IGNORE_CASE)

		/** Between a kind of places and what one gets there. */
		val HAVING = phrases("with", "for", "that have", "that has", "that sell", "that sells", "that serve", "that serves", "that do", "that does",
			"which have", "which has", "which sell", "which sells", "which serve", "which serves", "which do", "which does", "selling", "serving", "doing", "having",
			"con", "di", "che vende", "che vendono", "che fa", "che fanno", "che ha", "che hanno", "de", "que vende", "que venden", "que tiene", "que tienen",
			"avec", "qui vend", "qui vendent", "mit", "com")
		val OF = setOf("di", "de")
		val AND = setOf("and", "&")
		val THE = setOf("the", "a", "an")
		val DOERS = setOf("i", "we", "to")
		const val PARK = "park"
		const val PARKING = "parking"

		const val FROM = "from"
		const val TO = "to"
		val OWN = setOf("home", "work")

		/** "directions to", and "directions from" where they begin. */
		private fun ways(travel: Travel?, vararg stems: String): List<WayWords> =
			stems.flatMap { stem -> listOf(TO, FROM).map { WayWords("$stem $it".split(' '), travel) } }

		/** Longest first. */
		private val WAY_LEADS = (ways(null, "directions", "direction", "get directions", "give me directions", "navigate", "navigate me",
			"navigation", "start navigation", "the way", "way", "the best way", "best way", "the quickest way", "quickest way", "the fastest way",
			"fastest way", "the best route", "best route", "the fastest route", "fastest route", "quickest route", "shortest route", "route", "go",
			"to go", "lets go", "get", "to get", "take me", "get me", "how do i get", "how do you get", "how to get", "how can i get",
			"the best way to get", "best way to get", "quickest way to get", "fastest way to get", "distance", "the distance", "how far", "how far is it",
			"how long", "how long is it", "how long to get", "how long does it take", "how long does it take to get", "travel", "travel time") +
			ways(Travel.WALK, "walk", "walking", "walking directions", "walking distance", "walking route", "how long to walk", "how long does it take to walk") +
			ways(Travel.CYCLE, "cycle", "cycling", "bike", "ride", "cycling directions", "cycle route", "cycling route", "how long to cycle",
				"how long does it take to cycle") +
			ways(Travel.DRIVE, "drive", "driving", "driving directions", "how long to drive", "how long does it take to drive") +
			ways(Travel.TRANSIT, "bus", "buses", "which bus", "next bus", "train", "trains", "next train", "tube", "which tube", "public transport", "transit") +
			listOf("how far is", "how far away is").map { WayWords(it.split(' '), null) }).sortedByDescending { it.words.size }
		private val WAY_ENDS = mapOf(Travel.WALK to listOf("on foot", "by foot", "walking"), Travel.CYCLE to listOf("by bike", "by bicycle", "cycling"),
			Travel.DRIVE to listOf("by car", "driving"), Travel.TRANSIT to listOf("by public transport", "by train", "by bus", "by tube", "by underground",
				"by transit", "by rail")).flatMap { (travel, ends) -> ends.map { WayWords(it.split(' '), travel) } }.sortedByDescending { it.words.size }

		/** "pubs close to Bank" are no pubs on the way there. */
		val BEFORE_TO = setOf("close", "next", "near", "nearest", "closest", "opposite", "adjacent", "how", "where", "go", "get", "way")

		/** What people do with the places of a kind: "coffee to go". */
		val NOWHERE = setOf("go", "eat", "drink", "do", "see", "visit", "rent", "let", "buy", "stay", "hire", "sit", "swim", "sleep")
		val HERE = setOf("here", "me", "my location", "my current location", "current location", "your location", "where i am")
		const val LEAST_START = 2
		val NEAR_LEADS = phrases("nearest", "closest", "the nearest", "the closest")
		const val IN = "in"
		const val NEAR = "near"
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

		/** What people say of a place and nobody calls one: "farmacia notturna", "ristorante economico". */
		val SAID_OF_PLACES = setOf("notturna", "notturno", "turno", "economico", "economica", "economici", "economiche", "romantico", "romantica", "tipico", "tipica", "tipici",
			"centrale", "comunale", "pubblico", "pubblica", "coperto", "coperta", "gratuito", "gratuita", "gratuiti", "aperto", "aperta", "aperti", "aperte", "buono", "buona",
			"migliore", "migliori", "italiano", "italiana", "cinese", "giapponese", "indiano", "indiana", "messicano", "greco", "turco", "francese", "spagnolo", "tailandese",
			"barato", "barata", "baratos", "abierto", "abierta", "abiertos", "abiertas", "gratuitos", "romántico", "típico", "típica", "chino", "japonés", "japones", "mexicano",
			"público", "publico", "municipal", "gratuit", "gratuite", "ouvert", "ouverte", "nuit", "garde", "guardia", "chinois", "japonais", "italien", "italienne", "indien",
			"français", "francais", "romantique", "offen", "geöffnet", "günstig", "guenstig", "kostenlos", "öffentlich", "notdienst", "italienisch", "chinesisch", "griechisch",
			"noche", "notte", "oggi", "hoy", "heute", "ora", "ahora", "maintenant", "jetzt")
		/** What stands between a kind and where it is to be, and whether that is found in names as well. */
		val JOINTS = phrases("close to", "next to", "near to", "nearest to", "closest to").map { it to false } +
			phrases(IN, NEAR, "around", "nearby", "opposite").map { it to false } +
			phrases("at", "by", "on").map { it to true }

		/** The same in other languages, and behind the word for a kind alone: "farmacia vicino a". */
		val OTHER_JOINTS = phrases("vicino a", "vicino al", "vicino alla", "vicino ai", "cerca de", "cerca del", "cerca de la", "pres de", "près de",
			"pres du", "près du", "pres de la", "près de la", "perto de", "perto do", "perto da", "nahe").map { it to false } + phrases("a", "à", "en").map { it to true }
		val JOINT_A = listOf("a")
		val INS = setOf(IN, "a", "à", "en")
		const val LEAST_WHERE = 3
	}
}
