package net.osmand.plus.mine.saved

import android.content.Intent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.FavouritePoint
import net.osmand.data.SpecialPointType
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.routepreparationmenu.data.PointType

/** Home or work: [place] is null until it is set. */
class SavedLabel(val type: PointType, @StringRes val titleId: Int, @DrawableRes val iconId: Int, val place: SavedPlace?)

/** What the page of saved places shows. */
class SavedState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var labels by mutableStateOf(emptyList<SavedLabel>())
	var lists by mutableStateOf(emptyList<SavedList>())
}

/**
 * The saved places, as Google Maps' Saved tab has them: home and work, then the lists. Lists can be made, named, coloured, hidden on the map, shared and
 * deleted here. A tap on one opens it over the map ([ListSheet]). OsmAnd's own screen of favourites, for its folders and for imports, is one row away.
 */
class SavedPage(private val activity: MapActivity, private val saved: SavedPlaces, sheet: SaveSheet, lastFix: LastFix,
	private val onList: (SavedList, FavouritePoint?) -> Unit, private val choosePoint: (PointType) -> Unit) {

	val state = SavedState()
	val edits = SavedEdits(activity, saved, sheet) { load() }

	private val app = activity.getApp()
	private val rows = SavedRows(app, lastFix)

	// The page draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { SavedPageUi(this@SavedPage) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	/** [removed]: what was removed from a list a moment ago. */
	fun open(night: Boolean, removed: FavouritePoint? = null) {
		state.night = night
		edits.takeOver(removed)
		edits.dismiss()
		load()
		state.open = true
	}

	fun close() {
		state.open = false
	}

	fun open(list: SavedList) {
		close()
		onList(list, edits.removed)
	}

	/** Home or work: its place on the map, with its sheet, or the search page to set it. */
	fun open(label: SavedLabel) {
		val point = label.place?.point
		if (point == null) {
			set(label)
			return
		}
		close()
		app.settings.setMapLocationToShow(point.latitude, point.longitude, PLACE_ZOOM, point.getPointDescription(app), false, point)
		activity.readLocationToShow()
	}

	/** Asks the search page where home or work is. */
	fun set(label: SavedLabel) {
		close()
		choosePoint(label.type)
	}

	/** OsmAnd's own screen of favourites: its folders, imports, and changes to many places at once. */
	fun manage() {
		close()
		app.settings.FAVORITES_TAB.set(R.string.shared_string_my_favorites)
		activity.startActivity(Intent(activity, app.appCustomization.myPlacesActivity)
			.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	private fun load() {
		val favourites = app.favoritesHelper
		state.labels = listOf(
			SavedLabel(PointType.HOME, R.string.mine_home, R.drawable.mine_ic_home, favourites.getSpecialPoint(SpecialPointType.HOME)?.let(rows::of)),
			SavedLabel(PointType.WORK, R.string.mine_work, R.drawable.mine_ic_work, favourites.getSpecialPoint(SpecialPointType.WORK)?.let(rows::of)))
		state.lists = saved.lists()
	}

	private companion object {
		const val PLACE_ZOOM = 17
	}
}
