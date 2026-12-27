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
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.views.layers.PlaceDetailsObject

/** What the sheet "Save to list" shows. */
class SaveState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var lists by mutableStateOf(emptyList<SavedList>())

	/** The saved place, null for one that is in no list yet. */
	var point by mutableStateOf<FavouritePoint?>(null)

	/** A new list is being named. */
	var naming by mutableStateOf(false)

	/** The place's name and note are being written. */
	var describing by mutableStateOf(false)
}

/**
 * "Save to list", as in Google Maps: a tap on a list saves a place there or moves it there, a tap on the list
 * it is in takes it out. It opens from the sheet of a place, and for a place on the page of saved ones. OsmAnd
 * has a form for this, with the list as one of its fields.
 */
class SaveSheet(private val activity: MapActivity, private val places: SavedPlaces) {

	val state = SaveState()

	private val app = activity.getApp()

	/** The sheet of the place that is to be saved; null for a place on the page of saved ones. */
	private var menu: MapContextMenu? = null
	private var onChange: () -> Unit = {}

	/** A list was chosen: this sheet is on its way out, and a second tap on it is none. */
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
		val point = menu.saved
		if (point?.isSpecialPoint == true) {
			return false
		}
		begin(menu, point, night) {}
		return true
	}

	/** For a saved place. [onChange]: called when it is in another list, or has another name. */
	fun open(point: FavouritePoint, night: Boolean, onChange: () -> Unit) = begin(null, point, night, onChange)

	private fun begin(from: MapContextMenu?, point: FavouritePoint?, night: Boolean, changed: () -> Unit) {
		menu = from
		onChange = changed
		isDone = false
		state.night = night
		state.point = point
		state.lists = places.lists()
		state.naming = false
		state.describing = false
		state.open = true
	}

	fun close() {
		state.open = false
	}

	/** The sheet leaves by itself after it. */
	fun choose(list: SavedList) {
		if (isDone) {
			return
		}
		isDone = true
		val point = state.point
		val said = when {
			point == null -> {
				state.point = save(list)
				if (state.point != null) R.string.mine_saved_to else R.string.mine_save_failed
			}
			point.category == list.id -> {
				places.remove(point)
				state.point = null
				R.string.mine_removed_from
			}
			else -> {
				places.move(point, list)
				R.string.mine_moved_to
			}
		}
		LOG.info("Saved places: ${LOGGED[said]}")
		app.showShortToastMessage(app.getString(said, list.name))
		renew(point)
	}

	/** A new list, with the place in it. */
	fun create(name: String, @ColorInt colour: Int) {
		state.naming = false
		val list = places.create(name, colour)
		if (state.point?.category != list.id) {
			choose(list)
		}
	}

	fun describe(name: String, note: String) {
		val point = state.point ?: return
		state.describing = false
		places.describe(point, name, note)
		renew(point)
	}

	private fun save(list: SavedList): FavouritePoint? {
		val menu = menu ?: return null
		val street = if (menu.searchingAddress()) "" else menu.streetStr.orEmpty()
		val title = if (menu.hasValidTitle()) menu.titleStr.orEmpty() else ""
		val name = title.ifBlank { street }.ifBlank { app.getString(R.string.mine_dropped_pin) }
		return places.save(name, menu.latLon, street, menu.`object`, list)
	}

	/** The map, and the sheet of the place if it is open, show it as it is now. [before]: as it was saved until now. */
	private fun renew(before: FavouritePoint?) {
		activity.refreshMap()
		onChange()
		val menu = activity.contextMenu
		val point = state.point
		val saved = point ?: before ?: return
		if (!menu.isVisible || this.menu == null && saved !== menu.saved) {
			return
		}
		if (point != null) {
			menu.update(menu.latLon, point.getPointDescription(activity), point)
			return
		}
		// No longer a saved place: what the map has there, else a pin with its name
		val amenity = menu.menuController?.builder?.amenity ?: (menu.`object` as? BaseDetailsObject)?.syntheticAmenity
		if (amenity != null) {
			menu.update(menu.latLon, activity.mapLayers.poiMapLayer.getObjectName(amenity)
				?: PointDescription(PointDescription.POINT_TYPE_POI, saved.name), amenity)
		} else {
			menu.update(menu.latLon, PointDescription(PointDescription.POINT_TYPE_LOCATION, saved.name), null)
		}
	}

	/** The saved place whose sheet this is. */
	private val MapContextMenu.saved: FavouritePoint?
		get() = `object` as? FavouritePoint ?: (`object` as? PlaceDetailsObject)?.favouritePoint

	private companion object {
		val LOG = PlatformUtil.getLog(SaveSheet::class.java)
		/** What is written down of it: neither the place nor the list. */
		val LOGGED = mapOf(R.string.mine_saved_to to "a place is saved", R.string.mine_save_failed to "a place is not saved",
			R.string.mine_removed_from to "a place is removed", R.string.mine_moved_to to "a place is in another list")
	}
}
