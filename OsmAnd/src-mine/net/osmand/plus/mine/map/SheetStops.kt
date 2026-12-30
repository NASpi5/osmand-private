package net.osmand.plus.mine.map

import kotlin.math.abs

/**
 * Where a sheet can come to rest. Each is a place of its upper edge, in pixels from the top of the room that it is in: the higher it stands, the less.
 *
 * [half], [low]: null where it does not have that height. [end]: where the last line of its page stands at the foot of the screen; that is [full] for
 * a page that has room. [room]: where nothing of it is to be seen any more. [head]: a tap above that is one on its head. [bar]: above that something
 * lies over the page that is read, and a finger there is for the sheet; 0 while there is nothing.
 */
class SheetStops(val full: Int, val half: Int?, val low: Int?, end: Int, val room: Int, val head: Int, val bar: Int, val isFull: Boolean,
	val isClosable: Boolean) {

	val end = minOf(end, full)
	val lowest = maxOf(full, half ?: full, low ?: full)

	/**
	 * Where it goes to that a finger has taken from [from] to [at] and let go at that [speed], in pixels a second. Thrown, which begins at
	 * [throwLeast], it goes to where it would be a moment later, or next to that. By a slow finger it has to have gone a fifth of the way from one
	 * height to the other, or it goes back. Null: it leaves the screen.
	 */
	fun next(from: Float, at: Float, speed: Float, throwLeast: Float): Int? {
		val all = listOfNotNull(full, half, low).sorted()
		if (abs(speed) >= throwLeast) {
			val aim = at + speed * THROW_SECONDS
			return all.filter { if (speed < 0) it < at else it > at }.minByOrNull { abs(it - aim) }
				?: if (speed < 0) full else if (isClosable) null else lowest
		}
		if (at > lowest) {
			return if (isClosable && at - lowest > (room - lowest) / 2f) null else lowest
		}
		val above = all.lastOrNull { it <= at } ?: full
		val below = all.first { it >= at }
		val gone = if (at < from) minOf(from, below.toFloat()) - at else at - maxOf(from, above.toFloat())
		return when {
			gone > (below - above) * SHARE -> if (at < from) above else below
			at - above < below - at -> above
			else -> below
		}
	}

	companion object {
		/** A finger that lets go slower than that throws nothing, in dp a second. */
		const val THROW_LEAST_DP = 400f

		private const val THROW_SECONDS = 0.3f
		private const val SHARE = 0.2f
	}
}
