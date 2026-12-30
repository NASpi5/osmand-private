package net.osmand.plus.mine.map

import kotlin.math.abs
import kotlin.math.exp

/**
 * How a thing that was let go comes to rest at its [goal]: from the [speed] that it had, at once and ever slower, and not past it. As a spring that
 * is damped so much that it does not swing. [from], [goal] in pixels, [speed] in pixels a second. [pull]: the more, the shorter it takes.
 */
class Settling(from: Float, private val goal: Float, speed: Float, private val pull: Float) {

	private val way = from - goal
	private val push = speed + pull * way

	/** Until it is within half a pixel of its goal, or was thrown past it. */
	val seconds: Float = generateSequence(0f) { it + STEP }.first { it >= LONGEST || abs(left(it)) < 0.5f || isPast(it) }

	/** Where it is then. */
	fun at(seconds: Float): Float = if (seconds >= this.seconds || isPast(seconds)) goal else goal + left(seconds)

	/** How fast, in pixels a second. */
	fun speedAt(seconds: Float): Float =
		if (seconds >= this.seconds || isPast(seconds)) 0f else (push - pull * (way + push * seconds)) * exp(-pull * seconds)

	private fun left(seconds: Float): Float = (way + push * seconds) * exp(-pull * seconds)

	private fun isPast(seconds: Float): Boolean = way != 0f && (way + push * seconds) * way < 0

	private companion object {
		const val STEP = 0.004f
		const val LONGEST = 1f
	}
}
