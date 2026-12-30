package net.osmand.plus.mine.saved

import androidx.annotation.ColorInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.myplaces.favorites.ShareFavoritesAsyncTask

/**
 * What can be done with the lists of saved places and with the places in them, on the page of the lists and in the sheet of each. Some of it asks
 * something first, one thing at a time. [onChange]: called after each change, with the list as it is now if it was that itself which has changed.
 */
class SavedEdits(private val activity: MapActivity, private val saved: SavedPlaces, private val sheet: SaveSheet, private val onChange: (SavedList?) -> Unit) {

	/** A new list is being named. */
	var isNaming by mutableStateOf(false)
		private set

	// The list or the place that the question is about
	var changing by mutableStateOf<SavedList?>(null)
		private set
	var deleting by mutableStateOf<SavedList?>(null)
		private set
	var describing by mutableStateOf<FavouritePoint?>(null)
		private set

	/** What was removed last, while it can come back. */
	var removed by mutableStateOf<FavouritePoint?>(null)
		private set

	private val app = activity.getApp()

	fun askName() {
		isNaming = true
	}

	fun askChange(list: SavedList) {
		changing = list
	}

	fun askDelete(list: SavedList) {
		deleting = list
	}

	fun askDescription(point: FavouritePoint) {
		describing = point
	}

	/** Nothing is asked any more. */
	fun dismiss() {
		isNaming = false
		changing = null
		deleting = null
		describing = null
	}

	/** What was removed is gone for good. */
	fun forget() {
		removed = null
	}

	/** What was removed a moment ago, in the list or on the page that one comes from, can come back here as well. */
	fun takeOver(point: FavouritePoint?) {
		removed = point
	}

	fun create(name: String, @ColorInt colour: Int) {
		dismiss()
		saved.create(name, colour)
		tell("a list is made")
	}

	fun change(list: SavedList, name: String, @ColorInt colour: Int) {
		dismiss()
		val changed = saved.change(list, name, colour)
		if (changed == null) {
			app.showShortToastMessage(app.getString(R.string.mine_list_exists, name))
		} else {
			// What was taken out of it a moment ago would come back to one of the old name
			removed?.takeIf { it.category == list.id }?.let {
				it.category = changed.id
				if (colour != list.colour) {
					it.color = colour
				}
			}
			tell("a list is changed", changed)
		}
	}

	fun delete(list: SavedList) {
		dismiss()
		saved.delete(list)
		if (removed?.category == list.id) {
			forget()
		}
		tell("a list is deleted")
	}

	fun show(list: SavedList, shown: Boolean) {
		saved.show(list, shown)
		tell("a list is ${if (shown) "shown" else "hidden"} on the map")
	}

	/** All saved places come off the map, or those of the lists that are not hidden are back. */
	fun showAny(shown: Boolean) {
		saved.areShown = shown
		tell("saved places are ${if (shown) "on" else "off"} the map")
	}

	/** The list as a file for other apps, by OsmAnd's own way of sharing a group of favourites. */
	fun share(list: SavedList) {
		val group = app.favoritesHelper.getGroup(list.id) ?: return
		OsmAndTaskManager.executeTask(ShareFavoritesAsyncTask(activity, group, null))
	}

	/** The sheet with the lists, for a place that is to be in another. */
	fun move(point: FavouritePoint, night: Boolean) = sheet.open(point, night) { tell("a place is moved") }

	fun describe(point: FavouritePoint, name: String, note: String) {
		dismiss()
		saved.describe(point, name, note)
		tell("a place is described")
	}

	fun remove(point: FavouritePoint) {
		saved.remove(point)
		removed = point
		tell("a place is removed")
	}

	/** What was removed last is back. */
	fun undo() {
		val point = removed ?: return
		removed = null
		saved.restore(point)
		tell("a place is back")
	}

	/** [event]: what has happened, without names, for the log. */
	private fun tell(event: String, changed: SavedList? = null) {
		LOG.info("Saved places: $event")
		activity.refreshMap()
		onChange(changed)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SavedEdits::class.java)
	}
}
