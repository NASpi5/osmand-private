package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.util.MapUtils
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * A kind of places as people look for one. Several of OsmAnd's types can be one kind (groceries), and only some of the
 * places of a type (sushi). What somebody wants to have, "meat", is one as well: all places that surely have it, and those that may.
 */
class PlaceKind internal constructor(
	/** "Petrol stations". */
	val title: String,
	/** A place of any of these is one. Those come first that surely are. */
	private val parts: List<KindPart>,
	/** Of these places the best known are wanted, not the nearest: museums. */
	val isByFame: Boolean = false,
	/** The same, but nobody goes to the other end of the town for a park. */
	val isCloseBy: Boolean = false,
	/** What it stands under on the sheet of kinds. */
	private val heading: String = "",
	/** Of what one wants to have the titles of the kinds of places that have it, those first that surely do: "Butchers", "Steakhouses". */
	val soldAt: List<String> = emptyList(),
	/** Only those of them that are of this kind as well: see [among]. */
	private val other: PlaceKind? = null,
	/** Only a part of its name is a word for something, and what the rest says nobody knows: see [calledSo]. */
	val isByName: Boolean = false
) {
	/** There is one by each title. */
	override fun equals(other: Any?): Boolean = other is PlaceKind && other.title == title

	override fun hashCode(): Int = title.hashCode()

	/** The same places, for those that have one of them for what they are looking for. */
	internal fun partsAt(rank: Int): List<KindPart> = parts.map { it.at(rank) }

	/** The type whose icon stands for it. */
	val mainType: String get() = parts.first { !it.isTold }.run { types.firstOrNull() ?: maybe.first() }

	/** Whether all places of that type are of this kind. */
	internal fun hasAll(type: String): Boolean = parts.any { type in it.types }

	/** The same, and no others. */
	internal fun isJust(type: String): Boolean = parts.singleOrNull()?.run { maybe.isEmpty() && types.singleOrNull() == type } == true

	/** Whether some places of that type are of this kind. */
	fun mayBe(type: String): Boolean = parts.any { it.mayBe(type) } && other?.mayBe(type) != false

	/** There are shops for it: a "sushi shop" sells sushi, but a "museum shop" is no museum. */
	val isSold: Boolean get() = heading in SHOPS

	private val isFood: Boolean get() = parts.any { part -> part.types.any { it in FOOD } }

	/** One can have it at a table somewhere. */
	internal val isServed: Boolean get() = parts.any { part -> !part.isTold && FOOD.any(part::mayBe) }

	/** A "shop" can be one for anything. */
	val isAnyShop: Boolean get() = parts[0].types.size >= MANY_TYPES

	/** The map has other words for many of these places than who looks for them: "Lego store". */
	val isWide: Boolean get() = isFood || isAnyShop

	/**
	 * What sells food goes by one word as well as by another: a Greggs is a bakery to who looks for one, and most of them are on the
	 * map for fast food.
	 */
	fun isLike(place: Amenity): Boolean = isFood && typesOf(place).any { it in FOOD }

	/** Whether a place that OsmAnd has under one of the types is one. */
	fun accepts(place: Amenity): Boolean = rankOf(place) != null

	/** How surely a place has what is looked for: [SURE] for a butcher who is asked for meat. Null if it is none of the kind. */
	fun rankOf(place: Amenity): Int? = partsWith(place).firstOrNull()?.rank

	private fun partsWith(place: Amenity): Sequence<KindPart> {
		val types = typesOf(place)
		// Tennis is on the screen in a pub, and no court is in the yard. The map has such a pub once more, among the sports grounds
		val isScreen = heading == SPORT && PUBS.any { it in types || place.getAdditionalInfo(it) != null }
		return if (isScreen || other?.accepts(place) == false) emptySequence() else parts.asSequence().filter { it.accepts(place, types) }
	}

	private fun typesOf(place: Amenity): List<String> = place.subType.orEmpty().split(';')

	/** Whether not all of the places are as good as the others for what is looked for: then the nearest is not always the first. */
	val isMixed: Boolean get() = parts.size > 1

	/**
	 * The nearest to a spot first. If they are [isMixed], those that surely have what is looked for come before those nearer by that only
	 * may, and none of the kinds of places before all of the others: a butcher after some steakhouses, however many of these are nearer.
	 * What is called just that may well be what is meant.
	 */
	fun inOrder(places: List<Amenity>, at: LatLon): List<Amenity> {
		class Row(val place: Amenity, val rank: Int, val part: KindPart?, val metres: Double, val isCalled: Boolean)
		val rows = places.map { place ->
			val those = partsWith(place).toList()
			Row(place, those.firstOrNull()?.rank ?: SURE, those.firstOrNull { !it.isTold }, MapUtils.getDistance(place.location, at),
				those.any { it.isCalled(place) })
		}.sortedBy { it.metres }
		if (!isMixed) {
			return rows.map { it.place }
		}
		// Where it only may be is of no use if there are so many that surely have it, and are as good as near
		val last = rows.filter { it.rank == SURE }.getOrNull(ENOUGH - 1)?.metres
		val before = HashMap<KindPart?, Int>()
		return rows.filter { it.rank < MAYBE || last == null || it.metres * FARTHER[MAYBE] + LATER[MAYBE] < last + LATER[SURE] }.map { row ->
			val turn = (before[row.part] ?: 0) + 1
			before[row.part] = turn
			val isNameless = row.place.name.isNullOrEmpty()
			row to if (row.isCalled) row.metres / NAMESAKE
				else (row.metres * FARTHER[row.rank] + LATER[row.rank]) * turn * if (isNameless) NAMELESS else 1.0
		}.sortedBy { it.second }.map { it.first.place }
	}

	/** Whether a place is one of these for having that: a steakhouse for its steaks. */
	fun isFor(tag: String, value: String): Boolean = parts.any { it.isFor(tag, value) }

	/** Why a place is one of these where neither its kind nor its name tells that: what the map says in words of it. */
	fun mentionIn(place: Amenity): String? {
		val types = typesOf(place)
		return if (parts.any { !it.isTold && it.rank == SURE && it.accepts(place, types) }) null else parts.firstNotNullOfOrNull { it.mention(place) }
	}

	/**
	 * Those of the places that are of the other [kind] too: "Restaurants with meat". Null if there are none. Any shop is one where that is
	 * sold. [said]: what somebody calls it who looks for that, if it is not the title: "Restaurants with steak", which are no steakhouses.
	 */
	internal fun among(kind: PlaceKind, said: String? = null): PlaceKind? =
		if (!kind.isAnyShop) of(kind.title, kind, said, kind::mayBe) else if (isSold) inShops(said) else null

	/** Where that is sold and not served: the butchers of a "meat shop". But a pie shop has tables. */
	internal fun inShops(said: String? = null): PlaceKind = if (parts.none { part -> FOOD.any(part::mayBe) }) this
		else of("Shops", null, said) { it !in FOOD } ?: this

	private fun of(places: String, kind: PlaceKind?, said: String?, isMeant: (String) -> Boolean): PlaceKind? {
		val those = parts.mapNotNull { it.among(isMeant) }
		val first = those.filter { !it.isTold }.minOfOrNull { it.rank } ?: return null
		// An "Indian takeaway", but "Pubs with British food": all pubs here are British
		val nation = title.removeSuffix(RESTAURANTS)
		val isShort = nation != title && (said == null || said.equals(nation, ignoreCase = true))
		val called = if (isShort) "$nation ${inText(places)}" else "$places with ${said ?: inText(title)}"
		return PlaceKind(called, those.map { it.at((it.rank - first).coerceAtLeast(SURE)) }, heading = heading, other = kind)
	}

	/** What nobody has a word for, but which is one of these: "cargo pants". What has all of that in its name comes first. */
	internal fun calledSo(text: String): PlaceKind {
		val told = KindPart(emptyList(), parts.flatMap { it.types + it.maybe }.distinct(), words = listOf(KindPart.phrase(text)))
		return PlaceKind(text.replaceFirstChar { it.uppercase() }, listOf(told) + parts.map { if (it.isTold) it.at(LIKELY) else it }.sortedBy { it.rank },
			heading = heading, soldAt = soldAt.ifEmpty { listOf(title) }, other = other, isByName = true)
	}

	/** The places of both kinds: "Bars and restaurants". */
	internal fun or(kind: PlaceKind, text: String): PlaceKind =
		PlaceKind(text.replaceFirstChar { it.uppercase() }, parts + kind.parts, heading = heading)

	/** All its types, as OsmAnd's filters take them. */
	internal fun accepted(all: MapPoiTypes): Map<PoiCategory, LinkedHashSet<String>> {
		val accepted = LinkedHashMap<PoiCategory, LinkedHashSet<String>>()
		for (key in parts.flatMapTo(LinkedHashSet()) { it.types + it.maybe }) {
			val type = all.getPoiTypeByKey(key)?.takeIf { other?.mayBe(key) != false } ?: continue
			accepted.getOrPut(type.category) { LinkedHashSet() }.add(type.keyName)
		}
		return accepted
	}

	internal companion object {
		/** Such a place surely has what is looked for: a butcher who is asked for meat. */
		const val SURE = 0
		/** Most of them do: a burger bar. */
		const val LIKELY = 1
		/** And some of these: a supermarket. */
		const val MAYBE = 2

		private val PUBS = setOf("pub", "bar")
		private const val SPORT = "Sport"
		private val SHOPS = setOf("Food and drink", "Shopping", "Services", "Health")
		private val FOOD = setOf("cafe", "coffee", "restaurant", "fast_food", "bakery", "pub", "bar", "deli", "pastry", "ice_cream", "food_court")
		private const val MANY_TYPES = 20

		/** By its rank, how much farther away a place counts as, and how many metres on top of that. */
		private val FARTHER = listOf(1.0, 2.5, 3.0)
		private val LATER = listOf(100.0, 1500.0, 4000.0)
		private const val NAMELESS = 3.0
		/** By how much nearer a place counts that is called just what is looked for. */
		private const val NAMESAKE = 5.0
		/** With so many that surely have it, nobody wants to see where it may be as well. */
		private const val ENOUGH = 15
	}
}

