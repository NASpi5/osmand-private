package net.osmand.plus.mine.search

import android.Manifest
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.app.ActivityCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import net.osmand.PlatformUtil
import net.osmand.StateChangedListener
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.SpecialPointType
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.R
import net.osmand.plus.mine.clientNameFor
import net.osmand.plus.mine.directions.AskedWay
import net.osmand.plus.mine.engine.TileAmenity
import net.osmand.plus.mine.place.SharedPlace
import net.osmand.plus.mine.place.SheetRise
import net.osmand.plus.mine.place.isJustArticle
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.search.ShowQuickSearchMode
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.search.history.SearchHistoryHelper
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.plus.utils.AndroidUtils
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.max

/** What the search page shows. */
class SearchPageState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var text by mutableStateOf(TextFieldValue())

	/** What stands above the results: it is there with the key that is pressed. */
	var quick by mutableStateOf(emptyList<QuickRow>())

	/** Above that where a way begins, if the text has that as well: the places found are for its end. */
	var start by mutableStateOf<WayStart?>(null)
	var results by mutableStateOf(emptyList<SearchResult>())

	/** The places of a chain that was typed: a row shows all of them on the map. */
	var chain by mutableStateOf<Chain?>(null)

	/** Before which of the [results] that row stands. */
	var chainAt by mutableIntStateOf(0)
	var searching by mutableStateOf(false)

	/** How it stands with the search online for the text in the field. */
	var online by mutableStateOf(Online.OFF)

	/** Before which of the [results] the row about that stands: those from there on do not have the name that was typed. */
	var onlineAt by mutableIntStateOf(0)

	/** The corrected spelling that the results were found by, or null: they were found by the text itself. */
	var corrected by mutableStateOf<String?>(null)
	var recents by mutableStateOf(emptyList<Recent>())

	/** The one of them that is about to be taken out of the history, if that is confirmed. */
	var removing by mutableStateOf<Recent?>(null)
	var shortcuts by mutableStateOf(emptyList<Shortcut>())

	/** Home or work, while its place is being chosen: the next place tapped becomes it. */
	var choosing by mutableStateOf<Shortcut?>(null)

	/**
	 * A point that OsmAnd's directions ask for (a route's start, its end, a stop on the way; home or work from
	 * there), while its place is being chosen.
	 */
	var routePoint by mutableStateOf<PointType?>(null)

	/** Directions are asked for, and [routePoint] is the end of them that is being chosen. They open once their end is known. */
	var newWay by mutableStateOf<NewWay?>(null)

	/** A trip is under way: a kind of places, and a name that several have, are looked for along its route. */
	var isOnTrip by mutableStateOf(false)

	/** Goes up when the list should start from the top again. */
	var listVersion by mutableIntStateOf(0)
}

/** Where a way begins: the place, or the words for it, if nothing goes by them. */
class WayStart(val title: String, val isKnown: Boolean)

/** Where directions begin whose end is still to be chosen. [from]: null for where the phone is. */
class NewWay(val from: LatLon? = null, val fromName: String? = null)

/** Home or work, with its place once it has one. [hint] stands in the empty field while that is chosen. */
class Shortcut(val type: SpecialPointType, val title: String, val hint: String, val iconId: Int,
	val point: FavouritePoint?)

