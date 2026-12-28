package net.osmand.plus.mine.search

import net.osmand.data.LatLon
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/**
 * One of the [KnownPlaces], as a row of the list. Of its place it has no more than a row tells: once it is tapped, that is looked up
 * on its map. [fame]: as [fameOf] has it, and for a town by its size.
 */
internal class KnownPlace(phrase: SearchPhrase, val fame: Int) : SearchResult(phrase) {

	/** The words of each name that it goes by here. */
	val names: List<List<String>> by lazy {
		(listOf(localeName) + otherNames.orEmpty() + namesWithoutTown(this)).map(::coreOf).filter { it.isNotEmpty() }.distinct()
	}

	/** How likely it is meant by somebody around there. Nothing or less, and hardly anybody there thinks of it. */
	fun weightAt(around: LatLon): Double = fame - MapUtils.getDistance(location, around) / METRES_OF_FAME

	private companion object {
		/** So much farther away a place has to be one point better known. */
		const val METRES_OF_FAME = 50.0
	}
}

/**
 * What people look for most by its name, all of it in memory: towns and the parts of them, stations, airports, and what has an
 * article that is read, on the maps around here. The list has these with the key that is pressed, where a search of the maps takes
 * some tenths of a second. And a misspelt name is compared with these as a whole, where the maps know single words.
 */
internal class KnownPlaces(private val all: List<KnownPlace>) {

	/** By the first letter of each word of their names, and by the first two. */
	private val byStart = HashMap<String, ArrayList<KnownPlace>>()

	val size: Int get() = all.size

	init {
		for (place in all) {
			place.names.asSequence().flatten().flatMapTo(HashSet()) { listOf(it.take(1), it.take(LETTERS)) }
				.forEach { start -> byStart.getOrPut(start) { ArrayList() }.add(place) }
		}
	}

	/** Those with that name, or with one that it is the beginning of: first what begins with it, and the best known around there before others. */
	fun named(name: String, around: LatLon): List<SearchResult> {
		val ranking = NameRanking(name)
		val (begun, others) = byStart[ranking.longest.take(LETTERS)].orEmpty().filter { place -> place.names.any(ranking::fits) }
			.partition { place -> place.names.any(ranking::begins) }
		return (inOrder(begun, around) + inOrder(others, around)).take(MOST)
	}

	/**
	 * The name that is meant, if this one is misspelt: that of something around there which is written or said much like it, with the fewest
	 * slips, and of several with as many that of the best known. Null if there is none, or if something there is called just that.
	 */
	fun nearly(name: String, around: LatLon): String? {
		val words = coreOf(name)
		if (words.sumOf { it.length } < LEAST_LETTERS) {
			return null
		}
		val ranking = NameRanking(name)
		val misspelling = Misspelling(words)
		var best: List<String>? = null
		var fewest = Int.MAX_VALUE
		var most = 0.0
		for (place in all) {
			for (other in place.names) {
				val slips = misspelling.slipsTo(other) ?: continue
				if (slips > fewest || MapUtils.getDistance(place.location, around) > AROUND_METRES) {
					continue
				}
				if (ranking.isNamed(other)) {
					return null
				}
				val weight = place.weightAt(around)
				if (slips < fewest || weight > most) {
					best = other
					fewest = slips
					most = weight
				}
			}
		}
		return best?.joinToString(" ")
	}

	private fun inOrder(places: List<KnownPlace>, around: LatLon): List<SearchResult> =
		places.map { it to it.weightAt(around) }.sortedByDescending { it.second }.map { it.first }

	private companion object {
		const val LETTERS = 2
		/** More than anybody looks through before the maps have told the rest. */
		const val MOST = 40
		/** Fewer are like too many names. */
		const val LEAST_LETTERS = 5
		const val AROUND_METRES = 60_000.0
	}
}
