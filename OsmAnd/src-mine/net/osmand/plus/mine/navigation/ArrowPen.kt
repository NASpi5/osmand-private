package net.osmand.plus.mine.navigation

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Draws the arrows of turns and of lanes, all by one hand: a line as wide as [line] with round ends, and a solid head of that [length] and twice [half] as wide. */
internal class ArrowPen(private val line: Float, private val half: Float, private val length: Float) {

	/** That [way] with a head, whose tip is at [x], [y] and points [heading] degrees off straight up. */
	fun arrow(way: Path, x: Float, y: Float, heading: Double): Path {
		val angle = Math.toRadians(heading)
		val alongX = sin(angle).toFloat()
		val alongY = -cos(angle).toFloat()
		// A smaller head within it, with a line around it that makes its corners round
		val pointed = atan2(half, length)
		val tip = CORNER / sin(pointed)
		val foot = length - CORNER
		val side = half - CORNER / tan((Math.PI / 2 - pointed) / 2).toFloat()
		val head = Path()
		head.moveTo(x - alongX * tip, y - alongY * tip)
		head.lineTo(x - alongX * foot - alongY * side, y - alongY * foot + alongX * side)
		head.lineTo(x - alongX * foot + alongY * side, y - alongY * foot - alongX * side)
		head.close()
		return plain(way).apply { op(head.drawn(2 * CORNER, true), Path.Op.UNION) }
	}

	/** That [way] without one. */
	fun plain(way: Path): Path = way.drawn(line)

	/** What a pen of that width leaves on the paper, as an area. */
	private fun Path.drawn(width: Float, isFilled: Boolean = false): Path {
		val pen = Paint().apply {
			style = if (isFilled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
			strokeWidth = width
			strokeCap = Paint.Cap.ROUND
			strokeJoin = Paint.Join.ROUND
		}
		return Path().also { pen.getFillPath(this, it) }
	}

	private companion object {
		const val CORNER = 7f
	}
}

/** Goes on round a middle at [x], [y]: from an angle (0 is to the right of it) by so many degrees, clockwise. */
internal fun Path.arc(x: Float, y: Float, radius: Float, from: Float, by: Float) =
	arcTo(RectF(x - radius, y - radius, x + radius, y + radius), from, by, false)