/** The full-screen search page: what the user types, what that finds, and what a tap on it does. */
class SearchPage(private val activity: MapActivity, private val mapSearch: MapSearch, internal val kinds: PlaceKinds, internal val known: KnownMaps,
	internal val cover: MapCover, internal val tiles: TilePlaces, internal val lastFix: LastFix, private val sheetRise: SheetRise,
	internal val drives: ShortcutDrives, private val onDirections: (AskedWay) -> Unit) {

	val state = SearchPageState()
	val voice = VoiceSearch(activity) { searchFor(it, state.night) }

	internal val app = activity.getApp()
	internal val finder = PlaceFinder(app, kinds, known)
	internal val nearby = NearestPlaces(app, tiles)
	internal val routeSearch = RouteSearch(app)
	internal val foundPlaces = FoundPlaces(app)
	internal val questions = Questions(kinds)
	internal val ways = Ways(questions)
	private val links = PastedLink(activity)
	internal val texts = RowTexts(app, lastFix)
	internal val quickRows = QuickRows(app, kinds, questions, texts, lastFix)
	private val kindIcons = KindIcons(app)
	private val answers = OnlineAnswers { host -> clientNameFor(app, host) }
	internal val services = OnlineSearch(activity, answers)
	internal val world = WorldPlaces(answers, cover::has)
	private val onlinePlaces = OnlinePlaces(app)
	private val whole = WholePlace(activity)
	private val details = OnlineDetails(activity, services, onlinePlaces, whole, cover, ::language)
	private val recentSearches = RecentSearches(app)
	private val recentPlaces = RecentPlaces(app, onlinePlaces, recentSearches, texts)
	private val shared = SharedPlace(app)
	internal val asker: Executor get() = askerThread
	private val askerThread = Executors.newSingleThreadExecutor { Thread(it, "Online search") }

	/** The search for the text in the field. Null for one that was left with what it had found. */
	@Volatile
	private var searching: TypedSearch? = null

	/** The same, as long as it waits for the typing to pause. */
	private var waiting: TypedSearch? = null
	private val host by lazy { PageSearch(this) }
	private val handler = Handler(Looper.getMainLooper())

	/** Of the places in the list that lie along the planned route: how far ahead, and how far off it. */
	internal var onWay = emptyMap<Amenity, PlaceOnWay>()
		set(places) {
			field = places
			wayCosts.clear()
		}

	/** What a stop at them costs the trip, for those whose rows were on the screen: "+4 min". */
	private val wayCosts = mutableStateMapOf<Amenity, String>()
	private val stopCosts = StopCosts(app)

	/** Where the place is that was opened from here last. */
	private var openedAt: LatLon? = null

	private val query: String get() = state.text.text

	private val view = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { SearchPageUi(this@SearchPage) }
	}

	private val searchTyped = Runnable { begin() }
	private val hide = Runnable { view.visibility = View.GONE }

	private val closeOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = back()
	}

	// OsmAnd's settings can clear the history, and the words searched before go with it
	private val historyChanged = StateChangedListener<HistorySource> {
		if (app.searchHistoryHelper.getHistoryEntries(false).isEmpty()) {
			recentSearches.clear()
		}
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
		app.searchHistoryHelper.addListener(historyChanged)
		voice.attach()
	}

	fun detach() {
		voice.detach()
		app.searchHistoryHelper.removeListener(historyChanged)
		releaseKeys()
		stopSearch()
		drives.stop()
		askerThread.shutdownNow()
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
		state.newWay = null
		state.isOnTrip = app.routingHelper.isFollowingMode
		if (text != query.trim()) {
			state.results = emptyList()
			state.chain = null
			state.corrected = null
			setText(text)
		}
		if (text.isEmpty()) {
			ways.clear()
			finder.warmUp(lastFix.origin())
		}
		known.prepare(lastFix.origin())
		known.hurry()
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

	/**
	 * Directions without a place that they lead to: the page asks for it at once, with where they begin above it, as Google Maps
	 * does. OsmAnd opens its sheet of directions for that, with nothing in it yet.
	 */
	fun openForWay(night: Boolean, way: NewWay = NewWay(), point: PointType = PointType.TARGET) {
		open("", night, point)
		state.newWay = way
		tellDrives()
	}

	/** The other end of the new way is to be chosen. */
	fun chooseEnd(point: PointType) {
		state.routePoint = point
		setText("")
	}

	/** An end of the new way is known: with the start the page goes on to ask for the other one. */
	private fun choose(way: NewWay, point: PointType, at: LatLon?, name: String?) {
		if (point == PointType.START) {
			state.newWay = NewWay(at, name)
			chooseEnd(PointType.TARGET)
		} else if (at != null) {
			close()
			mapSearch.clear()
			LOG.info("Search page: directions to a place that was asked for" + if (way.from != null) ", from another" else "")
			onDirections(AskedWay(at, describe(name), way.from, if (way.from != null) describe(way.fromName) else null))
		}
	}

	/** Without a name OsmAnd looks up what is there. */
	private fun describe(name: String?) =
		PointDescription(if (name == null) PointDescription.POINT_TYPE_LOCATION else PointDescription.POINT_TYPE_ADDRESS, name.orEmpty())

	/** An end of the new way is a spot on the map. Back from there leads to the page as it was. */
	private fun chooseOnMap(way: NewWay, point: PointType) = SpotOnMap(point == PointType.START) { spot ->
		when {
			spot == null -> openForWay(state.night, way, point)
			point == PointType.START -> openForWay(state.night, NewWay(spot))
			else -> choose(way, point, spot, null)
		}
	}.ask(activity)

	/** As it was left, with what it had found. */
	fun reopen(night: Boolean) = open(query.trim(), night)

	/** What was said is searched for at once, as if it had been typed and sent off. */
	fun searchFor(said: String, night: Boolean) {
		if (!state.open) {
			open("", night)
		}
		setText(said)
		submit()
	}

	/** Whether the open place was opened from here. */
	fun hasOpened(menu: MapContextMenu): Boolean = menu.latLon.let { it != null && it == openedAt }

	/** [isLookedFor]: not so with home and work, which are in no history either. */
	private fun showPlace(at: LatLon, zoom: Int, description: PointDescription?, place: Any?, isLookedFor: Boolean = true) {
		app.settings.setMapLocationToShow(at.latitude, at.longitude, zoom, description, isLookedFor, place)
		if (isLookedFor) {
			sheetRise.open { activity.readLocationToShow() }
		} else {
			activity.readLocationToShow()
		}
		whole.onOpened()
		// The map can have the place a few steps from where the search has it
		openedAt = activity.contextMenu.latLon
	}

	/** What stands in the empty field: what is being chosen, if anything is. */
	fun hint(): String = state.choosing?.hint ?: app.getString(when (state.routePoint) {
		PointType.START -> R.string.mine_choose_start
		PointType.TARGET -> R.string.mine_choose_destination
		PointType.INTERMEDIATE -> R.string.mine_add_stop
		PointType.HOME -> R.string.mine_home_address
		PointType.WORK -> R.string.mine_work_address
		else -> if (state.isOnTrip) R.string.mine_way_search else R.string.mine_search_here
	})

	/** Whether more can be said after the words of the row: "Coffee" where, which house of a street. */
	fun takesMore(result: SearchResult): Boolean = result.`object` is KindSearch || result.objectType == ObjectType.SUGGESTION
		|| result.objectType == ObjectType.STREET || result.objectType == ObjectType.POI_TYPE

	/** The arrow of a row: its words go into the field, and the typing goes on after them. */
	fun fill(text: String) = setText(text.trim() + " ")

	/** Out of the choice of home or work first, or of where a new way begins, then out of the page. */
	fun back() {
		if (state.newWay != null && state.routePoint == PointType.START) {
			chooseEnd(PointType.TARGET)
		} else if (state.choosing == null) {
			close()
		} else {
			state.choosing = null
			setText("")
		}
	}

	fun close() {
		releaseKeys()
		stopSearch()
		drives.stop()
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
		tellDrives()
		// What is still on its way from online is for a text that is no more
		val before = searching
		searching = null
		waiting = null
		state.online = services.offers(query)
		state.chain = null
		val link = pastedLink(query)
		if (query.isBlank() || link != null) {
			stopSearch()
			state.quick = emptyList()
			state.start = null
			state.results = listOfNotNull(link?.let(::toResult))
			state.corrected = null
			state.searching = false
			if (link != null) {
				state.online = Online.OFF
			}
		} else {
			// The list follows the typing at once
			val question = read(query)
			showAbove(question)
			val search = TypedSearch(host, query, submitted = false)
			searching = search
			waiting = search
			if (!search.foresee(before)) {
				// What was found before stays while it has the name that is typed now, and all of it where there would be nothing else,
				// until the search has its say
				val ranking = NameRanking(question.name)
				val fitting = state.results.filter { it.`object` !is KindSearch && ranking.fits(it) }
				if (fitting.isNotEmpty() || state.quick.isNotEmpty()) {
					state.results = fitting
					state.onlineAt = fitting.size
				}
			}
			state.searching = true
			handler.postDelayed(searchTyped, TYPING_MILLIS)
		}
	}

	/** What the text asks for. While a place is being chosen, only a place. */
	private fun read(text: String): Question = if (isChoosing) questions.read(text) else ways.read(text)

	/** What does not wait for the search. */
	private fun showAbove(question: Question) {
		state.quick = quickRows.read(question, state.recents, if (state.choosing == null) state.shortcuts else emptyList(), isChoosing)
		state.start = if (question.from.isEmpty() || !question.isRoute || !ways.isStartKnown(question, false)) null
			else WayStart(ways.startOf(question)?.let(::titleOf) ?: question.from, ways.startOf(question) != null)
	}

	/** A point of a route, home and work are chosen from this page: a link would lead out of it. */
	private fun pastedLink(text: String): PlaceLink? = if (isChoosing) null else links.find(text)

	private fun toResult(link: PlaceLink): SearchResult = SearchResult().apply {
		`object` = link
		localeName = link.site
	}

	private fun follow(link: PlaceLink) {
		close()
		mapSearch.clear()
		LOG.info("Search page: a link is followed")
		links.follow(link)
	}

	/** The row for the places of a chain: all that the phone has found of it goes on the map. With nothing found yet, that is done first. */
	fun showChain(chain: Chain) {
		if (chain.places.isEmpty()) {
			setText(chain.name)
			submit()
		} else {
			showOnMap(chain.title, chain.places, chain.name, read(query).wishes)
		}
	}

	/** The search key of the keyboard: what was meant opens, or everything found goes on the map. */
	fun submit() = submit(SystemClock.elapsedRealtime())

	private fun submit(began: Long) {
		val text = query.trim()
		if (text.isEmpty()) {
			return
		}
		handler.removeCallbacks(searchTyped)
		pastedLink(text)?.let { link ->
			follow(link)
			return
		}
		val question = read(text)
		val kind = question.kind
		val shortcut = state.quick.firstNotNullOfOrNull { row ->
			row.shortcut?.takeIf { row.text.title.equals(question.name, ignoreCase = true) }
		}
		when {
			// "Coffee": there is nothing to find out before the map shows it. But the way to Bank leads to a station
			kind != null && question.where.isEmpty() && !isChoosing && !question.isRoute ->
				open(quickRows.search(kind, question.isNearMe, question.wishes))
			// "King's Cross to work": it has to be known where the way begins
			shortcut != null && (question.from.isEmpty() || ways.isStartKnown(question, true)) -> open(shortcut)
			// The space tells the engine that the last word is complete
			else -> search("$text ", submitted = true, began)
		}
	}

	/** There is more to know now of the way that the text may be. */
	internal fun again(text: String, submitted: Boolean, began: Long) {
		showAbove(read(text.trim()))
		if (submitted) submit(began) else search(text, false, began)
	}

	/** Home or work, if that is the name. */
	internal fun ownPlace(name: String): SearchResult? =
		state.shortcuts.firstOrNull { it.point != null && it.title.equals(name, ignoreCase = true) }?.let(quickRows::placeOf)

	/** True while the next place tapped is not opened but taken: as home, as work, as a point of a route. */
	val isChoosing: Boolean get() = state.choosing != null || state.routePoint != null

	/** A stop is chosen for a route that is there. */
	private val isStop: Boolean get() = state.routePoint == PointType.INTERMEDIATE && routeSearch.hasRoute

	/** Places of a kind are wanted on the way then, not around here, and so they are on a trip. */
	val isAlongRoute: Boolean get() = isStop || state.routePoint == null && state.isOnTrip && routeSearch.hasRoute

	/** What one stops for, where the page asks for a stop. On a trip the sheet before this page has it. */
	fun kindsOnWay(): List<PlaceKind> = if (isStop) kinds.forTrip(app.routingHelper.appMode) else emptyList()

	private fun stopSearch() {
		searching = null
		waiting = null
		finder.cancel()
		nearby.cancel()
		routeSearch.cancel()
	}

	private fun search(text: String, submitted: Boolean, began: Long = SystemClock.elapsedRealtime()) {
		val search = TypedSearch(host, text, submitted, began)
		searching = search
		waiting = search
		begin(began)
	}

	/** The typing has paused, or the search key was pressed. */
	private fun begin(began: Long = SystemClock.elapsedRealtime()) {
		val search = waiting ?: return
		waiting = null
		nearby.cancel()
		routeSearch.cancel()
		search.start(began)
	}

	/** The maps have more to say to what was in the field before the last key. What of that has the name that is there now is of use still. */
	internal fun isLate(search: TypedSearch) {
		waiting?.foresee(search)
	}

	/** Whether the text in the field is still the one of that search. */
	internal fun isCurrent(search: TypedSearch): Boolean = searching === search

	internal fun hideKeyboard() = AndroidUtils.hideSoftKeyboard(activity, view)

	/** The places of the name in the field are looked for online too. */
	fun searchOnline() {
		hideKeyboard()
		handler.removeCallbacks(searchTyped)
		if (searching == null) search(query, submitted = false) else begin()
		searching?.askForNames()
	}

	/** Several places go on the map, one opens. [name]: what to look for in another part of the map. */
	internal fun showOnMap(text: String, results: List<SearchResult>, name: String, wishes: Set<Wish>) {
		// A map to download takes a tap: the search key was pressed for a place
		val best = results.firstOrNull { it.objectType != ObjectType.SUGGESTION && it.objectType != ObjectType.INDEX_ITEM }
			?: return hideKeyboard()
		val places = results.mapNotNull { it.`object` as? Amenity }
		val isType = best.objectType == ObjectType.POI_TYPE
		// Corrected spelling too: coming back from the map finds the list of these results as it was. But "directions to" is
		// still to be read there when one of them is opened
		if (!read(query).isRoute) {
			state.text = TextFieldValue(text, TextRange(text.length))
		}
		state.corrected = null
		when {
			isType && toFilter(best) != null -> open(best)
			(isType || best.`object` is Amenity) && places.size > 1 -> {
				close()
				recentSearches.add(text)
				mapSearch.showPlaces(text, places, name, wishes)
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
		when (val thing = result.`object`) {
			is KindSearch -> return open(thing)
			is PlaceLink -> return follow(thing)
		}
		when (result.objectType) {
			ObjectType.SUGGESTION -> {
				setText(result.localeName.trim())
				// What was searched before is known to be what is meant
				if (result.`object` is PastSearch) {
					submit()
				}
			}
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

	/** The places of a kind go on the map, and into the list over it. */
	private fun open(search: KindSearch) {
		// Coming back from the map finds the words as they were
		state.text = TextFieldValue(query.trim(), TextRange(query.trim().length))
		close()
		recentSearches.add(search.title)
		mapSearch.show(search)
	}

	fun isPlace(result: SearchResult): Boolean =
		result.location != null && result.objectType?.hasLocation() == true

	/** Makes the place home or work. */
	private fun choose(shortcut: Shortcut, result: SearchResult) {
		app.favoritesHelper.setSpecialPoint(result.location, shortcut.type, titleOf(result))
		state.choosing = null
		setText("")
		loadSuggestions()
	}

	/**
	 * Makes the place the start, the end or a stop of the route (or home, or work), and leaves the page: the
	 * route's sheet is under it.
	 */
	private fun choose(point: PointType, result: SearchResult) {
		// OsmAnd adds what it is: "London, City"
		val name = titleOf(result)
		state.newWay?.let {
			return choose(it, point, result.location, name)
		}
		// A stop comes where the route passes by it, before or after those that are there. OsmAnd puts it behind them
		val index = if (isStop) routeSearch.stopsBefore(result.location) else null
		close()
		if (index != null) {
			app.targetPointsHelper.navigateToPoint(result.location, true, index,
				PointDescription(PointDescription.POINT_TYPE_ADDRESS, name))
			activity.mapRouteInfoMenu.updateMenu()
		} else {
			activity.mapRouteInfoMenu.selectAddress(name, result.location, point)
		}
		LOG.info("Search page: a place is chosen as a point of the route, $point" + (index?.let { ", number ${it + 1}" } ?: ""))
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
		val here = app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) }
		state.newWay?.let { way ->
			return if (point == PointType.START) choose(way, point, null, null) else choose(way, point, here, app.getString(R.string.mine_your_location))
		}
		close()
		val targets = app.targetPointsHelper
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
		val way = state.newWay
		close()
		if (way != null) chooseOnMap(way, point) else activity.mapRouteInfoMenu.selectOnScreen(point)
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

	/**
	 * "Directions to the British Museum", "King's Cross to Heathrow by train": the place that was meant is where the way leads.
	 * False for any other text.
	 */
	private fun findWay(at: LatLon, name: String): Boolean {
		val question = read(query)
		if (!question.isRoute) {
			return false
		}
		val start = ways.startOf(question)
		val startName = start?.let { PointDescription(PointDescription.POINT_TYPE_POI, titleOf(it)) }
		close()
		mapSearch.clear()
		LOG.info("Search page: the way to a place is asked for" + (if (start != null) ", from another" else "") +
			question.travel?.let { ", $it" }.orEmpty())
		onDirections(AskedWay(at, PointDescription(PointDescription.POINT_TYPE_POI, name), start?.location, startName, question.travel))
		return true
	}

	private fun openPlace(result: SearchResult) {
		if (findWay(result.location, titleOf(result))) {
			return
		}
		when (val place = result.`object`) {
			is OnlinePlace -> return openOnlinePlace(place)
			is Amenity -> if (result is KnownPlace) return openKnownPlace(place)
		}
		val told = QuickSearchListItem.getPointDescriptionObject(app, result)
		// Oxford Street has an article, and that has pictures
		val article = result.spatialResult?.unitedObject?.syntheticAmenity?.takeIf {
			result.objectType == ObjectType.STREET && !it.wikidata.isNullOrEmpty() && NameRanking(it.name.orEmpty()).isNamed(titleOf(result)) }
		(result.`object` as? TileAmenity)?.let(onlinePlaces::remember)
		// The history has the name of a place from online, and where it is
		val known = (result.`object` as? HistoryEntry ?: result.relatedObject as? HistoryEntry)?.let(onlinePlaces::find)
		val place = known ?: article ?: told.second
		val description = when {
			place is Amenity && !place.isRouteTrack && place !== article -> shared.describe(place)
			result.objectType == ObjectType.HOUSE || result.objectType == ObjectType.STREET -> addressOf(result, told.first)
			else -> told.first
		}
		close()
		mapSearch.clear()
		showPlace(result.location, known?.getAdditionalInfo(OnlinePlaces.ZOOM)?.toIntOrNull() ?: whole.zoomOf(place) ?: result.preferredZoom, description,
			SearchHistoryHelper.createHistoryObject(place, result))
		if (known != null) {
			details.complete(known)
		} else if (place is Amenity && isTown(place)) {
			whole.zoomOf(place)?.let { details.round(place, placeKind(place), it) }
		}
	}

	/** Of a well-known place no more is in memory than its row tells. The rest is on its map. */
	private fun openKnownPlace(place: Amenity) {
		close()
		mapSearch.clear()
		Thread({
			val all = shared.complete(place)
			app.runInUIThread { openPlace(host.toResult(all)) }
		}, "Known place").start()
	}

	/** As its row says it: OsmAnd calls 48 Doughty Street "Doughty Street (Camden Town) 48". */
	private fun addressOf(result: SearchResult, told: PointDescription): PointDescription = texts.describe(result).let { said ->
		PointDescription(PointDescription.POINT_TYPE_ADDRESS, said.detail.ifEmpty { null }, said.title).apply { iconName = told.iconName }
	}

	/**
	 * A place from online opens as the map's own where the maps on the phone have it: they know more of its lines and
	 * its outline. Else with what OpenStreetMap says of it, and a postcode as a spot with that name. A sight that Wikipedia
	 * has named opens at once with what it is, and gets its address and its hours, and a town the line around it, as soon as
	 * OpenStreetMap has told them.
	 */
	private fun openOnlinePlace(place: OnlinePlace) {
		close()
		mapSearch.clear()
		Thread({
			val at = place.location
			val known = if (place.isPostcode || place.isArea) null else shared.find(place)
			app.runInUIThread {
				when {
					known != null -> showPlace(known.location, place.zoom, shared.describe(known), known)
					place.isPostcode ->
						showPlace(at, place.zoom, PointDescription(PointDescription.POINT_TYPE_ADDRESS, place.kind, place.name), null)
					else -> onlinePlaces.open(place).let { showPlace(at, place.zoom, shared.describe(it), it) }
				}
			}
			if (known == null && place.isFromWikipedia) {
				details.find(place)
			}
		}, "Online place").start()
	}

	/**
	 * A place of the list of those found on the map: it is one that was looked for, as in Google Maps, and comes to the middle of
	 * what its sheet leaves of the map.
	 */
	fun openFound(place: Amenity) {
		(place as? TileAmenity)?.let(onlinePlaces::remember)
		app.searchHistoryHelper.addNewItemToHistory(place.location.latitude, place.location.longitude, shared.describe(place),
			HistorySource.SEARCH, place)
		val menu = activity.contextMenu
		val layers = activity.mapLayers
		sheetRise.open {
			menu.setMapCenter(place.location)
			menu.setCenterMarker(true)
			menu.mapZoom = max(app.osmandMap.mapView.zoom, PLACE_ZOOM)
			layers.contextMenuLayer.showContextMenu(place.location, layers.poiMapLayer.getObjectName(place), place, layers.poiMapLayer)
		}
		whole.onOpened()
	}

	/** OpenStreetMap is asked for the address and the hours of a place like that, once its sheet is open. */
	fun isMoreToCome(place: Amenity): Boolean = services.isOn && place is TileAmenity

	/** The sheet of that place is open: one that only the tiles of the map know has more to tell once OpenStreetMap is asked. */
	fun onOpened(place: Any?) {
		if (place is TileAmenity) {
			details.ask(place)
		}
	}

	/** The language that places are to be named in. */
	internal fun language(): String = app.language?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().language

	/** Whether the cards of home and work say how long the drive there takes: where a way from here is what a tap on one leads to. */
	val tellsDrives: Boolean get() = if (state.routePoint == null) !state.isOnTrip
		else state.routePoint == PointType.TARGET && state.newWay.let { it != null && it.from == null }

	private fun tellDrives() = if (state.choosing == null && tellsDrives && query.isBlank()) drives.show(state.shortcuts) else drives.stop()

	/**
	 * The card of home or work: the way there comes up, as in Google Maps, by car if it has said how long the drive takes. For a point of a
	 * route the place is taken as that. On a trip its sheet opens: it may be a stop on the way.
	 */
	fun go(shortcut: Shortcut) {
		val point = shortcut.point
		if (point == null || isChoosing || state.isOnTrip) {
			open(shortcut)
			return
		}
		val isDrive = shortcut.type in drives.all
		drives.leave()
		close()
		mapSearch.clear()
		LOG.info("Search page: the way to a place of one's own is asked for" + if (isDrive) ", by car" else "")
		onDirections(AskedWay(LatLon(point.latitude, point.longitude), PointDescription(PointDescription.POINT_TYPE_POI, shortcut.title),
			travel = if (isDrive) Travel.DRIVE else null))
	}

	/** Home or work by its name: its sheet opens. */
	fun open(shortcut: Shortcut) {
		val point = shortcut.point
		val routePoint = state.routePoint
		if (routePoint != null) {
			// Home or work as a point of the route; one that has no place yet is not offered there
			val way = state.newWay
			if (point != null && way != null) {
				choose(way, routePoint, LatLon(point.latitude, point.longitude), shortcut.title)
			} else if (point != null) {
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
		if (findWay(LatLon(point.latitude, point.longitude), shortcut.title)) {
			return
		}
		close()
		mapSearch.clear()
		showPlace(LatLon(point.latitude, point.longitude), PLACE_ZOOM, point.getPointDescription(app), point,
			isLookedFor = false)
	}

	/** OsmAnd's own search page has more: addresses step by step, coordinates, history. */
	fun openFullSearch() {
		val text = query
		close()
		mapSearch.clear()
		val center = app.osmandMap.mapView.rotatedTileBox.centerLatLon
		activity.fragmentsHelper.showQuickSearch(ShowQuickSearchMode.NEW, text.isEmpty(), text, center)
	}

	/** What the row of the place calls it. */
	private fun titleOf(result: SearchResult): String =
		state.recents.firstOrNull { it.result === result }?.name ?: describe(result).title

	fun describe(recent: Recent) = ResultText(recent.name, recent.detail, texts.distanceTo(recent.result))

	fun describe(result: SearchResult): ResultText {
		val text = texts.describe(result)
		val found = foundOnWay(result) ?: return text
		val ahead = aheadOnWay(app, found)
		return ResultText(text.title, wayCosts[found.place]?.let { "$it · $ahead" } ?: "$ahead · ${offWay(app, found)}", text.distance)
	}

	private fun foundOnWay(result: SearchResult): PlaceOnWay? = (result.`object` as? Amenity)?.takeIf { isAlongRoute }?.let(onWay::get)

	/** What a stop there costs the trip. Null while that is not known, and for all that is not along it. */
	fun costOf(result: SearchResult): String? = foundOnWay(result)?.let { wayCosts[it.place] }

	/** The row of the place is on the screen. */
	suspend fun askCost(result: SearchResult) {
		val place = foundOnWay(result)?.place ?: return
		if (place !in wayCosts) {
			stopCosts.of(place.location)?.let { wayCosts[place] = costOnWay(app, it) }
		}
	}

	fun icon(result: SearchResult): Drawable? = when (val thing = result.`object`) {
		is KindSearch -> kindIcons.of(thing.kind)
		is PlaceLink -> AppCompatResources.getDrawable(app, R.drawable.ic_action_link)
		is Amenity -> if (isJustArticle(thing)) AppCompatResources.getDrawable(app, R.drawable.ic_action_marker_dark) else null
		else -> null
	} ?: QuickSearchListItem.getIcon(app, result)

	/** Who has named the places from online that are in the list. */
	fun showsOnlinePlaces(): Boolean = state.results.any { result ->
		(result.`object` as? OnlinePlace)?.let { !it.isPostcode && !it.isFromWikipedia } == true
	}

	fun showsPostcode(): Boolean = state.results.any { (it.`object` as? OnlinePlace)?.isPostcode == true }

	fun showsWorldPlaces(): Boolean = state.results.any { (it.`object` as? OnlinePlace)?.isFromWikipedia == true }

	/** Asks whether the place or the words are to leave the history. */
	fun askToRemove(recent: Recent?) {
		state.removing = recent
	}

	fun remove(recent: Recent) {
		state.removing = null
		state.recents = state.recents - recent
		Thread {
			recentPlaces.remove(recent)
			app.runInUIThread { loadSuggestions() }
		}.start()
	}

	private fun loadSuggestions() {
		val favorites = app.favoritesHelper
		state.shortcuts = listOf(
			Shortcut(SpecialPointType.HOME, app.getString(R.string.mine_home), app.getString(R.string.mine_home_address),
				R.drawable.ic_action_home_dark, favorites.getSpecialPoint(SpecialPointType.HOME)),
			Shortcut(SpecialPointType.WORK, app.getString(R.string.mine_work), app.getString(R.string.mine_work_address),
				R.drawable.ic_action_work, favorites.getSpecialPoint(SpecialPointType.WORK)))
		tellDrives()
		// Reads the history database. For a point of a route: the places that routes went to as well
		val forRoute = state.routePoint != null
		Thread {
			val recents = recentPlaces.list(forRoute)
			onlinePlaces.keep(app.searchHistoryHelper.getHistoryEntries(true))
			app.runInUIThread { state.recents = recents }
		}.start()
	}

	internal companion object {
		private val LOG = PlatformUtil.getLog(SearchPage::class.java)
		private const val TYPING_MILLIS = 120L
		private const val EXIT_MILLIS = 250L
		private const val PLACE_ZOOM = 16
	}
}
