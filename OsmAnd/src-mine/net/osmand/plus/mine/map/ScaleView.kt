package net.osmand.plus.mine.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import net.osmand.plus.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * The scale of the map as it is drawn: one line with a mark over it for a round number of feet or miles and one under it for metres or
 * kilometres, all of it with an edge in the colour of the map's names, so that it can be read on any ground.
 */
internal class ScaleView(context: Context) : View(context) {

	private val dp = resources.displayMetrics.density
	private val most = MOST_DP * dp
	private val side = SIDE_DP * dp
	private val tick = TICK_DP * dp
	private val gap = GAP_DP * dp

	private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		strokeWidth = LINE_DP * dp
		strokeCap = Paint.Cap.SQUARE
		textAlign = Paint.Align.RIGHT
		textSize = LETTERS_SP * resources.displayMetrics.scaledDensity
		typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
	}
	private val edge = Paint(ink).apply {
		style = Paint.Style.STROKE
		strokeJoin = Paint.Join.ROUND
	}
	private val letters = ink.fontMetrics.let { -it.ascent * CAPITALS }

	private var metres = 0.0
	private var upper: ScaleMark? = null
	private var lower: ScaleMark? = null
	private var upperText = ""
	private var lowerText = ""

	var isNight: Boolean? = null
		set(night) {
			if (field != night) {
				field = night
				ink.color = ContextCompat.getColor(context, if (night == true) R.color.mine_on_surface_dark else R.color.mine_on_surface_light)
				edge.color = ContextCompat.getColor(context, if (night == true) R.color.mine_surface_dark else R.color.mine_surface_light)
				invalidate()
			}
		}

	/** [metres]: of the map a pixel, in its middle. */
	fun show(metres: Double) {
		if (abs(metres - this.metres) < metres * SAME) {
			return
		}
		this.metres = metres
		upper = scaleMark(metres, most, ScaleUnit.FOOT, ScaleUnit.MILE)
		lower = scaleMark(metres, most, ScaleUnit.METRE, ScaleUnit.KILOMETRE)
		val above = textOf(upper)
		val below = textOf(lower)
		if (above != upperText || below != lowerText) {
			upperText = above
			lowerText = below
			contentDescription = context.getString(R.string.mine_scale_said, above, below)
		}
		invalidate()
	}

	private fun textOf(mark: ScaleMark?): String = if (mark == null) "" else "${mark.number} " + context.getString(when (mark.unit) {
		ScaleUnit.FOOT -> R.string.foot
		ScaleUnit.MILE -> R.string.mile
		ScaleUnit.METRE -> R.string.m
		ScaleUnit.KILOMETRE -> R.string.km
	})

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
		setMeasuredDimension(ceil(most + 2 * side).toInt(), ceil(2 * (gap + letters + side)).toInt())

	override fun onDraw(canvas: Canvas) {
		// The edge first, of all: the letters of one mark must not lie under the edge of the other
		edge.strokeWidth = (LINE_DP + 2 * EDGE_DP) * dp
		drawLines(canvas, edge)
		edge.strokeWidth = 2 * EDGE_DP * dp
		drawLetters(canvas, edge)
		drawLines(canvas, ink)
		drawLetters(canvas, ink)
	}

	private fun drawLines(canvas: Canvas, paint: Paint) {
		val end = width - side
		val line = height / 2f
		val above = upper?.length ?: 0f
		val below = lower?.length ?: 0f
		canvas.drawLine(end - max(above, below), line, end, line, paint)
		if (above > 0) {
			canvas.drawLine(end - above, line - tick, end - above, line, paint)
			canvas.drawLine(end, line - tick, end, line, paint)
		}
		if (below > 0) {
			canvas.drawLine(end - below, line, end - below, line + tick, paint)
			canvas.drawLine(end, line, end, line + tick, paint)
		}
	}

	private fun drawLetters(canvas: Canvas, paint: Paint) {
		val end = width - side
		val line = height / 2f
		canvas.drawText(upperText, end, line - gap, paint)
		canvas.drawText(lowerText, end, line + gap + letters, paint)
	}

	private companion object {
		const val MOST_DP = 90f
		const val SIDE_DP = 4f
		const val TICK_DP = 4f
		const val GAP_DP = 6f
		const val LINE_DP = 1.5f
		const val EDGE_DP = 1.5f
		const val LETTERS_SP = 12f
		/** How high a figure stands, of the room that a font keeps over the line. */
		const val CAPITALS = 0.77f
		/** The eye does not see a line grow by so little. */
		const val SAME = 0.002
	}
}
