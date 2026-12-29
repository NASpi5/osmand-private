package net.osmand.plus.mine.search

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.place.Wikipedia

/** What the list shows. */
class FoundListState {
	var night by mutableStateOf(false)

	/** The places that pass all that is [chosen]. */
	var places by mutableStateOf(emptyList<FoundPlace>())

	/** What the places can be narrowed down to: "Open now", and what some of them have and others do not. */
	var filters by mutableStateOf(emptyList<String>())
	var chosen by mutableStateOf(emptySet<String>())

	/** Goes up with each new list: that one begins at its top. */
	var version by mutableIntStateOf(0)

	/**
	 * What was looked for on a trip, where no search bar tells it: the list has that at its head, with a cross, and its
	 * places can be made stops. Null at all other times.
	 */
	var tripTitle by mutableStateOf<String?>(null)

	/** On a trip the list is there before anything is found. */
	var isWaiting by mutableStateOf(false)

	/** How many pixels of the top of the screen are not for the list: those of the search bar, or of the next turn. */
	var bar by mutableIntStateOf(0)
}

/**
 * The places that a search has put on the map as a list, in a sheet over the lower half of it, as in Google Maps: each
 * with what it is, how far, and whether it is open, the nearest first. Above the list is what the places can be narrowed
 * down to, and the pins on the map go by that.
 *
 * It makes room for a map that is moved by hand, and for the sheet of a place that is opened.
 *
 * [onAddStop]: a place that was found on a trip is to be one of its stops.
 */
