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
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.SpecialPointType
import net.osmand.data.Street
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.R
import net.osmand.plus.mine.BackOnline
import net.osmand.plus.mine.directions.AskedStop
import net.osmand.plus.mine.directions.AskedWay
import net.osmand.plus.mine.directions.QuickStart
import net.osmand.plus.mine.directions.StopSlot
import net.osmand.plus.mine.directions.leadingMode
import net.osmand.plus.mine.engine.TileAmenity
import net.osmand.plus.mine.place.SharedPlace
import net.osmand.plus.mine.place.SheetRise
import net.osmand.plus.mine.place.isNumberFirst
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.mine.transit.AllLines
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.plus.mine.transit.TflLines
import net.osmand.plus.mine.transit.TransitLine
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.directions.mode
import net.osmand.plus.mine.directions.modesInOrder
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.place.WayLink
import net.osmand.plus.mine.transit.TransitSources
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.search.ShowQuickSearchMode
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.search.history.SearchHistoryHelper
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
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

	/** Why somebody online who may know more of it has said nothing: no connection, or no answer. Null if there was no trouble. */
	var trouble by mutableStateOf<Online?>(null)

	/** Before which of the [results] the row about that stands: those from there on do not have the name that was typed. */
	var onlineAt by mutableIntStateOf(0)

	/** The [results] are those of the text before, and none of them has the name that is typed now: they only stay until there is something better. */
	var isOld by mutableStateOf(false)

	/** The corrected spelling that the results were found by, or null: they were found by the text itself. */
	var corrected by mutableStateOf<String?>(null)
	var recents by mutableStateOf(emptyList<Recent>())

	/** They are read by now, if there are any. */
	var isHistoryRead by mutableStateOf(false)

	/** All of them by the day, while the page with these is open. */
	var history by mutableStateOf<List<PastDays>?>(null)

	/** The one of them that is about to be taken out of the history, if that is confirmed. */
	var removing by mutableStateOf<Recent?>(null)
	var shortcuts by mutableStateOf(emptyList<Shortcut>())
	var car by mutableStateOf<ParkedCar?>(null)

	/** Home or work, while its place is being chosen: the next place tapped becomes it. */
	var choosing by mutableStateOf<Shortcut?>(null)

	/**
	 * A point that OsmAnd's directions ask for (a route's start, its end, a stop on the way; home or work from
	 * there), while its place is being chosen.
	 */
	var routePoint by mutableStateOf<PointType?>(null)

	/** Which of the stops that is, for the list of them on the directions. Null: a stop comes where the route passes by it. */
	var slot by mutableStateOf<StopSlot?>(null)

	/** Directions are asked for that lead nowhere yet. [routePoint] is the end of them that is being typed, if one is. */
	var newWay by mutableStateOf<NewWay?>(null)

	/** The ways to travel, and the one of them that these directions are to be for. */
	var travels by mutableStateOf(emptyList<ApplicationMode>())
	var travel by mutableStateOf<ApplicationMode?>(null)

	/** A trip is under way: a kind of places, and a name that several have, are looked for along its route. */
	var isOnTrip by mutableStateOf(false)

	/** Goes up when the list should start from the top again. */
	var listVersion by mutableIntStateOf(0)
}

/** Where a way begins: the place, or the words for it, if nothing goes by them. */
class WayStart(val title: String, val isKnown: Boolean)

/** Home or work, with its place once it has one, or the parked car. [hint] stands in the empty field while that is chosen. */
class Shortcut(val type: SpecialPointType, val title: String, val hint: String, val iconId: Int,
	val point: FavouritePoint?)

