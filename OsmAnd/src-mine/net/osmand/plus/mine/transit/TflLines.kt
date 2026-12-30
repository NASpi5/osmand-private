package net.osmand.plus.mine.transit

import net.osmand.plus.mine.search.Misspelling
import net.osmand.plus.mine.search.wordsOf
import java.io.BufferedReader

/** A line of London's public transport. [one] and [other]: where it goes, the one way and the other. */
class TransitLine(val id: String, val name: String, val mode: String, val one: String, val other: String) {

	/** "Victoria line", "Bus 24". */
	val title: String get() = lineTitle(name, mode)

	val isBus: Boolean get() = mode == "bus"
}

/** A line that a text names. [isMeant]: it does so in full, and hardly anything else goes by that. The search key opens it then. */
class NamedLine(val line: TransitLine, val isMeant: Boolean)

/** How all of the lines run, which is a thing to look for as well. */
object AllLines

/** The lines and the buses of London by name and number, from a list that comes with the app: res-mine/raw/mine_lines.txt. */
class TflLines(private val open: () -> BufferedReader) {

	private val all: Map<String, TransitLine> by lazy {
		open().use { reader ->
			reader.readLines().filter { it.isNotEmpty() && !it.startsWith('#') }.map { it.split('|') }.filter { it.size == FIELDS }
				.associate { (id, name, mode, one, other) -> id to TransitLine(id, name, mode, one, other) }
		}
	}

	/** Those with a name, by its words. The rest has numbers, and goes by these. */
	private val named: List<Pair<List<String>, TransitLine>> by lazy { all.values.filter { line -> line.name.none(Char::isDigit) }.map { wordsOf(it.name) to it } }

	/** By what TfL calls it: "hammersmith-city", "n29". */
	fun find(id: String): TransitLine? = all[id]

	/** The lines that are meant by what somebody types, or may be once there is more of it: the most likely one first. */
	fun of(text: String): List<NamedLine> {
		val isComplete = text.endsWith(' ')
		val words = wordsOf(text).filter { it != "and" }.dropLastWhile { it in ABOUT_IT }.let { words -> words.dropWhile { it in ARTICLES }.ifEmpty { words } }
		return if (words.isEmpty() || words.size > MOST_WORDS) emptyList() else byNumber(words, isComplete) ?: byName(words, isComplete)
	}

	/** "Tube status", "train delays": it is about all of them. */
	fun areAllMeant(text: String): Boolean {
		val words = wordsOf(text).filter { it !in ARTICLES && it != "and" }
		return words.size in 2..MOST_WORDS && words.any { it in SOME_LINES } && words.any { it in STATES || it in LINE_WORDS } && words.all { it in SOME_LINES || it in STATES || it in LINE_WORDS }
	}

	/** Null if the text has no number of a bus. */
	private fun byNumber(words: List<String>, isComplete: Boolean): List<NamedLine>? {
		val rest = words.filter { it !in BUS_WORDS && it !in COUNTS }
		// "sl 8" is SL8
		val said = rest.joinToString("").takeIf { (rest.size == 1 || rest.size == 2 && rest[0].none(Char::isDigit)) && NUMBER.matches(it) } ?: return null
		// And so is "superloop 8". The 24 goes at night as well, and there is no N24
		val letters = words.firstNotNullOfOrNull { LETTERS[it] }?.takeIf { said.all(Char::isDigit) }
		val number = if (letters == null || letters == NIGHT && letters + said !in all) said else letters + said
		val isSaid = words.any { it in BUS_WORDS }
		val same = all[number]
		val longer = if (!isSaid || isComplete) emptyList() else all.values.filter { it !== same && it.id.startsWith(number) && it.name.any(Char::isDigit) }
		// "Number 11" is in Downing Street
		return (listOfNotNull(same?.let { NamedLine(it, isSaid || rest.size == words.size && isOnlyBus(number)) }) + longer.map { NamedLine(it, false) }).take(MOST)
	}