/** Each of these says as little as the others: "shoe store" is what "shoe shop" is. */
internal fun isStore(word: String): Boolean = word.lowercase() in STORES

private val STORES = setOf("shop", "shops", "store", "stores", "outlet")

/** The words of the text, each as if there were one of it: "Dry cleaners" and "dry cleaner" are the same, "fish & chips" too. */
internal fun stemOf(text: String): String = stemOf(wordsOf(text))

internal fun stemOf(words: List<String>): String = words.filter { it != "and" }.joinToString(" ") { if (isStore(it)) SHOP else oneOf(it) }

/** One of it. */
internal fun oneOf(word: String): String {
	val one = when {
		word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
		// And one of the "cookies" is a "cookie"
		word.length > 4 && word.endsWith("ie") -> word.dropLast(2) + "y"
		LONG_PLURALS.any { word.endsWith(it) } -> word.dropLast(2)
		else -> word
	}
	// "Currys" sells computers: more than one curry are curries
	val isPlural = one.length > 3 && one.endsWith('s') && !(one.endsWith("ys") && one[one.length - 3] !in VOWELS)
	return if (isPlural) one.dropLast(1) else one
}

/** "Weißwein" and "œufs" as they are typed without these letters, which nothing else takes apart. */
internal fun inPlainLetters(text: String): String =
	if (text.none { it in TWO_IN_ONE }) text else text.map { TWO_IN_ONE[it] ?: it.toString() }.joinToString("")

