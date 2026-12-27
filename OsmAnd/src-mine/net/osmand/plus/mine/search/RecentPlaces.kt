package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.data.Amenity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** A place, or a kind of places, that was looked for before: a row of the search page. */
class Recent(val result: SearchResult, val name: String, val detail: String)

/**
 * What was looked for before. OsmAnd's history can have a place three times: as it was found ("National Gallery"), as it
 * was tapped ("Art gallery National Gallery"), and as a route went there ("Destination"). Google Maps has it once, by
 * its name, with what and where it is.
 */
class RecentPlaces(private val app: OsmandApplication, private val online: OnlinePlaces) {

	/** The last ones first. For a point of a route also what routes went to. */
	@WorkerThread
	fun list(forRoute: Boolean): List<Recent> {
		val history = app.searchHistoryHelper
		val all = if (forRoute) history.getHistoryResults(null, true, false)
			else history.getHistoryResults(HistorySource.SEARCH, false, false)
		val rows = ArrayList<Recent>()
		for (result in all) {
			if (rows.size == MOST) {
				break
			}
			val recent = read(result)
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
		val entry = result.`object` as? HistoryEntry ?: result.relatedObject as? HistoryEntry
		if (entry == null || result.location == null) {
			return Recent(result, full, detail(item.typeName, item.address))
		}
		// OsmAnd calls whatever a route went to a destination, and not what it is
		val isPlain = result.`object` is HistoryEntry && entry.source == HistorySource.NAVIGATION
		val kind = (if (isPlain) entry.typeName ?: entry.name.typeName else item.typeName).orEmpty().trim()
		val name = if (kind.isNotEmpty() && full.startsWith("$kind ", ignoreCase = true)) full.substring(kind.length + 1).trim()
			else full
		// Made for this row alone: who takes the place has its name as well
		(result.`object` as? Amenity)?.name = name
		return Recent(result, name, detail(kind, online.find(entry.osmId)?.getAdditionalInfo(OnlinePlaces.ADDRESS) ?: item.address))
	}

	private fun detail(vararg parts: String?): String =
		parts.filter { !it.isNullOrBlank() }.distinct().joinToString(" · ")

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
			best.detail.ifEmpty { if (best === first) other.detail else first.detail })
	}

	private companion object {
		const val MOST = 30
		const val SAME_METRES = 200.0
	}
}