class FoundList(private val activity: MapActivity, private val pins: SearchPinsLayer, private val lastFix: LastFix, val wikipedia: Wikipedia,
	private val onOpen: (Amenity) -> Unit, private val onDirections: (Amenity) -> Unit, private val onAddStop: (Amenity) -> Unit,
	private val onClose: () -> Unit) {

	val state = FoundListState()
	val sheet = RisingSheet { view.visibility = View.GONE }

	/** Called when the list has come to be about one part of the trip, or about all of it again. */
	var onPart: () -> Unit = {}

	private val app = activity.getApp()
	private val reader = FoundPlaces(app)
	private val costs = StopCosts(app)
	val photos = FoundPhotos(wikipedia)
	private val openNow = reader.filterOf(Wish.OPEN_NOW)
	private var scope: CoroutineScope? = null
	private var reading: Job? = null

	/** All that were found: in the order in which they get their pins, and in that of the list. */
	private var found = emptyList<FoundPlace>()
	private var listed = emptyList<FoundPlace>()

	/** What the search has asked for besides the kind of places. */
	private var wishes = emptySet<Wish>()

	/** A search is under way: what the one before it had found stays in the list until then. */
	private var isWaiting by state::isWaiting

	/** Whether the map has the room for it: no place, no page and no route is open. */
	private var hasRoom = false

	private val view: ComposeView = ComposeView(activity).apply {
		visibility = View.GONE
		setContent { FoundListUi(this@FoundList) }
	}

	/** Whether it is all the way up, and only the search bar is left of the map. */
	val isFull: Boolean get() = sheet.isShown && sheet.height == SheetHeight.FULL

	/** Whether only the places in one part of the trip are in it. */
	val isOfPart: Boolean get() = reader.parts.any { it in state.chosen }

	/** Whether it covers more of the map than its foot. */
	val isInTheWay: Boolean get() = sheet.isShown && sheet.height != SheetHeight.LOW

	/** How much of the foot of the map it covers, or will once it is there. In pixels. */
	val covered: Int
		get() = if (sheet.height == SheetHeight.LOW) 0
			else (((view.parent as? View)?.height ?: 0) * RisingSheet.HALF_SHARE).toInt()

	/** Where in the window its upper edge is, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (view.visibility != View.VISIBLE || view.height == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, view.height.toFloat()).toInt()
	}

	fun attach(parent: ViewGroup, index: Int) {
		scope = MainScope()
		parent.addView(view, index, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
	}

	fun detach() {
		scope?.cancel()
		scope = null
	}

	/**
	 * Another search begins: its places will come up at half of the screen. [wishes]: only those are asked for that have all
	 * of that. [tripTitle]: what a search on a trip is for.
	 */
	fun begin(wishes: Set<Wish> = emptySet(), tripTitle: String? = null) {
		reading?.cancel()
		state.tripTitle = tripTitle
		if (tripTitle != null) {
			state.places = emptyList()
			state.filters = emptyList()
		}
		pins.clear()
		found = emptyList()
		listed = emptyList()
		this.wishes = wishes
		state.chosen = wishes.mapTo(LinkedHashSet(), reader::filterOf)
		isWaiting = true
		sheet.moveTo(SheetHeight.HALF)
	}

	/**
	 * Puts the places that a search has found on the map and in the list, best first. [byDistance]: the list has those
	 * first that are nearest to the spot [around] which they were looked for; without it, it keeps their order. [onWay]:
	 * where they are along the route of a trip. [onPins] is called once the pins are there.
	 */
	fun show(places: List<Amenity>, byDistance: Boolean, around: LatLon? = null, onWay: List<PlaceOnWay> = emptyList(),
		onPins: () -> Unit) {
		// The pins need not wait for what the list tells of the places, unless they go by that
		val atOnce = state.chosen.isEmpty()
		if (atOnce) {
			pins.show(places)
			onPins()
		}
		reading?.cancel()
		val origin = around ?: lastFix.origin()
		val here = lastFix.near(origin)
		val wishes = wishes
		reading = scope?.launch {
			val began = System.nanoTime()
			val read = withContext(Dispatchers.Default) {
				reader.read(places.filter { it.location != null }, origin, here, onWay.associateBy { it.place }, wishes)
			}
			isWaiting = false
			found = read
			listed = if (byDistance) read.sortedBy { it.metres } else read
			if (openNow in state.chosen && read.isNotEmpty() && read.none { it.isOpen != null }) {
				// The tiles of the map have no hours: all of the places are better than none
				state.chosen -= openNow
				app.showShortToastMessage(R.string.mine_found_no_hours)
			}
			val untold = state.chosen.filterTo(HashSet()) { filter -> filter != openNow && read.isNotEmpty() && read.none { filter in it.offers } }
			if (untold.isNotEmpty()) {
				// The map says so of none, which need not mean that none has it
				state.chosen -= untold
				app.showShortToastMessage(R.string.mine_found_not_told)
			}
			state.filters = filters(read)
			LOG.info("Found list: ${read.size} places read in ${(System.nanoTime() - began) / 1_000_000} ms, " +
				"${read.count { it.isOpen == true }} open and ${read.count { it.isOpen == false }} closed now, " +
				"${state.filters.size} filters")
			narrow()
			if (!atOnce) {
				if (state.chosen.isEmpty()) {
					pins.show(places)
				}
				onPins()
			}
			follow(hasRoom, state.night)
		}
	}

	fun clear() {
		reading?.cancel()
		isWaiting = false
		pins.clear()
		found = emptyList()
		listed = emptyList()
		wishes = emptySet()
		state.chosen = emptySet()
		sheet.hide()
	}

	/** The cross at the head of the list of a trip. */
	fun close() = onClose()

	/** Called as the map's controls come and go. [hasRoom]: nothing but the search is on the map. */
	fun follow(hasRoom: Boolean, night: Boolean) {
		this.hasRoom = hasRoom
		state.night = night
		if (!hasRoom || found.isEmpty() && !isWaiting) {
			sheet.hide()
		} else if ((found.isNotEmpty() || state.tripTitle != null) && !sheet.isShown) {
			view.visibility = View.VISIBLE
			sheet.show()
		}
	}

	/** A tap on the map takes all that is over it away, and the next one brings it back: so it does with the list. */
	fun fade(alpha: Float, isAway: Boolean) {
		if (view.visibility == View.GONE) {
			return
		}
		val visibility = if (isAway) View.INVISIBLE else View.VISIBLE
		if (view.visibility != visibility) {
			view.visibility = visibility
		}
		if (view.alpha != alpha) {
			view.alpha = alpha
		}
	}

	/** The map is moved: the list goes down to its first line. */
	fun makeRoom() {
		if (sheet.isShown) {
			sheet.moveTo(SheetHeight.LOW)
		}
	}

	/** Back: a list that is all the way up comes down to half of the screen. False if there was nothing to do. */
	fun stepDown(): Boolean {
		if (!isFull) {
			return false
		}
		sheet.moveTo(SheetHeight.HALF)
		// As under a finger, which takes the list to its beginning before the sheet comes down
		state.version++
		return true
	}

	fun open(place: FoundPlace) = onOpen(place.place)

	fun openDirections(place: FoundPlace) = onDirections(place.place)

	fun addStop(place: FoundPlace) = onAddStop(place.place)

	fun toggle(filter: String) {
		val isPart = filter in reader.parts
		// Of the parts of the trip one at a time is meant
		val others = if (isPart) state.chosen - reader.parts.toSet() else state.chosen - filter
		state.chosen = if (filter in state.chosen) others else others + filter
		narrow()
		LOG.info("Found list: ${state.places.size} of ${found.size} places pass ${state.chosen.size} filters")
		if (state.chosen.isEmpty()) {
			pins.show(found.map { it.place })
			activity.refreshMap()
		}
		if (isPart) {
			onPart()
		}
	}

	/** The row of a place is on the screen: works out when that closes or opens next, asks for its picture, and on a trip for what a stop there costs. */
	suspend fun readNext(place: FoundPlace) {
		scope?.let { photos.ask(it, place, state.places) }
		if (place.isOpen != null && place.next == null) {
			place.next = withContext(Dispatchers.Default) { reader.next(place.place) }
		}
		if (place.ahead.isNotEmpty() && place.cost == null) {
			place.cost = costs.of(place.place.location)?.let { costOnWay(app, it) }
		}
	}

	private fun narrow() {
		state.places = listed.filter(::fits)
		state.version++
		if (state.chosen.isNotEmpty()) {
			pins.show(found.filter(::fits).map { it.place })
			activity.refreshMap()
		}
	}

	private fun fits(place: FoundPlace): Boolean =
		state.chosen.all { if (it == openNow) place.isOpen == true else it in place.offers }

	/** Those that part the places, by how many of them have it. What all of them have, or one alone, parts nothing. */
	private fun filters(places: List<FoundPlace>): List<String> {
		val count = HashMap<String, Int>()
		places.forEach { place -> place.offers.forEach { count[it] = (count[it] ?: 0) + 1 } }
		// Near, in the middle, near the end: in that order, whatever the numbers
		val parts = reader.parts.filter { (count.remove(it) ?: 0) in 1 until places.size }
		val offers = count.entries.filter { it.value > 1 && it.value < places.size }
			.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
			.take(MOST_FILTERS).map { it.key }
		val hours = if (places.any { it.isOpen != null }) listOf(openNow) else emptyList()
		// One that is on stays, so that it can be turned off, and is to be seen: the search may have asked for it
		return (parts + hours + state.chosen + offers).distinct()
	}

	private companion object {
		val LOG = PlatformUtil.getLog(FoundList::class.java)
		const val MOST_FILTERS = 12
	}
}
