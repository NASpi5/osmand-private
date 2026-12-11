package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.search.SearchUICore.SearchResultCollection
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.search.core.spatial.SpatialTextSearchAPI

/**
 * Searches the offline maps, starting at once: OsmAnd's own search page first waits 0.7 s after
 * every key. A new search stops the one before it.
 */
class PlaceFinder(private val app: OsmandApplication) {

	private var current: Search? = null

	/** Calls [onFound] on the UI thread with everything found so far, best first: see [NameRanking]. */
	fun find(text: String, around: LatLon, onFound: (results: List<SearchResult>, finished: Boolean) -> Unit) {
		cancel()
		val search = Search(NameRanking(text), onFound)
		current = search
		if (app.isApplicationInitializing) {
			// The maps are not open yet
			app.appInitializer.addOnFinishListener {
				app.runInUIThread { if (!search.cancelled) start(search, text, around) }
			}
		} else {
			start(search, text, around)
		}
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	private fun start(search: Search, text: String, around: LatLon) {
		val engine = app.searchUICore
		val core = engine.core
		engine.updateSearchEngine(around)
		core.updateSettings(core.searchSettings
			.setOriginalLocation(around)
			.setLangs(app.language, app.settings.MAP_PREFERRED_LOCALE.get(),
				app.settings.MAP_TRANSLITERATE_NAMES.get())
			.resetSearchTypes()
			.setEmptyQueryAllowed(false)
			.setSortByName(false)
			.setRadiusLevel(1))
		core.resetPhrase()
		core.search(text, false, search)
	}

	private inner class Search(
		private val ranking: NameRanking,
		private val onFound: (List<SearchResult>, Boolean) -> Unit
	) : ResultMatcher<SearchResult> {

		@Volatile
		var cancelled = false

		// Only the search thread touches these
		private var found: SearchResultCollection? = null
		private var fresh = ArrayList<SearchResult>()

		override fun publish(result: SearchResult): Boolean {
			when (result.objectType) {
				ObjectType.SEARCH_STARTED, ObjectType.FILTER_FINISHED, ObjectType.PARTIAL_LOCATION -> Unit
				ObjectType.SEARCH_API_REGION_FINISHED -> if (fresh.isNotEmpty()) {
					show(withFresh(result), false)
				}
				ObjectType.SEARCH_API_FINISHED -> if (fresh.isNotEmpty()) {
					found = withFresh(result)
					fresh = ArrayList()
					show(found, false)
				}
				ObjectType.SEARCH_FINISHED -> show(found, true)
				else -> fresh.add(result)
			}
			return !cancelled
		}

		override fun isCancelled(): Boolean = cancelled

		/** [marker] tells which of the engine's searches the fresh results came from. */
		private fun withFresh(marker: SearchResult): SearchResultCollection {
			val sorted = marker.`object` is SpatialTextSearchAPI
			val part = SearchResultCollection(marker.requiredSearchPhrase, sorted)
				.addSearchResults(fresh, !sorted, true)
			return found?.combineWithCollection(part, !sorted, true) ?: part
		}

		private fun show(collection: SearchResultCollection?, finished: Boolean) {
			val results = ranking.rank(collection?.visibleSpatialSearchResults?.toList().orEmpty())
			app.runInUIThread {
				if (!cancelled) {
					onFound(results, finished)
				}
			}
		}
	}
}
