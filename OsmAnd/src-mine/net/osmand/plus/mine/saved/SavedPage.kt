package net.osmand.plus.mine.saved

import android.content.Intent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.myplaces.favorites.ShareFavoritesAsyncTask
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import java.text.Collator

/** One saved place, as the page shows it. */
class SavedPlace(val point: FavouritePoint, val name: String, val detail: String, val metres: Double,
	val distance: String, val sign: SavedSign)

/** Home or work: [place] is null until it is set. */
class SavedLabel(val type: PointType, @StringRes val titleId: Int, @DrawableRes val iconId: Int, val place: SavedPlace?)

/** The order of the places in a list. */
enum class SavedOrder(@StringRes val titleId: Int) {
	NEAREST(R.string.mine_saved_nearest), NEWEST(R.string.mine_saved_newest), NAME(R.string.mine_saved_by_name)
}

/** What the page of saved places shows. */
class SavedState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var labels by mutableStateOf(emptyList<SavedLabel>())
	var lists by mutableStateOf(emptyList<SavedList>())

	/** The list whose places are shown, or null: the lists themselves are. */
	var list by mutableStateOf<SavedList?>(null)
	var places by mutableStateOf(emptyList<SavedPlace>())
	var order by mutableStateOf(SavedOrder.NEAREST)

	/** What was removed last, while it can come back. */
	var removed by mutableStateOf<FavouritePoint?>(null)

	// The dialog over the page, at most one: a new list, or the list or the place it is about
	var naming by mutableStateOf(false)
	var changing by mutableStateOf<SavedList?>(null)
	var deleting by mutableStateOf<SavedList?>(null)
	var describing by mutableStateOf<SavedPlace?>(null)
}

/**
 * The saved places, as Google Maps' Saved tab has them: home and work, then the lists, each with its places a
 * tap away. Lists can be made, named, coloured, hidden on the map, shared and deleted here, places moved,
 * renamed and removed. OsmAnd's own screen of favourites, for its folders and for imports, is one row away.
 * [covered]: how much of the map's top the bars lie over.
 */
