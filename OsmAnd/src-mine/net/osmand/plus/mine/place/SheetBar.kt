package net.osmand.plus.mine.place

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import net.osmand.plus.mine.map.SheetHand

/**
 * What lies over the top of a sheet whose page is read, and is its head then: a finger that pulls there pulls the sheet, and a tap that nothing in the
 * bar wants is one on the sheet's head. The sheet itself hears of neither, as it is only a neighbour.
 */
class SheetBar(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

	private var hand: SheetHand? = null
	private var sheet: View? = null

	/** [sheet]: what it lies over, in the same frame; [hand]: what the finger does to that. */
	fun setSheet(sheet: View, hand: SheetHand) {
		this.sheet = sheet
		this.hand = hand
	}

	override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
		onSheet(event) { hand, there -> hand.intercepts(there, true) } ?: super.onInterceptTouchEvent(event)

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean = onSheet(event) { hand, there -> hand.touch(there) } ?: super.onTouchEvent(event)

	/** The [event] as the sheet would have it. */
	private inline fun onSheet(event: MotionEvent, take: (SheetHand, MotionEvent) -> Boolean): Boolean? {
		val hand = hand ?: return null
		val sheet = sheet ?: return null
		val there = MotionEvent.obtain(event)
		there.offsetLocation(x - sheet.x, y - sheet.y)
		val isTaken = take(hand, there)
		there.recycle()
		return isTaken
	}
}
