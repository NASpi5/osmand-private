package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiType

/**
 * Those of a kind of places that are of it for one and the same reason: for what they are, for a mark that they have, or for a word over
 * the door. Most kinds have one such part, and a thing that is looked for has one for each kind of places that has it.
 */
internal class KindPart(
	/** OsmAnd's types: every place of them is one. */
	val types: Collection<String>,
	/** Types of which only those places are meant that have one of the marks. */
	val maybe: Collection<String> = emptyList(),
	/** As the head of mine_kinds.txt has them. */
	private val marks: List<String> = emptyList(),
	/** What is looked for, in all the words for it: a place of the types [maybe] that has it in its name, or is said to have it, is one as well. */
	private val words: List<List<String>> = emptyList(),
	/** How sure it is that such a place has what is looked for: see [PlaceKind.rankOf]. */
	val rank: Int = PlaceKind.SURE
) {
	private class Mark(val tag: String, val value: String?)

	private val beginnings = marks.filter { it.startsWith('~') }.map { it.drop(1) }
	private val has = marks.filter { it[0] != '~' && it[0] != '!' }.map(::mark)
	private val lacks = marks.filter { it.startsWith('!') && !it.startsWith("!~") }.map { mark(it.drop(1)) }

	/** A place whose name has a word that begins with one of these is none: nobody wears fancy dress every day. */
	private val others = marks.filter { it.startsWith("!~") }.map { it.drop(2) }

	/** What a name has to have somewhere, if it has one of the [words]: few do, and only those are taken apart. */
	private val hints = words.map { phrase -> phrase.maxBy { it.length }.take(HINT_LETTERS) }.distinct()

	/** These are places for what is said of them, and not for what they are. */
	val isTold: Boolean get() = words.isNotEmpty()

	fun mayBe(type: String): Boolean = type in types || type in maybe

	/** The same places, less surely. */
	fun at(rank: Int) = KindPart(types, maybe, marks, words, rank)

	/** Those of these types alone. Null if there are none. */
	fun among(isMeant: (String) -> Boolean): KindPart? {
		val (all, some) = listOf(types, maybe).map { it.filter(isMeant) }
		return if (all.isEmpty() && some.isEmpty()) null else KindPart(all, some, marks, words, rank)
	}

	/** Whether the places are some of these for having that: a steakhouse for its steaks. */
	fun isFor(tag: String, value: String): Boolean = has.any { it.tag == tag && it.value == value }

	/** [kinds]: OsmAnd's types that the place is of. */
	fun accepts(place: Amenity, kinds: List<String>): Boolean = when {
		kinds.any { it in types } -> true
		kinds.none { it in maybe } || lacks.any { isMarked(place, it) } || isNamed(place, others) -> false
		// A pub is called after anything: "Ye Olde Cheshire Cheese"
		isTold -> kinds.any { it in maybe && it != PUB } && isIn(place.name.orEmpty()) || TOLD.any { isIn(place.getAdditionalInfo(it).orEmpty()) }
		has.isEmpty() && beginnings.isEmpty() -> true
		else -> has.any { isMarked(place, it) } || isNamed(place, beginnings)
	}

	private fun isNamed(place: Amenity, beginnings: List<String>): Boolean = place.name.orEmpty().let { name ->
		mayHave(name, beginnings) && wordsOf(name).any { word -> beginnings.any { word.startsWith(it) } } }

	/** Whether it goes by just one of the [words]: a restaurant called "Saffron". */
	fun isCalled(place: Amenity): Boolean = isTold && place.name.orEmpty().let { mayHave(it, hints) && phrase(it) in words }

	/** What the map says in words of the place about that, if its name does not have it: the sentence, or what stands around it in there. */
	fun mention(place: Amenity): String? {
		val text = place.getAdditionalInfo(Amenity.DESCRIPTION).orEmpty()
		if (!isTold || isIn(place.name.orEmpty()) || !isIn(text)) {
			return null
		}
		val told = text.replace(NOTE, "").split(SENTENCE_END).firstOrNull(::isIn)?.trim { it.isWhitespace() || it in QUOTES } ?: return null
		if (told.length <= MOST_QUOTED) {
			return told
		}
		val all = told.split(' ')
		val at = all.indices.first { isIn(all.take(it + 1).joinToString(" ")) }
		val from = (at - WORDS_AROUND).coerceAtLeast(0)
		val to = (at + WORDS_AROUND).coerceAtMost(all.size)
		return (if (from > 0) "…" else "") + all.subList(from, to).joinToString(" ") + if (to < all.size) "…" else ""
	}

	private fun mark(text: String) = Mark(text.substringBefore('='), text.substringAfter('=', "").ifEmpty { null })

	/** OsmAnd's maps have a key for each value of such a tag, "cuisine_pizza", and for some the tag as well, with a text. */
	private fun isMarked(place: Amenity, mark: Mark): Boolean = place.additionalInfoKeys.any { key ->
		val type = MapPoiTypes.getDefault().getAnyPoiAdditionalTypeByKey(key) as? PoiType
		if ((type?.osmTag ?: key).replace(':', '_') != mark.tag) {
			false
		} else {
			val values = (type?.osmValue ?: place.getAdditionalInfo(key)).orEmpty().split(';').map { it.trim() }
			if (mark.value != null) mark.value in values else values.none { it in NAY }
		}
	}

	/** Whether one of the [words] is in there. But what is "meat free" has none. And "Plant Hire" hires out diggers. */
	private fun isIn(text: String): Boolean {
		if (!mayHave(text, hints)) {
			return false
		}
		val told = phrase(text)
		return words.any { phrase -> (0..told.size - phrase.size).any { at ->
			val end = at + phrase.size
			phrase.indices.all { told[at + it] == phrase[it] } && !isDenied(told, at) && told.getOrNull(end) !in NOT_AFTER
				&& EXCLUDED !in told.subList(end, (end + SAID_AFTER).coerceAtMost(told.size)) } }
	}

	/** There is none of the word [at] that place: "no meat", "we do not serve any meat", "no meat or fish". */
	private fun isDenied(told: List<String>, at: Int): Boolean {
		var before = at - 1
		while (told.getOrNull(before) in NOT_YET) {
			// Before an "or" stands one more thing that there is none of
			before -= if (told[before] in OR) 2 else 1
		}
		return told.getOrNull(before) in NOT
	}

	/** A quick look at the letters, before the text is taken apart. */
	private fun mayHave(text: String, parts: List<String>): Boolean = parts.isNotEmpty() && text.isNotEmpty()
		&& (parts.any { text.contains(it, ignoreCase = true) } || text.any { it.code >= ASCII || it == '\'' })

	companion object {
		/** A text as it is looked for in names, each word as if there were one of it. */
		fun phrase(text: String): List<String> = wordsAnew(inPlainLetters(text)).map(::oneOf)

		private val NAY = setOf("no", "none", "limited", "")

		/** Where the map says in words what a place has. Not its notes: those are of who drew the map, for others who do. */
		private val TOLD = listOf(Amenity.DESCRIPTION, "cuisine", "shop", "brewery_additional")
		private val NOT = setOf("no", "not", "non", "without", "fancy")
		private val OR = setOf("or", "nor")
		/** Between one of those and what it is about. */
		private val NOT_YET = OR + setOf("any", "serve", "sell")
		private val NOT_AFTER = setOf("free", "hire", "rental", "repair")
		/** "Shellfish and pork are excluded from menus". */
		private const val EXCLUDED = "excluded"
		private const val SAID_AFTER = 5
		private const val PUB = "pub"
		private const val HINT_LETTERS = 4
		/** But "i.e." and "St." are not the end of one. */
		private val SENTENCE_END = Regex("(?<=[^.\\s]{3}[.!?])\\s+|[\\n;]")
		/** Said by who drew the map: "[description from sign]". And many have copied a sign with quotes around it. */
		private val NOTE = Regex("\\s*\\[[^\\]]*]")
		private const val QUOTES = "\"\u201c\u201d"
		private const val MOST_QUOTED = 90
		private const val WORDS_AROUND = 8
		private const val ASCII = 128
	}
}
