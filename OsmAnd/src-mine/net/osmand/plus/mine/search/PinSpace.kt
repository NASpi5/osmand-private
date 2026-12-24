package net.osmand.plus.mine.search

import android.graphics.PointF
import android.graphics.RectF

/** How a place that a search found shows on the map. */
internal enum class PinLook { HIDDEN, DOT, PIN, NAMED_PIN }

/**
 * The room on the screen, handed out to the places of a search best match first, as Google Maps does: a pin
 * where it covers no better one, with the name under it where that fits too, and a dot where only that does
 * or where the better matches have had all the pins there are.
 */
internal class PinSpace(private val art: PinArt) {

	private val taken = ArrayList<RectF>()
	private val dots = ArrayList<RectF>()

	/**
	 * [x], [y]: where the place is on the screen, which is where the tip of its pin goes. Without [pinLeft]
	 * it is a dot at most.
	 */
	fun lookAt(x: Float, y: Float, pinLeft: Boolean, nameSize: () -> PointF?): PinLook {
		if (!pinLeft) {
			return lookOfDot(x, y)
		}
		// The sides of a pin are empty next to its tip: two pins may come that close
		val half = art.pinWidth * PIN_CORE / 2
		val pin = RectF(x - half, y - art.pinHeight, x + half, y)
		if (!isFree(pin)) {
			return lookOfDot(x, y)
		}
		taken.add(pin)
		val size = nameSize() ?: return PinLook.PIN
		val text = RectF(x - size.x / 2, y, x + size.x / 2, y + size.y)
		if (!isFree(text)) {
			return PinLook.PIN
		}
		taken.add(text)
		return PinLook.NAMED_PIN
	}

	private fun lookOfDot(x: Float, y: Float): PinLook {
		val half = art.dotSize / 2
		val dot = RectF(x - half, y - half, x + half, y + half)
		if (!isFree(dot) || dots.any { RectF.intersects(it, dot) }) {
			return PinLook.HIDDEN
		}
		dots.add(dot)
		return PinLook.DOT
	}

	private fun isFree(area: RectF): Boolean = taken.none { RectF.intersects(it, area) }

	private companion object {
		const val PIN_CORE = 0.8f
	}
}
