package net.osmand.plus.mine.map

import android.content.Context
import android.hardware.SensorManager
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * How far and for how long the map glides on after a swipe: as far as an Android list would (the fling of
 * OverScroller, with its numbers), which is how Google Maps glides too. Animated as an ease-out cubic over
 * that time, the glide starts at about the speed of the finger.
 */
class Glide(context: Context) {

	// OverScroller's friction times its physical coefficient, for this screen's pixels per inch
	private val coefficient = ViewConfiguration.getScrollFriction().toDouble() * SensorManager.GRAVITY_EARTH *
		INCHES_PER_METER * context.resources.displayMetrics.density * DP_PER_INCH * LOOK_AND_FEEL

	/** In pixels, for a swipe at [speed] pixels a second. */
	fun distance(speed: Double): Double =
		if (speed <= 0) 0.0 else coefficient * exp(DECELERATION_RATE / (DECELERATION_RATE - 1) * spline(speed))

	/** In seconds. */
	fun duration(speed: Double): Double = if (speed <= 0) 0.0 else exp(spline(speed) / (DECELERATION_RATE - 1))

	private fun spline(speed: Double): Double = ln(INFLEXION * abs(speed) / coefficient)

	private companion object {
		const val INFLEXION = 0.35
		const val INCHES_PER_METER = 39.37
		const val DP_PER_INCH = 160.0
		const val LOOK_AND_FEEL = 0.84
		val DECELERATION_RATE = ln(0.78) / ln(0.9)
	}
}
