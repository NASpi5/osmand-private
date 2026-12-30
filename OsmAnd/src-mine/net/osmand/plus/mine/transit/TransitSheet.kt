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
 * The page on top is asked for again and again as long as it is to be seen.
 *
 * [coveredByTrip]: how much of the top of the screen the next turn of a trip takes, in pixels; 0 without a trip. [isOnJourney]: somebody is on a journey by
 * public transport.
 */
class TransitSheet(private val activity: MapActivity, private val sources: TransitSources, private val layer: TransitLayer, private val mapFit: MapFit,
	private val planner: TransitPlanner, private val coveredByTrip: () -> Int, private val isOnJourney: () -> Boolean) {

	/** What it was opened from. */
	private enum class Opener { PLACE, DIRECTIONS, JOURNEY }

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

	/** The number of the last question: what comes for the page before is not for the one that is there now. */
	private var request = 0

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
	}

	/** Where in the window its upper edge is, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (view.visibility != View.VISIBLE || view.height == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, view.height.toFloat()).toInt()
	}

	/** Comes up with that page, or turns to it if it is there already. */
	fun open(next: TransitPage, night: Boolean) {
		this.night = night
		if (!isOpen && !cover()) {
			return
		}
		pages.add(next)
		if (pages.size > MOST_PAGES) {
			pages.removeAt(0)
		}
		turnTo(next)
	}

	/** One of the stops of a bus or a train: all that leaves there, of the same line at first. */
	fun openStop(from: RunPage, stop: Stop) {
		val at = stop.place ?: return
		val isBus = from.line.mode == Leg.BUS || from.line.mode == COACH
		val place = BoardPlace(at, stop.name, !isBus, isBus, stop.id)
		open(BoardPage(sources.at(place, from.source), place, from.line.name, null, 0L), night)
	}

	fun openRun(from: BoardRow, departure: Departure) = open(RunPage(from.source, from.line, departure, from.departures), night)

	/** Another one of the same line. */
	fun turnTo(page: RunPage, departure: Departure) {
		if (departure !== page.departure) {
			page.turnTo(departure)
			turnTo(page)
		}
	}

	/** Back to the page before, or to what lies under the first one. */
	fun back() {
		if (pages.size < 2) {
			return close()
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

	/** Called before each frame of the window: it goes with what it was opened from, and makes way for whatever comes over that. */
	fun follow() {
		if (!isOpen) {
			return
		}
		if (isLeft()) {
			uncover()
		} else {
			covered = coveredByTrip()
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

	/** What is there makes way for it. False if there is nothing that it could be opened from. */
	private fun cover(): Boolean {
		val menu = activity.contextMenu
		val isPlace = menu.isVisible
		opener = if (isPlace) Opener.PLACE else if (activity.mapRouteInfoMenu.isVisible) Opener.DIRECTIONS else if (isOnJourney()) Opener.JOURNEY else return false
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
			Opener.JOURNEY -> null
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
		return true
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
		}
		return !isThere || screens() > screens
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
		watching?.cancel()
		val id = ++request
		watching = scope?.launch {
			var question: Job? = null
			while (true) {
				now = System.currentTimeMillis()
				val isSeen = view.isShown && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
				if (isSeen && question?.isActive != true && now - page.askedAt >= page.source.restMillis) {
					page.askedAt = now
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
					is RunPage -> askRun(page, ::tell)
					is BoardPage -> page.source.board(page.place) { told -> tell { hear(page) { page.hear(told) } } }
				}
			}
		} catch (e: IOException) {
			if (page.toldAt == 0L) {
				page.trouble = sourceTrouble(activity, e, R.string.mine_departures_failed) {
					page.trouble = null
					page.askedAt = 0
					watch(page)
				}
			}
		}
	}

	@Throws(IOException::class)
	private fun askRun(page: RunPage, tell: (() -> Unit) -> Unit) {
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
		if (departure.run != null && (page.departures.size < 2 || source.service != TransitService.TRANSITOUS)) {
			source.departures(page.line)?.let { due -> tell { page.hear(due) } }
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
		})
	}

	/** On the map is the bus or the train that was looked at last. */
	private fun draw() {
		val page = pages.lastOrNull { it is RunPage } as? RunPage
		layer.showRun(page?.run, page?.line, night)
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
		}
		if (spots.isNotEmpty()) {
			page.isLookedAt = true
			fit(spots, if (page is RunPage) RUN_METRES else STOP_METRES)
		}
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
		const val RUN_METRES = 250.0
		const val STOP_METRES = 200.0
		const val SEARCH_BAR_DP = 72f
		const val LEAST_ROOM_DP = 80f
	}
}