class SavedPage(private val activity: MapActivity, private val saved: SavedPlaces, private val sheet: SaveSheet,
	private val covered: () -> Int, private val choosePoint: (PointType) -> Unit) {

	val state = SavedState()

	private val app = activity.getApp()
	private val lastFix = LastFix(app)

	// The page draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { SavedPageUi(this@SavedPage) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun open(night: Boolean) {
		state.night = night
		state.list = null
		state.removed = null
		dismissDialog()
		load()
		state.open = true
	}

	/** With one of the lists open. */
	fun openList(id: String, night: Boolean) {
		open(night)
		state.lists.find { it.id == id }?.let { open(it) }
	}

	/** Back: from a list to the lists, from the lists to the map. */
	fun back() {
		if (state.list != null) {
			state.list = null
		} else {
			state.open = false
		}
	}

	fun close() {
		state.open = false
	}

	fun open(list: SavedList) {
		state.list = list
		state.places = places(list)
	}

	fun sort(order: SavedOrder) {
		state.order = order
		state.list?.let { state.places = places(it) }
	}

	/** The place on the map, with its sheet. */
	fun open(place: SavedPlace) {
		close()
		val point = place.point
		app.settings.setMapLocationToShow(point.latitude, point.longitude, PLACE_ZOOM,
			point.getPointDescription(app), false, point)
		activity.readLocationToShow()
	}

	/** Home or work: its place, or the search page to set it. */
	fun open(label: SavedLabel) {
		val place = label.place
		if (place != null) {
			open(place)
		} else {
			set(label)
		}
	}

	/** Asks the search page where home or work is. */
	fun set(label: SavedLabel) {
		close()
		choosePoint(label.type)
	}

	/** All places of a list in view on the map, where they show from now on. */
	fun showOnMap(list: SavedList) {
		if (list.points.isEmpty()) {
			return
		}
		close()
		if (!list.isShown) {
			saved.show(list, true)
		}
		activity.contextMenu.close()
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
		val map = activity.mapView
		val top = covered()
		val free = if (top < map.currentRotatedTileBox.pixHeight / 2) map.currentRotatedTileBox.pixHeight - top else 0
		map.fitRectToMap(
			list.points.minOf { it.longitude } - AROUND_DEGREES, list.points.maxOf { it.longitude } + AROUND_DEGREES,
			list.points.maxOf { it.latitude } + AROUND_DEGREES, list.points.minOf { it.latitude } - AROUND_DEGREES,
			0, free, if (free > 0) top / 2 else 0)
		activity.refreshMap()
	}

	fun show(list: SavedList, shown: Boolean) {
		saved.show(list, shown)
		renew("a list is ${if (shown) "shown" else "hidden"} on the map")
	}

	fun create(name: String, @ColorInt colour: Int) {
		dismissDialog()
		saved.create(name, colour)
		renew("a list is made")
	}

	fun change(list: SavedList, name: String, @ColorInt colour: Int) {
		dismissDialog()
		val changed = saved.change(list, name, colour)
		if (changed == null) {
			app.showShortToastMessage(app.getString(R.string.mine_list_exists, name))
			return
		}
		if (state.list != null) {
			state.list = changed
		}
		renew("a list is changed")
	}

	fun delete(list: SavedList) {
		dismissDialog()
		saved.delete(list)
		state.list = null
		renew("a list is deleted")
	}

	/** The list as a file for other apps, by OsmAnd's own way of sharing a group of favourites. */
	fun share(list: SavedList) {
		val group = app.favoritesHelper.getGroup(list.id) ?: return
		OsmAndTaskManager.executeTask(ShareFavoritesAsyncTask(activity, group, null))
	}

	/** The sheet with the lists, for a place that is to be in another. */
	fun move(place: SavedPlace) = sheet.open(place.point, state.night) { renew("a place is moved") }

	fun describe(place: SavedPlace, name: String, note: String) {
		dismissDialog()
		saved.describe(place.point, name, note)
		renew("a place is described")
	}

	fun remove(point: FavouritePoint) {
		saved.remove(point)
		state.removed = point
		renew("a place is removed")
	}

	/** What was removed last is back. */
	fun undo() {
		val point = state.removed ?: return
		state.removed = null
		saved.restore(point)
		renew("a place is back")
	}

	fun dismissDialog() {
		state.naming = false
		state.changing = null
		state.deleting = null
		state.describing = null
	}

	/** OsmAnd's own screen of favourites: its folders, imports, and changes to many places at once. */
	fun manage() {
		close()
		app.settings.FAVORITES_TAB.set(R.string.shared_string_my_favorites)
		activity.startActivity(Intent(activity, app.appCustomization.myPlacesActivity)
			.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	/** Shows the lists as they are now, here and on the map. [event]: what happened, without names, for the log. */
	private fun renew(event: String) {
		LOG.info("Saved places: $event")
		load()
		activity.refreshMap()
	}

	private fun load() {
		val favourites = app.favoritesHelper
		state.labels = listOf(
			SavedLabel(PointType.HOME, R.string.mine_home, R.drawable.mine_ic_home,
				favourites.getSpecialPoint(SpecialPointType.HOME)?.let { place(it, here()) }),
			SavedLabel(PointType.WORK, R.string.mine_work, R.drawable.mine_ic_work,
				favourites.getSpecialPoint(SpecialPointType.WORK)?.let { place(it, here()) }))
		state.lists = saved.lists()
		state.list?.let { before ->
			val now = state.lists.find { it.id == before.id }
			state.list = now
			state.places = now?.let { places(it) }.orEmpty()
		}
	}

	private fun places(list: SavedList): List<SavedPlace> {
		val from = here()
		val places = list.points.map { place(it, from) }
		return when (state.order) {
			SavedOrder.NEAREST -> places.sortedBy { it.metres }
			SavedOrder.NEWEST -> places.sortedByDescending { it.point.timestamp }
			SavedOrder.NAME -> Collator.getInstance().let { collator ->
				places.sortedWith { one, other -> collator.compare(one.name, other.name) }
			}
		}
	}

	/** Where the phone is or was last, else the middle of the map. */
	private fun here(): LatLon = lastFix.get() ?: app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }

	private fun place(point: FavouritePoint, from: LatLon): SavedPlace {
		// One's own note says more than the address
		val detail = point.description?.takeIf { it.isNotBlank() } ?: point.address?.takeIf { it.isNotBlank() }
		val metres = MapUtils.getDistance(from, point.latitude, point.longitude)
		val colour = app.favoritesHelper.getColorWithCategory(point, app.getColor(R.color.color_favorite))
		return SavedPlace(point, point.getDisplayName(app), detail.orEmpty().lineSequence().first(), metres,
			OsmAndFormatter.getFormattedDistance(metres.toFloat(), app), SavedSign(app, point, colour))
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SavedPage::class.java)
		const val PLACE_ZOOM = 17
		/** So much map around the places of a list: some 200 metres, which one place alone needs. */
		const val AROUND_DEGREES = 0.002
	}
}
