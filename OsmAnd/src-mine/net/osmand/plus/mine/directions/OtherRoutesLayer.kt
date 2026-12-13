package net.osmand.plus.mine.directions

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.data.RotatedTileBox
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.util.MapUtils

/** The other routes in grey, under the chosen one. A tap on one chooses it. */
class OtherRoutesLayer(context: Context, private val routes: OtherRoutes) : OsmandMapLayer(context) {

	private var drawn = emptyList<RouteCalculationResult>()
	private var lines: VectorLinesCollection? = null

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val renderer = mapRenderer ?: return
		val shown = routes.shown
		if (shown === drawn && !mapRendererChanged) {
			return
		}
		drawn = shown
		mapRendererChanged = false
		lines?.let { renderer.removeSymbolsProvider(it) }
		lines = null
		if (shown.isEmpty()) {
			return
		}
		val collection = VectorLinesCollection()
		// Ahead of the map's tiles, as the route itself
		collection.setPriority(Long.MAX_VALUE)
		val scale = GeometryWayDrawer.getVectorLineScale(context) * tileBox.density
		shown.forEachIndexed { index, route ->
			val points = QVectorPointI()
			for (location in route.immutableAllLocations) {
				points.add(PointI(MapUtils.get31TileNumberX(location.longitude),
					MapUtils.get31TileNumberY(location.latitude)))
			}
			VectorLineBuilder()
				.setPoints(points)
				.setIsHidden(false)
				.setLineId(index + 1)
				.setLineWidth(WIDTH_DP * scale)
				.setFillColor(NativeUtilities.createFColorARGB(GREY))
				.setOutlineWidth((WIDTH_DP + 2 * EDGE_DP) * scale)
				.setOutlineColor(NativeUtilities.createFColorARGB(EDGE))
				.setApproximationEnabled(false)
				.setBaseOrder(UNDER_ROUTE + index)
				.buildAndAddToCollection(collection)
		}
		lines = collection
		renderer.addSymbolsProvider(collection)
	}

	override fun onSingleTap(point: PointF, tileBox: RotatedTileBox): Boolean {
		if (routes.shown.isEmpty()) {
			return false
		}
		val x = tileBox.centerPixelX
		val y = tileBox.centerPixelY
		val reach = tileBox.getDistance(x, y, x + (REACH_DP * tileBox.density).toInt(), y)
		val route = routes.at(NativeUtilities.getLatLonFromElevatedPixel(mapRenderer, tileBox, point), reach)
			?: return false
		routes.choose(route)
		return true
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = false

	private companion object {
		const val GREY = 0xFF9AA5B8.toInt()
		const val EDGE = 0xFF6B778C.toInt()
		const val WIDTH_DP = 5.0
		const val EDGE_DP = 1.0
		const val REACH_DP = 16f
		/** OsmAnd's route line has 200000 (z-order -2); a higher order lies further down. */
		const val UNDER_ROUTE = 205_000
	}
}
