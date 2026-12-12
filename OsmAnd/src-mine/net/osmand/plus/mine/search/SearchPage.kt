package net.osmand.plus.mine.search

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.search.ShowQuickSearchMode
import net.osmand.plus.search.history.SearchHistoryHelper
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** What the search page shows. */
class SearchPageState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var text by mutableStateOf(TextFieldValue())
	var results by mutableStateOf(emptyList<SearchResult>())
	var searching by mutableStateOf(false)
	var recents by mutableStateOf(emptyList<SearchResult>())
	var shortcuts by mutableStateOf(emptyList<Shortcut>())

	/** Home or work, while its place is being chosen: the next place tapped becomes it. */
	var choosing by mutableStateOf<Shortcut?>(null)

	/** Goes up when the list should start from the top again. */
	var listVersion by mutableIntStateOf(0)
}

/** Home or work, with its place once it has one. [hint] stands in the empty field while that is chosen. */
class Shortcut(val type: SpecialPointType, val title: String, val hint: String, val iconId: Int,
	val point: FavouritePoint?)

/** One line of results, as text. */
class ResultText(val title: String, val detail: String, val distance: String)

/** The full-screen search page: what the user types, what that finds, and what a tap on it does. */
class SearchPage(private val activity: MapActivity, private val mapSearch: MapSearch) {

	val state = SearchPageState()

	private val app = activity.getApp()
	private val finder = PlaceFinder(app)
	private val assist = SearchAssist()
	private val handler = Handler(Looper.getMainLooper())

	private val query: String get() = state.text.text

