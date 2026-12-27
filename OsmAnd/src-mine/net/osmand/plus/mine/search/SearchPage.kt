package net.osmand.plus.mine.search

import android.Manifest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.SpecialPointType
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.R
import net.osmand.plus.mine.engine.EngineReport
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.search.ShowQuickSearchMode
import net.osmand.plus.search.history.SearchHistoryHelper
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import java.io.IOException

/** What the search page shows. */
class SearchPageState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var text by mutableStateOf(TextFieldValue())
	var results by mutableStateOf(emptyList<SearchResult>())
	var searching by mutableStateOf(false)

	/** The corrected spelling that the results were found by, or null: they were found by the text itself. */
	var corrected by mutableStateOf<String?>(null)
	var recents by mutableStateOf(emptyList<SearchResult>())
	var shortcuts by mutableStateOf(emptyList<Shortcut>())

	/** Home or work, while its place is being chosen: the next place tapped becomes it. */
	var choosing by mutableStateOf<Shortcut?>(null)

	/**
	 * A point that OsmAnd's directions ask for (a route's start, its end, a stop on the way; home or work from
	 * there), while its place is being chosen.
	 */
	var routePoint by mutableStateOf<PointType?>(null)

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
	private val lastFix = LastFix(app)
	// The search that is under way: what an online answer that comes late is told by
	@Volatile
	private var searching: Any? = null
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
		lastFix.attach()
	}

	fun detach() {
		lastFix.detach()
		releaseKeys()
		stopSearch()
		handler.removeCallbacksAndMessages(null)
		closeOnBack.remove()
		(view.parent as? ViewGroup)?.removeView(view)
	}

	/**
	 * Starts with the results of [text], if there is any. For a [point] of a route the next place tapped is
	 * where the route starts, ends or stops, as in Google Maps: OsmAnd has a sheet of its own for that, which
	 * leads to its own search page. Home and work are asked for from there as well.
	 */
	fun open(text: String, night: Boolean, point: PointType? = null) {
		handler.removeCallbacks(hide)
		state.night = night
		state.choosing = null
		state.routePoint = point
		if (text != query.trim()) {
			state.results = emptyList()
			state.corrected = null
			setText(text)
		}
		loadSuggestions()
		view.visibility = View.VISIBLE
		// Keys go to the page from now on, not to the map behind it; the field then takes them
		view.requestFocus()
		takeKeys()
		state.open = true
		closeOnBack.isEnabled = true
		if (point != null) {
			LOG.info("Search page: opened for a point of a route, $point")
		}
	}

	/** What stands in the empty field: what is being chosen, if anything is. */
	fun hint(): String = state.choosing?.hint ?: app.getString(when (state.routePoint) {
		PointType.START -> R.string.mine_choose_start
		PointType.TARGET -> R.string.mine_choose_destination
		PointType.INTERMEDIATE -> R.string.mine_add_stop
		PointType.HOME -> R.string.mine_home_address
		PointType.WORK -> R.string.mine_work_address
		else -> R.string.mine_search_here
	})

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
		stopSearch()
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
		handler.removeCallbacks(searchTyped)
		if (query.isBlank()) {
			stopSearch()
			state.results = emptyList()
			state.corrected = null
			state.searching = false
		} else {
			// The list follows the typing at once: its rows that fit the new text go first, until the search
			// has its say
			state.results = NameRanking(query).let { ranking -> state.results.sortedBy { !ranking.fits(it) } }
			state.searching = true
			handler.postDelayed(searchTyped, TYPING_MILLIS)
		}
	}

	/** The search key of the keyboard: everything found goes on the map. */
	fun submit() {
		val text = query.trim()
		if (text.isNotEmpty()) {
			handler.removeCallbacks(searchTyped)
			// The space tells the engine that the last word is complete
			search("$text ", submitted = true)
		}
	}

	/** True while the next place tapped is not opened but taken: as home, as work, as a point of a route. */
	val isChoosing: Boolean get() = state.choosing != null || state.routePoint != null

	private fun stopSearch() {
		searching = null
		finder.cancel()
	}

	/**
	 * The maps on the phone are searched, and with the online search switched on the world as well: what
	 * the phone finds shows at once, and what comes from online joins it, see [merged].
	 */
	private fun search(text: String, submitted: Boolean) {
		state.searching = true
		var first = true
		var firstMillis = -1L
		val ticket = Any()
		searching = ticket
		val began = SystemClock.elapsedRealtime()
		val around = origin()
		var found: Found? = null
		// Null while the online search is out
		var online: List<SearchResult>? =
			if (OnlineSearch.isOn(app) && text.trim().length >= OnlineSearch.LEAST_LETTERS) null else emptyList()
		var told = false
		fun show() {
			val offline = found
			val searched = (offline?.searched ?: text).trim()
			val finished = offline?.finished == true && online != null
			val results = merged(searched, offline?.results.orEmpty(), online.orEmpty())
			// The old list stays until there is something to put in its place
			if (results.isNotEmpty() || finished) {
				// "Cafes" cannot be anyone's home, nor where a route ends
				state.results = if (isChoosing) results.filter(::isPlaceOrSuggestion) else results
				state.corrected = searched.takeIf { offline?.corrected == true && state.results.isNotEmpty() }
				if (first) {
					first = false
					state.listVersion++
				}
				if (firstMillis < 0 && results.isNotEmpty()) {
					firstMillis = SystemClock.elapsedRealtime() - began
				}
			}
			if (offline != null && offline.finished && !told) {
				told = true
				// Never the text itself: the log may be handed on
				val line = "${text.trim().length} letters searched in ${offline.millis} ms, ${offline.results.size} found" +
					(if (offline.corrected) ", spelling corrected" else "") +
					// What the wait felt like: when the list first had something in it
					if (firstMillis >= 0) ", the first after $firstMillis ms" else ""
				LOG.info("Search page: $line")
				LOG.info("Search page: parts ${offline.parts}")
				EngineReport.onSearch(line)
			}
			if (finished) {
				state.searching = false
				if (submitted && !isChoosing) {
					showOnMap(searched, results)
				} else if (submitted && state.routePoint != null) {
					// The search key takes the place that was typed by its full name; of several, one is tapped
					NameRanking(searched).onlyMatch(results)?.let { open(it) }
				}
			}
		}
		finder.find(text, around, typing = !submitted) {
			found = it
			show()
		}
		if (online == null) {
			findOnline(text, around, ticket, wait = !submitted) {
				online = it
				show()
			}
		}
	}

	/**
	 * Asks the online search on a thread of its own, and hands what it found to [onFound] on the UI thread,
	 * unless another search has begun by then. While a text is typed it waits a moment first: a key that
	 * follows makes the question idle, and it is not sent. Without an answer the list is the phone's own.
	 */
	private fun findOnline(text: String, around: LatLon, ticket: Any, wait: Boolean, onFound: (List<SearchResult>) -> Unit) {
		val language = app.language.orEmpty()
		Thread({
			val began = SystemClock.elapsedRealtime()
			var places = emptyList<OnlinePlace>()
			var outcome = "nothing asked, the text went on"
			try {
				if (wait) {
					Thread.sleep(ONLINE_WAIT_MILLIS)
				}
				if (searching === ticket) {
					places = OnlineSearch.find(text, around, language)
					outcome = "${places.size} found"
				}
			} catch (e: IOException) {
				outcome = "no answer (${e.javaClass.simpleName})"
			} catch (e: InterruptedException) {
				outcome = "stopped"
			}
			val millis = SystemClock.elapsedRealtime() - began
			app.runInUIThread {
				if (searching === ticket) {
					// Never the text itself: the log may be handed on
					LOG.info("Search page: online search, $outcome in $millis ms")
					onFound(places.map(::toResult))
				}
			}
		}, "MapsandOnlineSearch").start()
	}

	private fun toResult(place: OnlinePlace): SearchResult = SearchResult().apply {
		objectType = ObjectType.LOCATION
		`object` = place
		localeName = place.name
		location = place.location
		preferredZoom = place.zoom
	}

	/**
	 * The phone's results and the online ones in one list. A postcode typed in full goes first. Then what the
	 * phone found by its name, which is there at once and has all that OsmAnd's maps know of a place; then the
	 * online places that the phone has not found itself; then the rest of the phone's.
	 */
	private fun merged(text: String, offline: List<SearchResult>, online: List<SearchResult>): List<SearchResult> {
		if (online.isEmpty()) {
			return offline
		}
		val ranking = NameRanking(text)
		val (fitting, rest) = offline.partition { it.objectType == ObjectType.SUGGESTION || ranking.fits(it) }
		val fresh = online.filter { place ->
			offline.none { known ->
				val at = known.location
				at != null && isPlace(known) && MapUtils.getDistance(at, place.location) <= SAME_PLACE_M
					&& known.localeName.orEmpty().trim().equals(place.localeName.trim(), ignoreCase = true)
			}
		}
		val (exact, others) = fresh.partition { (it.`object` as? OnlinePlace)?.exact == true }
		return exact + fitting + others + rest
	}

	private fun showOnMap(text: String, results: List<SearchResult>) {
		val best = results.firstOrNull { it.objectType != ObjectType.SUGGESTION } ?: return
		val places = results.mapNotNull { it.`object` as? Amenity }
		val isType = best.objectType == ObjectType.POI_TYPE
		val onlyMatch = NameRanking(text).onlyMatch(results)
		// Corrected spelling too: coming back from the map finds the list of these results as it was
		state.text = TextFieldValue(text, TextRange(text.length))
		state.corrected = null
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
		val routePoint = state.routePoint
		if (routePoint != null && result.objectType != ObjectType.SUGGESTION) {
			// Only a place can be a point of a route: what else the history holds (a type, a track) is searched
			if (isPlace(result)) {
				choose(routePoint, result)
			} else {
				setText(QuickSearchListItem.getName(app, result).orEmpty().trim())
			}
			return
		}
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

	fun isPlace(result: SearchResult): Boolean =
		result.location != null && result.objectType?.hasLocation() == true

	private fun isPlaceOrSuggestion(result: SearchResult): Boolean =
		isPlace(result) || result.objectType == ObjectType.SUGGESTION

	/** Makes the place home or work. */
	private fun choose(shortcut: Shortcut, result: SearchResult) {
		val name = (result.`object` as? OnlinePlace)?.name
			?: QuickSearchListItem.getPointDescriptionObject(app, result).first?.name
			?: QuickSearchListItem.getName(app, result)
		app.favoritesHelper.setSpecialPoint(result.location, shortcut.type, name)
		state.choosing = null
		setText("")
		loadSuggestions()
	}

	/**
	 * Makes the place the start, the end or a stop of the route (or home, or work), and leaves the page: the
	 * route's sheet is under it.
	 */
	private fun choose(point: PointType, result: SearchResult) {
		val online = result.`object` as? OnlinePlace
		val description = if (online != null) PointDescription(PointDescription.POINT_TYPE_ADDRESS, online.kind, online.name)
		else QuickSearchListItem.getPointDescriptionObject(app, result).first
		// As OsmAnd names a point that its own search found: the place, and what it is
		val place = description?.name ?: QuickSearchListItem.getName(app, result)
		val kind = description?.typeName
		val name = if (kind.isNullOrEmpty()) place
		else app.getString(R.string.ltr_or_rtl_combine_via_comma, place, kind)
		close()
		activity.mapRouteInfoMenu.selectAddress(name, result.location, point)
		LOG.info("Search page: a place is chosen as a point of the route, $point")
	}

	/**
	 * Whether the phone's location is offered as the point. A route starts there by itself, also before the
	 * phone has found itself; the other points need the place.
	 */
	fun offersMyLocation(): Boolean = when (state.routePoint) {
		PointType.START -> true
		PointType.TARGET, PointType.HOME, PointType.WORK -> app.locationProvider.lastKnownLocation != null
		else -> false
	}

	/** The phone's location as the point: what OsmAnd's own sheet for the points does with it. */
	fun chooseMyLocation() {
		val point = state.routePoint ?: return
		if (!OsmAndLocationProvider.isLocationPermissionAvailable(app)) {
			ActivityCompat.requestPermissions(activity,
				arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
				OsmAndLocationProvider.REQUEST_LOCATION_PERMISSION)
			return
		}
		close()
		val targets = app.targetPointsHelper
		val here = app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) }
		when {
			// A route starts at the location unless it has a start of its own
			point == PointType.START -> if (targets.pointToStart != null) {
				targets.clearStartPoint(true)
				app.settings.backupPointToStart()
			} else if (here == null) {
				targets.updateRouteAndRefresh(false)
			}
			here == null -> Unit
			point == PointType.TARGET -> targets.navigateToPoint(here, true, -1)
			point == PointType.INTERMEDIATE -> targets.navigateToPoint(here, true, targets.intermediatePoints.size)
			point == PointType.HOME -> app.favoritesHelper.setSpecialPoint(here, SpecialPointType.HOME, null)
			point == PointType.WORK -> app.favoritesHelper.setSpecialPoint(here, SpecialPointType.WORK, null)
		}
		LOG.info("Search page: the location is chosen as a point of the route, $point")
	}

	/** The point is set by a tap on the map: OsmAnd's own screen for that. */
	fun chooseOnMap() {
		val point = state.routePoint ?: return
		close()
		activity.mapRouteInfoMenu.selectOnScreen(point)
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
		val online = result.`object` as? OnlinePlace
		if (online != null) {
			// A place of the online search is a spot with a name: the maps on the phone may not have it at all
			close()
			mapSearch.clear()
			app.settings.setMapLocationToShow(online.location.latitude, online.location.longitude, online.zoom,
				PointDescription(PointDescription.POINT_TYPE_ADDRESS, online.kind, online.name), true, null)
			activity.readLocationToShow()
			return
		}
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
		val routePoint = state.routePoint
		if (routePoint != null) {
			// Home or work as a point of the route; one that has no place yet is not offered there
			if (point != null) {
				close()
				activity.mapRouteInfoMenu.selectAddress(shortcut.title, LatLon(point.latitude, point.longitude),
					routePoint)
			}
			return
		}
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
		val online = result.`object` as? OnlinePlace
		val item = if (online == null) QuickSearchListItem(app, result) else null
		val detail = (if (online != null) listOf(online.kind, online.detail) else listOf(item?.typeName, item?.address))
			.filter { !it.isNullOrBlank() }
			.joinToString(" · ")
		val from = lastFix.get() ?: mapCenter()
		val distance = result.location
			?.takeIf { isPlace(result) }
			?.let { OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(from, it).toFloat(), app) }
		return ResultText(online?.name ?: item?.name.orEmpty(), detail, distance.orEmpty())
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
		// Reads the history database. For a point of a route: the places that routes went to as well
		val forRoute = state.routePoint != null
		Thread {
			val history = app.searchHistoryHelper
			val recents = (if (forRoute) history.getHistoryResults(null, true, false)
			else history.getHistoryResults(HistorySource.SEARCH, false, false)).take(MAX_RECENTS)
			app.runInUIThread { state.recents = recents }
		}.start()
	}

	private fun mapCenter(): LatLon = app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }

	/**
	 * What a search is near to, and looks around first: where the phone is, or last was, as long as the map shows
	 * that part of the country. With the map moved to another part, the middle of the map: what is typed there is
	 * looked for there. As in Google Maps. OsmAnd's own page goes by the middle of the map alone.
	 */
	private fun origin(): LatLon {
		val centre = mapCenter()
		val here = lastFix.get() ?: return centre
		val shown = app.osmandMap.mapView.currentRotatedTileBox.containsLatLon(here)
		return if (shown || MapUtils.getDistance(here, centre) <= NEAR_HERE_M) here else centre
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SearchPage::class.java)
		// The map is "where the phone is" up to here from it
		const val NEAR_HERE_M = 50_000.0
		const val TYPING_MILLIS = 120L
		// A question goes online when no key has followed for this long
		const val ONLINE_WAIT_MILLIS = 300L
		// An online place this near a place of the same name on the phone is that place
		const val SAME_PLACE_M = 300.0
		const val EXIT_MILLIS = 250L
		const val MAX_RECENTS = 30
		const val PLACE_ZOOM = 16
	}
}