private val TWO_IN_ONE = mapOf('ß' to "ss", 'œ' to "oe", 'Œ' to "oe", 'æ' to "ae", 'Æ' to "ae")

private const val SHOP = "shop"
/** But one of the "houses", "purses", "cheeses" and "prizes" has the "e" as well. */
private val LONG_PLURALS = listOf("ches", "shes", "sses", "buses", "tuses", "puses", "lenses", "xes", "tzes", "atoes", "ngoes")
private const val VOWELS = "aeiou"

/** A title of one of our lists within a line of text: "steakhouses", but "Italian restaurants". */
internal fun inText(title: String): String {
	val first = title.substringBefore(' ')
	val isName = first in NAMES || first.drop(1).any { it.isUpperCase() || it.isDigit() } || first.length == 1 || title.endsWith(RESTAURANTS)
	return if (isName) title else title.replaceFirstChar { it.lowercase() }
}

private val NAMES = setOf("Asian", "Irish", "Lebanese", "Wetherspoon", "Elizabeth")
private const val RESTAURANTS = " restaurants"

/**
 * The kinds of places by all the words that people have for them, from a list of our own (res/raw/mine_kinds.txt):
 * OsmAnd's search takes "petrol station" for one, but not "chemist", "cashpoint" or "things to do", and of its words
 * only the one, not the many. It is all in memory, so a kind is there with the key that is pressed. [open] opens that list, and
 * [openThings] that of what one gets there: see [Things].
 */
