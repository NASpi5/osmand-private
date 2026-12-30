package net.osmand.plus.mine.search

import android.graphics.PointF
import android.graphics.RectF

/** How a place that a search found shows on the map, and on which side of its pin its name stands. */
internal enum class PinLook(val isPin: Boolean = true) { HIDDEN(false), DOT(false), PIN, NAMED_RIGHT, NAMED_LEFT, NAMED_BELOW }

/**
 * The room on the screen, handed out to the places of a search best match first, as Google Maps does: a pin
 * where it covers no better one, with the name on the first of the [sides] where that fits too, and a dot where only that does
 * or where the better matches have had all the pins there are.
 */
internal class PinSpace(private val art: PinArt, private val sides: List<PinLook>) {

	private val taken = ArrayList<RectF>()
	private val dots = ArrayList<RectF>()

	/**
	 * The place that is open has its room before all of them: its pin is larger, and the engine writes its name at the right of it, since
	 * nothing has taken the room there before ("mapsand-mark" in the style). [nameSize]: null without a name.
	 */
	fun keep(x: Float, y: Float, nameSize: PointF?) {
		val half = art.chosenWidth * PIN_CORE / 2
		taken.add(RectF(x - half, y - art.chosenHeight, x + half, y))
		if (nameSize != null) {
			val top = y - art.chosenHeadHeight - nameSize.y / 2
			taken.add(RectF(x + art.chosenNameGap, top, x + art.chosenNameGap + nameSize.x, top + nameSize.y))
		}
	}

	/**
	 * [x], [y]: where the place is on the screen, which is where the foot of its pin goes. Without [pinLeft]
	 * it is a dot at most.
	 */
	fun lookAt(x: Float, y: Float, pinLeft: Boolean, nameSize: () -> PointF?): PinLook {
		if (!pinLeft) {
			return lookOfDot(x, y)
		}
		// The sides of a pin are empty next to its foot: two pins may come that close
		val half = art.pinWidth * PIN_CORE / 2
		val pin = RectF(x - half, y - art.pinHeight, x + half, y)
		if (!isFree(pin)) {
			return lookOfDot(x, y)
		}
		taken.add(pin)
		val size = nameSize() ?: return PinLook.PIN
		for (side in sides) {
			val text = nameAt(side, x, y, size, art) ?: continue
			if (isFree(text, pin)) {
				taken.add(text)
				return side
			}
		}
		return PinLook.PIN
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

	private fun isFree(area: RectF, own: RectF? = null): Boolean = taken.none { it !== own && RectF.intersects(it, area) }

	companion object {
		private const val PIN_CORE = 0.8f

		/** Where the name of a pin is whose foot is here. Null if it has none. */
		fun nameAt(look: PinLook, x: Float, y: Float, size: PointF, art: PinArt): RectF? {
			val top = y - art.headHeight - size.y / 2
			return when (look) {
				PinLook.NAMED_RIGHT -> RectF(x + art.nameGap, top, x + art.nameGap + size.x, top + size.y)
				PinLook.NAMED_LEFT -> RectF(x - art.nameGap - size.x, top, x - art.nameGap, top + size.y)
				PinLook.NAMED_BELOW -> RectF(x - size.x / 2, y, x + size.x / 2, y + size.y)
				else -> null
			}
		}
	}
}
