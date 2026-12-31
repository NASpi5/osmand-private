package net.osmand.plus.mine.measure

import net.osmand.data.LatLon
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The four corners of a straight strip of the map between a point and the middle of the screen: of latitude and longitude, first the two at the point and
 * the middle on the one side, then the two at the middle and the point on the other. A picture that is stretched over it is a line.
 *
 * [zoom]: MapLibre's, with a world of 512 dp at 0. [width] and [longest]: of the strip, in dp. Of a point that is farther away than that the strip has the end at
 * the middle. Null where point and middle are one.
 */
internal fun stripTo(point: LatLon, latitude: Double, longitude: Double, zoom: Double, width: Double, longest: Double): DoubleArray? {
	val dp = 1 / (WORLD_DP * 2.0.pow(zoom))
	val x = across(longitude)
	val y = down(latitude)
	// The shorter way around the world
	val dx = (across(point.longitude) - x).let { it - round(it) }
	val dy = down(point.latitude) - y
	val length = hypot(dx, dy)
	if (!length.isFinite() || length < LEAST_DP * dp) {
		return null
	}
	val part = min(1.0, longest * dp / length)
	val farX = x + dx * part
	val farY = y + dy * part
	val sideX = -dy / length * width / 2 * dp
	val sideY = dx / length * width / 2 * dp
	return doubleArrayOf(
		latitudeOf(farY + sideY), longitudeOf(farX + sideX),
		latitudeOf(y + sideY), longitudeOf(x + sideX),
		latitudeOf(y - sideY), longitudeOf(x - sideX),
		latitudeOf(farY - sideY), longitudeOf(farX - sideX))
}

/** Where a place is on the flat map of the world, which goes from 0 to 1 both ways. */
private fun across(longitude: Double): Double = longitude / 360 + 0.5

private fun down(latitude: Double): Double = 0.5 - asinh(tan(latitude * PI / 180)) / (2 * PI)

private fun longitudeOf(x: Double): Double = (x - 0.5) * 360

private fun latitudeOf(y: Double): Double = atan(sinh((0.5 - y) * 2 * PI)) * 180 / PI

private const val WORLD_DP = 512
/** A shorter one would not be seen. */
private const val LEAST_DP = 1.0
