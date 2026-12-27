package net.osmand.plus.mine.search

import android.content.Context
import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.osm.PoiType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.ResultMatcher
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
	marks: List<String>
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

	/** Whether a place that OsmAnd has under one of the types is one. */
	fun accepts(place: Amenity): Boolean {
		val kinds = place.subType.orEmpty().split(';')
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
	}
}

/** Finds the places of a kind the way OsmAnd's own filters do. */
class KindFilter(val kind: PlaceKind, app: OsmandApplication) :
	PoiUIFilter(kind.title, "mine_" + kind.title.lowercase().replace(' ', '_'), kind.accepted(app.poiTypes), app) {

	override fun wrapResultMatcher(matcher: ResultMatcher<Amenity>?): ResultMatcher<Amenity> =
		super.wrapResultMatcher(object : ResultMatcher<Amenity> {
			override fun publish(place: Amenity): Boolean = kind.accepts(place) && (matcher == null || matcher.publish(place))

			override fun isCancelled(): Boolean = matcher != null && matcher.isCancelled
		})
}

/**
 * The kinds of places by all the words that people have for them, from a list of our own (res/raw/mine_kinds.txt):
 * OsmAnd's search takes "petrol station" for one, but not "chemist", "cashpoint" or "things to do", and of its words
 * only the one, not the many. It is all in memory, so a kind is there with the key that is pressed.
 */
class PlaceKinds(private val context: Context) {

	/** [isShown]: it is on the sheet of kinds, under its heading. */
	private class Entry(val kind: PlaceKind, val phrases: List<String>, val heading: String, val isShown: Boolean)

	private val known: List<Entry> by lazy(::read)
	private val byPhrase: Map<String, PlaceKind> by lazy {
		HashMap<String, PlaceKind>().apply {
			// The first one in the list keeps a word that two of them have
			known.forEach { entry -> entry.phrases.forEach { putIfAbsent(stem(it), entry.kind) } }
		}
	}

	/** Those that people look for most, by their headings. */
	val groups: Map<String, List<PlaceKind>> by lazy {
		known.filter { it.isShown }.groupBy({ it.heading }, { it.kind })
	}

	/** The kind that goes by just these words, one of it or many: "chemist", "Chemists". */
	fun named(text: String): PlaceKind? = byPhrase[stem(text)]

	/** What one stops for on a trip with [mode]. */
	fun forTrip(mode: ApplicationMode): List<PlaceKind> = when {
		mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> ON_FOOT
		mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> BY_BICYCLE
		else -> BY_CAR
	}.mapNotNull(::named)

	/** The kind that OsmAnd's type is, by its key: supermarkets rather than groceries, which are more than that. */
	fun of(type: String): PlaceKind? = known.firstOrNull { it.kind.isJust(type) }?.kind
		?: known.firstOrNull { it.kind.mainType == type }?.kind

	/** The kinds that the text may be the beginning of, best known first: "phar". */
	fun begunBy(text: String): List<PlaceKind> {
		val typed = wordsOf(text).joinToString(" ")
		if (typed.length < LEAST_BEGINNING) {
			return emptyList()
		}
		return known.filter { entry -> entry.phrases.any { it.startsWith(typed) } }.map { it.kind }
	}

	/** The kind of which half a word or more is there: "cof", but "bar" is no bargain. */
	fun nearly(text: String): PlaceKind? {
		val typed = wordsOf(text).joinToString(" ")
		return if (typed.length < LEAST_BEGINNING) null
			else known.firstOrNull { entry -> entry.phrases.any { it.startsWith(typed) && it.length <= typed.length * 2 } }?.kind
	}

	/** The kind that the text may be a misspelling of: "resturants", "farmacy". For a text that is no name either. */
	fun misspelt(text: String): PlaceKind? {
		val typed = stem(text)
		val most = when {
			typed.length < 5 -> return null
			typed.length < 8 -> 1
			else -> 2
		}
		return byPhrase.entries.asSequence()
			.filter { abs(it.key.length - typed.length) <= most && it.key.length >= 5 }
			.map { it.value to distance(typed, it.key) }
			.filter { it.second <= most }
			.minByOrNull { it.second }?.first
	}

	private fun read(): List<Entry> = context.resources.openRawResource(R.raw.mine_kinds).bufferedReader().useLines { lines ->
		var heading = ""
		lines.map { it.trim() }.filter { it.isNotEmpty() && it[0] != '#' }.mapNotNull { line ->
			if (line[0] == '[') {
				heading = line.trim('[', ']')
				null
			} else {
				read(line.removePrefix("*"), heading, line[0] == '*')
			}
		}.toList()
	}

	private fun read(line: String, heading: String, isShown: Boolean): Entry {
		val parts = line.split('|').map { part -> part.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
		val title = parts[0].first()
		return Entry(PlaceKind(title, parts[1], parts.getOrElse(3) { emptyList() }, parts.getOrElse(4) { emptyList() }),
			(listOf(title) + parts[2]).map { wordsOf(it).joinToString(" ") }, heading, isShown)
	}

	/** The words of the text, each as if there were one of it: "Dry cleaners" and "dry cleaner" are the same, "fish & chips" too. */
	private fun stem(text: String): String = wordsOf(text).filter { it != "and" }.joinToString(" ") { word ->
		val one = when {
			word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
			LONG_PLURALS.any { word.endsWith(it) } -> word.dropLast(2)
			else -> word
		}
		if (one.length > 3 && one.endsWith('s')) one.dropLast(1) else one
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
		val LONG_PLURALS = listOf("ches", "shes", "ses", "xes", "zes")

		// What one stops for, by the titles in mine_kinds.txt
		val BY_CAR = listOf("Petrol stations", "EV charging", "Car parks", "Toilets", "Coffee", "Takeaways", "Restaurants", "Groceries")
		val BY_BICYCLE = listOf("Bike parking", "Bike shops", "Bike pumps", "Drinking water", "Coffee", "Groceries", "Toilets", "Pubs")
		val ON_FOOT = listOf("Coffee", "Groceries", "Toilets", "Drinking water", "Cash machines", "Pharmacies", "Restaurants", "Pubs")
	}
}
