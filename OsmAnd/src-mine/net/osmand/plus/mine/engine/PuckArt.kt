package net.osmand.plus.mine.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.hardware.SensorManager
import androidx.annotation.ColorInt
import net.osmand.plus.utils.ColorUtilities
import kotlin.math.ceil

/**
 * The disc for the place of the phone and the beam for the way it points, drawn here and as large as those of Google Maps: of OsmAnd's
 * disc less than half as much is blue, and its beam is as wide for a compass that is sure as for one that is not.
 */
internal class PuckArt(private val density: Float) {

	/** The surer the compass, the narrower the beam. */
	enum class Beam(val degrees: Float) {
		SURE(62f), FAIR(86f), POOR(120f);

		companion object {
			/** By what a sensor says of itself: [SensorManager.SENSOR_STATUS_ACCURACY_HIGH] and so on. */
			fun of(accuracy: Int): Beam = when (accuracy) {
				SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> SURE
				SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> FAIR
				else -> POOR
			}
		}
	}

	/** White around [colour], on a soft shadow that falls to no side: the image turns with the map. */
	fun disc(@ColorInt colour: Int, scale: Float): Bitmap {
		val unit = density * scale
		val bitmap = square((RIM_DP + SHADOW_DP) * unit)
		val middle = bitmap.width / 2f
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = Color.WHITE
		paint.setShadowLayer(SHADOW_DP * unit, 0f, 0f, SHADOW)
		val canvas = Canvas(bitmap)
		canvas.drawCircle(middle, middle, RIM_DP * unit, paint)
		paint.clearShadowLayer()
		paint.color = colour
		canvas.drawCircle(middle, middle, DISC_DP * unit, paint)
		return bitmap
	}

	/** It points up the image, and fades away from the disc. */
	fun beam(beam: Beam, @ColorInt colour: Int, scale: Float): Bitmap {
		val reach = BEAM_DP * density * scale
		val bitmap = square(reach)
		val middle = bitmap.width / 2f
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.shader = RadialGradient(middle, middle, reach,
			intArrayOf(ColorUtilities.getColorWithAlpha(colour, BRIGHT), ColorUtilities.getColorWithAlpha(colour, BRIGHT),
				ColorUtilities.getColorWithAlpha(colour, 0f)),
			floatArrayOf(0f, DISC_DP / BEAM_DP, 1f), Shader.TileMode.CLAMP)
		Canvas(bitmap).drawArc(middle - reach, middle - reach, middle + reach, middle + reach, UP - beam.degrees / 2, beam.degrees, true, paint)
		return bitmap
	}

	private fun square(half: Float): Bitmap {
		val size = ceil(half * 2).toInt().coerceIn(1, MOST_PX)
		return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
	}

	private companion object {
		const val DISC_DP = 7.5f
		const val RIM_DP = 10f
		const val SHADOW_DP = 3f
		const val BEAM_DP = 40f
		const val BRIGHT = 0.7f
		const val MOST_PX = 1024

		/** Where an arc begins that is centred on the way up. */
		const val UP = -90f
		const val SHADOW = 0x59000000
	}
}
