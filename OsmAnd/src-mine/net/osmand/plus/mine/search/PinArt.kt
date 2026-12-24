package net.osmand.plus.mine.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import androidx.core.content.ContextCompat
import net.osmand.core.jni.TextRasterizer
import net.osmand.plus.R
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.MapTextLayer

/** What the pins of a search look like: red with the icon of the kind of place, or a small dot in a crowd. */
internal class PinArt(
	private val context: Context,
	private val density: Float,
	private val night: Boolean,
	private val textScale: Float,
) {

	val pinWidth = PIN_WIDTH_DP * density
	val pinHeight = PIN_HEIGHT_DP * density
	val dotSize = DOT_SIZE_DP * density

	/** How OsmAnd's engine writes a place's name under its pin. Not made for the new map engine, which has no use for it. */
	val nameStyle: TextRasterizer.Style by lazy(LazyThreadSafetyMode.NONE) {
		MapTextLayer.getTextStyle(context, night, textScale, density).apply {
			setColor(NativeUtilities.createColorARGB(
				colorOf(if (night) R.color.mine_pin_name_dark else R.color.mine_pin_name_light)))
			// The same numbers as LINE_LETTERS and NAME_LINES
			setWrapWidth(20)
			setMaxLines(2)
		}
	}

	private val namePaint = Paint().apply { textSize = NAME_SIZE_DP * textScale * density }
	private val pins = HashMap<String, Bitmap>()

	val dot: Bitmap by lazy { drawDot() }

	/** [iconName]: OsmAnd's big map icon, or empty for a pin without one. */
	fun pin(iconName: String): Bitmap = pins.getOrPut(iconName) { drawPin(iconName) }

	/** A name in short lines, broken at spaces as OsmAnd's engine does. */
	fun nameLines(name: String): List<String> {
		val lines = ArrayList<String>()
		var line = ""
		for (word in name.split(' ')) {
			val longer = if (line.isEmpty()) word else "$line $word"
			if (line.isNotEmpty() && longer.length > LINE_LETTERS) {
				lines.add(line)
				line = word
			} else {
				line = longer
			}
		}
		lines.add(line)
		return lines.take(NAME_LINES)
	}

	/** The room a name takes in pixels. */
	fun nameSize(name: String): PointF {
		val shown = nameLines(name)
		return PointF(shown.maxOf { namePaint.measureText(it) } + 2 * NAME_MARGIN_DP * density,
			shown.size * namePaint.fontSpacing)
	}

	private fun drawPin(iconName: String): Bitmap {
		val stroke = density
		val bitmap = Bitmap.createBitmap(pinWidth.toInt(), pinHeight.toInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val center = pinWidth / 2
		val radius = center - stroke
		// A round head that runs straight into the tip
		val outline = Path().apply {
			arcTo(RectF(center - radius, stroke, center + radius, stroke + 2 * radius), 150f, 240f)
			lineTo(center, pinHeight - stroke)
			close()
		}
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = colorOf(R.color.mine_pin)
		canvas.drawPath(outline, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = stroke
		paint.color = colorOf(R.color.mine_pin_outline)
		canvas.drawPath(outline, paint)

		val headY = stroke + radius
		val icon = if (iconName.isEmpty()) null else RenderingIcons.getBigIcon(context, iconName)
		if (icon != null) {
			val half = (radius * ICON_SCALE).toInt()
			icon.mutate().apply {
				setTint(Color.WHITE)
				setBounds(center.toInt() - half, headY.toInt() - half, center.toInt() + half, headY.toInt() + half)
				draw(canvas)
			}
		} else {
			paint.style = Paint.Style.FILL
			paint.color = Color.WHITE
			canvas.drawCircle(center, headY, radius * 0.35f, paint)
		}
		return bitmap
	}

	private fun drawDot(): Bitmap {
		val bitmap = Bitmap.createBitmap(dotSize.toInt(), dotSize.toInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val center = dotSize / 2
		paint.color = Color.WHITE
		canvas.drawCircle(center, center, center, paint)
		paint.color = colorOf(R.color.mine_pin)
		canvas.drawCircle(center, center, center - DOT_EDGE_DP * density, paint)
		return bitmap
	}

	private fun colorOf(id: Int): Int = ContextCompat.getColor(context, id)

	private companion object {
		const val PIN_WIDTH_DP = 32f
		const val PIN_HEIGHT_DP = 42f
		const val ICON_SCALE = 0.6f
		const val DOT_SIZE_DP = 11f
		const val DOT_EDGE_DP = 1.5f
		/** The text size of MapTextLayer's style. */
		const val NAME_SIZE_DP = 13f
		const val NAME_MARGIN_DP = 2f
		const val LINE_LETTERS = 20
		const val NAME_LINES = 2
	}
}
