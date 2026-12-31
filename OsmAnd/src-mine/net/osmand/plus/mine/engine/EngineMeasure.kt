package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.mine.measure.MeasureInk
import net.osmand.plus.mine.measure.stripTo
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import kotlin.math.ceil
import kotlin.math.round

/**
 * A way that somebody measures, on the engine's map: its points, the lines between them, and one that goes on from the last point to the middle of the map.
 *
 * That one is another at each frame while the map moves, and has to be right in that very frame. The lines of a GeoJSON source are cut into tiles by a thread
 * of their own, and came to the screen some frames after the map. The corners of a picture go to the engine together with the camera: so it is a
 * small picture of a line, stretched from the one end to the other. The line between the last two points is one as well, or it would be away for those frames
 * whenever a point is set.
 *
 * All of it is in the style only while there is something to draw.
 */
internal class EngineMeasure(context: Context) {

	/** A line that is a picture of one. */
	private class Strip(style: Style, name: String, picture: Bitmap) {
		private val source = ImageSource(name, NOWHERE, picture)
		private val layer = RasterLayer(name, name)
		private var isShown = false

		init {
			layer.setProperties(PropertyFactory.rasterFadeDuration(0f), PropertyFactory.visibility(Property.NONE))
			style.addSource(source)
			style.addLayer(layer)
		}

		/** Its [corners], or null where there is no line. */
		fun lay(corners: DoubleArray?) {
			if (corners != null) {
				val (first, second, third, fourth) = List(4) { LatLng(corners[2 * it], corners[2 * it + 1]) }
				source.setCoordinates(LatLngQuad(first, second, third, fourth))
			}
			val shows = corners != null
			if (isShown != shows) {
				isShown = shows
				layer.setProperties(PropertyFactory.visibility(if (shows) Property.VISIBLE else Property.NONE))
			}
		}
	}

	private val density = context.resources.displayMetrics.density

	private var style: Style? = null
	private var ink = MeasureInk.DARK
	private var failed = false
	private var points = emptyList<LatLon>()
	private var source: GeoJsonSource? = null
	private var toMiddle: Strip? = null
	private var newest: Strip? = null

	// Where the map is
	private var latitude = Double.NaN
	private var longitude = Double.NaN
	private var zoom = 0.0
	private var longest = 0.0

	/** A style has loaded. [onDark]: its map is a dark one. */
	fun addTo(style: Style, onDark: Boolean) {
		forget()
		this.style = style
		ink = MeasureInk.on(onDark)
		show(EngineOverlays.measured)
	}

	/** The style is gone, and with it all that was drawn. */
	fun forget() {
		style = null
		source = null
		toMiddle = null
		newest = null
	}

	/** The points of the way by now. None: nobody measures any more. */
	fun show(points: List<LatLon>) {
		this.points = points
		val style = style
		if (style == null || failed) {
			return
		}
		try {
			if (points.isEmpty()) {
				clear(style)
				return
			}
			val source = source ?: begin(style)
			lay()
			source.setGeoJson(collection(points))
		} catch (e: RuntimeException) {
			failed = true
			LOG.error("Map engine: does not draw what is measured", e)
		}
	}

	/**
	 * The engine's camera is there, or goes there in this very turn: [latitude] and [longitude] are at the middle of the map. [longest]: how far
	 * one can see from there, in dp.
	 */
	fun follow(latitude: Double, longitude: Double, zoom: Double, longest: Double) {
		if (latitude == this.latitude && longitude == this.longitude && zoom == this.zoom && longest == this.longest) {
			return
		}
		this.latitude = latitude
		this.longitude = longitude
		this.zoom = zoom
		this.longest = longest
		if (source != null) {
			lay()
		}
	}

