package net.osmand.plus.mine.search

import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication

/**
 * Searches the offline maps, starting at once: OsmAnd's own search page first waits 0.7 s after
 * every key. A new search stops the one before it. The search itself is [PlaceSearch].
 */
class PlaceFinder(private val app: OsmandApplication) {

	private val search = PlaceSearch { block -> app.runInUIThread { block() } }

	// The search that waits for the maps to be opened
	private var waiting: Any? = null

	/**
	 * Calls [onFound] on the UI thread with everything found so far, best first: see [NameRanking].
	 * [typing]: the search key was not pressed, see [PlaceSearch.find].
	 */
	fun find(text: String, around: LatLon, typing: Boolean = false, onFound: (Found) -> Unit) {
		cancel()
		if (app.isApplicationInitializing) {
			val ticket = Any()
			waiting = ticket
			app.appInitializer.addOnFinishListener {
				app.runInUIThread {
					if (waiting === ticket) {
						waiting = null
						start(text, around, typing, onFound)
					}
				}
			}
		} else {
			start(text, around, typing, onFound)
		}
	}

	fun cancel() {
		waiting = null
		search.cancel()
	}

	private fun start(text: String, around: LatLon, typing: Boolean, onFound: (Found) -> Unit) {
		val engine = app.searchUICore
		engine.updateSearchEngine(around)
		val languages = NameLanguages(app.language, app.settings.MAP_PREFERRED_LOCALE.get(),
			app.settings.MAP_TRANSLITERATE_NAMES.get())
		search.find(engine.core, text, around, languages, typing, onFound)
	}
}