class PlaceKinds(private val open: () -> InputStream, openThings: () -> InputStream) {

	/** [isShown]: it is on the sheet of kinds, under its heading. The title is the first of the [phrases]; [often]: those that most people type. */
	private class Entry(val kind: PlaceKind, val phrases: List<String>, val often: Set<String>, val heading: String, val isShown: Boolean) {

		/** Which of the phrases a text most likely becomes that they begin with, if that is one of those that [fits]. */
		fun begun(typed: String, fits: (String) -> Boolean): String? =
			phrases.filter { it.startsWith(typed) && fits(it) }.minWithOrNull(compareBy({ it !in often }, { it != phrases[0] }, { it.length }))
	}

	private val known: List<Entry> by lazy(::read)
	private val byPhrase: Map<String, PlaceKind> by lazy {
		HashMap<String, PlaceKind>().apply {
			// The first one in the list keeps a word that two of them have
			known.forEach { entry -> entry.phrases.forEach { putIfAbsent(stemOf(it), entry.kind) } }
		}
	}

	private val byTitle: Map<String, PlaceKind> by lazy { known.associate { it.kind.title to it.kind } }
	private val things = Things(openThings, { byTitle[it] }) { type ->
		of(type) ?: known.firstOrNull { it.kind.hasAll(type) && !it.kind.isAnyShop }?.kind }

	internal val all: List<PlaceKind> get() = known.map { it.kind }
	internal val allThings: List<PlaceKind> get() = things.all

	/** Reads the lists, which takes a moment: with that done, the first key that is pressed does not wait for them. */
	fun prepare() {
		named("")
		things.named("")
	}

	/** Those that people look for most, by their headings. */
	val groups: Map<String, List<PlaceKind>> by lazy {
		known.filter { it.isShown }.groupBy({ it.heading }, { it.kind })
	}

	/** The kind that goes by just these words, one of it or many: "chemist", "Chemists". */
	fun named(text: String): PlaceKind? = byPhrase[stemOf(text)]

	/** The same, or the places that have what goes by these words: "meat". */
	fun sold(text: String): PlaceKind? = named(text) ?: things.named(text)

	/** The same in other languages too: "carne", "farmacia". */
	fun wanted(text: String): PlaceKind? = sold(text) ?: inOtherWords(text)

	/** Only in these. Many a name here begins with such a word: "Ristorante Olivelli". */
	fun inOtherWords(text: String): PlaceKind? = things.inOtherWords(text)

	/** So few letters may well be on their way to something longer than what they are a word for: "hat" to Hatton Garden. */
	fun isShort(text: String): Boolean = text.length <= LEAST_BEGINNING && named(text) == null

