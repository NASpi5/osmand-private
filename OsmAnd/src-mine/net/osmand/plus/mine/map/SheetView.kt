package net.osmand.plus.mine.map

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView

/** The view over the map that a [RisingSheet] is drawn in, by [content]. It is away as long as the sheet is. [onGone]: that has just left the screen. */
class SheetView(context: Context, halfShare: Float = RisingSheet.HALF_SHARE, private val onGone: () -> Unit = {}, content: @Composable () -> Unit) {

	private val view = ComposeView(context).apply {
		visibility = View.GONE
		setContent(content)
	}

	val sheet: RisingSheet = RisingSheet(halfShare) {
		view.visibility = View.GONE
		onGone()
	}

	val isAway: Boolean get() = view.visibility == View.GONE

	/** That of the screen, in pixels. */
	val height: Int get() = (view.parent as? View)?.height ?: 0

	fun attach(parent: ViewGroup, index: Int) = parent.addView(view, index, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))

	fun show() {
		if (!sheet.isShown) {
			view.visibility = View.VISIBLE
			sheet.show()
		}
	}

	/** Where in the window its upper edge is, for the buttons that stand on it. Null while it is away. */
	fun edge(spot: IntArray): Int? {
		if (view.visibility != View.VISIBLE || view.height == 0) {
			return null
		}
		view.getLocationInWindow(spot)
		return spot[1] + minOf(sheet.edge, view.height.toFloat()).toInt()
	}

	/** A tap on the map takes all that is over it away, and the next one brings it back: so it does with this. */
	fun fade(alpha: Float, isAway: Boolean) {
		if (view.visibility == View.GONE) {
			return
		}
		val visibility = if (isAway) View.INVISIBLE else View.VISIBLE
		if (view.visibility != visibility) {
			view.visibility = visibility
		}
		if (view.alpha != alpha) {
			view.alpha = alpha
		}
	}
}
