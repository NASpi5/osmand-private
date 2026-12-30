package net.osmand.plus.mine.saved

import android.os.SystemClock
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.directions.fitBetween
import net.osmand.plus.mine.directions.withRoom
import net.osmand.plus.mine.map.MapBefore
import net.osmand.plus.mine.map.MapFingers
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.map.SheetView
import net.osmand.plus.mine.place.Wikipedia
import net.osmand.plus.mine.search.FoundPhotos
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.utils.AndroidUtils
import net.osmand.util.MapUtils

/** What the sheet of a list shows. */
class ListState {
	var night by mutableStateOf(false)

	/** On its way out of the screen the sheet still has what was there last. */
	var list by mutableStateOf<SavedList?>(null)
	var places by mutableStateOf(emptyList<SavedPlace>())
	var order by mutableStateOf(SavedOrder.NEAREST)

	/** Goes up when the places are to be seen from the first of them on. */
	var version by mutableIntStateOf(0)
}

/**
 * A list of saved places in a sheet over the lower half of the map, as in Google Maps. The map shows where all of them are, and none of other lists; those of
 * one that is hidden are there for so long. A row tells what the place is, how far, whether it is open, and what one has written about it.
 *
 * The sheet makes room for a map that is moved by hand and for the place that is opened, and is there again after that.
 *
 * [covered]: how much of the top of the map the search bar takes, in pixels. [onOpen]: one of the places is tapped. [onDeleted]: the list is no more.
 */
