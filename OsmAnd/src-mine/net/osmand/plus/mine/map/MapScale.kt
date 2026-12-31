package net.osmand.plus.mine.map

import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.utils.AndroidUtils
import kotlin.math.abs

/**
 * The scale of the new engine's map, by both systems at once as in Google Maps: beside the lower buttons, over the sheet that has the foot
 * of the map, while the map is zoomed and a moment longer, or always for who wants that ([ScaleWish]). OsmAnd's own is there with the old engine.
 */
internal class MapScale(private val activity: MapActivity, private val wish: ScaleWish) {

	private val view = ScaleView(activity).apply { alpha = FAINT }
	private val over = Runnable { fade(isPossible) }

	private var isPossible = false
	private var isNeeded = false
	private var isShown = false
	private var zoom = Double.NaN
	private var until = 0L

	private val side = AndroidUtils.dpToPx(activity, SIDE_DP)
	private val foot = AndroidUtils.dpToPx(activity, FOOT_DP)
	private val least = AndroidUtils.dpToPx(activity, LEAST_DP)

	/** Under all else that lies over the map. */
	fun attach(parent: ViewGroup, index: Int) =
		parent.addView(view, index, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { marginEnd = side })

	fun detach() = view.removeCallbacks(over)

	/** With each picture of the map. [isPossible]: nothing is there that it would be in the way of. [isNeeded]: also while nobody zooms. */
	fun update(isPossible: Boolean, isNight: Boolean, isNeeded: Boolean) {
		this.isPossible = isPossible && MapEngine.current != null
		this.isNeeded = isNeeded
		view.isNight = isNight
		val box = activity.mapView.currentRotatedTileBox
		val now = box.zoom + box.zoomAnimation + box.zoomFloatPart
		if (!zoom.isNaN() && abs(now - zoom) > ZOOM_STEP) {
			until = SystemClock.uptimeMillis() + MILLIS
			view.removeCallbacks(over)
			view.postDelayed(over, MILLIS + 50)
		}
		zoom = now
		if (this.isPossible) {
			view.show(1 / box.pixDensity)
		}
		fade(this.isPossible)
	}

	/**
	 * Before each frame of the window. [edge]: where the map ends for the eye, in pixels from the top. [x]: how far the buttons beside it stand from where they
	 * are as a rule. [alpha]: of all that lies over the map.
	 */
	fun follow(edge: Int, x: Float, alpha: Float) {
		if (isShown) {
			// [update] is passed over for a tenth of a second at a time while fingers move the map
			view.show(1 / activity.mapView.currentRotatedTileBox.pixDensity)
		}
		if (view.translationX != x) {
			view.translationX = x
		}
		val top = (edge - foot - view.height / 2).toFloat()
		if (view.translationY != top) {
			view.translationY = top
		}
		val visibility = if (edge < least || alpha == 0f) View.INVISIBLE else View.VISIBLE
		if (view.visibility != visibility) {
			view.visibility = visibility
		}
	}

	/** It fades to next to nothing: what reads the screen (a screen reader, the tests) passes over a view that has no alpha at all. */
	private fun fade(isPossible: Boolean) {
		val shown = isPossible && (wish.isAlways || isNeeded || SystemClock.uptimeMillis() < until)
		if (shown == isShown) {
			return
		}
		isShown = shown
		view.animate().cancel()
		if (shown) {
			view.alpha = 1f
		} else {
			view.animate().alpha(FAINT).setDuration(FADE_MILLIS).start()
		}
	}

	private companion object {
		/** It shows once the map is zoomed by this much, and for so long after. */
		const val ZOOM_STEP = 0.01
		const val MILLIS = 2400L
		const val FADE_MILLIS = 300L
		const val FAINT = 0.01f
		/** The lower buttons are 48 wide, 16 from the side, and stand 16 over the foot of the map. */
		const val SIDE_DP = 72f
		const val FOOT_DP = 40f
		/** Over a sheet that leaves less of the map there is no room for it. */
		const val LEAST_DP = 300f
	}
}

/** Whether somebody wants the scale on the map all the time. */
class ScaleWish(context: Context) {

	private val preferences = context.getSharedPreferences("mapsand_map", Context.MODE_PRIVATE)

	var isAlways: Boolean = preferences.getBoolean(ALWAYS, false)
		set(isAlways) {
			field = isAlways
			preferences.edit().putBoolean(ALWAYS, isAlways).apply()
		}

	private companion object {
		const val ALWAYS = "scale"
	}
}
