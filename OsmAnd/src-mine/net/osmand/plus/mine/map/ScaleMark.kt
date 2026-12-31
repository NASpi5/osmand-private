package net.osmand.plus.mine.map

import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class ScaleUnit(val metres: Double) {
	FOOT(0.3048), MILE(1609.344), METRE(1.0), KILOMETRE(1000.0)
}

/** A round number of a unit, and how long that is on the screen, in pixels. */
internal class ScaleMark(val number: Int, val unit: ScaleUnit, val length: Float)

/**
 * The longest that is no longer than [most] pixels of a map with so many [metres] a pixel, in the larger of two units if there is room for one
 * of those. Null where there is none for one of the smaller.
 */
internal fun scaleMark(metres: Double, most: Float, small: ScaleUnit, large: ScaleUnit): ScaleMark? {
	val room = metres * most
	val unit = if (room >= large.metres) large else small
	val number = roundBelow(room / unit.metres) ?: return null
	return ScaleMark(number, unit, (number * unit.metres / metres).toFloat())
}

/** 1, 2 or 5, or ten, a hundred and so on times that. */
private fun roundBelow(value: Double): Int? {
	if (!value.isFinite() || value < 1) {
		return null
	}
	val power = 10.0.pow(floor(log10(value)))
	val step = if (value >= 5 * power) 5 else if (value >= 2 * power) 2 else 1
	return (step * power).roundToInt()
}
