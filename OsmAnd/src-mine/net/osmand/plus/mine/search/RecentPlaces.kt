package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** A place, a kind of places, or words that were looked for before: a row of the search page. */
class Recent(
	val result: SearchResult,
	val name: String,
	val detail: String,
	val time: Long = 0L,
	/** All that the history has of it. */
	val entries: List<SearchResult> = listOf(result),
	/** That of the place at Wikidata, if that is known: the Sagrada Família has more than one name. */
	val number: String? = null
) {
	/** The words of a search for more than one place. */
	val isWords: Boolean get() = result.`object` is PastSearch
}

/**
 * What was looked for before. OsmAnd's history can have a place three times: as it was found ("National Gallery"), as it
 * was tapped ("Art gallery National Gallery"), and as a route went there ("Destination"). Google Maps has it once, by
 * its name, with what and where it is. The words of searches for more than one place stand between the places. Home, work and the parked
 * car have cards of their own, and are no rows as well once a way has gone there.
 */
class RecentPlaces(private val app: OsmandApplication, private val online: OnlinePlaces, private val searches: RecentSearches,
	private val texts: RowTexts) {

	/** The last ones first. For a point of a route also what routes went to. [isAll]: however many there are. */
	@WorkerThread
	fun list(forRoute: Boolean, isAll: Boolean = false): List<Recent> {
		val most = if (isAll) Int.MAX_VALUE else MOST
		val places = places(forRoute, most)
		if (forRoute) {
			return places
		}
		val words = searches.list().map { Recent(result(it), it.text, "", it.time) }
		return (places + words).sortedByDescending { it.time }.take(most)
	}

	/** Takes it out of the history. */
	@WorkerThread
	fun remove(recent: Recent) {
		val words = recent.result.`object` as? PastSearch
		if (words != null) searches.remove(words.text) else app.searchHistoryHelper.remove(recent.entries)
	}

	private fun result(words: PastSearch): SearchResult = SearchResult().apply {
		objectType = ObjectType.SUGGESTION
		`object` = words
		localeName = words.text
	}

	private fun places(forRoute: Boolean, most: Int): List<Recent> {
		val history = app.searchHistoryHelper
		val all = if (forRoute) history.getHistoryResults(null, true, false)
			else history.getHistoryResults(HistorySource.SEARCH, false, false)
		val rows = ArrayList<Recent>()
		val own = SpecialPointType.values().mapNotNull { app.favoritesHelper.getSpecialPoint(it) }.map { LatLon(it.latitude, it.longitude) }
		for (result in all) {
			if (rows.size == most) {
				break
			}
			// What was written there once must not keep the page from opening ever again
			val recent = try {
				read(result)
			} catch (e: RuntimeException) {
				LOG.error("A place of the history cannot be read", e)
				continue
			}
			if (own.any { isOwn(recent, it) }) {
				continue
			}
			val before = rows.indexOfFirst { isSame(it, recent) }
			if (before < 0) {
				rows.add(recent)
			} else {
				rows[before] = both(rows[before], recent)
			}
		}
		return rows
	}

	private fun read(result: SearchResult): Recent {
		val item = QuickSearchListItem(app, result)
		val full = item.name.orEmpty().trim()
		val entry = item.historyEntry
		val time = entry?.lastAccessTime ?: 0L
		if (entry == null || result.location == null) {
			return Recent(result, full, detail(item.typeName, item.address), time)
		}
		val place = result.`object` as? Amenity
		if (place == null && result.`object` !is HistoryEntry) {
			// "10" of Downing Street
			return texts.describe(result).let { Recent(result, it.title, it.detail, time) }
		}
		// OsmAnd calls whatever a route went to a destination, and not what it is
		// And Abbey Road is a street, not the bridge that has its article
		val kind = (if (place != null && !entry.name.isAddress) placeKind(place) else entry.typeName ?: entry.name.typeName).orEmpty().trim()
		val said = entry.name.name.orEmpty().trim()
		val name = when {
			// Told apart when it was written: see SharedPlace.describe
			!entry.name.typeName.isNullOrEmpty() && said.isNotEmpty() -> said
			said.isNotEmpty() && full.endsWith(" $said") -> said
			else -> listOf(kind, place?.mainSubtype.orEmpty(), entry.typeName.orEmpty())
				.firstOrNull { it.isNotEmpty() && full.startsWith("$it ", ignoreCase = true) }?.let { full.substring(it.length + 1).trim() } ?: full
		}
		// Made for this row alone: who takes the place has its name as well
		place?.name = name
		val told = online.find(entry)
		return Recent(result, name, detail(kind.takeIf { it != name }, told?.getAdditionalInfo(OnlinePlaces.ADDRESS) ?: inOrder(item.address)), time,
			number = (place?.wikidata ?: told?.wikidata)?.ifEmpty { null })
	}

	/** OsmAnd writes "London, Downing Street 10" there. */
	private fun inOrder(address: String?): String? {
		val parts = address?.split(", ") ?: return null
		val (street, number) = HOUSE.matchEntire(parts.last())?.destructured ?: return address
		return listOfNotNull("$number $street", parts.first().takeIf { parts.size > 1 }).joinToString(", ")
	}

	private fun detail(vararg parts: String?): String =
		parts.filter { !it.isNullOrBlank() }.distinct().joinToString(" · ")

	/** What the cards call it, at the very spot. What somebody has looked for at their home by its address is not meant. */
	private fun isOwn(recent: Recent, at: LatLon): Boolean = recent.name in cards
		&& recent.result.location.let { it != null && MapUtils.getDistance(it, at) <= OWN_METRES }

	private val cards = setOf(R.string.mine_home, R.string.mine_work, R.string.mine_car).map { app.getString(it) }

	private fun isSame(a: Recent, b: Recent): Boolean {
		val here = a.result.location ?: return false
		val there = b.result.location ?: return false
		return MapUtils.getDistance(here, there) <= SAME_METRES && (a.name.equals(b.name, ignoreCase = true)
			|| a.name.endsWith(" " + b.name, ignoreCase = true) || b.name.endsWith(" " + a.name, ignoreCase = true))
	}

	/** One row for the two: by the shorter name, and with what the maps on the phone know of the place if either has that. */
	private fun both(first: Recent, other: Recent): Recent {
		val best = if (first.result.`object` is HistoryEntry && other.result.`object` !is HistoryEntry) other else first
		return Recent(best.result, if (other.name.length < first.name.length) other.name else first.name,
			best.detail.ifEmpty { if (best === first) other.detail else first.detail }, maxOf(first.time, other.time),
			first.entries + other.entries, first.number ?: other.number)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(RecentPlaces::class.java)
		const val MOST = 30
		const val SAME_METRES = 200.0
		const val OWN_METRES = 20.0
		/** "Downing Street 10", "Baker Street 221B", "Trafalgar Square 60-61". */
		val HOUSE = Regex("""(\D+) (\d+\w?(?:[-–/]\d+\w?)?)""")
	}
}