	private fun lay() {
		val last = points.lastOrNull()
		if (last == null || latitude.isNaN()) {
			return
		}
		toMiddle?.lay(stripTo(last, latitude, longitude, zoom, STRIP_DP, longest))
		newest?.lay(points.getOrNull(points.size - 2)?.let { stripTo(it, last.latitude, last.longitude, zoom, STRIP_DP, longest) })
	}

	private fun begin(style: Style): GeoJsonSource {
		val made = GeoJsonSource(WAY, EngineOverlays.collection(""))
		style.addSource(made)
		for ((name, colour, width) in listOf(Triple(EDGE, ink.edge, LINE_DP + 2 * EDGE_DP), Triple(LINE, ink.line, LINE_DP))) {
			style.addLayer(LineLayer(name, WAY).withProperties(PropertyFactory.lineColor(colour), PropertyFactory.lineWidth(width),
				PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
		}
		val picture = picture()
		newest = Strip(style, NEWEST, picture)
		toMiddle = Strip(style, TO_MIDDLE, picture)
		style.addLayer(CircleLayer(POINTS, WAY).withProperties(PropertyFactory.circleRadius(POINT_DP), PropertyFactory.circleColor(ink.edge),
			PropertyFactory.circleStrokeWidth(LINE_DP), PropertyFactory.circleStrokeColor(ink.line))
			.withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point"))))
		source = made
		LOG.info("Map engine: something is measured on the map")
		return made
	}

	private fun clear(style: Style) {
		if (source == null) {
			return
		}
		source = null
		toMiddle = null
		newest = null
		for (layer in arrayOf(POINTS, TO_MIDDLE, NEWEST, LINE, EDGE)) {
			style.removeLayer(layer)
		}
		for (made in arrayOf(TO_MIDDLE, NEWEST, WAY)) {
			style.removeSource(made)
		}
	}

	/** Across the line: nothing, its edge, itself, its edge and nothing again, so that it is smooth to both sides. */
	private fun picture(): Bitmap {
		val height = ceil(STRIP_DP * density).toInt()
		val picture = Bitmap.createBitmap(PICTURE_PX, height, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(picture)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		for ((colour, width) in listOf(ink.edge to LINE_DP + 2 * EDGE_DP, ink.line to LINE_DP)) {
			paint.color = colour
			val half = width * density / 2
			canvas.drawRect(0f, height / 2f - half, PICTURE_PX.toFloat(), height / 2f + half, paint)
		}
		return picture
	}

	/** The line first, and then each point. */
	private fun collection(points: List<LatLon>): String {
		var longitude = points[0].longitude
		val spots = points.map {
			// The shorter way around the world, also over the line where the date changes
			longitude += (it.longitude - longitude).let { step -> step - 360 * round(step / 360) }
			"[$longitude,${it.latitude}]"
		}
		val line = if (spots.size > 1) listOf(feature("LineString", spots.joinToString(",", "[", "]"))) else emptyList()
		return EngineOverlays.collection((line + spots.map { feature("Point", it) }).joinToString(","))
	}

	private fun feature(kind: String, spots: String) =
		"{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":\"$kind\",\"coordinates\":$spots}}"

	private companion object {
		val LOG = PlatformUtil.getLog(EngineMeasure::class.java)
		const val WAY = "mapsand-measured"
		const val EDGE = "mapsand-measured-edge"
		const val LINE = "mapsand-measured-line"
		const val POINTS = "mapsand-measured-points"
		const val NEWEST = "mapsand-measured-newest"
		const val TO_MIDDLE = "mapsand-measured-to-middle"
		const val LINE_DP = 3f
		const val EDGE_DP = 1.5f
		/** With a little room on both sides. */
		const val STRIP_DP = 8.0
		const val POINT_DP = 4f
		const val PICTURE_PX = 4
		/** Of a strip that is not shown. */
		val NOWHERE = LatLngQuad(LatLng(0.001, 0.0), LatLng(0.001, 0.001), LatLng(0.0, 0.001), LatLng(0.0, 0.0))
	}
}
