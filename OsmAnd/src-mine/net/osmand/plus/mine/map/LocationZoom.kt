package net.osmand.plus.mine.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2

/**
 * How near the map is at the location once its button has brought it there, as in Google Maps: a tap does not change the zoom unless it is
 * of no use there. From a map of half the country it comes near, and from one that shows a single house it goes back until all of the
 * circle fits in which the phone is. [circle]: the zoom at which that fits, see [zoomOfCircle]. All zooms by OsmAnd's count, which is one
 * more than MapLibre's.
 */
internal fun zoomAtLocation(now: Double, circle: Double): Double = when {
	now < FAR_ZOOM -> maxOf(now, minOf(NEAR_ZOOM, circle))
	now > circle -> maxOf(circle, FARTHEST_ZOOM)
	else -> now
}

/** The same for a map that a further tap turns with the phone, [isTurning], or sets flat again. */
internal fun zoomWithPhone(isTurning: Boolean, circle: Double): Double =
	minOf(if (isTurning) TURNING_ZOOM else FLAT_ZOOM, maxOf(circle, FARTHEST_ZOOM))

/**
 * The zoom at which a circle of [radius] metres is as wide as the shorter side of the map, of [pixels], but for a small edge. [density]: how
 * large the map is drawn. Boundless where nobody knows how wide the circle is.
 */
internal fun zoomOfCircle(radius: Float, latitude: Double, pixels: Int, density: Double): Double {
	if (radius <= 0 || pixels <= 0 || density <= 0) {
		return Double.POSITIVE_INFINITY
	}
	return log2(ROUND_THE_EARTH_M * cos(latitude * PI / 180) * SHARE * pixels / (TILE_PIXELS * density * 2 * radius))
}

private const val FAR_ZOOM = 13.0
private const val NEAR_ZOOM = 15.0
private const val TURNING_ZOOM = 17.0
private const val FLAT_ZOOM = 16.0

/** Of a country. Whoever is somewhere in it has no use for more of the world. */
private const val FARTHEST_ZOOM = 7.0
private const val SHARE = 0.9
private const val TILE_PIXELS = 256
private const val ROUND_THE_EARTH_M = 40_075_016.7