/** The full-screen search page: what the user types, what that finds, and what a tap on it does. [onLine]: opens the page of a line of public transport; null for that of all lines. */
class SearchPage(private val activity: MapActivity, private val mapSearch: MapSearch, internal val kinds: PlaceKinds, internal val known: KnownMaps,
	online: OnlineSources, internal val tiles: TilePlaces, internal val lastFix: LastFix, private val sheetRise: SheetRise,
	internal val drives: ShortcutDrives, lines: TflLines, sources: TransitSources, private val quickStart: QuickStart, private val onDirections: (AskedWay) -> Unit, private val onLine: (TransitLine?) -> Unit) {

	val state = SearchPageState()
	val voice = VoiceSearch(activity) { searchFor(it, state.night) }

	/** A place is chosen for one of the stops in the list of them, or the map was left without one. */
	var onStop: (StopSlot, LatLon?, PointDescription?) -> Unit = { _, _, _ -> }

	internal val app = activity.getApp()
	internal val finder = PlaceFinder(app, kinds, known)
	internal val nearby = NearestPlaces(app, tiles)
	internal val routeSearch = RouteSearch(app)
	internal val foundPlaces = FoundPlaces(app)
	internal val questions = Questions(kinds)
	internal val ways = Ways(questions)
	private val links = PastedLink(activity)
	internal val texts = RowTexts(app, lastFix)
	internal val quickRows = QuickRows(app, kinds, questions, texts, lastFix, lines, sources)
	private val kindIcons = KindIcons(app)
	internal val services = online.names
	internal val world = online.world
	internal val photon = online.photon
	private val onlinePlaces = OnlinePlaces(app)
	private val whole = WholePlace(activity)
	private val details = OnlineDetails(activity, services, onlinePlaces, whole, online.cover, ::language)
	private val recentSearches = RecentSearches(app)
	private val recentPlaces = RecentPlaces(app, onlinePlaces, recentSearches, texts)
	private val shared = SharedPlace(app)
	internal val asker: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "Online search") }

	/** The search for the text in the field. Null for one that was left with what it had found. */
	@Volatile
	private var searching: TypedSearch? = null

	/** The text of which somebody has said that it is no misspelling. */
	private var asTyped: String? = null

	/** The same, as long as it waits for the typing to pause. */
	private var waiting: TypedSearch? = null

	/** The one that was not at its end when the page closed: it goes on once the page is there again. */
	private var left: TypedSearch? = null

	/** That is what is going on now: the list stays where it was scrolled to. */
	internal var isTakenUp = false
		private set
	private val host by lazy { PageSearch(this) }

	/** The list lacks what comes from online, for want of a connection. */
	internal val backOnline = BackOnline(app, activity.lifecycle, ::searchMissed)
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

	/** Words of another app can come with a spot: around there they are looked for, as long as they are in the field. */
	internal var spot: LatLon? = null
		private set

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
		handler.removeCallbacks(readPast)
		handler.postDelayed(readPast, PAST_MILLIS)
	}

	/**
	 * What was looked for before, as it was read last: the list of the page as such, and that for a point of a route. Read again once
	 * something has changed there, and not only when the page opens: rows that move under a finger are tapped by mistake.
	 */
	private val past = ConcurrentHashMap<Boolean, List<Recent>>()

	private val readPast = Runnable {
		if (!state.open) {
			Thread { listOf(false, true).forEach { past[it] = recentPlaces.list(it) } }.start()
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
				event.isPrintingKey && event.unicodeChar != 0 -> {
					state.newWay?.let { if (!isTyping) state.routePoint = it.missing }
					setText(query + event.unicodeChar.toChar())
				}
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
		backOnline.follow(false)
		voice.detach()
		app.searchHistoryHelper.removeListener(historyChanged)
		releaseKeys()
		stopSearch()
		drives.stop()
		asker.shutdownNow()
		handler.removeCallbacksAndMessages(null)
		closeOnBack.remove()
		(view.parent as? ViewGroup)?.removeView(view)
	}

	/**
	 * Starts with the results of [text], if there is any. For a [point] of a route the next place tapped is
	 * where the route starts, ends or stops, as in Google Maps: OsmAnd has a sheet of its own for that, which
	 * leads to its own search page. Home and work are asked for from there as well.
	 */
	fun open(text: String, night: Boolean, point: PointType? = null) = open(text, night, point, null)

	/** For one of the stops in the list of them. It is looked for around here, and not along the way: that does not go there yet. */
	fun openFor(slot: StopSlot, night: Boolean) = open("", night, PointType.INTERMEDIATE, null, slot)

	private fun open(text: String, night: Boolean, point: PointType?, way: NewWay?, slot: StopSlot? = null) {
		handler.removeCallbacks(hide)
		state.night = night
		state.choosing = null
		state.routePoint = point
		state.slot = slot
		state.newWay = way
		state.history = null
		state.isOnTrip = app.routingHelper.isFollowingMode
		if (text != query.trim()) {
			state.results = emptyList()
			state.chain = null
			state.corrected = null
			setText(text)
		} else {
			left?.let(::takeUp)
		}
		left = null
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
		// The last one that comes is asked first, and the page of a line may lie under this one
		closeOnBack.remove()
		activity.onBackPressedDispatcher.addCallback(activity, closeOnBack)
		closeOnBack.isEnabled = true
		if (point != null) {
			LOG.info("Search page: opened for a point of a route, $point")
		}
	}

	/**
	 * Directions without a place that they lead to, as in Google Maps: their two ends, the ways to travel and the places that may be
	 * meant. OsmAnd opens its sheet of directions for that, with nothing in it yet.
	 */
	fun openForWay(night: Boolean) {
		val modes = modesInOrder(app)
		state.travels = modes
		state.travel = activity.mapActions.routeMode.let { if (it in modes) it else modes.firstOrNull() }
		open("", night, null, NewWay())
	}

	/**
	 * Directions that a [link] asks for, where one of their ends or both are there in words only: these are looked for at once, the start before where it leads. The directions open
	 * with the places that are chosen, or by themselves if there is just one of each name.
	 */
	fun openForWay(night: Boolean, link: WayLink, stops: List<AskedStop>) {
		val from = link.from
		val start = if (from == null) WayEnd.HERE else from.at?.let { WayEnd(it, from.name) }
		val end = link.to.at?.let { WayEnd(it, link.to.name) }
		openForWay(night)
		link.by?.mode(app)?.takeIf { it in state.travels }?.let { state.travel = it }
		state.newWay = NewWay(start, end, stops, if (end == null) link.to.words else null)
		if (start == null) lookFor(PointType.START, from?.words) else lookFor(PointType.TARGET, link.to.words)
	}

	/** Directions from where the phone is, where the app may not know that: they begin somewhere else. */
	fun openForWay(night: Boolean, way: AskedWay) {
		openForWay(night)
		way.mode(app)?.takeIf { it in state.travels }?.let { state.travel = it }
		state.newWay = NewWay(null, WayEnd(way.to, way.name.name.orEmpty().ifEmpty { null }), way.stops)
	}

	/** An end of the new way, by the words that a link has for it. */
	private fun lookFor(point: PointType, words: String?) {
		state.routePoint = point
		setText(words.orEmpty())
		submit()
	}

	/** What the page is about, for the screen that comes once the phone is turned. */
	class Kept(internal val text: String, internal val point: PointType?, internal val way: NewWay?, internal val travel: ApplicationMode?, internal val slot: StopSlot? = null)

	/** Null if it is not there. */
	fun keep(): Kept? = if (state.open) Kept(query.trim(), state.routePoint, state.newWay, state.travel, state.slot) else null

	fun restore(kept: Kept) {
		if (kept.way != null) {
			state.travels = modesInOrder(app)
			state.travel = kept.travel
		}
		open(kept.text, app.daynightHelper.isNightMode(ThemeUsageContext.MAP), kept.point, kept.way, kept.slot)
	}

	/** One of the ends is to be typed. What is there already stands in the field, and what is typed takes its place. */
	fun chooseEnd(point: PointType) {
		state.routePoint = point
		val name = state.newWay?.endAt(point)?.name.orEmpty()
		setText(name)
		state.text = TextFieldValue(name, TextRange(0, name.length))
	}

	/** Neither of them is any more. */
	private fun leaveEnd() {
		state.routePoint = null
		setText("")
		AndroidUtils.hideSoftKeyboard(activity, view)
	}

	/** The way back: its start is where it led. */
	fun turnWay() {
		state.newWay = state.newWay?.back
		tellDrives()
	}

	fun travelBy(mode: ApplicationMode) {
		state.travel = mode
		tellDrives()
	}

	/** An end of the new way is known. With both of them the directions open, else the page asks for the other one. */
	private fun choose(way: NewWay, point: PointType, place: WayEnd) {
		val now = way.with(point, place)
		val start = now.start
		val end = now.end
		if (start == null || end == null) {
			open("", state.night, null, now)
			if (end == null && now.words != null) {
				lookFor(PointType.TARGET, now.words)
			}
			AndroidUtils.hideSoftKeyboard(activity, view)
			return
		}
		val to = end.at ?: app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) }
		if (to == null) {
			app.showShortToastMessage(R.string.mine_way_no_start)
			// The page may have made room for the map, and what was chosen there stays
			open("", state.night, null, NewWay(start, null, now.stops))
			AndroidUtils.hideSoftKeyboard(activity, view)
			return
		}
		close()
		mapSearch.clear()
		LOG.info("Search page: directions to a place that was asked for" + (if (start.isHere) "" else ", from another") + ", by ${state.travel?.stringKey}")
		onDirections(AskedWay(to, describe(end), start.at, if (start.isHere) null else describe(start), chosen = state.travel, stops = now.stops))
	}

	/** Without a name OsmAnd looks up what is there. */
	private fun describe(end: WayEnd): PointDescription {
		val name = if (end.isHere) app.getString(R.string.mine_your_location) else end.name
		return PointDescription(if (name == null) PointDescription.POINT_TYPE_LOCATION else PointDescription.POINT_TYPE_ADDRESS, name.orEmpty())
	}

	/** An end of the new way, or a stop, is a spot on the map. The phone may be turned until it is chosen: then it is for the page that is there by then. */
	private fun chooseOnMap(kept: Kept) = SpotOnMap(kept.point) { there, spot ->
		PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.spotChosen(there, kept, spot)
	}.ask(activity)

	/** Back from there: with the [spot], or without one to the page as it was. */
	fun spotChosen(kept: Kept, spot: LatLon?) {
		kept.slot?.let {
			activity.mapRouteInfoMenu.show()
			onStop(it, spot, null)
			return
		}
		val way = kept.way
		val point = kept.point
		if (spot == null || way == null || point == null) {
			restore(kept)
			return
		}
		state.night = app.daynightHelper.isNightMode(ThemeUsageContext.MAP)
		state.travels = modesInOrder(app)
		state.travel = kept.travel
		choose(way, point, WayEnd(spot))
	}

	/** As it was left, with what it had found. */
	fun reopen(night: Boolean) = open(query.trim(), night)

	/** What was said is searched for at once, as if it had been typed and sent off. */
	fun searchFor(said: String, night: Boolean, at: LatLon? = null) {
		if (!state.open) {
			open("", night)
		}
		// An address can be written in several lines
		setText(said.lines().map(String::trim).filter { it.isNotEmpty() }.joinToString(", "))
		spot = at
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
		PointType.INTERMEDIATE -> if (state.slot?.isNew == false) R.string.mine_choose_stop else R.string.mine_add_stop
		PointType.HOME -> R.string.mine_home_address
		PointType.WORK -> R.string.mine_work_address
		else -> if (state.isOnTrip) R.string.mine_way_search else R.string.mine_search_here
	})

	/** Whether more can be said beside the words of the row: "Coffee" where, which house of a street. [isTyped]: what in a place that comes up while one types. */
	fun takesMore(result: SearchResult, isTyped: Boolean): Boolean = result.`object` is KindSearch || result.objectType == ObjectType.SUGGESTION
		|| result.objectType == ObjectType.STREET || result.objectType == ObjectType.POI_TYPE || isTyped && isPlace(result) && result.objectType != ObjectType.HOUSE

	/**
	 * The arrow of a row: its words go into the field, and the typing goes on after them. Of a street that is the number of a house, and
	 * where people write that first, it goes on before them.
	 */
	fun fill(result: SearchResult, text: String) {
		val street = result.`object` as? Street
		val map = (result.file ?: street?.city?.referenceFile as? BinaryMapIndexReader)?.file?.name.orEmpty()
		if (result.objectType == ObjectType.STREET && isNumberFirst(map)) {
			state.text = TextFieldValue(" " + text.trim(), TextRange(0))
			onQueryChanged()
		} else {
			setText(text.trim() + " ")
		}
	}

	/** Out of the history or the choice of home or work first, or of an end of a new way, then out of the page. */
	fun back() {
		if (state.history != null) {
			state.history = null
		} else if (state.choosing != null) {
			leaveChoice()
		} else if (state.newWay != null && state.routePoint != null) {
			leaveEnd()
		} else {
			close()
		}
	}

	/** Home or work is chosen, or not: what was there before is there again. */
	private fun leaveChoice() {
		state.choosing = null
		setText("")
		if (!isTyping) {
			AndroidUtils.hideSoftKeyboard(activity, view)
		}
	}

	fun close() {
		if (state.open) {
			left = searching.takeIf { state.searching || state.trouble != null || state.online == Online.NO_CONNECTION }
		}
		releaseKeys()
		stopSearch()
		backOnline.follow(false)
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
		spot = null
		handler.removeCallbacks(searchTyped)
		isTakenUp = false
		state.history = null
		tellDrives()
		// What is still on its way from online is for a text that is no more
		val before = searching
		searching = null
		waiting = null
		state.online = if (isToBeTold(query)) services.offers(query) else Online.OFF
		state.trouble = null
		state.chain = null
		val link = pastedLink(query)
		if (query.isBlank() || link != null) {
			stopSearch()
			state.quick = emptyList()
			state.start = null
			state.results = listOfNotNull(link?.let(::toResult))
			state.isOld = false
			state.corrected = null
			state.searching = false
			if (link != null) {
				state.online = Online.OFF
			}
		} else {
			// The list follows the typing at once
			val question = read(query)
			showAbove(question)
			val search = newSearch(query, submitted = false)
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
				} else {
					state.isOld = true
				}
				state.corrected = null
			}
			state.searching = true
			handler.postDelayed(searchTyped, TYPING_MILLIS)
		}
	}

	/** What the text asks for. While a place is being chosen, only a place. */
	private fun read(text: String): Question = if (isChoosing) questions.read(text) else ways.read(text)

	/** What does not wait for the search. */
	private fun showAbove(question: Question) {
		state.quick = quickRows.read(if (state.isOnTrip) "" else query, question, state.recents, if (state.choosing == null) ownPlaces else emptyList(), isChoosing)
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
		isTakenUp = false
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
		val line = state.quick.firstNotNullOfOrNull { row -> row.result.takeIf { isLineMeant(it) } }
		when {
			line != null -> open(line)
			// "Coffee": there is nothing to find out before the map shows it. But the way to Bank leads to a station
			kind != null && question.where.isEmpty() && !question.isMaybeName && !isChoosing && !question.isRoute ->
				open(quickRows.search(kind, question.isNearMe, question.wishes))
			// "King's Cross to work": it has to be known where the way begins
			shortcut != null && (question.from.isEmpty() || ways.isStartKnown(question, true)) -> open(shortcut)
			// The space tells the engine that the last word is complete
			else -> search("$text ", submitted = true, began)
		}
	}

	/** There is more to know now of the way that the text may be. */
	internal fun again(text: String, submitted: Boolean, began: Long) {
		// By a tap while that was looked for: nobody has to do it twice
		val isAsked = state.online == Online.ASKING
		showAbove(read(text.trim()))
		if (submitted) submit(began) else search(text, false, began)
		if (isAsked) searching?.askForNames()
	}

	/** Home, work and the parked car, which go by these names. */
	private val ownPlaces: List<Shortcut> get() = state.shortcuts + listOfNotNull(state.car?.shortcut)

	/** Home or work, if that is the name. */
	internal fun ownPlace(name: String): SearchResult? =
		ownPlaces.firstOrNull { it.point != null && it.title.equals(name, ignoreCase = true) }?.let(quickRows::placeOf)

	/** True while the next place tapped is not opened but taken: as home, as work, as a point of a route. */
	val isChoosing: Boolean get() = state.choosing != null || pointAsked != null

	/** Home or work is being set, which is not to be left to a guess. */
	val isOwnChosen: Boolean get() = state.choosing != null || state.routePoint == PointType.HOME || state.routePoint == PointType.WORK

	/** The point of a route that the next place tapped becomes. For a new way none is being typed at first: it is the one that is missing. */
	private val pointAsked: PointType? get() = state.routePoint ?: state.newWay?.missing

	/** There is a field to type in: not so before one of the ends of a new way is tapped. */
	val isTyping: Boolean get() = state.newWay == null || state.routePoint != null || state.choosing != null

	/** A stop is chosen for a route that is there, wherever it passes by. */
	private val isStop: Boolean get() = state.choosing == null && state.routePoint == PointType.INTERMEDIATE && state.slot == null && routeSearch.hasRoute

	/** Places of a kind are wanted on the way then, not around here, and so they are on a trip. */
	val isAlongRoute: Boolean get() = isStop || pointAsked == null && state.isOnTrip && routeSearch.hasRoute

	/** Whether there is a use for the car: not as a stop on the way, nor for home or work. */
	val offersCar: Boolean get() = state.choosing == null && !state.isOnTrip && (state.routePoint == null || state.routePoint == PointType.START || state.routePoint == PointType.TARGET)

	/** What people look for, for somebody who has not looked for much yet. */
	fun firstKinds(): List<QuickRow> = if (isChoosing || state.isOnTrip) emptyList() else FIRST_KINDS.mapNotNull { kinds.named(it) }.map(quickRows::rowOf)

	/** What one stops for, where the page asks for a stop. On a trip the sheet before this page has it. */
	fun kindsOnWay(): List<PlaceKind> = if (isStop) kinds.forTrip(app.routingHelper.appMode) else emptyList()

	private fun stopSearch() {
		searching = null
		waiting = null
		if (state.online == Online.ASKING) {
			// Nobody waits for the answer: it can be asked for once more
			state.online = Online.OFFERED
		}
		finder.cancel()
		nearby.cancel()
		routeSearch.cancel()
	}

	private fun search(text: String, submitted: Boolean, began: Long = SystemClock.elapsedRealtime()) {
		val search = newSearch(text, submitted, began)
		searching = search
		waiting = search
		state.trouble = null
		begin(began)
	}

	/** What a search was left with is not all that there is, and who comes back to the list gets the rest. */
	private fun takeUp(before: TypedSearch) {
		val search = newSearch(query, submitted = false)
		isTakenUp = true
		searching = search
		waiting = search
		state.trouble = null
		state.searching = true
		search.foresee(before)
		begin()
	}

	/** There is a connection again. What was found without one stays where it is. */
	private fun searchMissed() {
		val before = searching ?: return
		val isAsked = state.online == Online.NO_CONNECTION
		if (state.open && (isAsked || state.trouble == Online.NO_CONNECTION)) {
			takeUp(before)
			if (isAsked) {
				searching?.askForNames()
			}
		}
	}

	private fun newSearch(text: String, submitted: Boolean, began: Long = SystemClock.elapsedRealtime()) =
		TypedSearch(host, text, submitted, began, isAsTyped = text.trim() == asTyped)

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

	/** The text is no misspelling: only what is spelled like that is meant. */
	fun searchAsTyped() {
		handler.removeCallbacks(searchTyped)
		asTyped = query.trim()
		state.corrected = null
		state.results = emptyList()
		search(query, submitted = false)
	}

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
				leaveForMap()
				recentSearches.add(text)
				mapSearch.showPlaces(text, places, name, wishes)
			}
			// Not the type itself: without a filter, opening it would search for its name again
			isType -> results.firstOrNull { it.`object` is Amenity }?.let { open(it) }
			else -> open(best)
		}
	}

	fun open(result: SearchResult) {
		val routePoint = if (state.choosing == null) pointAsked else null
		if (routePoint != null && result.objectType != ObjectType.SUGGESTION) {
			// Only a place can be a point of a route: what else the history holds (a type, a track) is searched
			if (isPlace(result)) {
				choose(routePoint, result)
			} else {
				state.routePoint = routePoint
				setText(QuickSearchListItem.getName(app, result).orEmpty().trim())
			}
			return
		}
		when (val thing = result.`object`) {
			is KindSearch -> return open(thing)
			is NamedLine -> return openLine(thing.line)
			is AllLines -> return openLine(null)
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
		leaveForMap()
		recentSearches.add(search.title)
		mapSearch.show(search)
	}

	/** The page makes room for the places that go on the map, and so does the sheet of one that was open under it: the list of them would wait behind that. */
	private fun leaveForMap() {
		close()
		activity.contextMenu.close()
	}

	/** Its page comes up from the foot of the map, and Back leads from there to the words as they were. Null: that of all lines. */
	private fun openLine(line: TransitLine?) {
		state.text = TextFieldValue(query.trim(), TextRange(query.trim().length))
		close()
		mapSearch.clear()
		line?.let { recentSearches.add(it.title) }
		LOG.info("Search page: a line is opened, ${line?.id ?: "all of them"}")
		onLine(line)
	}

	/** The row for how all lines run, where there are any. Not while a place is being chosen, nor on a trip. */
	fun rowOfLines(): QuickRow? = if (isChoosing || state.isOnTrip || state.newWay != null || !quickRows.areLinesHere) null else quickRows.rowOfAll()

	fun isPlace(result: SearchResult): Boolean =
		result.location != null && result.objectType?.hasLocation() == true

	/** Makes the place home or work. */
	private fun choose(shortcut: Shortcut, result: SearchResult) {
		app.favoritesHelper.setSpecialPoint(result.location, shortcut.type, titleOf(result))
		leaveChoice()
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
			return choose(it, point, WayEnd(result.location, name))
		}
		state.slot?.let {
			close()
			onStop(it, result.location, PointDescription(PointDescription.POINT_TYPE_ADDRESS, name))
			return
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
	 * phone has found itself; the other points need the place. A new way that has it at one end is not offered it at the other.
	 */
	fun offersMyLocation(): Boolean = if (state.newWay?.hasHere == true) false else when (state.routePoint) {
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
		state.newWay?.let { return choose(it, point, WayEnd.HERE) }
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
		val kept = Kept("", point, state.newWay, state.travel, state.slot)
		close()
		if (kept.way != null) {
			chooseOnMap(kept)
		} else if (kept.slot != null) {
			activity.mapRouteInfoMenu.hide()
			chooseOnMap(kept)
		} else {
			activity.mapRouteInfoMenu.selectOnScreen(point)
		}
	}

	private fun openType(result: SearchResult) {
		val filter = toFilter(result)
		if (filter != null) {
			leaveForMap()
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

	/**
	 * Whether the first place of the list has the way there right under it, as in Google Maps. That is for a place that one travels to: for none round the corner and
	 * none at the other end of the country, and not for a town or a street without a number.
	 */
	fun offersWay(result: SearchResult): Boolean {
		if (isChoosing || state.isOnTrip || result.location == null || read(query).isRoute) {
			return false
		}
		val isPlace = when (val place = result.`object`) {
			is OnlinePlace -> !place.isArea && !place.isStreet
			is Amenity -> !isTown(place) && !place.isRouteTrack
			is HistoryEntry -> isTravelledTo(place, titleOf(result))
			is FavouritePoint -> true
			else -> result.objectType == ObjectType.HOUSE || result.objectType == ObjectType.STREET_INTERSECTION || result.objectType == ObjectType.LOCATION
		}
		return isPlace && lastFix.get()?.let { MapUtils.getDistance(it, result.location) in WAY_METRES } == true
	}

	/** The same for one that was looked for before. Of a street or a town the history has no more than that it is an address, and its name. */
	private fun isTravelledTo(entry: HistoryEntry, name: String): Boolean {
		val kept = onlinePlaces.find(entry)
		return if (kept != null) !OnlinePlaces.isTown(kept) else !entry.name.isAddress || name.any(Char::isDigit)
	}

	/** Whether a trip there can begin at once: it goes by the way to travel that is set, and by car one knows what that is. */
	fun offersStart(result: SearchResult): Boolean = activity.leadingMode.isDerivedRoutingFrom(ApplicationMode.CAR) && quickStart.isPossible(result.location)

	/** The way to the place of that row, without its sheet. */
	fun openWay(result: SearchResult) {
		LOG.info("Search page: the way to the first place is asked for")
		leaveFor(result) { at, name -> onDirections(AskedWay(at, name)) }
	}

	/** The trip there begins with that one tap. */
	fun startWay(result: SearchResult) {
		LOG.info("Search page: the trip to the first place begins")
		leaveFor(result, quickStart::start)
	}

	/** The page makes room for what [go] shows, and so does the sheet of another place that was open under it. */
	private fun leaveFor(result: SearchResult, go: (LatLon, PointDescription) -> Unit) {
		close()
		mapSearch.clear()
		activity.contextMenu.close()
		go(result.location, PointDescription(PointDescription.POINT_TYPE_POI, titleOf(result)))
		noteDown(result)
	}

	/** It was looked for, so it is among the places before, with all that a tap on its row would have told of it there. */
	private fun noteDown(result: SearchResult) {
		val at = result.location
		val place = result.`object`
		if ((place as? FavouritePoint)?.specialPointType != null) {
			// Home and work have cards of their own
			return
		}
		if (place is Amenity && result is KnownPlace) {
			withAll(place, ::noteDown)
			return
		}
		val told = when {
			place !is OnlinePlace -> tell(result)
			place.isPostcode -> Told(null, describePostcode(place), null)
			else -> onlinePlaces.open(place).let { Told(it, shared.describe(it), it) }
		}
		app.searchHistoryHelper.addNewItemToHistory(at.latitude, at.longitude, told.description, HistorySource.SEARCH,
			if (place is OnlinePlace) told.place else SearchHistoryHelper.createHistoryObject(told.place, result))
	}

	/** What is known of a found [place], and what its sheet calls it. [kept]: that again, if it is one from online which the history had. */
	private class Told(val place: Any?, val description: PointDescription, val kept: Amenity?)

	private fun tell(result: SearchResult): Told {
		val told = QuickSearchListItem.getPointDescriptionObject(app, result)
		// Oxford Street has an article, and that has pictures
		val article = result.spatialResult?.unitedObject?.syntheticAmenity?.takeIf {
			result.objectType == ObjectType.STREET && !it.wikidata.isNullOrEmpty() && NameRanking(it.name.orEmpty()).isNamed(titleOf(result)) }
		(result.`object` as? TileAmenity)?.let(onlinePlaces::remember)
		// The history has the name of a place from online, and where it is
		val known = (result.`object` as? HistoryEntry ?: result.relatedObject as? HistoryEntry)?.let(onlinePlaces::find)
		val place = known ?: article ?: told.second
		return Told(place, when {
			place is Amenity && !place.isRouteTrack && place !== article -> shared.describe(place)
			result.objectType == ObjectType.HOUSE || result.objectType == ObjectType.STREET -> addressOf(result, told.first)
			else -> told.first
		}, known)
	}

	private fun openPlace(result: SearchResult) {
		if (findWay(result.location, titleOf(result))) {
			return
		}
		when (val place = result.`object`) {
			is OnlinePlace -> return openOnlinePlace(place)
			is Amenity -> if (result is KnownPlace) {
				close()
				mapSearch.clear()
				return withAll(place, ::openPlace)
			}
		}
		val told = tell(result)
		val place = told.place
		close()
		mapSearch.clear()
		showPlace(result.location, told.kept?.getAdditionalInfo(OnlinePlaces.ZOOM)?.toIntOrNull() ?: whole.zoomOf(place) ?: result.preferredZoom, told.description,
			SearchHistoryHelper.createHistoryObject(place, result))
		if (told.kept != null) {
			details.complete(told.kept)
		} else if (place is Amenity && isTown(place)) {
			whole.zoomOf(place)?.let { details.round(place, placeKind(place), it) }
		}
	}

	/** Of a well-known place no more is in memory than its row tells. The rest is on its map. */
	private fun withAll(place: Amenity, then: (SearchResult) -> Unit) = Thread({
		val all = shared.complete(place)
		app.runInUIThread { then(host.toResult(all)) }
	}, "Known place").start()

	/** As its row says it: OsmAnd calls 48 Doughty Street "Doughty Street (Camden Town) 48". */
	private fun addressOf(result: SearchResult, told: PointDescription): PointDescription = texts.describe(result).let { said ->
		PointDescription(PointDescription.POINT_TYPE_ADDRESS, said.detail.ifEmpty { null }, said.title).apply { iconName = told.iconName }
	}

	private fun describePostcode(place: OnlinePlace) = PointDescription(PointDescription.POINT_TYPE_ADDRESS, place.kind, place.name)

	/**
	 * A place from online opens as the map's own where the maps on the phone have it: they know more of its lines and
	 * its outline. Else with what OpenStreetMap says of it, and a postcode as a spot with that name. A sight that Wikipedia
	 * has named, or a hotel that [Photon] has found, opens at once with what it is, and gets its address and its hours, and a
	 * town the line around it, as soon as OpenStreetMap has told them.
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
					place.isPostcode -> showPlace(at, place.zoom, describePostcode(place), null)
					else -> onlinePlaces.open(place).let { showPlace(at, place.zoom, shared.describe(it), it) }
				}
			}
			if (known == null && place.hasMore) {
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
	fun isMoreToCome(place: Amenity): Boolean = services.asks(SearchService.NAMES) && place is TileAmenity

	/** The sheet of that place is open: one that only the tiles of the map know has more to tell once OpenStreetMap is asked. */
	fun onOpened(place: Any?) {
		if (place is TileAmenity) {
			details.ask(place)
		}
	}

	/** The language that places are to be named in. */
	internal fun language(): String = app.language?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().language

	/** Whether the cards of home and work say how long the drive there takes: where a drive from here is what a tap on one leads to. */
	val tellsDrives: Boolean get() {
		val way = state.newWay ?: return state.routePoint == null && !state.isOnTrip
		return way.isFromHere && state.routePoint != PointType.START && state.travel?.isDerivedRoutingFrom(ApplicationMode.CAR) == true
	}

	/** The app is on the screen again, perhaps after hours and somewhere else. */
	fun onResume() {
		if (state.open) {
			tellDrives()
		}
	}

	private fun tellDrives() = if (state.choosing == null && tellsDrives && query.isBlank()) drives.show(state.shortcuts) else drives.stop()

	/**
	 * The card of home or work: the way there comes up, as in Google Maps, by car if it has said how long the drive takes, and to the car on
	 * foot. For a point of a route the place is taken as that. On a trip its sheet opens: it may be a stop on the way.
	 */
	fun go(shortcut: Shortcut) {
		val isCar = shortcut.type == SpecialPointType.PARKING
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
			travel = if (isDrive) Travel.DRIVE else if (isCar) Travel.WALK else null))
	}

	/** Home or work by its name: its sheet opens. */
	fun open(shortcut: Shortcut) {
		val point = shortcut.point
		if (point == null) {
			// It has no place yet: that is asked for first, also on the way to a route
			state.choosing = shortcut
			return
		}
		pointAsked?.let { routePoint ->
			val at = LatLon(point.latitude, point.longitude)
			val way = state.newWay
			val slot = state.slot
			if (way != null) {
				choose(way, routePoint, WayEnd(at, shortcut.title))
			} else if (slot != null) {
				close()
				onStop(slot, at, PointDescription(PointDescription.POINT_TYPE_ADDRESS, shortcut.title))
			} else {
				close()
				activity.mapRouteInfoMenu.selectAddress(shortcut.title, at, routePoint)
			}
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
		// More than that it could not take at once
		val text = if (questions.isLetter(query)) questions.read(query).name else query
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

	fun icon(result: SearchResult): Drawable? = kindIcons.of(result)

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
		past.clear()
		state.recents = state.recents - recent
		state.history = state.history?.mapNotNull { days -> PastDays(days.title, days.all - recent).takeIf { it.all.isNotEmpty() } }
		Thread {
			recentPlaces.remove(recent)
			app.runInUIThread { loadSuggestions() }
		}.start()
	}

	/** All that was looked for before, on a page of its own. What is known of it stands there at once. */
	fun openHistory() {
		hideKeyboard()
		state.history = byDays(state.recents)
		Thread {
			val all = byDays(recentPlaces.list(forRoute = false, isAll = true))
			app.runInUIThread {
				if (state.history != null) {
					state.history = all
				}
			}
		}.start()
	}

	private fun loadSuggestions() {
		state.shortcuts = ownPlaces(app)
		state.car = parkedCar(app)
		tellDrives()
		// Reads the history database. For a point of a route: the places that routes went to as well
		val forRoute = pointAsked != null
		past[forRoute]?.let { state.recents = it }
		Thread {
			val recents = recentPlaces.list(forRoute)
			past[forRoute] = recents
			onlinePlaces.keep(app.searchHistoryHelper.getHistoryEntries(true))
			app.runInUIThread {
				state.recents = recents
				state.isHistoryRead = true
			}
		}.start()
	}

	internal companion object {
		private val LOG = PlatformUtil.getLog(SearchPage::class.java)
		private const val TYPING_MILLIS = 120L
		private const val EXIT_MILLIS = 250L
		private const val PAST_MILLIS = 500L
		private const val PLACE_ZOOM = 16
		/** So far away is a place that one travels to and need not first look up how. */
		private val WAY_METRES = 1000.0..100_000.0
		/** By their titles in mine_kinds.txt. */
		private val FIRST_KINDS = listOf("Restaurants", "Hotels", "Petrol stations", "Doctors", "Attractions")
	}
}
