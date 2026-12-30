package net.osmand.plus.mine.navigation

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.core.graphics.withTranslation
import net.osmand.plus.views.TurnPathHelper
import net.osmand.router.TurnType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.withSign

/**
 * The arrow of a turn, on a square of [SIDE]: a strong line with round ends and a solid head, the same for the card over the map, for
 * the lists of turns and for the notification. At a fork and at a roundabout the rest of the junction is there as well, faint, and a
 * roundabout has the number of its exit in the middle.
 */
internal class TurnShape(turn: TurnType) {

	private val arrow = Path()
	private val rest = Path()
	private val exit = if (turn.isRoundAbout && turn.exitOut > 0) turn.exitOut.toString() else null

	init {
		when (turn.value) {
			TurnType.C -> straight()
			TurnType.TR, TurnType.TL -> right()
			TurnType.TSLR, TurnType.TSLL -> slightlyRight()
			TurnType.TSHR, TurnType.TSHL -> sharplyRight()
			TurnType.KR, TurnType.KL -> keepRight()
			TurnType.TRU, TurnType.TU -> back()
			TurnType.RNDB, TurnType.RNLB -> roundabout(turn)
			// The way back to a route, and whatever comes: as OsmAnd has it
			else -> {
				TurnPathHelper.calcTurnPath(arrow, Path(), turn, null, PointF(), false, false, true, false)
				arrow.transform(Matrix().apply { setScale(SIDE / OSMAND_SIDE, SIDE / OSMAND_SIDE) })
			}
		}
		if (turn.value in TO_THE_LEFT) {
			val mirror = Matrix().apply { setScale(-1f, 1f, MIDDLE, MIDDLE) }
			arrow.transform(mirror)
			rest.transform(mirror)
		}
	}

	/** Into a square of that [side] whose upper left corner is at [x], [y]. [hasExit]: with the number, which needs some room to be read. */
	fun draw(canvas: Canvas, x: Float, y: Float, side: Float, @ColorInt color: Int, hasExit: Boolean) = canvas.withTranslation(x, y) {
		scale(side / SIDE, side / SIDE)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = color
		paint.alpha = (Color.alpha(color) * FAINT).roundToInt()
		drawPath(rest, paint)
		paint.color = color
		drawPath(arrow, paint)
		if (hasExit && exit != null) {
			paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
			paint.textSize = EXIT_SIZE
			val bounds = Rect().also { paint.getTextBounds(exit, 0, exit.length, it) }
			drawText(exit, MIDDLE - bounds.exactCenterX(), MIDDLE - bounds.exactCenterY(), paint)
		}
	}

	private fun straight() {
		val line = Path()
		line.moveTo(MIDDLE, FOOT)
		line.lineTo(MIDDLE, 80f)
		addArrow(line, MIDDLE, 18f, 0.0)
	}

	private fun right() {
		val line = Path()
		line.moveTo(64f, FOOT)
		line.lineTo(64f, 122f)
		line.arc(106f, 122f, 42f, 180f, 90f)
		line.lineTo(165f, 80f)
		addArrow(line, 222f, 80f, 90.0)
	}

	private fun slightlyRight() {
		val line = Path()
		line.moveTo(80f, FOOT)
		line.lineTo(80f, 146f)
		line.arc(155f, 146f, 75f, 180f, 45f)
		line.lineTo(144f, 51f)
		addArrow(line, 171f, 24f, 45.0)
	}

	private fun sharplyRight() {
		val line = Path()
		line.moveTo(56f, FOOT)
		line.lineTo(56f, 64f)
		line.arc(82f, 64f, 26f, 180f, 135f)
		line.lineTo(161f, 107f)
		addArrow(line, 191f, 137f, 135.0)
	}

	private fun back() {
		val line = Path()
		line.moveTo(56f, FOOT)
		line.lineTo(56f, 84f)
		line.arc(105f, 84f, 49f, 180f, 180f)
		line.lineTo(154f, 140f)
		addArrow(line, 154f, 200f, 180.0)
	}

	private fun keepRight() {
		val line = Path()
		line.moveTo(104f, FOOT)
		line.lineTo(104f, 184f)
		line.cubicTo(104f, 136f, 162f, 140f, 162f, 94f)
		line.lineTo(162f, 76f)
		addArrow(line, 162f, 18f, 0.0)
		val other = Path()
		other.moveTo(104f, 184f)
		other.cubicTo(104f, 136f, 50f, 140f, 50f, 94f)
		other.lineTo(50f, 54f)
		rest.addPath(other.drawn(LINE))
	}

	/** In at the foot and round as the traffic goes, to where the exit is. */
	private fun roundabout(turn: TurnType) {
		val isClockwise = turn.isLeftSide
		// How far it goes round, from the foot
		var round = ((turn.turnAngle + 180) % 360 + 360) % 360
		if (round == 0f && isClockwise) {
			round = 360f
		} else if (!isClockwise) {
			round -= 360
		}
		// An exit beside the way in would lie over it. Which side of it is meant tells the count of the exits
		if (abs(round) > 360 - LEAST_ROUND || abs(round) < LEAST_ROUND) {
			round = (if (turn.exitOut >= 2) 360 - LEAST_ROUND else LEAST_ROUND).withSign(round)
		}
		val heading = Math.toRadians(round + 180.0)
		val x = sin(heading).toFloat()
		val y = -cos(heading).toFloat()
		val line = Path()
		line.moveTo(MIDDLE, 224f)
		line.lineTo(MIDDLE, MIDDLE + RING)
		line.arc(MIDDLE, MIDDLE, RING, 90f, round)
		line.lineTo(MIDDLE + x * 75, MIDDLE + y * 75)
		addArrow(line, MIDDLE + x * 118, MIDDLE + y * 118, round + 180.0, RING_LINE, 41f, 52f)
		rest.addPath(Path().apply { addCircle(MIDDLE, MIDDLE, RING, Path.Direction.CW) }.drawn(RING_LINE))
	}

	private fun Path.arc(x: Float, y: Float, radius: Float, from: Float, by: Float) =
		arcTo(RectF(x - radius, y - radius, x + radius, y + radius), from, by, false)

	/** The [line] with a head, whose tip is at [x], [y] and points [heading] degrees off straight up. */
	private fun addArrow(line: Path, x: Float, y: Float, heading: Double, width: Float = LINE, half: Float = HEAD_HALF, length: Float = HEAD_LENGTH) {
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
		arrow.set(line.drawn(width))
		arrow.op(head.drawn(2 * CORNER, true), Path.Op.UNION)
	}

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
		const val SIDE = 240f
		const val MIDDLE = SIDE / 2
		const val OSMAND_SIDE = 72f

		/** The lower end of the line. */
		const val FOOT = 214f
		const val LINE = 31f
		const val HEAD_HALF = 51f
		const val HEAD_LENGTH = 69f
		const val CORNER = 7f

		const val RING = 47f
		const val RING_LINE = 27f
		/** Degrees between the way in and the first or the last way out. */
		const val LEAST_ROUND = 42f
		const val EXIT_SIZE = 56f
		const val FAINT = 0.4f

		val TO_THE_LEFT = setOf(TurnType.TL, TurnType.TSLL, TurnType.TSHL, TurnType.KL, TurnType.TU)
	}
}
