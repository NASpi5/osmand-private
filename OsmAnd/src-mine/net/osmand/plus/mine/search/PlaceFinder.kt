package net.osmand.plus.mine.search

import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.search.QuickSearchHelper
import net.osmand.search.core.spatial.SpatialTextSearchAPI

/**
 * Searches the offline maps, starting at once: OsmAnd's own search page first waits 0.7 s after
 * every key. A new search stops the one before it. The search itself is [PlaceSearch], for the text as it is [spelledOut].
 */
class PlaceFinder(private val app: OsmandApplication, kinds: PlaceKinds, known: KnownMaps) {

	private val search = PlaceSearch(kinds, { name, around -> known.places.nearly(name, around) }) { block -> app.runInUIThread { block() } }.apply {
		nameOf = { part ->
			when (part) {
				is QuickSearchHelper.SearchIndexItemApi -> "regions"
				is QuickSearchHelper.SearchFavoriteAPI -> "favourites"
				is QuickSearchHelper.SearchFavoriteCategoryAPI -> "favourite groups"
				is QuickSearchHelper.SearchWptAPI -> "waypoints"
				is QuickSearchHelper.SearchGpxAPI -> "tracks"
				is QuickSearchHelper.SearchHistoryAPI -> "history"
				is SpatialTextSearchAPI -> "maps"
				else -> null
			}
		}
	}

	// The search that waits for the maps to be opened
	private var waiting: Any? = null

	/**
	 * Calls [onFound] on the UI thread with everything found so far, best first: see [NameRanking].
	 * [typing]: the search key was not pressed, and [corrects]: see [PlaceSearch.find].
	 */
	fun find(text: String, around: LatLon, typing: Boolean = false, corrects: Boolean = true, onFound: (Found) -> Unit) {
		cancel()
		if (app.isApplicationInitializing) {
			val ticket = Any()
			waiting = ticket
			app.appInitializer.addOnFinishListener {
				app.runInUIThread {
					if (waiting === ticket) {
						waiting = null
						start(text, around, typing, corrects, onFound)
					}
				}
			}
		} else {
			start(text, around, typing, corrects, onFound)
		}
	}

	/** While somebody is still looking for the first letter: see [PlaceSearch.WARM_UP]. What is typed then stops it. */
	fun warmUp(around: LatLon) {
		if (!search.isWarm) {
			find(PlaceSearch.WARM_UP, around, typing = true) { }
		}
	}

	fun cancel() {
		waiting = null
		search.cancel()
	}

	private fun start(text: String, around: LatLon, typing: Boolean, corrects: Boolean, onFound: (Found) -> Unit) {
		val engine = app.searchUICore
		engine.updateSearchEngine(around)
		val languages = NameLanguages(app.language, app.settings.MAP_PREFERRED_LOCALE.get(),
			app.settings.MAP_TRANSLITERATE_NAMES.get())
		search.find(engine.core, spelledOut(text), around, languages, typing, corrects, onFound)
	}
}
