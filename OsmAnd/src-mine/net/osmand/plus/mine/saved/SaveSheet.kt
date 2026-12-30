package net.osmand.plus.mine.saved

import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.ColorInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.place.onlineAddress
import net.osmand.plus.mine.place.placeSavedWith

/** What the sheet "Save to list" shows. */
class SaveState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var lists by mutableStateOf(emptyList<SavedList>())

	/** The place in each list that it is in, and the lists that are ticked, by OsmAnd's names for them. Those count once "Done" is pressed. */
	var saved by mutableStateOf(emptyList<SavedIn>())
	var ticked by mutableStateOf(emptySet<String>())

	/** A new list is being named. */
	var naming by mutableStateOf(false)

	/** The place's name and note are being written. */
	var describing by mutableStateOf(false)
}

/**
 * "Save to list", as in Google Maps: each list has a box, and the place is in those that are ticked once "Done" is pressed. It opens from the sheet of a
 * place, and for a row in the sheet of a list. OsmAnd has a form for this, with the list as one of its fields.
 */
class SaveSheet(private val activity: MapActivity, private val places: SavedPlaces) {

	val state = SaveState()

	private val app = activity.getApp()

	/** The sheet of the place that is to be saved; null for a row in the sheet of a list. */
	private var menu: MapContextMenu? = null
	private var onChange: () -> Unit = {}

	/** "Done": this sheet is on its way out, and a second tap on it is none. */
	private var isDone = false

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { SaveSheetUi(this@SaveSheet) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	/** For the place whose sheet is open. False for home, work and the parked car: OsmAnd's form has those. */
	fun open(menu: MapContextMenu, night: Boolean): Boolean {
		val point = places.of(menu.`object`, menu.latLon, menu.titleStr.orEmpty())
		if (point?.isSpecialPoint == true) {
			return false
		}
		begin(menu, point, night) {}
		return true
	}

	/** For a saved place. [onChange]: called when it is in other lists, or has another name. */
	fun open(point: FavouritePoint, night: Boolean, onChange: () -> Unit) = begin(null, point, night, onChange)

	private fun begin(from: MapContextMenu?, point: FavouritePoint?, night: Boolean, changed: () -> Unit) {
		menu = from
		onChange = changed
		isDone = false
		state.night = night
		state.lists = places.lists()
		state.saved = point?.let(places::listsOf).orEmpty()
		state.ticked = state.saved.mapTo(HashSet()) { it.list.id }
		state.naming = false
		state.describing = false
		state.open = true
	}

	fun close() {
		state.open = false
	}

	fun tick(list: SavedList) {
		state.ticked = if (list.id in state.ticked) state.ticked - list.id else state.ticked + list.id
	}

	/** The place is in the lists that are ticked, and in no other. The sheet leaves by itself after it. */
	fun done() {
		if (isDone) {
			return
		}
		isDone = true
		val before = state.saved
		val (kept, left) = before.partition { it.list.id in state.ticked }
		val come = state.lists.filter { list -> list.id in state.ticked && before.none { it.list.id == list.id } }
		if (left.isEmpty() && come.isEmpty()) {
			return
		}
		// Out of one list and into another it takes along what was written about it
		val moved = left.zip(come)
		moved.forEach { (from, to) -> places.move(from.point, to) }
		val points = (kept + moved.map { it.first }).mapTo(ArrayList()) { it.point }
		come.drop(moved.size).forEach { list -> (points.firstOrNull()?.let { places.copy(it, list) } ?: save(list))?.let(points::add) }
		left.drop(moved.size).forEach { places.remove(it.point) }
		tell(before.size, left, come, points.size)
		renew(before, points)
	}

	private fun tell(before: Int, left: List<SavedIn>, come: List<SavedList>, now: Int) {
		val said = when {
			now == 0 && before == 0 -> app.getString(R.string.mine_save_failed, come.first().name)
			come.size == 1 && left.isEmpty() -> app.getString(R.string.mine_saved_to, come.first().name)
			come.size == 1 && left.size == 1 -> app.getString(R.string.mine_moved_to, come.first().name)
			come.isEmpty() && left.size == 1 -> app.getString(R.string.mine_removed_from, left.first().list.name)
			now == 0 -> app.getString(R.string.mine_saved_removed)
			else -> app.resources.getQuantityString(R.plurals.mine_saved_in_lists, now, now)
		}
		// Neither the place nor the lists
		LOG.info("Saved places: a place is in $now lists, and was in $before")
		app.showShortToastMessage(said)
	}

	/** A new list, with the place in it. */
	fun create(name: String, @ColorInt colour: Int) {
		state.naming = false
		val list = places.create(name, colour)
		state.lists = places.lists()
		state.ticked += list.id
		done()
	}

	/** For a place in one list. One in several has a note in each, which is written where that stands. */
	fun describe(name: String, note: String) {
		val point = state.saved.singleOrNull()?.point ?: return
		state.describing = false
		places.describe(point, name, note)
		renew(state.saved, listOf(point))
	}

	private fun save(list: SavedList): FavouritePoint? {
		val menu = menu ?: return null
		// That of a place from online is known better than by the phone's maps, which have a sentence for one that they do not know
		val street = (menu.`object` as? Amenity)?.let(::onlineAddress)?.ifEmpty { null }
			?: menu.streetStr.orEmpty().takeUnless { menu.searchingAddress() || it == PointDescription.getAddressNotFoundStr(activity) }.orEmpty()
		val title = if (menu.hasValidTitle()) menu.titleStr.orEmpty() else ""
		val name = title.ifBlank { street }.ifBlank { app.getString(R.string.mine_dropped_pin) }
		return places.save(name, menu.latLon, street, menu.`object`, list)
	}

	/** The map, and the sheet of the place if it is open, show it as it is [now]. [before]: as it was saved until then. */
	private fun renew(before: List<SavedIn>, now: List<FavouritePoint>) {
		activity.refreshMap()
		onChange()
		val menu = activity.contextMenu
		val shown = savedIn(menu.`object`)
		val saved = now.firstOrNull() ?: before.firstOrNull()?.point ?: return
		if (!menu.isVisible || this.menu == null && now.none { it === shown } && before.none { it.point === shown }) {
			return
		}
		val point = now.find { it === shown } ?: now.firstOrNull()
		if (point != null) {
			menu.update(menu.latLon, point.getPointDescription(activity), point)
			return
		}
		// No longer a saved place
		val amenity = menu.menuController?.builder?.amenity ?: menu.`object`.let { it as? Amenity ?: (it as? BaseDetailsObject)?.syntheticAmenity }
			?: placeSavedWith(saved)
		menu.update(menu.latLon, describeUnsaved(activity, saved, amenity), amenity)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SaveSheet::class.java)
	}
}
