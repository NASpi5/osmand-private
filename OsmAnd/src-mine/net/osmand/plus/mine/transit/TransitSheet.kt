package net.osmand.plus.mine.transit

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.directions.MapFit
import net.osmand.plus.mine.directions.fitBetween
import net.osmand.plus.mine.directions.withRoom
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.utils.AndroidUtils
import net.osmand.util.MapUtils
import java.io.IOException

/**
 * Where one bus or train goes and when it is at each of its stops, and all that leaves a stop next: pages that lie over the sheet of
 * a stop, over the directions, or over the journey that somebody is on, wherever a departure was tapped. As in Google Maps one leads to the next, from a
 * bus to one of its stops and from there to the next bus, and Back goes the same way back. The map above shows where that bus or train goes.
 *
 * A line that was looked for has a page as well, and so has the state of all lines. Those lie over the bare map.
 *
 * The page on top is asked for again and again as long as it is to be seen.
 *
 * [coveredByTrip]: how much of the top of the screen the next turn of a trip takes, in pixels; 0 without a trip. [isOnJourney]: somebody is on a journey by
 * public transport.
 */
class TransitSheet(private val activity: MapActivity, private val sources: TransitSources, private val lines: TflLines, private val layer: TransitLayer,
	private val mapFit: MapFit, private val planner: TransitPlanner, private val coveredByTrip: () -> Int, private val isOnJourney: () -> Boolean) {

	/** What it was opened from. */
	private enum class Opener { PLACE, DIRECTIONS, JOURNEY, SEARCH }

	val sheet = RisingSheet(onGone = ::onGone)

	/** What is there; null while the sheet is away. */
	var page by mutableStateOf<TransitPage?>(null)
		private set

	/** There is another page behind it. */
	var isBehind by mutableStateOf(false)
		private set

	/** So much of the top of the screen is not for it: see [coveredByTrip]. */
	var covered by mutableIntStateOf(0)
		private set

	/** What the clock says: how many minutes are left is counted from it. */
	var now by mutableLongStateOf(System.currentTimeMillis())
		private set
	var night by mutableStateOf(false)
		private set

	/** The journey is looked for that goes by the bus or the train of this page. */
	var isTaking by mutableStateOf(false)
		private set

	private val main = Handler(Looper.getMainLooper())
	private val pages = ArrayList<TransitPage>()
	private var scope: CoroutineScope? = null
	private var watching: Job? = null

	/** The number of the last question: what comes for the page before is not for the one that is there now, and what it has not asked for yet nobody needs. */
	@Volatile private var request = 0

	/** The question that is under way, and the page that it is for. */
	private var question: Job? = null
	private var asking: TransitPage? = null

	private var opener = Opener.PLACE

	/** OsmAnd's sheet under this one: out of sight, and out of the way of fingers. The sheet of a journey sees to that itself. */
	private var under: View? = null

	/** The place whose sheet that is. */
	private var place: LatLon? = null

	/** How many of OsmAnd's screens there were when this one came. */
	private var screens = 0

	/** The search bar stands at the top of the map above it. Not over the directions, and not on a trip. */
	private var hasSearchBar = false

	/** The map as it was before a page moved it. */
	private var before: RotatedTileBox? = null

	private val view: ComposeView = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { TransitSheetUi(this@TransitSheet) }
	}

	private val onBack = object : OnBackPressedCallback(true) {
		override fun handleOnBackPressed() = back()
	}

	val isOpen: Boolean get() = sheet.isShown

	/** How high it is, in OsmAnd's words for the sheet of a place. Null while it is away. */
	val menuState: Int?
		get() = if (!isOpen) null else when (sheet.height) {
			SheetHeight.LOW -> MenuState.HEADER_ONLY
			SheetHeight.HALF -> MenuState.HALF_SCREEN
			SheetHeight.FULL -> MenuState.FULL_SCREEN
		}

	/** It lies over the sheet of a place. */
	val isOverPlace: Boolean get() = isOpen && opener == Opener.PLACE

	/** What it is about was looked for, and it lies over the bare map. */
	val isOverMap: Boolean get() = isOpen && opener == Opener.SEARCH

	/** What stands in the search bar then. */
	var title: String? = null
		private set

	/** Back leads from its first page to where that was looked for. */
	var onSearchAgain: () -> Unit = {}

	/** Over all that OsmAnd puts on its map. */
	fun attach() {
		scope = MainScope()
		(activity.findViewById<View>(R.id.fragmentContainer).parent as ViewGroup).addView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
	}

	fun detach() {
		scope?.cancel()
		scope = null
		main.removeCallbacksAndMessages(null)
		onBack.remove()
		request++
		pages.clear()
		// It is there for longer than this screen
		layer.showRun(null, null, night)
	}

	/** What was looked for and all that it led to, for the screen after this one: the phone was turned. */
	class Kept internal constructor(internal val title: String?, internal val pages: List<TransitPage>, internal val height: SheetHeight)

	/** Null if there is nothing of the kind. */
	fun keep(): Kept? = if (isOverMap && pages.isNotEmpty()) Kept(title, pages.toList(), sheet.height) else null

	fun restore(kept: Kept, night: Boolean) {
		this.night = night
		title = kept.title
		cover(Opener.SEARCH)
		for (page in kept.pages) {
			page.trouble = null
			page.askedAt = 0
			page.isLookedAt = false
			pages.add(page)
		}
		sheet.moveTo(kept.height)
		turnTo(pages.last())
	}

	/** Where in the window its upper edge is, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (view.visibility != View.VISIBLE || view.height == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, view.height.toFloat()).toInt()
	}

	/** Comes up with that page, or turns to it if it is there already. Not if there is nothing that it could be opened from. */
	fun open(next: TransitPage, night: Boolean) {
		this.night = night
		if (!isOpen) {
			cover(when {
				activity.contextMenu.isVisible -> Opener.PLACE
				activity.mapRouteInfoMenu.isVisible -> Opener.DIRECTIONS
				isOnJourney() -> Opener.JOURNEY
				else -> return
			})
		}
		add(next)
	}

	/** Over the bare map with a line that was looked for, or with how all of them run. [around]: where the nearest stations are to be. */
	fun search(line: TransitLine?, around: LatLon, night: Boolean) {
		if (isOpen) {
			uncover()
		}
		this.night = night
		title = line?.title ?: activity.getString(R.string.mine_lines_state)
		cover(Opener.SEARCH)
		add(if (line == null) StatesPage(sources.lines, around) else LinePage(sources.lines, line, around))
	}

	private fun add(next: TransitPage) {
		pages.add(next)
		if (pages.size > MOST_PAGES) {
			pages.removeAt(0)
		}
		turnTo(next)
	}

	/** One of the stops of a bus or a train: all that leaves there, of the same line at first. */
	fun openStop(from: RunPage, stop: Stop) = openStop(from.source, from.line.mode, from.line.name, stop)

	internal fun openStop(from: LinePage, stop: Stop) = openStop(from.source, from.line.mode, from.asked.name, stop)

	private fun openStop(source: StopSource, mode: String, line: String, stop: Stop) {
		val at = stop.place ?: return
		val isBus = mode == Leg.BUS || mode == COACH
		val isPier = mode == Tfl.RIVER_BUS && source.service == TransitService.TFL
		val place = BoardPlace(at, stop.name, !isBus && !isPier, isBus, stop.id, isPier = isPier)
		open(BoardPage(sources.at(place, source), place, line, null, 0L), night)
	}

	fun openRun(from: BoardRow, departure: Departure) = open(RunPage(from.source, from.line, departure, from.departures), night)

	/** A line of London by what TfL calls it. False if there is none of that name, or TfL is not to be asked, or does not answer. */
	fun openLine(id: String, around: LatLon, night: Boolean = this.night): Boolean {
		if (!sources.hasTfl) {
			return false
		}
		open(LinePage(sources.lines, lines.find(id) ?: return false, around), night)
		return true
	}

	/** Another one of its stations. */
	internal fun turnTo(page: LinePage, station: LineStation) {
		if (station !== page.station) {
			page.turnTo(station)
			turnTo(page)
		}
	}

	/** Another one of its ways. */
	internal fun turnTo(page: LinePage, way: LineWay) {
		page.turnTo(way)
		draw()
	}

	/** Another one of the same line. */
	fun turnTo(page: RunPage, departure: Departure) {
		if (departure !== page.departure) {
			page.turnTo(departure)
			turnTo(page)
		}
	}

	/** Back to the page before, or to what lies under the first one, or led to it. */
	fun back() {
		if (pages.size < 2) {
			val isSearched = isOverMap
			close()
			if (isSearched) {
				onSearchAgain()
			}
			return
		}
		pages.removeAt(pages.lastIndex)
		turnTo(pages.last().also { it.isLookedAt = false })
	}

	/** Back to what lies under it, with the map as it was. */
	fun close() {
		if (!isOpen) {
			return
		}
		val before = before
		uncover()
		if (opener == Opener.DIRECTIONS) {
			mapFit.release()
			activity.mapRouteInfoMenu.findMenuFragment()?.get()?.fitRouteToMap()
		} else if (before != null) {
			activity.mapView.animatedDraggingThread.startMoving(before.latitude, before.longitude, before.zoom, before.zoomFloatPart.toFloat())
		}
	}

	/** Called before each frame of the window: it goes with what it was opened from, and makes way for whatever comes over that. [night]: the map is dark. */
	fun follow(night: Boolean) {
		if (!isOpen) {
			return
		}
		if (isLeft()) {
			return uncover()
		}
		covered = coveredByTrip()
		if (this.night != night) {
			this.night = night
			draw()
		}
	}

	/** Something else has the map now, and it stays where it is. */
	fun leave() {
		if (isOpen) {
			uncover()
		}
	}

	/** The location button: that spot in the middle of the map above it. */
	fun lookAt(spot: LatLon, metres: Double) = fit(listOf(spot), metres)

	/** The journey goes by this one, and its page is there again. */
	fun take(page: RunPage) {
		val ride = page.ride ?: return
		isTaking = true
		planner.take(ride, page.departure) { isFound ->
			isTaking = false
			if (!isFound) {
				activity.app.showShortToastMessage(R.string.mine_run_none)
			} else if (this.page === page) {
				close()
			}
		}
	}

	/** Whether the journey of the directions can go by it: one is at the stop by then. */
	fun canTake(page: RunPage): Boolean = opener == Opener.DIRECTIONS && page.isOther && !page.departure.isCancelled && planner.reaches(page.ride, page.departure, now)

	/** What is there makes way for it. */
	private fun cover(from: Opener) {
		val menu = activity.contextMenu
		val isPlace = from == Opener.PLACE
		opener = from
		place = if (isPlace) menu.latLon else null
		screens = screens()
		before = null
		val routing = activity.app.routingHelper
		hasSearchBar = opener != Opener.DIRECTIONS && !routing.isRoutePlanningMode && !routing.isFollowingMode
		covered = coveredByTrip()
		pages.clear()
		// The last one that comes is asked first, and OsmAnd's sheet has one of its own
		onBack.remove()
		activity.onBackPressedDispatcher.addCallback(activity, onBack)
		val isFull = isPlace && menu.currentMenuState == MenuState.FULL_SCREEN
		view.visibility = View.VISIBLE
		sheet.moveTo(if (isFull) SheetHeight.FULL else SheetHeight.HALF)
		sheet.show()
		under = when (opener) {
			Opener.PLACE -> R.id.fragmentContainer
			Opener.DIRECTIONS -> R.id.routeMenuContainer
			Opener.JOURNEY, Opener.SEARCH -> null
		}?.let { id -> activity.findViewById(id) }
		under?.let { other ->
			other.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
				if (under === other) {
					other.visibility = View.INVISIBLE
				}
			}.start()
		}
		// The search bar may have been away
		activity.refreshMap()
	}

	private fun uncover() {
		under?.let {
			under = null
			it.animate().cancel()
			it.alpha = 1f
			it.visibility = View.VISIBLE
		}
		onBack.remove()
		watching?.cancel()
		request++
		before = null
		layer.showRun(null, null, night)
		sheet.hide()
		// The round buttons come back to where they were
		activity.refreshMap()
	}

	private fun onGone() {
		view.visibility = View.GONE
		page = null
		pages.clear()
	}

	private fun isLeft(): Boolean {
		val menu = activity.contextMenu
		val place = place
		val isThere = when (opener) {
			Opener.PLACE -> menu.isVisible && menu.latLon.let { it != null && place != null && MapUtils.getDistance(it, place) < SAME_PLACE_M }
			Opener.DIRECTIONS -> activity.mapRouteInfoMenu.isVisible && !menu.isVisible
			Opener.JOURNEY -> isOnJourney() && !activity.mapRouteInfoMenu.isVisible && !menu.isVisible
			// The place that was there before it may still be on its way down
			Opener.SEARCH -> !(menu.isActive && menu.isVisible) && !activity.mapRouteInfoMenu.isVisible && !activity.app.routingHelper.isFollowingMode
		}
		return !isThere || screens() > screens || activity.dashboard.isVisible
	}

	private fun screens(): Int = activity.supportFragmentManager.backStackEntryCount

	private fun turnTo(next: TransitPage) {
		page = next
		isBehind = pages.size > 1
		isTaking = false
		draw()
		look(next)
		watch(next)
	}

	/** Asks for what is on the page, at once if it is not there yet, and again when that is old. */
	private fun watch(page: TransitPage) {
		if (question?.isActive == true) {
			// It is cut off: whoever comes back to that page has to ask again
			asking?.askedAt = 0
		}
		watching?.cancel()
		val id = ++request
		watching = scope?.launch {
			while (true) {
				now = System.currentTimeMillis()
				val isSeen = view.isShown && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
				if (isSeen && question?.isActive != true && now - page.askedAt >= page.source.restMillis) {
					page.askedAt = now
					asking = page
					question = launch { ask(page, id) }
				}
				delay(TICK_MS)
			}
		}
	}

	private suspend fun ask(page: TransitPage, id: Int) {
		fun tell(change: () -> Unit) {
			main.post {
				if (id == request) {
					change()
				}
			}
		}
		try {
			withContext(Dispatchers.IO) {
				when (page) {
					is RunPage -> askRun(page, id, ::tell)
					is BoardPage -> page.source.board(page.place) { told -> tell { hear(page) { page.hear(told) } } }
					is LinePage -> askLine(page, id, ::tell)
					is StatesPage -> page.stops.states().let { told -> tell { hear(page) { page.hear(told) } } }
				}
			}
		} catch (e: IOException) {
			if (id == request && !page.isFilled(System.currentTimeMillis())) {
				page.trouble = sourceTrouble(activity, e, R.string.mine_departures_failed) {
					page.trouble = null
					page.askedAt = 0
					watch(page)
				}
			}
		}
	}

	@Throws(IOException::class)
	private fun askRun(page: RunPage, id: Int, tell: (() -> Unit) -> Unit) {
		val source = page.source
		var departure = page.departure
		if (departure.run == null) {
			// Its number is on the board of the stop
			source.departures(page.line)?.let { due ->
				departure = RunPage.find(departure, due) ?: departure
				tell { page.hear(due) }
			}
		}
		source.run(page.line, departure) { run -> tell { hear(page) { page.hear(run) } } }
		tell(page::hearNothing)
		if (id == request && departure.run != null && (page.departures.size < 2 || source.service != TransitService.TRANSITOUS)) {
			source.departures(page.line)?.let { due -> tell { page.hear(due) } }
		}
	}

	/** First where it goes, then what comes next and how it runs, and at last how its tracks lie. */
	@Throws(IOException::class)
	private fun askLine(page: LinePage, id: Int, tell: (() -> Unit) -> Unit) {
		val stops = page.stops
		val known = page.ways
		val ways = known ?: stops.ways(page.asked)
		val near = if (known == null) ways.near(page.around, NEAREST) else page.near
		if (known == null) {
			val paths = ways.paths(emptyMap())
			tell { hear(page) { page.hear(ways, near, paths) } }
		}
		val station = page.station ?: near.firstOrNull()
		if (station != null && id == request) {
			val due = stops.due(page.asked, station.stops)
			tell { hear(page) { page.hear(station, due) } }
		}
		if (id == request) {
			stops.stateOf(page.line.id)?.let { state -> tell { page.hear(state) } }
		}
		if (page.line.isBus) {
			return
		}
		var tracks = page.tracks
		for (way in ways.main(MOST_TRACKS).filter { it !in tracks }) {
			// Not if another page is there by now. What is not to be had at the moment is asked for the next time
			val track = (if (id == request) stops.track(page.asked, way) else null) ?: return
			tracks = tracks + (way to track)
			val told = tracks
			val paths = ways.paths(told)
			tell { hear(page) { page.hear(told, paths) } }
		}
	}

	private fun hear(page: TransitPage, change: () -> Unit) {
		change()
		now = System.currentTimeMillis()
		draw()
		look(page)
		LOG.info("Public transport: " + when (page) {
			is RunPage -> page.run.let { run -> "a page of one ${page.line.mode} has ${run?.stops?.size ?: 0} stops, ${run?.stops?.count { it.isLive } ?: 0} of them live, " +
				"${run?.away ?: "nobody knows how many"} to go until here, ${run?.path?.size ?: 0} points of its way" }
			is BoardPage -> "a page of a stop has ${page.board?.rows?.sumOf { it.departures.size } ?: 0} departures of ${page.board?.rows?.size ?: 0} lines"
			is LinePage -> "a page of a line has ${page.ways?.all?.size ?: 0} ways and ${page.near.size} stations near here, ${page.due?.sumOf { it.departures.size } ?: "no"} departures for " +
				"${page.due?.size ?: 0} places, ${page.paths.sumOf { it.size }} points of its way"
			is StatesPage -> "the page of all lines has ${page.lines?.size ?: 0} of them, ${page.lines?.count { it.notices.isNotEmpty() } ?: 0} with a trouble"
		})
	}

	/** On the map is the bus, the train or the line that was looked at last. */
	private fun draw() = when (val page = pages.lastOrNull { it is RunPage || it is LinePage }) {
		is RunPage -> layer.showRun(page.run, page.line, night)
		is LinePage -> layer.showLine(page, night)
		else -> layer.showRun(null, null, night)
	}

	/** The map goes to where the bus or the train is ahead of here, or to the stop. Once: somebody may move it then. */
	private fun look(page: TransitPage) {
		if (page.isLookedAt) {
			return
		}
		val isOwn = page is BoardPage && place.let { it != null && MapUtils.getDistance(page.place.latLon, it) < SAME_PLACE_M }
		if (isOwn && before == null) {
			// It is there already
			page.isLookedAt = true
			return
		}
		val spots = when (page) {
			is RunPage -> page.run?.let { run ->
				val from = minOf(run.own, maxOf(run.next ?: run.own, run.own - MOST_BEFORE))
				run.stops.subList(from, (page.off ?: run.stops.lastIndex) + 1).mapNotNull { it.place }
			}.orEmpty()
			is BoardPage -> listOf(page.place.latLon)
			is LinePage -> spotsOf(page)
			is StatesPage -> emptyList()
		}
		if (spots.isNotEmpty()) {
			page.isLookedAt = true
			fit(spots, if (page is BoardPage) STOP_METRES else RUN_METRES)
		}
	}

	/** All that the line comes by, or a station that was turned to, with some of those on both sides of it. */
	private fun spotsOf(page: LinePage): List<LatLon> {
		val ways = page.ways ?: return emptyList()
		val station = page.station
		val stops = page.way?.stops.orEmpty()
		val at = if (page.isWhole || station == null) -1 else stops.indexOfFirst { ways.isAt(it, station) }
		return (if (at < 0) ways.all.flatMap { it.stops } else stops.subList(maxOf(0, at - BESIDE), minOf(stops.size, at + BESIDE + 1))).mapNotNull { it.place }
	}

	/** All of these [spots] in the part of the map above the sheet, with at least so many [metres] around their middle. */
	private fun fit(spots: List<LatLon>, metres: Double) {
		val part = QuadRect(0.0, 0.0, 0.0, 0.0)
		spots.forEach { MapUtils.insetLatLonRect(part, it.latitude, it.longitude) }
		val shown = part.withRoom(metres)
		val map = activity.mapView
		val box = map.currentRotatedTileBox
		if (before == null) {
			before = map.rotatedTileBox
		}
		val below = (box.pixHeight * (1 - RisingSheet.HALF_SHARE)).toInt()
		val above = maxOf(coveredByTrip(), AndroidUtils.getStatusBarHeight(activity) + if (hasSearchBar) AndroidUtils.dpToPx(activity, SEARCH_BAR_DP) else 0)
			.takeIf { it < below - AndroidUtils.dpToPx(activity, LEAST_ROOM_DP) } ?: 0
		activity.fitBetween(shown, above, below)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TransitSheet::class.java)
		const val COACH = "coach"
		const val TICK_MS = 5_000L
		const val FADE_MS = 200L
		const val SAME_PLACE_M = 30.0
		const val MOST_PAGES = 20
		/** One that is further away than so many stops is not to be seen on the map. */
		const val MOST_BEFORE = 4
		/** So many stations near here a line has on its page. */
		const val NEAREST = 3
		/** Each of them is a question to TfL. */
		const val MOST_TRACKS = 4
		/** So many stops on each side of a station are on the map with it. */
		const val BESIDE = 2
		const val RUN_METRES = 250.0
		const val STOP_METRES = 200.0
		const val SEARCH_BAR_DP = 72f
		const val LEAST_ROOM_DP = 80f
	}
}
