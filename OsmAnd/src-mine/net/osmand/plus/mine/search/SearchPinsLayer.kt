package net.osmand.plus.mine.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.MapTextLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.util.MapUtils
import kotlin.math.abs

/** A labelled pin on every place a search found. Tapping one opens the place. */
class SearchPinsLayer(context: Context) : OsmandMapLayer(context), IContextMenuProvider {

	private var places: List<Amenity> = emptyList()
	private var changed = false
	private var night = false

	/** Best match first. */
	fun show(found: List<Amenity>) {
		places = found.filter { it.location != null }.take(MAX_PINS)
		changed = true
	}

	fun clear() = show(emptyList())

	/** Moves the map to the best matches, unless some are already in view at a useful zoom. */
	fun fit() {
		val best = places.firstOrNull()?.location ?: return
		val box = view.currentRotatedTileBox
		if (box.zoom >= MIN_USEFUL_ZOOM && places.any { box.containsLatLon(it.location) }) {
			return
		}
		val near = places.take(FIT_PINS).map { it.location }
			.filter { MapUtils.getDistance(it, best) <= FIT_RADIUS_M }
		view.fitRectToMap(
			near.minOf { it.longitude } - FIT_PADDING_DEG, near.maxOf { it.longitude } + FIT_PADDING_DEG,
			near.maxOf { it.latitude } + FIT_PADDING_DEG, near.minOf { it.latitude } - FIT_PADDING_DEG,
			0, 0, 0)
	}

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer ?: return
		val nightNow = settings.isNightMode
		if (!changed && !mapRendererChanged && !mapActivityInvalidated && night == nightNow) {
			return
		}
		changed = false
		mapRendererChanged = false
		mapActivityInvalidated = false
		night = nightNow
		clearMapMarkersCollections()
		if (places.isEmpty()) {
			return
		}
		val collection = MapMarkersCollection()
		val style = MapTextLayer.getTextStyle(context, night, 1f, tileBox.density)
		val icons = HashMap<String, Bitmap>()
		places.forEachIndexed { index, place ->
			val iconName = RenderingIcons.getBigIconNameForAmenity(application, place).orEmpty()
			val bitmap = icons.getOrPut(iconName) { createPin(iconName, tileBox.density) }
			val location = place.location
			val builder = MapMarkerBuilder()
			builder.setIsAccuracyCircleSupported(false)
				// Shown at the next frame, as OsmAnd's own markers: not once every label nearby has loaded
				.setUpdateAfterCreated(true)
				.setMarkerId(index)
				// A lower order is drawn on top: the best match covers the others
				.setBaseOrder(getPointsOrder() - (places.size - index))
				.setPinIcon(NativeUtilities.createSkImageFromBitmap(bitmap))
				.setPosition(NativeUtilities.getPoint31FromLatLon(location.latitude, location.longitude))
				.setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.Top)
				.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
			val name = place.name
			if (!name.isNullOrEmpty()) {
				builder.setCaptionStyle(style).setCaptionTopSpace(0.0).setCaption(name)
			}
			builder.buildAndAddToCollection(collection)
		}
		mapMarkersCollection = collection
		renderer.addSymbolsProvider(collection)
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = true

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		val density = result.tileBox.density
		val place = places.filter { hitsPin(it.location, result, density) }
			.minByOrNull { MapUtils.getDistance(it.location, result.pointLatLon) } ?: return
		// OsmAnd's layer knows how to open a place
		result.collect(place, application.osmandMap.mapLayers.poiMapLayer)
	}

	private fun hitsPin(location: LatLon, result: MapSelectionResult, density: Float): Boolean {
		val tip = NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, result.tileBox, location)
		val slop = TOUCH_SLOP_DP * density
		return abs(result.point.x - tip.x) <= PIN_WIDTH_DP / 2 * density + slop
				&& result.point.y in tip.y - PIN_HEIGHT_DP * density - slop..tip.y + slop
	}

	override fun getObjectLocation(o: Any?): LatLon? = (o as? Amenity)?.location

	override fun getObjectName(o: Any?): PointDescription? =
		(o as? Amenity)?.let { PointDescription(PointDescription.POINT_TYPE_POI, it.name) }

	private fun createPin(iconName: String, density: Float): Bitmap {
		val width = PIN_WIDTH_DP * density
		val height = PIN_HEIGHT_DP * density
		val stroke = density
		val bitmap = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val center = width / 2
		val radius = center - stroke
		// A round head that runs straight into the tip
		val outline = Path().apply {
			arcTo(RectF(center - radius, stroke, center + radius, stroke + 2 * radius), 150f, 240f)
			lineTo(center, height - stroke)
			close()
		}
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = getColor(R.color.mine_pin)
		canvas.drawPath(outline, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = stroke
		paint.color = getColor(R.color.mine_pin_outline)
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

	private companion object {
		const val MAX_PINS = 60
		const val PIN_WIDTH_DP = 32f
		const val PIN_HEIGHT_DP = 42f
		const val ICON_SCALE = 0.6f
		const val TOUCH_SLOP_DP = 4f
		const val MIN_USEFUL_ZOOM = 12
		const val FIT_PINS = 10
		const val FIT_RADIUS_M = 5000.0
		const val FIT_PADDING_DEG = 0.002
	}
}
