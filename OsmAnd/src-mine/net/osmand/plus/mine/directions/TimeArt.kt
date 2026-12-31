package net.osmand.plus.mine.directions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import kotlin.math.ceil

/**
 * What the time of a way to go looks like on the map: a bubble with its tip at a lower corner, which is on the
 * way. Blue for the route, white for the others (dark on the dark map). A second line of the text is smaller: it says what sets that way apart.
 */
internal class TimeArt(context: Context) {

	private val density = context.resources.displayMetrics.density
	private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
		textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LETTERS_SP, context.resources.displayMetrics)
	}
	private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SMALL_SP, context.resources.displayMetrics)
	}

	private fun boxHeight(text: String): Float =
		high(letters) + (if ('\n' in text) high(small) else 0f) + 2 * ABOVE_DP * density

	private fun high(paint: Paint): Float = paint.fontMetrics.run { descent - ascent }

	/** The height of a bubble with its tip, in pixels. */
	fun height(text: String): Float = boxHeight(text) + TIP_DP * density

	/** The width of the bubble around such a text, in pixels. */
	fun width(text: String): Float =
		maxOf(letters.measureText(text.substringBefore('\n')), small.measureText(text.substringAfter('\n', ""))) + 2 * BESIDE_DP * density

	/** [look]: [ROUTE], [OTHER] or [OTHER_NIGHT]; [toRight]: the bubble lies to the right of the way, else to the left. */
	fun draw(look: String, toRight: Boolean, text: String): Bitmap {
		val width = width(text)
		val height = height(text)
		val boxHeight = boxHeight(text)
		val bitmap = Bitmap.createBitmap(ceil(width).toInt(), ceil(height).toInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val edge = EDGE_DP * density
		val corner = CORNER_DP * density
		val box = RectF(edge / 2, edge / 2, width - edge / 2, boxHeight - edge / 2)
		val shape = Path()
		shape.addRoundRect(box, corner, corner, Path.Direction.CW)
		val tip = Path()
		tip.moveTo(box.left, box.bottom - 1.6f * corner)
		tip.lineTo(box.left, height - edge / 2)
		tip.lineTo(box.left + 1.8f * corner, box.bottom - edge)
		tip.close()
		shape.op(tip, Path.Op.UNION)

		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		canvas.save()
		if (!toRight) {
			canvas.scale(-1f, 1f, width / 2, 0f)
		}
		paint.color = when (look) {
			ROUTE -> BLUE
			OTHER_NIGHT -> DARK
			else -> Color.WHITE
		}
		canvas.drawPath(shape, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = edge
		paint.color = when (look) {
			ROUTE -> BLUE_EDGE
			OTHER_NIGHT -> DARK_EDGE
			else -> WHITE_EDGE
		}
		canvas.drawPath(shape, paint)
		canvas.restore()

		letters.color = if (look == OTHER) DARK else Color.WHITE
		small.color = letters.color
		val first = ABOVE_DP * density
		canvas.drawText(text.substringBefore('\n'), BESIDE_DP * density, first - letters.fontMetrics.ascent, letters)
		canvas.drawText(text.substringAfter('\n', ""), BESIDE_DP * density, first + high(letters) - small.fontMetrics.ascent, small)
		return bitmap
	}

	companion object {
		const val ROUTE = "route"
		const val OTHER = "other"
		const val OTHER_NIGHT = "other-night"

		private const val LETTERS_SP = 16f
		private const val SMALL_SP = 12f
		private const val BESIDE_DP = 8f
		private const val ABOVE_DP = 2.5f
		private const val TIP_DP = 6f
		private const val EDGE_DP = 1f
		private const val CORNER_DP = 6f
		private const val BLUE = 0xFF1B6FE4.toInt()
		private const val BLUE_EDGE = 0xFF1557B0.toInt()
		private const val WHITE_EDGE = 0xFFBDC1C6.toInt()
		private const val DARK = 0xFF3C4043.toInt()
		private const val DARK_EDGE = 0xFF5F6368.toInt()
	}
}