	private val words: Set<String> by lazy { byPhrase.keys.flatMapTo(HashSet()) { it.split(' ') } }

	/** Whether that is a word for one of the kinds, or a part of one, and so not misspelt: "charger". */
	fun isWord(word: String): Boolean = stemOf(word) in words || things.isWord(word)

	/** The kind that OsmAnd's type is, by its key: supermarkets rather than groceries, which are more than that. */
	fun of(type: String): PlaceKind? = known.firstOrNull { it.kind.isJust(type) }?.kind
		?: known.firstOrNull { it.kind.mainType == type }?.kind

	/** The kinds that the text may be the beginning of, the one that is most likely meant first: "phar". */
	fun begunBy(text: String): List<PlaceKind> {
		val typed = wordsOf(text).joinToString(" ")
		return begun(typed) { entry, phrase ->
			typed.length >= leastFor(entry) && (entry.isShown || phrase in entry.often || phrase.length <= typed.length * 2) }.map { it.kind }
			.plus(things.begunBy(text)).distinct()
	}

	/** The kind of which half a word or more is there: "cof", but "bar" is no bargain. With "hos" it is too early to say, though a hostel is short. */
	fun halfSaid(text: String): PlaceKind? {
		val typed = wordsOf(text).joinToString(" ")
		fun isHalf(entry: Entry, phrase: String) = typed.length >= leastFor(entry)
			// Of what most people type four letters are enough: "rest" is no restroom
			&& (phrase.removeSuffix("s").length <= typed.length * 2 || phrase in entry.often && typed.length > LEAST_BEGINNING)
		val likely = mostLikely(typed) ?: return begun(typed, ::isHalf).firstOrNull()?.kind
		return likely.kind.takeIf { likely.begun(typed) { isHalf(likely, it) } != null }
	}

	/** What one gets there, once the search key tells that no more is to come: "hat", "batterie". */
	fun mostlySaid(text: String): PlaceKind? = things.begunBy(text).firstOrNull()

	/** What most people would go on to type after these letters: with the "r" of "soho r" that is restaurants. */
	fun likely(text: String): PlaceKind? = mostLikely(wordsOf(text).joinToString(" "))?.kind

	private fun mostLikely(typed: String): Entry? =
		if (typed.isEmpty()) null else begun(typed) { entry, phrase -> phrase in entry.often }.firstOrNull()

	/** Those that have a phrase which begins so and [fits]: what most people type first, then what has it for its title, then the shortest. */
	private fun begun(typed: String, fits: (Entry, String) -> Boolean): List<Entry> =
		known.mapNotNull { entry -> entry.begun(typed) { fits(entry, it) }?.let { entry to it } }
			.sortedWith(compareBy({ (entry, phrase) -> phrase !in entry.often }, { (entry, phrase) -> phrase != entry.phrases[0] },
				{ (_, phrase) -> phrase.length }, { (entry, _) -> !entry.isShown })).map { it.first }

	/** With "cam" somebody is on the way to Camden: a kind that few ask for waits for a letter more than the others. */
	private fun leastFor(entry: Entry): Int = if (entry.isShown) LEAST_BEGINNING else LEAST_BEGINNING + 1

	/** The kinds of shops by what stands before that word: "bike" of the bike shops. */
	private val byGoods: Map<String, PlaceKind> by lazy {
		byPhrase.filterKeys { it.endsWith(A_SHOP) }.mapKeys { it.key.removeSuffix(A_SHOP) }
	}

	/** The kind that the text may be a misspelling of: "resturants", "farmacy", "piza". For a text that is no name either. */
	fun misspelt(text: String): PlaceKind? {
		val typed = stemOf(text)
		if (!typed.endsWith(A_SHOP)) {
			return byPhrase[nearestTo(typed, byPhrase.keys, 4)]
		}
		// What a shop sells may be misspelt, and "shop" is not: a "Zara shop" is no art shop. And a "tatto shop" is a tattoo studio
		val goods = typed.removeSuffix(A_SHOP)
		return byGoods[nearestTo(goods, byGoods.keys, 3)]
			?: byPhrase[nearestTo(goods, byPhrase.filter { it.value.isSold && it.key[0] == goods[0] }.keys, 5)]
	}

