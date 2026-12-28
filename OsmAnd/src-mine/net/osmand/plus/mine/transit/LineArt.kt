package net.osmand.plus.mine.transit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import kotlin.math.ceil

/** The name of a line on its colour, as it lies on the map in the middle of a ride. */
internal class LineArt(context: Context) {

	private val density = context.resources.displayMetrics.density
	private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
		textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LETTERS_SP, context.resources.displayMetrics)
	}

	fun draw(color: Int, name: String): Bitmap {
		val text = if (name.length > MOST_LETTERS) name.take(MOST_LETTERS - 1).trim() + "…" else name
		val height = letters.fontMetrics.run { descent - ascent } + 2 * (ABOVE_DP + EDGE_DP) * density
		// A number of one figure is as wide as it is high
		val width = maxOf(height, letters.measureText(text) + 2 * (BESIDE_DP + EDGE_DP) * density)
		val bitmap = Bitmap.createBitmap(ceil(width).toInt(), ceil(height).toInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val area = RectF(0f, 0f, width, height)
		val corner = CORNER_DP * density
		// A white edge keeps it apart from the line under it, which has the same colour
		paint.color = Color.WHITE
		canvas.drawRoundRect(area, corner, corner, paint)
		area.inset(EDGE_DP * density, EDGE_DP * density)
		paint.color = color or OPAQUE
		canvas.drawRoundRect(area, corner - EDGE_DP * density, corner - EDGE_DP * density, paint)
		letters.color = TflColors.textOn(color)
		canvas.drawText(text, (width - letters.measureText(text)) / 2, (ABOVE_DP + EDGE_DP) * density - letters.fontMetrics.ascent,
			letters)
		return bitmap
	}

	private companion object {
		const val LETTERS_SP = 12f
		const val MOST_LETTERS = 20
		const val BESIDE_DP = 4f
		const val ABOVE_DP = 0.5f
		const val EDGE_DP = 1f
		const val CORNER_DP = 4.5f
		const val OPAQUE = -0x1000000
	}
}
