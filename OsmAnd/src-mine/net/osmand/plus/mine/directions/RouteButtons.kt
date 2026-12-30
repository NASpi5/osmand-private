package net.osmand.plus.mine.directions

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.map.MapScreenState
import net.osmand.plus.utils.AndroidUtils

/** Which of the round buttons beside the directions are on the screen. */
class RouteButtonsState {
	var night by mutableStateOf(false)
	/** The layers and the search. */
	var upper by mutableStateOf(false)
	/** Not among the journeys by public transport: they make no stops. */
	var hasSearch by mutableStateOf(true)
	/** While the map is not north up, or leans back: how far it is turned. */
	var hasCompass by mutableStateOf(false)
	var turn by mutableFloatStateOf(0f)
	var location by mutableStateOf(false)
}

/**
 * The round buttons over the map of the directions, as in Google Maps: the layers and the search for a stop under the card with
 * the two ends, with the compass while the map is turned, the location on the top edge of the sheet. The map's own are away then.
 */
class RouteButtons(private val activity: MapActivity, private val points: RoutePoints, val map: MapScreenState, val onLayers: () -> Unit,
	val onSearch: () -> Unit, val onNorth: () -> Unit, val onLocation: () -> Unit) {

	val state = RouteButtonsState()

	private val upper = ComposeView(activity).apply { setContent { RouteUpperButtons(this@RouteButtons) } }
	private val lower = ComposeView(activity).apply { setContent { RouteLocationButton(this@RouteButtons) } }
	private val upperRoom by lazy(LazyThreadSafetyMode.NONE) { AndroidUtils.dpToPx(activity, UPPER_ROOM_DP) }
	private val lowerRoom by lazy(LazyThreadSafetyMode.NONE) { AndroidUtils.dpToPx(activity, LOWER_ROOM_DP) }
	private val compassRoom by lazy(LazyThreadSafetyMode.NONE) { AndroidUtils.dpToPx(activity, COMPASS_ROOM_DP) }

	fun attach() {
		val menu = activity.findViewById<View>(R.id.routeMenuContainer)
		val parent = menu.parent as ViewGroup
		listOf(upper, lower).forEach { view ->
			parent.addView(view, parent.indexOfChild(menu) + 1,
				FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
		}
	}

	/** Called before each frame of the window, once [points] has looked where the sheet is: they go with it, and make way for it. */
	fun follow() {
		val edge = points.sheetTop
		val room = if ((points.state.shown || points.isAway) && edge != null) edge - points.covered else 0
		state.location = room >= lowerRoom
		state.upper = room >= lowerRoom + upperRoom
		if (edge == null) {
			return
		}
		state.night = points.state.night
		state.hasSearch = !activity.getApp().routingHelper.isPublicTransportMode
		val turn = activity.mapView.rotate
		state.hasCompass = room >= lowerRoom + upperRoom + compassRoom && (turn != 0f || MapEngine.leansByHand())
		if (state.hasCompass) {
			state.turn = turn
		}
		move(upper, points.covered)
		move(lower, edge - lower.height)
	}

	private fun move(view: View, top: Int) {
		if (view.translationY != top.toFloat()) {
			view.translationY = top.toFloat()
		}
	}

	private companion object {
		const val UPPER_ROOM_DP = 128f
		const val LOWER_ROOM_DP = 80f
		const val COMPASS_ROOM_DP = 48f
	}
}