	private fun byName(words: List<String>, isComplete: Boolean): List<NamedLine> {
		if (words.dropLastWhile { it in LINE_WORDS } == OVERGROUND) {
			return named.filter { it.second.mode == OVERGROUND.single() }.map { NamedLine(it.second, false) }
		}
		val name = words.dropLastWhile { it in LINE_WORDS || it in TUBE_WORDS }
		val isLine = words.drop(name.size).any { it in LINE_WORDS }
		val isSaid = name.size < words.size
		if (name.isEmpty()) {
			return emptyList()
		}
		(OTHER_NAMES[name.joinToString(" ")] ?: LINE_NAMES[name.joinToString(" ")]?.takeIf { isLine })?.let { all[it] }?.let { return listOf(NamedLine(it, true)) }
		named.firstOrNull { it.first == name }?.second?.let { line ->
			// Victoria is a station of the Tube, and Victoria line is none
			return if (isLine || isSaid && line.id !in STATIONS || line.id in ONLY_LINES) listOf(NamedLine(line, true))
				else if (line.id in OTHER_THINGS) emptyList() else listOf(NamedLine(line, false))
		}
		if (!isSaid && !isComplete && name.size > 1 && LINE_WORDS.any { it.startsWith(name.last()) }) {
			// "victoria l"
			val before = name.dropLast(1)
			(named.firstOrNull { it.first == before }?.second ?: LINE_NAMES[before.joinToString(" ")]?.let(all::get))?.let { return listOf(NamedLine(it, false)) }
		}
		if (!isSaid && !isComplete) {
			// "bakerl", "hammersmith c"
			val typed = name.joinToString(" ")
			return named.filter { (own, line) -> line.id !in OTHER_THINGS && own.joinToString(" ").startsWith(typed) && typed.length >= maxOf(LEAST, own.dropLast(1).sumOf { it.length + 1 } + 1) }
				.map { NamedLine(it.second, false) }
		}
		if (!isLine) {
			return emptyList()
		}
		// "picadilly line"
		val typed = Misspelling(name, emptySet())
		val near = named.mapNotNull { (own, line) -> typed.slipsTo(own)?.let { line to it } }
		val least = near.minOfOrNull { it.second }
		return near.singleOrNull { it.second == least }?.let { listOf(NamedLine(it.first, true)) }.orEmpty()
	}

	/** Not half of a postcode or a road as well: N1, E3, SL8, A10. */
	private fun isOnlyBus(number: String): Boolean {
		val area = number.takeWhile { !it.isDigit() }
		return area.isEmpty() || number.drop(area.length).toInt() > (DISTRICTS[area] ?: return false)
	}

	companion object {
		/** Of all the lines that go by these there is a page. */
		val MODES = setOf("bus", "tube", "overground", "dlr", "elizabeth-line", "tram", "river-bus")

		private const val FIELDS = 5
		private const val MOST_WORDS = 5
		private const val MOST = 3
		/** So many letters of a name tell which one it is. */
		private const val LEAST = 5
		private val NUMBER = Regex("[a-z]{0,2}\\d{1,3}")
		private val ARTICLES = setOf("the", "london")
		/** What somebody wants to know of a line is on its page. */
		private val ABOUT_IT = setOf("status", "service", "times", "timetable", "stops", "map", "today", "now")
		private val BUS_WORDS = setOf("bus", "buses", "route", "superloop", "boat")
		/** They say no more than that a number follows. */
		private val COUNTS = setOf("number", "no", "night", "river")
		/** What the numbers begin with of those that are called by a word. */
		private const val NIGHT = "n"
		private val LETTERS = mapOf("superloop" to "sl", "night" to NIGHT, "river" to "rb", "boat" to "rb")
		private val LINE_WORDS = setOf("line", "lines")
		private val TUBE_WORDS = setOf("tube", "underground", "train", "trains")
		private val SOME_LINES = TUBE_WORDS + setOf("tfl", "rail")
		private val STATES = setOf("status", "service", "services", "delay", "delays", "disruption", "disruptions", "closure", "closures", "problems", "strike", "strikes")
		private val OVERGROUND = listOf("overground")
		/** How far the postcodes of an area go. Of an area that is not here there are none in London, but other things go by its letter: K2, U2. RB is a boat, and nothing else. */
		private val DISTRICTS = mapOf("n" to 22, "sl" to 9, "el" to 0, "rb" to 0)

		/** Nothing else is called that. */
		private val ONLY_LINES = setOf("bakerloo", "hammersmith-city", "waterloo-city", "suffragette")
		/** Streets, shops and stations are, or it is a word like any other. */
		private val OTHER_THINGS = setOf("victoria", "piccadilly", "central", "northern", "circle", "district", "metropolitan", "liberty", "weaver", "elizabeth")
		private val STATIONS = setOf("victoria", "piccadilly", "metropolitan")
		private val OTHER_NAMES = mapOf("docklands light railway" to "dlr", "croydon tram" to "tram", "croydon trams" to "tram", "crossrail" to "elizabeth")
		/** What people call a line, and only with that word behind it. */
		private val LINE_NAMES = mapOf("met" to "metropolitan", "hammersmith" to "hammersmith-city", "h c" to "hammersmith-city", "waterloo" to "waterloo-city",
			"lizzie" to "elizabeth", "liz" to "elizabeth", "queen elizabeth" to "elizabeth", "goblin" to "suffragette", "east london" to "windrush", "north london" to "mildmay")
	}
}
