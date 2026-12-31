package net.osmand.plus.mine.saved

import androidx.annotation.WorkerThread
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.RotatedTileBox
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.mine.place.placeSavedWith
import net.osmand.plus.mine.search.Misspelling
import net.osmand.plus.mine.search.NameRanking
import net.osmand.plus.mine.search.PlaceKinds
import net.osmand.plus.mine.search.coreOf
import net.osmand.plus.mine.search.wordsAnew
import java.util.concurrent.ConcurrentHashMap

/**
 * Which of all saved places are asked for: those that have the [text] in what is known of them, that are in the [list] (OsmAnd's name for its group), of that
 * [kind], and with [isInView] on the part of the map that is to be seen.
 */
data class SavedWish(val text: String = "", val list: String? = null, val kind: String? = null, val isInView: Boolean = false) {

	/** Nothing is asked for. */
	val isEmpty: Boolean get() = text.isBlank() && list == null && kind == null && !isInView
}

/** A saved place among those asked for, and its list. */
class SavedFound(val place: SavedPlace, val list: SavedList)

/** Finds saved places in all of the [lists]. What a place is was saved with it, so the maps are not asked. [before]: the one for the lists as they were until now. */
internal class SavedSearch(val lists: List<SavedList>, private val rows: SavedRows, private val kinds: PlaceKinds, before: SavedSearch?) {

	/** The rows that were made, by their places: what was read for one stays there when a place is changed or removed. */
	private val made: MutableMap<Any, SavedPlace> = ConcurrentHashMap(before?.made.orEmpty())

	/** [name]: its words, and [more]: those of its kind, its address, its list and the note on it. */
	private inner class Entry(val point: FavouritePoint, val list: SavedList, val place: Amenity?, val kind: String, val name: List<String>, val more: List<String>) {
		/** One for all answers: what is read of the place for its row stays there with the next letter. */
		val found by lazy { SavedFound(rows.keyOf(point).let { key -> rows.of(point, made[key]).also { made[key] = it } }, list) }
	}

	private val entries by lazy { lists.flatMap { list -> list.points.map { entry(it, list) } } }

	/** The kinds of places that are there, what most of them are first. */
	val kindsThere: List<String> by lazy {
		entries.filter { it.kind.isNotEmpty() }.groupingBy { it.kind }.eachCount().entries
			.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
	}

	private fun entry(point: FavouritePoint, list: SavedList): Entry {
		val place = placeSavedWith(point)
		val kind = place?.let(::placeKind).orEmpty()
		return Entry(point, list, place, kind, coreOf(point.name), wordsAnew("$kind ${point.address.orEmpty()} ${point.description.orEmpty()} ${list.name}"))
	}

	/** Those that are called so first, then those of which it is said, each from the nearest on. Names with a slip in them count if there is no other. */
	@WorkerThread
	fun find(wish: SavedWish, map: RotatedTileBox): List<SavedFound> {
		val asked = entries.filter {
			(wish.list == null || it.list.id == wish.list) && (wish.kind == null || it.kind == wish.kind)
					&& (!wish.isInView || map.containsLatLon(it.point.latitude, it.point.longitude))
		}
		val typed = coreOf(wish.text)
		val found = if (typed.isEmpty()) asked.map { it to 0 } else {
			val ranking = NameRanking(wish.text)
			val kind = kinds.wanted(wish.text)
			asked.mapNotNull { entry ->
				when {
					ranking.begins(entry.name) -> 0
					ranking.fits(entry.name) -> 1
					kind != null && entry.place?.let(kind::accepts) == true || ranking.fits(entry.name + entry.more) -> 2
					else -> null
				}?.let { entry to it }
			}.ifEmpty { asked.filter { isMeant(typed, it.name) }.map { it to 0 } }
		}
		// One that is in several lists has a note in each, and may go by one of these only. Two of the same list are two places: "Night 1" and "Night 2" of a camp
		val lists = HashMap<Any, String>()
		return found.map { (entry, rank) -> entry.found to rank }.sortedWith(compareBy({ it.second }, { it.first.place.metres })).map { it.first }
			.filter { row -> row.place.point.let { lists.getOrPut(savedAs(it)) { it.category } == it.category } }
	}

	/** Each word that was typed is one of the name's with a slip in it. */
	private fun isMeant(typed: List<String>, name: List<String>): Boolean = typed.all { word ->
		val slip = Misspelling(listOf(word), emptySet())
		name.any { slip.slipsTo(listOf(it)) != null }
	}
}