	private val view = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { SearchPageUi(this@SearchPage) }
	}

	private val searchTyped = Runnable { search(query, submitted = false) }
	private val hide = Runnable { view.visibility = View.GONE }

	private val closeOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = back()
	}

	private var keysTaken = false

	/**
	 * Keys the field did not take while the page is open, which OsmAnd would read as map shortcuts:
	 * S opens its own search, N its navigation. Characters go into the field instead.
	 */
	private val strayKeys = object : KeyEvent.Callback {
		override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
			when {
				keyCode == KeyEvent.KEYCODE_DEL -> setText(query.dropLast(1))
				keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> submit()
				event.isPrintingKey && event.unicodeChar != 0 -> setText(query + event.unicodeChar.toChar())
				else -> return false
			}
			return true
		}

		override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = isTyping(keyCode, event)

		override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean = isTyping(keyCode, event)

		override fun onKeyMultiple(keyCode: Int, count: Int, event: KeyEvent): Boolean = isTyping(keyCode, event)

		private fun isTyping(keyCode: Int, event: KeyEvent): Boolean = event.isPrintingKey
			|| keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_ENTER
			|| keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
	}

	fun attach() {
		activity.findViewById<ViewGroup>(android.R.id.content)
			.addView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
		activity.onBackPressedDispatcher.addCallback(activity, closeOnBack)
	}

	fun detach() {
		releaseKeys()
		finder.cancel()
		handler.removeCallbacksAndMessages(null)
		closeOnBack.remove()
		(view.parent as? ViewGroup)?.removeView(view)
	}

	/** Starts with the results of [text], if there is any. */
	fun open(text: String, night: Boolean) {
		handler.removeCallbacks(hide)
		state.night = night
		state.choosing = null
		if (text != query.trim()) {
			state.results = emptyList()
			setText(text)
		}
		loadSuggestions()
		view.visibility = View.VISIBLE
		// Keys go to the page from now on, not to the map behind it; the field then takes them
		view.requestFocus()
		takeKeys()
		state.open = true
		closeOnBack.isEnabled = true
	}

	/** Out of the choice of home or work first, then out of the page. */
	fun back() {
		if (state.choosing == null) {
			close()
		} else {
			state.choosing = null
			setText("")
		}
	}

	fun close() {
		releaseKeys()
		finder.cancel()
		handler.removeCallbacks(searchTyped)
		state.searching = false
		state.open = false
		closeOnBack.isEnabled = false
		AndroidUtils.hideSoftKeyboard(activity, view)
		handler.postDelayed(hide, EXIT_MILLIS)
	}

	private fun takeKeys() {
		app.keyEventHelper.setExternalCallback(strayKeys)
		keysTaken = true
	}

	// Only OsmAnd's screen for assigning keys sets a callback too, and it cannot be open at the same time
	private fun releaseKeys() {
		if (keysTaken) {
			keysTaken = false
			app.keyEventHelper.setExternalCallback(null)
		}
	}

	fun onTextEdited(text: TextFieldValue) {
		val changed = text.text != query
		state.text = text
		if (changed) {
			onQueryChanged()
		}
	}

	fun setText(text: String) {
		state.text = TextFieldValue(text, TextRange(text.length))
		onQueryChanged()
	}

	private fun onQueryChanged() {
		assist.onQueryEdited()
		handler.removeCallbacks(searchTyped)
		if (query.isBlank()) {
			finder.cancel()
			state.results = emptyList()
			state.searching = false
		} else {
			state.searching = true
			handler.postDelayed(searchTyped, TYPING_MILLIS)
		}
	}

	/** The search key of the keyboard: everything found goes on the map. */
	fun submit() {
		val text = query.trim()
		if (text.isNotEmpty()) {
			handler.removeCallbacks(searchTyped)
			assist.onSubmitted()
			// The space tells the engine that the last word is complete. A misspelling corrected while typing
			// stays corrected: the search of the correction may not have finished, and the key stops it
			search(assist.corrected ?: "$text ", submitted = true)
		}
	}

	private fun search(text: String, submitted: Boolean) {
		state.searching = true
		var first = true
		finder.find(text, mapCenter()) { results, finished ->
			// The old list stays until there is something to put in its place
			if (results.isNotEmpty() || finished) {
				// "Cafes" cannot be anyone's home
				state.results = if (state.choosing == null) results else results.filter(::isPlaceOrSuggestion)
				if (first) {
					first = false
					state.listVersion++
				}
			}
			if (finished) {
				state.searching = false
				val correction = assist.correction(results)
				if (correction != null) {
					search(correction, submitted)
				} else if (submitted && state.choosing == null) {
					showOnMap(text.trim(), results)
				}
			}
		}
	}

	private fun showOnMap(text: String, results: List<SearchResult>) {
		val best = results.firstOrNull { it.objectType != ObjectType.SUGGESTION } ?: return
		val places = results.mapNotNull { it.`object` as? Amenity }
		val isType = best.objectType == ObjectType.POI_TYPE
		val onlyMatch = NameRanking(text).onlyMatch(results)
		// Corrected spelling too: coming back from the map finds the list of these results as it was
		state.text = TextFieldValue(text, TextRange(text.length))
		when {
			isType && toFilter(best) != null -> open(best)
			onlyMatch != null -> open(onlyMatch)
			(isType || best.`object` is Amenity) && places.size > 1 -> {
				close()
				mapSearch.showPlaces(text, places)
			}
			// Not the type itself: without a filter, opening it would search for its name again
			isType -> results.firstOrNull { it.`object` is Amenity }?.let { open(it) }
			else -> open(best)
		}
	}

	fun open(result: SearchResult) {
		when (result.objectType) {
			ObjectType.SUGGESTION -> setText(result.localeName.trim())
			ObjectType.POI_TYPE -> openType(result)
			ObjectType.INDEX_ITEM -> (result.relatedObject as? IndexItem)?.let {
				DownloadValidationManager(app).startDownload(activity, it)
			}
			else -> {
				val choosing = state.choosing
				when {
					!isPlace(result) -> openFullSearch()
					choosing != null -> choose(choosing, result)
					else -> openPlace(result)
				}
			}
		}
	}

	private fun isPlace(result: SearchResult): Boolean =
		result.location != null && result.objectType?.hasLocation() == true

	private fun isPlaceOrSuggestion(result: SearchResult): Boolean =
		isPlace(result) || result.objectType == ObjectType.SUGGESTION

	/** Makes the place home or work. */
	private fun choose(shortcut: Shortcut, result: SearchResult) {
		val name = QuickSearchListItem.getPointDescriptionObject(app, result).first.name
		app.favoritesHelper.setSpecialPoint(result.location, shortcut.type, name)
		state.choosing = null
		setText("")
		loadSuggestions()
	}

	private fun openType(result: SearchResult) {
		val filter = toFilter(result)
		if (filter != null) {
			close()
			app.searchHistoryHelper.selectSearchResult(result)
			// "Cafes in Camden" has Camden as its reference
			mapSearch.showType(QuickSearchListItem.getName(app, result), filter,
				result.spatialResult?.referenceObject?.location)
		} else {
			// A brand, for example: its places by name
			setText(result.localeName.trim())
			submit()
		}
	}

	private fun toFilter(result: SearchResult): PoiUIFilter? = when (val type = result.`object`) {
		is PoiUIFilter -> type
		is AbstractPoiType -> PoiUIFilter(type, app, "")
		else -> null
	}

	private fun openPlace(result: SearchResult) {
		val description = QuickSearchListItem.getPointDescriptionObject(app, result)
		val history = SearchHistoryHelper.createHistoryObject(description.second, result)
		close()
		mapSearch.clear()
		app.settings.setMapLocationToShow(result.location.latitude, result.location.longitude,
			result.preferredZoom, description.first, true, history)
		activity.readLocationToShow()
	}

	fun open(shortcut: Shortcut) {
		val point = shortcut.point
		if (point == null) {
			state.choosing = shortcut
			return
		}
		close()
		mapSearch.clear()
		app.settings.setMapLocationToShow(point.latitude, point.longitude, PLACE_ZOOM,
			point.getPointDescription(app), false, point)
		activity.readLocationToShow()
	}

	/** OsmAnd's own search page has more: addresses step by step, coordinates, history. */
	fun openFullSearch() {
		val text = query
		close()
		mapSearch.clear()
		val center = app.osmandMap.mapView.rotatedTileBox.centerLatLon
		activity.fragmentsHelper.showQuickSearch(ShowQuickSearchMode.NEW, text.isEmpty(), text, center)
	}

	fun describe(result: SearchResult): ResultText {
		val item = QuickSearchListItem(app, result)
		val detail = listOf(item.typeName, item.address)
			.filter { !it.isNullOrBlank() }
			.joinToString(" · ")
		val from = app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) } ?: mapCenter()
		val distance = result.location
			?.takeIf { isPlace(result) }
			?.let { OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(from, it).toFloat(), app) }
		return ResultText(item.name.orEmpty(), detail, distance.orEmpty())
	}

	fun icon(result: SearchResult) = QuickSearchListItem.getIcon(app, result)

	/** How many of the results have a place on the map as a pin. */
	fun pinCount(): Int = state.results.count { it.`object` is Amenity }

	private fun loadSuggestions() {
		val favorites = app.favoritesHelper
		state.shortcuts = listOf(
			Shortcut(SpecialPointType.HOME, app.getString(R.string.mine_home), app.getString(R.string.mine_home_address),
				R.drawable.ic_action_home_dark, favorites.getSpecialPoint(SpecialPointType.HOME)),
			Shortcut(SpecialPointType.WORK, app.getString(R.string.mine_work), app.getString(R.string.mine_work_address),
				R.drawable.ic_action_work, favorites.getSpecialPoint(SpecialPointType.WORK)))
		// Reads the history database
		Thread {
			val recents = app.searchHistoryHelper.getHistoryResults(HistorySource.SEARCH, false, false)
				.take(MAX_RECENTS)
			app.runInUIThread { state.recents = recents }
		}.start()
	}

	private fun mapCenter(): LatLon = app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }

	private companion object {
		const val TYPING_MILLIS = 120L
		const val EXIT_MILLIS = 250L
		const val MAX_RECENTS = 30
		const val PLACE_ZOOM = 16
	}
}
