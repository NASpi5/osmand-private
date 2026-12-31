package net.osmand.plus.mine.directions

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils

/** What the card of a route's points says. */
class RoutePointsState {
	var shown by mutableStateOf(false)
	var night by mutableStateOf(false)
	var start by mutableStateOf("")

	/** The trip sets off where the phone is. */
	var fromHere by mutableStateOf(true)
	var stops by mutableStateOf("")
	var stopCount by mutableIntStateOf(0)
	var end by mutableStateOf("")
}

/**
 * Where a trip begins and ends, in a card over the top of the map, as in Google Maps, with the ways to go in the
 * sheet below. OsmAnd has these points as rows of that sheet. The rows are away while the card is there, but it
 * says what they say, and a tap on it is one on them. A screen on its side keeps the rows, for the sheet stands
 * beside the map there, and so does a trip along a track, which has a row of its own.
 */
class RoutePoints(private val activity: MapActivity) {

	val state = RoutePointsState()

	private val app = activity.getApp()
	private var sheet: View? = null

	/** The sheet has the page of a journey, with both its ends on it: the card is away. */
	var isAway = false

	/** The steps of the way are gone through one by one ([StepPage]): neither the card nor the sheet is to be seen. */
	var isCovered = false

	/** Where in the window the top edge of a sheet is that lies over it; null without one. */
	var edgeOver: (IntArray) -> Int? = { null }

	/** The destination, if it is where the phone was when the two ends changed places. */
	private var endHere: LatLon? = null
	private val spot = IntArray(2)
	private val statusBar by lazy(LazyThreadSafetyMode.NONE) { AndroidUtils.getStatusBarHeight(activity) }

	private val view = ComposeView(activity).apply {
		setContent { RoutePointsUi(this@RoutePoints) }
	}

	private val isUsed: Boolean
		get() = AndroidUiHelper.isOrientationPortrait(activity) && app.routingHelper.currentGPXRoute == null

	/** How far down the screen the card reaches, in pixels: the map is free from there on. 0 without the card on a screen on its side. */
	val covered: Int
		get() {
			if (!isUsed) {
				return 0
			}
			if (isAway) {
				return statusBar
			}
			val rows = if (app.targetPointsHelper.intermediatePoints.isEmpty()) 2 else 3
			// A line of one dp between the rows
			return statusBar + AndroidUtils.dpToPx(activity, 2f * MARGIN_DP + rows * (ROW_DP + 1) - 1)
		}

	/** Where the top edge of the sheet is on the screen. Null without a sheet, and with one that stands beside the map. */
	var sheetTop: Int? = null
		private set

	/** Over the directions sheet, whose view fills the screen and would have the taps. */
	fun attach() {
		val menu = activity.findViewById<View>(R.id.routeMenuContainer)
		val parent = menu.parent as ViewGroup
		parent.addView(view, parent.indexOfChild(menu) + 1,
			FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
	}

	fun detach() {
		sheet = null
	}

	/** Called each time OsmAnd has brought the rows of its [sheet] up to date. */
	fun show(sheet: View, night: Boolean) {
		this.sheet = sheet
		state.night = night
		(sheet.findViewById<View>(R.id.FromLayout).parent as View).visibility = if (isUsed) View.GONE else View.VISIBLE
		val targets = app.targetPointsHelper
		state.start = sheet.findViewById<TextView>(R.id.fromText).text.toString()
		state.fromHere = targets.pointToStart == null && OsmAndLocationProvider.isLocationPermissionAvailable(activity)
		state.stops = sheet.findViewById<TextView>(R.id.ViaView).text.toString()
		state.stopCount = targets.intermediatePoints.size
		state.end = if (endHere != null && targets.pointToNavigate?.latLon == endHere) {
			activity.getString(R.string.mine_your_location)
		} else {
			sheet.findViewById<TextView>(R.id.toText).text.toString()
		}
	}

	/** Called before each frame of the window: the card comes and goes with the sheet, and makes way for one pulled up to it. */
	fun follow() {
		sheetTop = null
		val sheet = sheet ?: return
		val isThere = sheet.isAttachedToWindow && activity.mapRouteInfoMenu.isVisible && !isCovered
		if (isThere) {
			sheet.findViewById<View>(R.id.route_menu_top_shadow_all).getLocationInWindow(spot)
			sheetTop = if (isUsed) spot[1] else null
		}
		val shown = isThere && isUsed && !isAway && spot[1] >= covered
		if (sheetTop != null) {
			edgeOver(spot)?.let { sheetTop = it }
		}
		if (shown != state.shown) {
			state.shown = shown
		}
		if (!isThere && !sheet.isAttachedToWindow) {
			this.sheet = null
		}
	}

	fun chooseStart() = press(R.id.FromLayout)

	fun chooseEnd() = press(R.id.ToLayout)

	fun editStops() = press(R.id.via_button)

	/**
	 * The two ends change places. The phone's location is "Your location" as the destination too, where OsmAnd
	 * looks up a street for it, and a trip turned round once more sets off where the phone is, not where it was.
	 */
	fun swap() {
		val targets = app.targetPointsHelper
		val fromHere = targets.pointToStart == null
		val end = targets.pointToNavigate?.latLon
		press(R.id.from_button)
		val newEnd = targets.pointToNavigate?.latLon
		if (newEnd == end) {
			// OsmAnd has said what is missing for it
			return
		}
		val toHere = end != null && end == endHere
		endHere = if (fromHere) newEnd else null
		if (toHere) {
			targets.clearStartPoint(true)
		}
		activity.mapRouteInfoMenu.updateMenu()
	}

	/** OsmAnd's own row or button does the work, so its rules stay in one place. */
	private fun press(@IdRes id: Int) {
		sheet?.findViewById<View>(id)?.callOnClick()
	}

	internal companion object {
		const val ROW_DP = 48
		const val MARGIN_DP = 8
	}
}