class ListSheet(private val activity: MapActivity, private val saved: SavedPlaces, saveSheet: SaveSheet, private val lastFix: LastFix, val wikipedia: Wikipedia,
	private val covered: () -> Int, private val onOpen: (FavouritePoint) -> Unit, private val onDeleted: () -> Unit) {

	/** What the screen before this one had open, which went because the phone was turned. */
	class Kept internal constructor(internal val id: String, internal val height: SheetHeight, internal val order: SavedOrder, internal val before: MapBefore.Left?,
		internal val removed: RemovedPlace?)

	val state = ListState()
	val edits = SavedEdits(activity, saved, saveSheet, ::onChanged)
	val photos = FoundPhotos(wikipedia)

	private val app = activity.getApp()
	private val rows = SavedRows(app, lastFix)
	private val before = MapBefore(activity)
	private val fingers = MapFingers(activity) { makeRoom() }
	private val view = SheetView(activity, onGone = { if (!isOpen) empty() }) { ListSheetUi(this) }
	val sheet: RisingSheet get() = view.sheet

	/** A list is open, whether there is room for its sheet just now or not. */
	var isOpen = false
		private set

	/** OsmAnd's name for its group. Null while none is open. */
	val id: String? get() = if (isOpen) state.list?.id else null

	/** Its name, for the search bar. */
	val title: String? get() = if (isOpen) state.list?.name else null

	/** Saved places are on the map at all, also without the list. */
	val areShown: Boolean get() = saved.areShown

	/** It is all the way up, and only the search bar is left of the map. */
	val isFull: Boolean get() = sheet.isShown && sheet.height == SheetHeight.FULL

	/** The map has yet to go to where the places are. */
	private var isToFit = false

	/** The saved places have not changed since, by OsmAnd's clock for them. */
	private var knownAt = 0L

	/** When the rows were made, and where the phone was then. */
	private var shownAt = 0L
	private var shownFrom: LatLon? = null
	private var scope: CoroutineScope? = null
	private val reading = Mutex()

	fun attach(parent: ViewGroup, index: Int) {
		scope = MainScope()
		view.attach(parent, index)
		activity.mapView.addTouchListener(fingers)
	}

	fun detach() {
		// The map's layer outlives this screen
		close()
		activity.mapView.removeTouchListener(fingers)
		scope?.cancel()
		scope = null
	}

	fun keep(): Kept? = id?.let { Kept(it, sheet.height, state.order, before.left, edits.removed) }

	/** False if the list is no more. */
	fun restore(kept: Kept, night: Boolean): Boolean {
		state.order = kept.order
		if (!open(kept.id, night)) {
			return false
		}
		sheet.moveTo(kept.height)
		// The map is where it was, or at one of the places
		isToFit = false
		before.restore(kept.before)
		edits.takeOver(kept.removed)
		return true
	}

	/** [id]: OsmAnd's name for its group. False if there is no such list. */
	fun open(id: String, night: Boolean): Boolean {
		val list = find(id) ?: return false
		state.night = night
		isOpen = true
		isToFit = true
		before.forget()
		edits.dismiss()
		edits.forget()
		sheet.moveTo(SheetHeight.HALF)
		show(list)
		state.version++
		activity.refreshMap()
		LOG.info("Saved places: a list is open over the map, with ${list.points.size} places")
		return true
	}

	/** Its places are wanted, not only its name at the foot of the map. */
	fun raise() {
		if (sheet.height == SheetHeight.LOW) {
			sheet.moveTo(SheetHeight.HALF)
		}
	}

	fun close() {
		if (!isOpen) {
			return
		}
		isOpen = false
		before.forget()
		edits.dismiss()
		edits.forget()
		layer.setOpenList(null)
		sheet.hide()
		if (view.isAway) {
			empty()
		}
		activity.refreshMap()
	}

	private fun empty() {
		state.list = null
		state.places = emptyList()
	}

	/** Called as the map's controls come and go. [hasRoom]: nothing else is over the map. */
	fun follow(hasRoom: Boolean, night: Boolean) {
		state.night = night
		if (isOpen && hasRoom) {
			val isOld = !sheet.isShown && SystemClock.elapsedRealtime() - shownAt > SavedRows.FRESH_MILLIS
			if (isOld || app.favoritesHelper.lastModifiedTime != knownAt) {
				// They have changed on the sheet of a place, or on a screen of OsmAnd's
				renew()
			} else {
				measure()
			}
		}
		if (isOpen && hasRoom) {
			view.show()
			if (isToFit) {
				fit()
			}
		} else {
			sheet.hide()
		}
		before.follow(isOpen && hasRoom)
	}

	/** How far the places are and which of them are open may be another matter by now, and so may be the list. */
	fun renew() {
		if (isOpen) {
			state.list?.let { find(it.id) }?.let(::show) ?: close()
		}
	}

	/** The rows go with the phone. */
	private fun measure() {
		val here = lastFix.get() ?: return
		val from = shownFrom
		if (from == null || MapUtils.getDistance(from, here) > STEP_METRES) {
			shownFrom = here
			rows.measure(state.places, here)
		}
	}

	fun edge(spot: IntArray): Int? = view.edge(spot)

	fun fade(alpha: Float, isAway: Boolean) = view.fade(alpha, isAway)

	/** The map is to be seen: the sheet goes down to the name of the list. */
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
		state.version++
		return true
	}

	fun sort(order: SavedOrder) {
		state.order = order
		state.list?.let(::show)
		state.version++
	}

	/** The map goes to the place, and comes back with the list. */
	fun open(place: SavedPlace) {
		before.leave()
		onOpen(place.point)
	}

	/** The row of a place is on the screen: what the maps know of that place and of those right after it is read, and its picture asked for. */
	suspend fun read(place: SavedPlace) {
		reading.withLock {
			if (place.readAt == 0L) {
				state.places.drop(state.places.indexOf(place).coerceAtLeast(0)).take(AT_ONCE).filter { it.readAt == 0L }.forEach { one ->
					one.known = withContext(Dispatchers.Default) { rows.read(one.point) }
					one.readAt = SystemClock.elapsedRealtime()
				}
			}
		}
		val found = place.known?.found ?: return
		scope?.let { scope -> photos.ask(scope, found, state.places.mapNotNull { it.known?.found }) }
	}

	private val layer get() = activity.mapLayers.favouritesLayer

	private fun find(id: String): SavedList? = saved.lists().find { it.id == id }

	private fun show(list: SavedList) {
		knownAt = app.favoritesHelper.lastModifiedTime
		shownAt = SystemClock.elapsedRealtime()
		shownFrom = lastFix.get()
		state.list = list
		state.places = rows.of(list.points, state.order, state.places)
		layer.setOpenList(list.id)
	}

	/** [changed]: the list as it is now, which has another id with another name. */
	private fun onChanged(changed: SavedList?) {
		if (!isOpen) {
			return
		}
		val list = changed ?: state.list?.let { find(it.id) }
		if (list != null) {
			show(list)
		} else {
			close()
			onDeleted()
		}
	}

	/** All of its places come into view, between the search bar and the sheet. */
	private fun fit() {
		if (sheet.stopOf(sheet.height) == 0f) {
			// Nobody knows yet how much of the map it takes
			activity.refreshMap()
			return
		}
		isToFit = false
		val points = state.list?.points.orEmpty()
		if (points.isEmpty()) {
			return
		}
		val part = QuadRect(0.0, 0.0, 0.0, 0.0)
		points.forEach { MapUtils.insetLatLonRect(part, it.latitude, it.longitude) }
		val below = sheet.stopOf(sheet.height).toInt()
		val above = covered().takeIf { it < below - AndroidUtils.dpToPx(activity, LEAST_ROOM_DP) } ?: 0
		activity.fitBetween(part.withRoom(ROOM_METRES), above, below)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(ListSheet::class.java)
		/** So much map to each side of the middle, which one place alone needs. */
		const val ROOM_METRES = 200.0
		const val LEAST_ROOM_DP = 80f
		/** With so many metres behind the phone the distances are others. */
		const val STEP_METRES = 100.0
		/** As many rows as the screen has when the sheet is all the way up. */
		const val AT_ONCE = 8
	}
}