	/**
	 * What a text is about that nothing goes by as a name. It may be misspelt: "choclate". Else what it ends with tells that, or in most
	 * other languages what it begins with: "cargo pants" are pants, and "scarpe da trekking" shoes.
	 */
	fun about(text: String): PlaceKind? {
		val words = text.trim().split(' ').filter { it.isNotEmpty() }
		if (words.isEmpty() || text.any(Char::isDigit)) {
			return null
		}
		val typed = stemOf(text)
		// There are far more things than kinds, and one wrong letter turns more words into another
		return things.nearestTo { nearestTo(typed, it, LEAST_OF_THING, LONG_THING) }
			?: ((1 until words.size).firstNotNullOfOrNull { things.named(words.drop(it).joinToString(" ")) }
			?: (words.size - 1 downTo 1).firstNotNullOfOrNull { things.inOtherWords(words.take(it).joinToString(" ")) })?.calledSo(text.trim())
	}

	/** Which of the [phrases] is as good as [typed]. With fewer letters than [least] none is, and from [long] on two may be wrong. */
	private fun nearestTo(typed: String, phrases: Collection<String>, least: Int, long: Int = 8): String? {
		if (typed.length < 5 || typed.length < least) {
			// Four letters are near to everything
			return if (typed.length < least) null else phrases.filter { isShortOf(typed, it) || isTurned(typed, it) }.minByOrNull { it.length }
		}
		val most = if (typed.length < long) 1 else 2
		return phrases.asSequence()
			.filter { abs(it.length - typed.length) <= most && it.length >= 5 }
			.map { it to distance(typed, it) }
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
				read(line.trimStart('*', '^', '<', OFTEN), heading, line.takeWhile { !it.isLetter() })
			}
		}.toList()
	}

	/** [signs]: what stands before the title. */
	private fun read(line: String, heading: String, signs: String): Entry {
		val parts = line.split('|').map { part -> part.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
		val title = parts[0].first()
		val phrases = (listOf(if (OFTEN in signs) OFTEN + title else title) + parts[2]).map { wordsOf(it).joinToString(" ") to (it[0] == OFTEN) }
		val part = KindPart(parts[1], parts.getOrElse(3) { emptyList() }, parts.getOrElse(4) { emptyList() })
		return Entry(PlaceKind(title, listOf(part), '^' in signs, '<' in signs, heading), phrases.map { it.first },
			phrases.filter { it.second }.mapTo(HashSet()) { it.first }, heading, '*' in signs)
	}

	/** A letter is missing: "hotl". Whether one is there twice is what people are least sure of: "piza", "cofe". */
	private fun isShortOf(typed: String, phrase: String): Boolean = phrase.length == typed.length + 1 && phrase[0] == typed[0]
		&& distance(typed, phrase) == 1 || phrase.length > typed.length && withoutDoubles(phrase) == withoutDoubles(typed)

	private fun withoutDoubles(text: String): String = text.filterIndexed { i, letter -> i == 0 || letter != text[i - 1] }

	/** Two letters are the wrong way round: "sheo shop". */
	private fun isTurned(typed: String, phrase: String): Boolean = typed.length == phrase.length && typed[0] == phrase[0]
		&& typed.toList().sorted() == phrase.toList().sorted() && distance(typed, phrase) == 1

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
		/** Before what most people type: see [Entry.often]. */
		const val OFTEN = '+'
		/** Two letters are the beginning of anything. */
		const val LEAST_BEGINNING = 3
		const val A_SHOP = " $SHOP"
		/** So many letters has what is taken for a misspelt thing, and so many one with two of them wrong. */
		const val LEAST_OF_THING = 6
		const val LONG_THING = 9
	}
}
