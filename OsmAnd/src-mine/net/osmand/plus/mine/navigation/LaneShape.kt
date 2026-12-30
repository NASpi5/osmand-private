package net.osmand.plus.mine.navigation

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.ColorInt
import androidx.core.graphics.withTranslation
import net.osmand.router.TurnType
import kotlin.math.roundToInt

/**
 * One lane of the road with the ways that it leads, as they are painted on it: one line with an arm for each of them, in the hand of the arrows of the turns ([TurnShape]).
 * The arm that the route takes is bright; what else there is, and a lane that does not lead there, is faint.
 */
internal class LaneShape(lane: Int, isLeftSide: Boolean) {

	private val way = Path()
	private val rest = Path()
	/** How far it is to be moved so that it stands in the middle of its place. */
	private val aside: Float

	init {
		val turns = listOf(TurnType.getPrimaryTurn(lane), TurnType.getSecondaryTurn(lane), TurnType.getTertiaryTurn(lane))
		val arms = turns.filterIndexed { index, turn -> index == 0 || turn > 0 }.map { armOf(it, isLeftSide) }.distinct()
		val isTaken = (lane and 1) == 1
		val bounds = RectF()
		arms.forEachIndexed { index, arm ->
			val path = arm.path(lowered(arm, arms))
			val part = RectF().also { path.computeBounds(it, true) }
			if (index == 0) bounds.set(part) else bounds.union(part)
			(if (index == 0 && isTaken) way else rest).op(path, Path.Op.UNION)
		}
		aside = MIDDLE - bounds.centerX()
	}

	/** Into a square of that [side] whose upper left corner is at [x]. */
	fun draw(canvas: Canvas, x: Float, side: Float, @ColorInt color: Int) = canvas.withTranslation(x + aside * side / SIDE, 0f) {
		scale(side / SIDE, side / SIDE)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = color
		paint.alpha = (Color.alpha(color) * FAINT).roundToInt()
		drawPath(rest, paint)
		paint.color = color
		drawPath(way, paint)
	}

	private enum class Bend { NONE, SLIGHT, SIDE, SHARP, BACK }

	private data class Arm(val bend: Bend, val isLeft: Boolean = false) {

		/** On a square of [SIDE], and by so much further down than where there is no other. */
		fun path(lower: Float): Path {
			val line = Path()
			line.moveTo(MIDDLE, FOOT)
			val arrow = when (bend) {
				Bend.NONE -> {
					line.lineTo(MIDDLE, 66f)
					PEN.arrow(line, MIDDLE, 14f, 0.0)
				}
				Bend.SLIGHT -> {
					line.lineTo(MIDDLE, 150f + lower)
					line.arc(MIDDLE + 70, 150f + lower, 70f, 180f, 45f)
					line.lineTo(162f, 79f + lower)
					PEN.arrow(line, 200f, 41f + lower, 45.0)
				}
				Bend.SIDE -> {
					line.lineTo(MIDDLE, 128f + lower)
					line.arc(MIDDLE + 36, 128f + lower, 36f, 180f, 90f)
					line.lineTo(178f, 92f + lower)
					PEN.arrow(line, 230f, 92f + lower, 90.0)
				}
				Bend.SHARP -> {
					line.lineTo(MIDDLE, 66f + lower)
					line.arc(MIDDLE + 26, 66f + lower, 26f, 180f, 135f)
					line.lineTo(194f, 78f + lower)
					PEN.arrow(line, 230f, 114f + lower, 135.0)
				}
				Bend.BACK -> {
					line.lineTo(MIDDLE, 76f)
					line.arc(MIDDLE + 38, 76f, 38f, 180f, 180f)
					line.lineTo(196f, 110f)
					PEN.arrow(line, 196f, 164f, 180.0)
				}
			}
			if (isLeft) {
				arrow.transform(Matrix().apply { setScale(-1f, 1f, MIDDLE, MIDDLE) })
			}
			return arrow
		}
	}

	private companion object {
		const val SIDE = 240f
		const val MIDDLE = SIDE / 2
		const val FOOT = 222f
		const val FAINT = 0.4f
		val PEN = ArrowPen(25f, 42f, 54f)

		fun armOf(turn: Int, isLeftSide: Boolean): Arm = when (turn) {
			TurnType.TSLR, TurnType.KR -> Arm(Bend.SLIGHT)
			TurnType.TR -> Arm(Bend.SIDE)
			TurnType.TSHR -> Arm(Bend.SHARP)
			TurnType.TRU -> Arm(Bend.BACK)
			// Back is to the right where they drive on the left
			TurnType.TU -> Arm(Bend.BACK, !isLeftSide)
			TurnType.TSLL, TurnType.KL -> Arm(Bend.SLIGHT, true)
			TurnType.TL -> Arm(Bend.SIDE, true)
			TurnType.TSHL -> Arm(Bend.SHARP, true)
			else -> Arm(Bend.NONE)
		}

		/** So that the heads of its arms do not lie over each other. */
		fun lowered(arm: Arm, arms: List<Arm>): Float {
			val isStraight = arms.any { it.bend == Bend.NONE }
			fun hasBeside(bend: Bend) = arms.any { it.bend == bend && it.isLeft == arm.isLeft }
			return when (arm.bend) {
				Bend.SLIGHT -> if (isStraight) 30f else 0f
				Bend.SIDE -> if (hasBeside(Bend.SLIGHT)) (if (isStraight) 70f else 44f) else 0f
				Bend.SHARP -> if (hasBeside(Bend.SIDE)) 70f else 0f
				else -> 0f
			}
		}
	}
}
