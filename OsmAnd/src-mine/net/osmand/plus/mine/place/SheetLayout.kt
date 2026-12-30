package net.osmand.plus.mine.place

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import net.osmand.plus.R
import net.osmand.plus.mapcontextmenu.InterceptorLinearLayout
import net.osmand.plus.mine.map.SheetHand

/**
 * The sheet of a place, and that of the directions. The top part of the first (name, lines of a station, distance, buttons)
 * always gets the height it needs: OsmAnd gives the sheet the height it measured when it opened, and when TfL's lines came in
 * later and took more rows, the distance and the buttons were squeezed out.
 */
class SheetLayout(context: Context, attrs: AttributeSet?) : InterceptorLinearLayout(context, attrs) {

	/** What the finger does on it, in place of OsmAnd's listeners. Null on a screen on its side. */
	var hand: SheetHand? = null

	override fun onInterceptTouchEvent(event: MotionEvent): Boolean = hand?.intercepts(event) ?: super.onInterceptTouchEvent(event)

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean = hand?.touch(event) ?: super.onTouchEvent(event)

	override fun measureChildWithMargins(child: View, parentWidthSpec: Int, widthUsed: Int,
		parentHeightSpec: Int, heightUsed: Int) {
		val heightSpec = if (child.id == R.id.context_menu_top_shadow_all) ANY_HEIGHT else parentHeightSpec
		super.measureChildWithMargins(child, parentWidthSpec, widthUsed, heightSpec, heightUsed)
	}

	private companion object {
		val ANY_HEIGHT = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
	}
}
