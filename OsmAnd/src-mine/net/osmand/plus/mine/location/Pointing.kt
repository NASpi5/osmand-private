package net.osmand.plus.mine.location

import net.osmand.util.MapUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Which way the phone is pointed, from the pose that it is held in. OsmAnd goes by the phone's upper edge alone. That points up as soon as the phone stands, so its direction is any then, and
 * nearly so is how one holds a phone to walk by it. Here it is the upper edge of what the screen shows as long as the phone lies flat, the way one looks through the phone when it
 * stands, and in between what both of them say.
 *
 * What comes of it is calm while the phone is, and quick as soon as it is turned: the more it turns the less the values are evened out ("1 € filter", Casiez, Roussel and Vogel, 2012).
 * OsmAnd takes a twenty-fifth of each new value, and is a second and a half behind.
 */
internal class Pointing {

	private var shown = Double.NaN
	private var speed = 0.0
	private var readAt = 0L

	/** Nothing was heard for a while: the next pose counts as it is. */
	fun forget() {
		shown = Double.NaN
	}

	/**
	 * In degrees from the magnetic north, 0 to 360. [pose]: the nine numbers that Android makes of the rotation vector. [screenTurn]: of the screen, as Display.getRotation has it. [atNanos]:
	 * when the phone was held so. Not [isCalm]: just as it comes. Null where the phone points nowhere, as over the head of somebody, and has not pointed anywhere before.
	 */
	fun read(pose: FloatArray, screenTurn: Int, atNanos: Long, isCalm: Boolean = true): Float? {
		// How flat it lies. The axes of the phone are the columns, and the rows are the east, the north and the sky
		val flat = abs(pose[8]).coerceAtMost(1f).toDouble()
		val edge = if (screenTurn % 2 == 0) 1 else 0
		val up = if (screenTurn < 2) flat else -flat
		val east = up * pose[edge] - (1 - flat) * pose[2]
		val north = up * pose[edge + 3] - (1 - flat) * pose[5]
		if (hypot(east, north) >= LEAST) {
			follow(Math.toDegrees(atan2(east, north)), atNanos, isCalm)
		}
		return if (shown.isNaN()) null else MapUtils.normalizeDegrees360(shown.toFloat())
	}

	private fun follow(way: Double, atNanos: Long, isCalm: Boolean) {
		val seconds = (atNanos - readAt) / 1e9
		readAt = atNanos
		if (!isCalm || shown.isNaN() || seconds <= 0 || seconds > LONGEST_SECONDS) {
			shown = way
			speed = 0.0
			return
		}
		val off = MapUtils.degreesDiff(way, shown)
		speed += (off / seconds - speed) * share(SPEED_HERTZ, seconds)
		shown += off * share(CALM_HERTZ + HERTZ_A_DEGREE * abs(speed), seconds)
	}

	/** How much of a new value is taken, after so many [seconds], for changes quicker than that many a second to be evened out. */
	private fun share(hertz: Double, seconds: Double): Double = 1 - exp(-2 * PI * hertz * seconds)

	private companion object {
		/** Less than that of the phone's length lies level: it points up or down. */
		const val LEAST = 0.15
		const val CALM_HERTZ = 0.4
		const val HERTZ_A_DEGREE = 0.06
		const val SPEED_HERTZ = 1.0
		const val LONGEST_SECONDS = 1.0
	}
}
