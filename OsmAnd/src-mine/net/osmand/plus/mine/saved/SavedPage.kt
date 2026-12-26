package net.osmand.plus.mine.saved

import android.content.Intent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.util.MapUtils

/** A list of saved places, as the page shows it. */
class SavedList(val name: String, val colour: Int, val shown: Boolean, val places: List<SavedPlace>)

/** One saved place, as the page shows it. */
class SavedPlace(val point: FavouritePoint, val name: String, val detail: String, val distance: String)

/** Home or work: [place] is null until it is set. */
class SavedLabel(val type: PointType, val titleId: Int, val iconId: Int, val place: SavedPlace?)

/** What the page of saved places shows. */
class SavedState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var labels by mutableStateOf(emptyList<SavedLabel>())
	var lists by mutableStateOf(emptyList<SavedList>())

	/** The list whose places are shown, or null: the lists themselves are. */
	var list by mutableStateOf<SavedList?>(null)
}

/**
 * The saved places, as Google Maps' Saved tab has them: home and work, then the lists, each with its places a
 * tap away. They are OsmAnd's favourites and their groups; renaming, moving and deleting stay with OsmAnd's
 * own screen, one row away.
 */
class SavedPage(private val activity: MapActivity, private val choosePoint: (PointType) -> Unit) {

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
		load()
		state.open = true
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
			close()
			choosePoint(label.type)
		}
	}

	/** OsmAnd's own screen of favourites, where they are renamed, moved, deleted, imported and shared. */
	fun manage() {
		close()
		app.settings.FAVORITES_TAB.set(R.string.shared_string_my_favorites)
		activity.startActivity(Intent(activity, app.appCustomization.myPlacesActivity)
			.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	private fun load() {
		val favorites = app.favoritesHelper
		val from = lastFix.get() ?: app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }
		state.labels = listOf(
			SavedLabel(PointType.HOME, R.string.mine_home, R.drawable.ic_action_home_dark,
				favorites.getSpecialPoint(SpecialPointType.HOME)?.let { place(it, from) }),
			SavedLabel(PointType.WORK, R.string.mine_work, R.drawable.ic_action_work,
				favorites.getSpecialPoint(SpecialPointType.WORK)?.let { place(it, from) }))
		state.lists = favorites.favoriteGroups
			.filter { !it.isPersonal && it.points.isNotEmpty() }
			.map { list(it, from) }
	}

	private fun list(group: FavoriteGroup, from: LatLon): SavedList {
		val places = group.points.map { place(it, from) }
		return SavedList(group.getDisplayName(app), group.color, group.isVisible, places)
	}

	private fun place(point: FavouritePoint, from: LatLon): SavedPlace {
		val detail = point.address?.takeIf { it.isNotBlank() } ?: point.description?.takeIf { it.isNotBlank() }
		val metres = MapUtils.getDistance(from, point.latitude, point.longitude)
		return SavedPlace(point, point.getDisplayName(app), detail.orEmpty(),
			OsmAndFormatter.getFormattedDistance(metres.toFloat(), app))
	}

	private companion object {
		const val PLACE_ZOOM = 17
	}
}
