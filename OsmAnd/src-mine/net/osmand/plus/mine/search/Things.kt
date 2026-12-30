package net.osmand.plus.mine.search

import java.io.InputStream

/**
 * What people want to eat, to buy or to have done, and which places have that, from a list of our own (res/raw/mine_things.txt). Each
 * of them is a kind of places: "Meat" is all butchers and steakhouses, then the burger bars, then the supermarkets. The list also has what
 * the kinds of mine_kinds.txt are called in other languages. [open] opens it, [kindOf] gives such a kind by its title, and [kindWith] the
 * one that has a type of OsmAnd's.
 */
internal class Things(private val open: () -> InputStream, private val kindOf: (String) -> PlaceKind?, private val kindWith: (String) -> PlaceKind?) {

	/** What stands in the list, by its title. The kind is made once it is asked for: most never are. */
	private class Entry(title: String, val isOften: Boolean, make: () -> PlaceKind) {
		val words = wordsAnew(title)
		val phrase = words.joinToString(" ")
		val kind: PlaceKind by lazy(make)
	}

	private class Lists(
		val entries: List<Entry>,
		/** By their titles, each word as if there were one of it. */
		val byTitle: Map<String, Entry>,
		/** By what they are called in other languages, to the letter: "chinos" are no "chino". */
		val byOther: Map<String, Entry>
	)

	private val lists: Lists by lazy(::read)
	private val words: Set<String> by lazy { lists.byTitle.keys.flatMapTo(HashSet()) { it.split(' ') } }

	val all: List<PlaceKind> get() = lists.entries.map { it.kind }

	/** What goes by just these words, one of it or many: "battery". */
	fun named(text: String): PlaceKind? = lists.byTitle[stemOf(inPlainLetters(text))]?.kind

	/** The same, or a kind of places, by what they are called in another language: "carne", "farmacia". */
	fun inOtherWords(text: String): PlaceKind? = lists.byOther[phraseOf(text)]?.kind

	/** Whether that is a word of one of the titles, or all of what a thing is called in another language: "viande" is no "Vantaa". */
	fun isWord(word: String): Boolean = stemOf(word) in words || inOtherWords(word) != null

	/**
	 * What the text is most of, or all: with "batt" somebody is on the way to Battersea, and with "batter" to batteries. Of what most people
	 * look for three letters are enough. And "TV" has no more than two.
	 */
	fun begunBy(text: String): List<PlaceKind> {
		val typed = phraseOf(text)
		if (typed.length < LEAST_BEGINNING) {
			return listOfNotNull(named(text))
		}
		val begun = lists.entries.filter { entry -> entry.phrase.startsWith(typed) && (entry.isOften || isMostOf(typed, entry.phrase)) }
			.sortedWith(compareBy({ !it.isOften }, { it.phrase.length }))
		return (begun.map { it.kind } + listOfNotNull(lists.byOther[typed]?.kind)).distinct()
	}

	private fun isMostOf(typed: String, phrase: String): Boolean = (phrase.length - typed.length).let { missing ->
		missing == 0 || missing == 1 && phrase.endsWith('s') || typed.length > LEAST_BEGINNING && missing * MOST_MISSING <= phrase.length }

	/** [find] takes the one that is meant out of all the titles. */
	fun nearestTo(find: (Set<String>) -> String?): PlaceKind? = lists.byTitle[find(lists.byTitle.keys)]?.kind

	private fun phraseOf(text: String): String = wordsOf(inPlainLetters(text)).joinToString(" ")

	private fun read(): Lists = open().bufferedReader().useLines { lines ->
		val entries = ArrayList<Entry>()
		val byTitle = HashMap<String, Entry>()
		val byOther = HashMap<String, Entry>()
		var told = emptyList<String>()
		for (text in lines.map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' && it[0] != '[' }) {
			if (text[0] == EVERYWHERE) {
				told = split(text.drop(1), ',')
				continue
			}
			val columns = text.split('|').map { split(it, ',') }
			val line = Line(columns.drop(1), told)
			for (names in columns[0].map { it.split('/') }) {
				val title = names[0].removePrefix(OFTEN)
				val others = names.drop(1)
				val entry = if (columns.size == 1) {
					val kind = kindOf(title) ?: continue
					Entry(title, false) { kind }
				} else {
					Entry(title, names[0].startsWith(OFTEN)) { line.make(title, others) }.also {
						entries.add(it)
						byTitle.putIfAbsent(stemOf(it.words), it)
					}
				}
				others.forEach { byOther.putIfAbsent(wordsAnew(it).joinToString(" "), entry) }
			}
		}
		Lists(entries, byTitle, byOther)
	}

	/**
	 * The things of one line are to be had in the same places. [sources]: those that surely have them, those that may well, and those that
	 * may. [told]: the types of which a place surely has it as well, if it has the very word in its name; and so has one of those kinds.
	 * But no clothes shop that is one of the second-hand shops: "The Secret Wardrobe".
	 */
	private inner class Line(private val sources: List<List<String>>, private val told: List<String>) {

		private val parts: List<KindPart> by lazy { sources.flatMapIndexed { rank, all -> all.flatMap { read(it, rank) } } }
		private val titles: List<String> by lazy {
			sources.flatten().mapNotNull { if (isKind(it)) it else if (isAnywhere(it)) null else kindWith(typesOf(it)[0])?.title }.distinct()
		}

		fun make(title: String, others: List<String>): PlaceKind {
			val types = (told + parts.flatMap { if (it.rank == PlaceKind.SURE) it.types + it.maybe else it.types }).distinct()
			val words = KindPart(emptyList(), types, words = (listOf(title) + others).map(KindPart::phrase).distinct())
			return PlaceKind(title, listOf(words) + parts, heading = SHOPPING, soldAt = titles)
		}

		private fun read(source: String, rank: Int): List<KindPart> {
			if (isKind(source)) {
				return kindOf(source)?.partsAt(rank).orEmpty()
			}
			val types = if (source.startsWith(CUISINE)) EATING else if (isAnywhere(source)) told else typesOf(source)
			val marks = split(if (isAnywhere(source)) source else source.substringAfter(':', ""), ' ')
			return listOf(if (marks.isEmpty()) KindPart(types, rank = rank) else KindPart(emptyList(), types, marks, rank = rank))
		}

		private fun isKind(source: String): Boolean = source[0].isUpperCase()

		private fun isAnywhere(source: String): Boolean = source[0] == '~' || source.startsWith(CUISINE)

		private fun typesOf(source: String): List<String> = source.substringBefore(':').split('/')
	}

	private companion object {
		const val OFTEN = "+"
		/** Before the types of which a place has what follows if that is in its name. */
		const val EVERYWHERE = '='
		const val CUISINE = "cuisine="
		const val SHOPPING = "Shopping"
		val EATING = listOf("restaurant", "fast_food", "cafe", "pub", "bar", "food_court", "ice_cream", "bakery", "pastry", "deli")
		/** Two letters are the beginning of anything. */
		const val LEAST_BEGINNING = 3
		/** Of so many letters one may still be missing. */
		const val MOST_MISSING = 3

		fun split(text: String, by: Char): List<String> = text.split(by).map { it.trim() }.filter { it.isNotEmpty() }
	}
}
