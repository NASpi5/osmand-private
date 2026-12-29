package net.osmand.plus.mine.map

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import net.osmand.plus.views.OsmandMapTileView.TouchListener
import kotlin.math.abs

/** Tells when fingers begin to move the map, by [onMove]. It hears of each touch before the map does, whichever engine draws that. */
class MapFingers(context: Context, private val onMove: () -> Unit) : TouchListener {

	private val slops = ViewConfiguration.get(context)
	private var x = 0f
	private var y = 0f
	private var liftedAt = 0L
	private var isMoving = false

	private fun isNear(event: MotionEvent, reach: Int) = abs(event.x - x) <= reach && abs(event.y - y) <= reach

	override fun onTouchEvent(event: MotionEvent) {
		val moves = when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				// The second tap of two zooms the map
				val isSecond = event.eventTime - liftedAt < ViewConfiguration.getDoubleTapTimeout() && isNear(event, slops.scaledDoubleTapSlop)
				x = event.x
				y = event.y
				isMoving = false
				isSecond
			}
			MotionEvent.ACTION_MOVE -> !isNear(event, slops.scaledTouchSlop)
			MotionEvent.ACTION_POINTER_DOWN -> true
			MotionEvent.ACTION_UP -> {
				liftedAt = event.eventTime
				false
			}
			else -> false
		}
		if (moves && !isMoving) {
			isMoving = true
			onMove()
		}
	}
}
