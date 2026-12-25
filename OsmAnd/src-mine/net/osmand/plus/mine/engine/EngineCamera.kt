package net.osmand.plus.mine.engine

import net.osmand.data.RotatedTileBox
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * OsmAnd's picture of the map and the engine's camera, one from the other.
 *
 * OsmAnd counts zoom in tiles of 256 pixels times its map density, the engine in tiles of 512 times its pixel
 * ratio. OsmAnd turns the map by an angle, the engine names the direction that is up. OsmAnd's centre is a
 * spot on the screen that need not be the middle (the location sits lower on the road), the engine's is the
 * middle.
 */
internal object EngineCamera {

	/** The engine's zoom for OsmAnd's. */
	fun zoomOf(fullZoom: Double, mapDensity: Double, pixelRatio: Float): Double =
		fullZoom - 1 + log2(mapDensity / pixelRatio)

	/** OsmAnd's zoom for the engine's. */
	fun fullZoomOf(zoom: Double, mapDensity: Double, pixelRatio: Float): Double =
		zoom + 1 - log2(mapDensity / pixelRatio)

	/** OsmAnd's whole zoom level for a zoom: the one it has while that is near enough, as OsmAnd itself keeps it. */
	fun baseOf(fullZoom: Double, current: Int): Int =
		if (abs(fullZoom - current) < BASE_KEPT) current else fullZoom.roundToInt()

	fun bearingOf(rotate: Float): Double = unify(-rotate.toDouble())

	/** Within -180 to 180, as OsmAnd's map view keeps it. */
	fun rotateOf(bearing: Double): Float {
		val rotate = unify(-bearing)
		return (if (rotate > 180.0) rotate - 360.0 else rotate).toFloat()
	}

	/**
	 * A turn as OsmAnd's picture of the map holds it once it is written there: 0 to 360, by the very steps of
	 * RotatedTileBox.calculateDerivedFields. What the engine remembers of a turn it wrote is compared with
	 * that picture: kept as -2 against the picture's 358, every turn to that side looked like one that OsmAnd
	 * had made since, and was undone.
	 */
	fun keptOf(rotate: Float): Float {
		var kept = rotate
		while (kept < 0) {
			kept += 360
		}
		while (kept > 360) {
			kept -= 360
		}
		return kept
	}

	/**
	 * Where the engine's camera goes for [box], on a map that leans back by [lean] degrees; null while the box
	 * has no size or no place on earth. OsmAnd's centre is the engine's, and the room around it on the screen
	 * says where it lies: a map that leans is not the same all over, and it leans about the spot OsmAnd has its
	 * centre at (the phone, on a trip), where OsmAnd's flat picture of the map and the engine's then agree.
	 */
	fun positionOf(box: RotatedTileBox, pixelRatio: Float, lean: Double): CameraPosition? {
		val width = box.pixWidth
		val height = box.pixHeight
		val zoom = zoomOf(box.fullZoom, box.mapDensity, pixelRatio)
		val latitude = box.latitude
		val longitude = box.longitude
		if (width <= 0 || height <= 0 || !latitude.isFinite() || !longitude.isFinite() || !zoom.isFinite()
			|| abs(latitude) > MAX_LATITUDE) {
			return null
		}
		val x = box.centerPixelX
		val y = box.centerPixelY
		return CameraPosition.Builder()
			.target(LatLng(latitude, longitude))
			.zoom(zoom.coerceAtLeast(0.0))
			.bearing(bearingOf(box.rotate))
			.tilt(lean)
			// Left, top, right, bottom: the middle of what is left is OsmAnd's centre
			.padding(max(0, 2 * x - width).toDouble(), max(0, 2 * y - height).toDouble(),
				max(0, width - 2 * x).toDouble(), max(0, height - 2 * y).toDouble())
			.build()
	}

	/** The same before the map has a size: OsmAnd's centre in the middle, seen from above. */
	fun firstPositionOf(box: RotatedTileBox, pixelRatio: Float): CameraPosition? {
		val latitude = box.latitude
		val longitude = box.longitude
		val zoom = zoomOf(box.fullZoom, box.mapDensity, pixelRatio)
		if (!latitude.isFinite() || !longitude.isFinite() || !zoom.isFinite() || abs(latitude) > MAX_LATITUDE) {
			return null
		}
		return CameraPosition.Builder()
			.target(LatLng(latitude, longitude))
			.zoom(zoom.coerceAtLeast(0.0))
			.bearing(bearingOf(box.rotate))
			.tilt(0.0)
			.build()
	}

	/** The direction on the map from one place to another near it, in degrees clockwise from north. */
	fun direction(fromLatitude: Double, fromLongitude: Double, toLatitude: Double, toLongitude: Double): Double {
		var east = Math.toRadians(toLongitude - fromLongitude)
		if (east > PI) {
			east -= 2 * PI
		} else if (east < -PI) {
			east += 2 * PI
		}
		val north = mercator(toLatitude) - mercator(fromLatitude)
		return unify(Math.toDegrees(atan2(east, north)))
	}

	/** How far two directions are apart, in degrees. */
	fun apart(a: Double, b: Double): Double {
		val difference = abs(a - b) % 360.0
		return if (difference > 180.0) 360.0 - difference else difference
	}

	private fun mercator(latitude: Double): Double = ln(tan(PI / 4 + Math.toRadians(latitude) / 2))

	/** Within 0 to 360, without the minus of a negative zero. */
	private fun unify(degrees: Double): Double {
		val within = degrees % 360.0
		return (if (within < 0) within + 360.0 else within) + 0.0
	}

	/** OsmAnd keeps a whole zoom level until the map is 0.6 from it. */
	private const val BASE_KEPT = 0.6
	private const val MAX_LATITUDE = 89.9
}
