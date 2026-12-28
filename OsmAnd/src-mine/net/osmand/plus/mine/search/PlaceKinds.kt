package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.osm.PoiType
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * A kind of places as people look for one. Several of OsmAnd's types can be one kind (groceries), and only some of the
 * places of a type (sushi).
 */
class PlaceKind internal constructor(
	/** "Petrol stations". */
	val title: String,
	/** OsmAnd's types: every place of them is one. */
	private val types: List<String>,
	/** Types of which only those places are meant that have one of the marks. */
	private val maybe: List<String>,
	marks: List<String>,
	/** Of these places the best known are wanted, not the nearest: museums. */
	val isByFame: Boolean = false,
	/** The same, but nobody goes to the other end of the town for a park. */
	val isCloseBy: Boolean = false,
	/** What it stands under on the sheet of kinds. */
	private val heading: String = ""
) {
	private class Mark(val tag: String, val value: String?)

	private val beginnings = marks.filter { it.startsWith('~') }.map { it.drop(1) }
	private val has = marks.filter { it[0] != '~' && it[0] != '!' }.map(::mark)
	private val lacks = marks.filter { it[0] == '!' }.map { mark(it.drop(1)) }

	/** The type whose icon stands for it. */
	val mainType: String get() = types.firstOrNull() ?: maybe.first()

	/** Whether all places of that type are of this kind, and no others. */
	internal fun isJust(type: String): Boolean = maybe.isEmpty() && types.size == 1 && types[0] == type

	/** Whether some places of that type are of this kind. */
	fun mayBe(type: String): Boolean = type in types || type in maybe

	/** There are shops for it: a "sushi shop" sells sushi, but a "museum shop" is no museum. */
	val isSold: Boolean get() = heading in SHOPS

	private val isFood: Boolean get() = types.any { it in FOOD }

	/** A "shop" can be one for anything. */
	val isAnyShop: Boolean get() = types.size >= MANY_TYPES

	/** The map has other words for many of these places than who looks for them: "Lego store". */
	val isWide: Boolean get() = isFood || isAnyShop

	/**
	 * What sells food goes by one word as well as by another: a Greggs is a bakery to who looks for one, and most of them are on the
	 * map for fast food.
	 */
	fun isLike(place: Amenity): Boolean = isFood && place.subType.orEmpty().split(';').any { it in FOOD }

	/** Whether a place that OsmAnd has under one of the types is one. */
	fun accepts(place: Amenity): Boolean {
		val kinds = place.subType.orEmpty().split(';')
		if (heading == SPORT && PUBS.any { it in kinds || place.getAdditionalInfo(it) != null }) {
			// Tennis is on the screen there, and no court is in the yard. The map has such a pub once more, among the sports grounds
			return false
		}
		if (kinds.any { it in types }) {
			return true
		}
		if (kinds.none { it in maybe } || lacks.any { isMarked(place, it) }) {
			return false
		}
		return has.isEmpty() && beginnings.isEmpty() || has.any { isMarked(place, it) }
			|| beginnings.isNotEmpty() && wordsOf(place.name.orEmpty()).any { word -> beginnings.any { word.startsWith(it) } }
	}

	/** All its types, as OsmAnd's filters take them. */
	internal fun accepted(all: MapPoiTypes): Map<PoiCategory, LinkedHashSet<String>> {
		val accepted = LinkedHashMap<PoiCategory, LinkedHashSet<String>>()
		for (key in types + maybe) {
			val type = all.getPoiTypeByKey(key) ?: continue
			accepted.getOrPut(type.category) { LinkedHashSet() }.add(type.keyName)
		}
		return accepted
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

	private companion object {
		val NAY = setOf("no", "none", "limited", "")
		val PUBS = setOf("pub", "bar")
		const val SPORT = "Sport"
		val SHOPS = setOf("Food and drink", "Shopping", "Services", "Health")
		val FOOD = setOf("cafe", "coffee", "restaurant", "fast_food", "bakery", "pub", "bar", "deli", "pastry", "ice_cream", "food_court")
		const val MANY_TYPES = 20
	}
}

/** Each of these says as little as the others: "shoe store" is what "shoe shop" is. */
internal fun isStore(word: String): Boolean = word.lowercase() in STORES

private val STORES = setOf("shop", "shops", "store", "stores", "outlet")

/**
 * The kinds of places by all the words that people have for them, from a list of our own (res/raw/mine_kinds.txt):
 * OsmAnd's search takes "petrol station" for one, but not "chemist", "cashpoint" or "things to do", and of its words
 * only the one, not the many. It is all in memory, so a kind is there with the key that is pressed. [open] opens that list.
 */
class PlaceKinds(private val open: () -> InputStream) {

	/** [isShown]: it is on the sheet of kinds, under its heading. */
	private class Entry(val kind: PlaceKind, val phrases: List<String>, val heading: String, val isShown: Boolean)

	private val known: List<Entry> by lazy(::read)
	private val byPhrase: Map<String, PlaceKind> by lazy {
		HashMap<String, PlaceKind>().apply {
			// The first one in the list keeps a word that two of them have
			known.forEach { entry -> entry.phrases.forEach { putIfAbsent(stem(it), entry.kind) } }
		}
	}

	internal val all: List<PlaceKind> get() = known.map { it.kind }

	/** Those that people look for most, by their headings. */
	val groups: Map<String, List<PlaceKind>> by lazy {
		known.filter { it.isShown }.groupBy({ it.heading }, { it.kind })
	}

	/** The kind that goes by just these words, one of it or many: "chemist", "Chemists". */
	fun named(text: String): PlaceKind? = byPhrase[stem(text)]

	private val words: Set<String> by lazy { byPhrase.keys.flatMapTo(HashSet()) { it.split(' ') } }

	/** Whether that is a word for one of the kinds, or a part of one, and so not misspelt: "charger". */
	fun isWord(word: String): Boolean = stem(word) in words

	/** The kind that OsmAnd's type is, by its key: supermarkets rather than groceries, which are more than that. */
	fun of(type: String): PlaceKind? = known.firstOrNull { it.kind.isJust(type) }?.kind
		?: known.firstOrNull { it.kind.mainType == type }?.kind

	/** The kinds that the text may be the beginning of, best known first: "phar". */
	fun begunBy(text: String): List<PlaceKind> {
		val typed = wordsOf(text).joinToString(" ")
		return known.filter { isBegun(it, typed, if (it.isShown) Int.MAX_VALUE else typed.length * 2) }.map { it.kind }
	}

	/** The kind of which half a word or more is there: "cof", but "bar" is no bargain. */
	fun nearly(text: String): PlaceKind? {
		val typed = wordsOf(text).joinToString(" ")
		return known.firstOrNull { isBegun(it, typed, typed.length * 2) }?.kind
	}

	/** The same for the end of a text: "soho resta". Of several kinds one that most people ask for, and then the one that is said soonest. */
	fun halfSaid(text: String): PlaceKind? {
		val typed = wordsOf(text).joinToString(" ")
		// "resta" is half of a restaurant, if not of "restaurants"
		val most = typed.length * 2 + 1
		fun begun(entry: Entry) = entry.phrases.filter { it.length <= most && it.startsWith(typed) && it.removeSuffix("s").length < most }
		return known.filter { typed.length >= leastFor(it) && begun(it).isNotEmpty() }
			.minWithOrNull(compareBy({ !it.isShown }, { entry -> begun(entry).minOf { it.length } }))?.kind
	}

	/** With "cam" somebody is on the way to Camden: a kind that few ask for waits for a letter more than the others. */
	private fun isBegun(entry: Entry, typed: String, most: Int): Boolean =
		typed.length >= leastFor(entry) && entry.phrases.any { it.length <= most && it.startsWith(typed) }

	private fun leastFor(entry: Entry): Int = if (entry.isShown) LEAST_BEGINNING else LEAST_BEGINNING + 1

	/** The kinds of shops by what stands before that word: "bike" of the bike shops. */
	private val byGoods: Map<String, PlaceKind> by lazy {
		byPhrase.filterKeys { it.endsWith(A_SHOP) }.mapKeys { it.key.removeSuffix(A_SHOP) }
	}

	/** The kind that the text may be a misspelling of: "resturants", "farmacy", "piza". For a text that is no name either. */
	fun misspelt(text: String): PlaceKind? {
		val typed = stem(text)
		if (!typed.endsWith(A_SHOP)) {
			return nearestTo(typed, byPhrase, 4)
		}
		// What a shop sells may be misspelt, and "shop" is not: a "Zara shop" is no art shop. And a "tatto shop" is a tattoo studio
		val goods = typed.removeSuffix(A_SHOP)
		return nearestTo(goods, byGoods, 3) ?: nearestTo(goods, byPhrase.filter { it.value.isSold && it.key[0] == goods[0] }, 5)
	}

	/** The kind whose phrase of these [known] ones is as good as [typed]. With fewer letters than [least] none is. */
	private fun nearestTo(typed: String, known: Map<String, PlaceKind>, least: Int): PlaceKind? {
		if (typed.length < 5) {
			// Four letters are near to everything
			return if (typed.length < least) null
				else known.entries.filter { isShortOf(typed, it.key) || isTurned(typed, it.key) }.minByOrNull { it.key.length }?.value
		}
		val most = if (typed.length < 8) 1 else 2
		return known.entries.asSequence()
			.filter { abs(it.key.length - typed.length) <= most && it.key.length >= 5 }
			.map { it.value to distance(typed, it.key) }
			.filter { it.second <= most }
			.minByOrNull { it.second }?.first
	}

	private fun read(): List<Entry> = open().bufferedReader().useLines { lines ->
		var heading = ""
		lines.map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' }.mapNotNull { line ->
			if (line[0] == '[') {
				heading = line.trim('[', ']')
				null
			} else {
				read(line.trimStart('*', '^', '<'), heading, line.takeWhile { !it.isLetter() })
			}
		}.toList()
	}

	/** [signs]: what stands before the title. */
	private fun read(line: String, heading: String, signs: String): Entry {
		val parts = line.split('|').map { part -> part.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
		val title = parts[0].first()
		return Entry(PlaceKind(title, parts[1], parts.getOrElse(3) { emptyList() }, parts.getOrElse(4) { emptyList() }, '^' in signs, '<' in signs,
			heading), (listOf(title) + parts[2]).map { wordsOf(it).joinToString(" ") }, heading, '*' in signs)
	}

	/** A letter is missing: "hotl". Whether one is there twice is what people are least sure of: "piza", "cofe". */
	private fun isShortOf(typed: String, phrase: String): Boolean = phrase.length == typed.length + 1 && phrase[0] == typed[0]
		&& distance(typed, phrase) == 1 || phrase.length > typed.length && withoutDoubles(phrase) == withoutDoubles(typed)

	private fun withoutDoubles(text: String): String = text.filterIndexed { i, letter -> i == 0 || letter != text[i - 1] }

	/** Two letters are the wrong way round: "sheo shop". */
	private fun isTurned(typed: String, phrase: String): Boolean = typed.length == phrase.length && typed[0] == phrase[0]
		&& typed.toList().sorted() == phrase.toList().sorted() && distance(typed, phrase) == 1

	/** The words of the text, each as if there were one of it: "Dry cleaners" and "dry cleaner" are the same, "fish & chips" too. */
	private fun stem(text: String): String = wordsOf(text).filter { it != "and" }.joinToString(" ") { word ->
		val one = when {
			// "Shoe store"
			isStore(word) -> SHOP
			word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
			LONG_PLURALS.any { word.endsWith(it) } -> word.dropLast(2)
			else -> word
		}
		// "Currys" sells computers: more than one curry are curries
		val isPlural = one.length > 3 && one.endsWith('s') && !(one.endsWith("ys") && one[one.length - 3] !in VOWELS)
		if (isPlural) one.dropLast(1) else one
	}

	/** How many letters are missing, too many, wrong or in the wrong order. */
	private fun distance(a: String, b: String): Int {
		var before = IntArray(0)
		var last = IntArray(b.length + 1) { it }
		for (i in 1..a.length) {
			val next = IntArray(b.length + 1)
			next[0] = i
			for (j in 1..b.length) {
				val same = if (a[i - 1] == b[j - 1]) 0 else 1
				next[j] = min(min(last[j] + 1, next[j - 1] + 1), last[j - 1] + same)
				if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
					next[j] = min(next[j], before[j - 2] + 1)
				}
			}
			before = last
			last = next
		}
		return last[b.length]
	}

	private companion object {
		/** Two letters are the beginning of anything. */
		const val LEAST_BEGINNING = 3
		const val SHOP = "shop"
		const val A_SHOP = " $SHOP"
		val LONG_PLURALS = listOf("ches", "shes", "ses", "xes", "zes")
		const val VOWELS = "aeiou"
	}
}
