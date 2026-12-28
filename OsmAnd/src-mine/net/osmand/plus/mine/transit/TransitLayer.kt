package net.osmand.plus.mine.transit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import net.osmand.PlatformUtil
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorDouble
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.util.MapUtils

/**
 * The chosen journey on the map: each ride in its line's colour with a darker edge, walks as grey dots. The new map
 * engine also has a ring with the name of the stop where one gets on or off, and the name of the line on each ride.
 */
class TransitLayer(context: Context) : OsmandMapLayer(context) {

	private var journey: Journey? = null
	private var changed = false
	private var lines: VectorLinesCollection? = null

	/** The new map engine draws the map, and the journey with it: see [showOnEngine]. */
	private var onEngine = false

	fun show(shown: Journey?) {
		if (journey !== shown) {
			journey = shown
			changed = true
			application.osmandMap.refreshMap()
		}
	}

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer
		if (renderer == null) {
			if (view.hasForeignEngine()) {
				showOnEngine()
			}
			return
		}
		if (onEngine) {
			// Back on OsmAnd's renderer, which draws the journey itself
			onEngine = false
			EngineOverlays.setLines(EngineOverlays.JOURNEY, "")
			EngineOverlays.setJourney(EngineOverlays.Signs())
			changed = true
		}
		if (!changed && !mapRendererChanged) {
			return
		}
		changed = false
		mapRendererChanged = false
		lines?.let { renderer.removeSymbolsProvider(it) }
		lines = null
		val shown = journey ?: return
		val collection = VectorLinesCollection()
		// Ahead of the map's tiles, as OsmAnd's route line. Without it the journey came last, after all of them
		collection.setPriority(Long.MAX_VALUE)
		val scale = GeometryWayDrawer.getVectorLineScale(context) * tileBox.density
		var id = 1
		var drawn = 0
		// Walks first, so rides cover them where they meet
		val legs = shown.legs.filter { it.isWalk } + shown.legs.filter { !it.isWalk }
		for (leg in legs) {
			if (leg.path.size < 2) {
				continue
			}
			val points = QVectorPointI()
			for (point in leg.path) {
				points.add(PointI(MapUtils.get31TileNumberX(point.longitude), MapUtils.get31TileNumberY(point.latitude)))
			}
			val color = leg.color
			val builder = VectorLineBuilder()
			builder.setPoints(points)
				.setIsHidden(false)
				.setLineId(id++)
				.setFillColor(NativeUtilities.createFColorARGB(color))
				.setApproximationEnabled(false)
				.setBaseOrder(baseOrder - id)
			if (leg.isWalk) {
				val dash = VectorDouble()
				dash.add(WALK_DOT_DP * scale)
				dash.add(WALK_GAP_DP * scale)
				builder.setLineWidth(WALK_WIDTH_DP * scale).setLineDash(dash)
			} else {
				val edge = ColorUtils.blendARGB(color, Color.BLACK, EDGE_DARKEN) or OPAQUE
				builder.setLineWidth(RIDE_WIDTH_DP * scale)
					.setOutlineWidth((RIDE_WIDTH_DP + 2 * EDGE_DP) * scale)
					.setOutlineColor(NativeUtilities.createFColorARGB(edge))
			}
			builder.buildAndAddToCollection(collection)
			drawn += leg.path.size
		}
		lines = collection
		renderer.addSymbolsProvider(collection)
		LOG.info("Journey on the map: ${shown.legs.size} legs, $drawn points")
	}

	/** The same journey for the new map engine: it is told the lines, and draws them with its map. */
	private fun showOnEngine() {
		if (!changed && onEngine) {
			return
		}
		changed = false
		onEngine = true
		lines = null
		val shown = journey
		val made = EngineOverlays.Lines()
		val signs = EngineOverlays.Signs()
		// Where one changes, a line ends and the next begins under one name: it is written once
		val named = HashSet<String>()
		var drawn = 0
		for (leg in shown?.legs.orEmpty()) {
			if (leg.path.size < 2) {
				continue
			}
			val color = leg.color
			if (leg.isWalk) {
				made.begin("walk", color, color)
			} else {
				made.begin("ride", color, ColorUtils.blendARGB(color, Color.BLACK, EDGE_DARKEN) or OPAQUE)
			}
			for (point in leg.path) {
				made.point(point.latitude, point.longitude)
			}
			made.end()
			drawn += leg.path.size
			if (!leg.isWalk) {
				for ((end, spot) in arrayOf(leg.from to leg.path.first(), leg.to to leg.path.last())) {
					signs.stop(spot.latitude, spot.longitude, end.name.takeIf { named.add(it) })
				}
				val middle = middleOf(leg.path)
				signs.line(middle.latitude, middle.longitude, color, shortLineName(leg.lineName ?: continue, leg.mode))
			}
		}
		EngineOverlays.setLines(EngineOverlays.JOURNEY, made.toString())
		EngineOverlays.setJourney(signs)
		if (shown != null) {
			LOG.info("Journey on the map: ${shown.legs.size} legs, $drawn points")
		}
	}

	/** The point half way along. */
	private fun middleOf(path: List<LatLon>): LatLon {
		val lengths = path.zipWithNext { a, b -> MapUtils.getDistance(a, b) }
		var left = lengths.sum() / 2
		for ((i, length) in lengths.withIndex()) {
			if (left <= length && length > 0) {
				val share = left / length
				val from = path[i]
				val to = path[i + 1]
				return LatLon(from.latitude + (to.latitude - from.latitude) * share,
					from.longitude + (to.longitude - from.longitude) * share)
			}
			left -= length
		}
		return path[path.size / 2]
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = false

	private companion object {
		val LOG = PlatformUtil.getLog(TransitLayer::class.java)
		const val RIDE_WIDTH_DP = 6.0
		const val EDGE_DP = 1.0
		const val EDGE_DARKEN = 0.25f
		const val WALK_WIDTH_DP = 4.0
		const val WALK_DOT_DP = 2.0
		const val WALK_GAP_DP = 6.0
		const val OPAQUE = -0x1000000
	}
}
