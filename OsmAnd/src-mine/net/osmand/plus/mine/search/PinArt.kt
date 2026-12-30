package net.osmand.plus.mine.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import androidx.core.content.ContextCompat
import net.osmand.core.jni.TextRasterizer
import net.osmand.plus.R
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.MapTextLayer
import kotlin.math.ceil

/** What the pins of a search look like: red with the picture of the kind of place, or a small dot in a crowd. And the pin of the place that is open. */
internal class PinArt(
	private val context: Context,
	private val density: Float,
	private val night: Boolean,
	private val textScale: Float,
) {

	private val shape = PinShape.FOUND
	val pinWidth = (2 * shape.radius + EDGE_DP) * density
	val pinHeight = (shape.radius + shape.height + EDGE_DP) * density

	/** How far over the place the middle of the head of its pin is. */
	val headHeight = shape.height * density

	/** From there to a name beside it. */
	val nameGap = NAME_X_EM * NAME_SIZE_DP * density
	val dotSize = DOT_SIZE_DP * density

	/** The same of the one place that is open. */
	val chosenWidth = (2 * PinShape.CHOSEN.radius + EDGE_DP) * density
	val chosenHeight = (PinShape.CHOSEN.radius + PinShape.CHOSEN.height + EDGE_DP) * density
	val chosenHeadHeight = PinShape.CHOSEN.height * density
	val chosenNameGap = CHOSEN_NAME_X_EM * CHOSEN_NAME_SIZE_DP * density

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

	/** [picture]: the name of one of our pictures of places, or of OsmAnd's icons for them. Empty for a pin without one. */
	fun pin(picture: String): Bitmap = pins.getOrPut(picture) {
		val bitmap = Bitmap.createBitmap(ceil(pinWidth).toInt(), ceil(pinHeight).toInt(), Bitmap.Config.ARGB_8888)
		drawPin(bitmap, shape, density, picture)
		bitmap
	}

	/** That of the one place that is open, and of the end of a route: its foot is in the middle of the lower edge of a picture of this size. */
	fun chosen(width: Int, height: Int): Bitmap {
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		drawPin(bitmap, PinShape.CHOSEN, height / CHOSEN_ROOM_DP, "")
		return bitmap
	}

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

	/** The room that the name of the open place takes, about: the engine breaks it into lines by itself. */
	fun chosenNameSize(name: String): PointF {
		val width = namePaint.measureText(name) * CHOSEN_NAME_SIZE_DP / NAME_SIZE_DP / textScale
		val most = CHOSEN_LINE_EM * CHOSEN_NAME_SIZE_DP * density
		val lines = ceil(width / most)
		// Lines are about as long as one another, and none is longer than it may be
		val longest = if (lines <= 1) width else minOf(most, width / lines * UNEVEN)
		return PointF(longest + 2 * NAME_MARGIN_DP * density, lines * LINE_HEIGHT_EM * CHOSEN_NAME_SIZE_DP * density)
	}

	private fun drawPin(bitmap: Bitmap, shape: PinShape, scale: Float, picture: String) {
		val canvas = Canvas(bitmap)
		canvas.translate(bitmap.width / 2f, bitmap.height - EDGE_DP / 2 * scale)
		canvas.scale(scale, scale)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = colorOf(R.color.mine_pin)
		canvas.drawPath(shape.outline, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = EDGE_DP
		paint.color = colorOf(R.color.mine_pin_outline)
		canvas.drawPath(shape.outline, paint)
		paint.style = Paint.Style.FILL
		val glyph = PlaceGlyphs.of(context).named(picture)
		val icon = if (glyph != null || picture.isEmpty()) null else RenderingIcons.getBigIcon(context, picture)
		when {
			glyph != null -> {
				paint.color = Color.WHITE
				glyph.draw(canvas, 0f, -shape.height, shape.radius * PICTURE, paint)
			}
			icon != null -> {
				canvas.translate(0f, -shape.height)
				canvas.scale(shape.radius * PICTURE / ICON_SIDE, shape.radius * PICTURE / ICON_SIDE)
				icon.mutate().apply {
					setTint(Color.WHITE)
					setBounds(-ICON_SIDE / 2, -ICON_SIDE / 2, ICON_SIDE / 2, ICON_SIDE / 2)
					draw(canvas)
				}
			}
			// In the darker red of the edge, as the paint has it
			else -> canvas.drawCircle(0f, -shape.height, shape.radius * NO_PICTURE, paint)
		}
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
		const val EDGE_DP = 0.6f

		/** The square of the picture, and the dot in place of one, by the radius of the head. */
		const val PICTURE = 1.18f
		const val NO_PICTURE = 0.4f
		const val ICON_SIDE = 48

		/** As high as OsmAnd's picture of this pin is, in which it stands. */
		const val CHOSEN_ROOM_DP = 50f
		const val DOT_SIZE_DP = 11f
		const val DOT_EDGE_DP = 1.5f
		/** The text size of MapTextLayer's style, and that of the new engine's. */
		const val NAME_SIZE_DP = 13f

		/** As in the style of the new engine's map ("mapsand-pin"). */
		const val NAME_X_EM = 1.15f
		const val NAME_MARGIN_DP = 2f

		/** And those of the open place ("mapsand-mark"). */
		const val CHOSEN_NAME_SIZE_DP = 14f
		const val CHOSEN_NAME_X_EM = 1.32f
		const val CHOSEN_LINE_EM = 9f
		const val LINE_HEIGHT_EM = 1.2f
		const val UNEVEN = 1.25f
		const val LINE_LETTERS = 20
		const val NAME_LINES = 2
	}
}
