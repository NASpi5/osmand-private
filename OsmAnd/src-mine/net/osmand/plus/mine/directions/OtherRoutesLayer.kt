package net.osmand.plus.mine.directions

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.data.RotatedTileBox
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.traffic.Flow
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.layers.geometry.GeometryWayDrawer
import net.osmand.util.MapUtils

/**
 * The other routes in a light blue, under the chosen one, and on the new engine's map how long each takes and where the cars are held up on it ([traffic]). A tap on one chooses it.
 */
class OtherRoutesLayer(context: Context, private val routes: OtherRoutes, private val traffic: TrafficTimes) : OsmandMapLayer(context) {

	private var drawn = emptyList<RouteCalculationResult>()
	private var lines: VectorLinesCollection? = null
	private val times by lazy(LazyThreadSafetyMode.NONE) { RouteTimes(application, routes::labelOf) }

	/** What else a finger can mean on the map of the directions. */
	interface Taps {
		/** The directions have the map. If not, what a finger does there is not for them. */
		val areAsked: Boolean

		/** A tap that is on none of the times. True if a place has its sign there, which opens: signs lie over the ways. */
		fun onPlace(point: PointF, box: RotatedTileBox): Boolean

		/** A tap on none of the ways either. */
		fun onNothing()

		/** A long press. True if it has dropped a pin. */
		fun onPress(point: PointF, box: RotatedTileBox): Boolean
	}

	var taps: () -> Taps? = { null }

	/** The new map engine draws the map, and these routes with it: see [showOnEngine]. */
	private var onEngine = false

	override fun onPrepareBufferImage(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val shown = routes.shown
		val renderer = mapRenderer
		if (renderer == null) {
			if (view.hasForeignEngine() && (shown !== drawn || !onEngine)) {
				drawn = shown
				onEngine = true
				lines = null
				showOnEngine(shown)
			}
			if (view.hasForeignEngine()) {
				times.show(routes.marked, application.routingHelper.route, settings.isNightMode, tileBox)
			}
			return
		}
		if (onEngine) {
			// Back on OsmAnd's renderer, which draws the routes itself
			onEngine = false
			EngineOverlays.setLines(EngineOverlays.ROUTES, "")
			times.hide()
			mapRendererChanged = true
		}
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
				.setFillColor(NativeUtilities.createFColorARGB(FILL))
				.setOutlineWidth((WIDTH_DP + 2 * EDGE_DP) * scale)
				.setOutlineColor(NativeUtilities.createFColorARGB(EDGE))
				.setApproximationEnabled(false)
				.setBaseOrder(UNDER_ROUTE + index)
				.buildAndAddToCollection(collection)
		}
		lines = collection
		renderer.addSymbolsProvider(collection)
	}

	/** The same routes for the new map engine: it is told the lines, and draws them with its map. */
	private fun showOnEngine(shown: List<RouteCalculationResult>) {
		val made = EngineOverlays.Lines()
		for (route in shown) {
			val isWalked = route.appMode?.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) == true
			made.begin(if (isWalked) "other-foot" else "other", FILL, EDGE)
			for (location in route.immutableAllLocations) {
				made.point(location.latitude, location.longitude)
			}
			made.end()
		}
		// Over all of them, also where two of them share a road
		for (route in shown) {
			traffic.onMap(route)?.let { known -> made.jams(known) { made.begin(heldUp(it), FILL, EDGE) } }
		}
		EngineOverlays.setLines(EngineOverlays.ROUTES, made.toString())
	}

	/** The kind of line for a stretch where the cars are held up: the style knows its colour, by day and by night. */
	private fun heldUp(flow: Flow): String = when (flow) {
		Flow.SLOW -> "other-slow"
		Flow.HEAVY -> "other-heavy"
		Flow.STANDING, Flow.CLOSED -> "other-standing"
	}

	override fun onSingleTap(point: PointF, tileBox: RotatedTileBox): Boolean {
		// On a trip there may be a way that is offered
		val taps = taps()?.takeIf { it.areAsked } ?: return application.routingHelper.isFollowingMode && (takeTime(point, tileBox) || takeWay(point, tileBox))
		if (!takeTime(point, tileBox) && !taps.onPlace(point, tileBox) && !takeWay(point, tileBox)) {
			taps.onNothing()
		}
		return true
	}

	override fun onLongPressEvent(point: PointF, tileBox: RotatedTileBox): Boolean =
		taps()?.takeIf { it.areAsked }?.onPress(point, tileBox) == true

	/** The way whose time is at a spot becomes the route; false if there is none. */
	private fun takeTime(point: PointF, tileBox: RotatedTileBox): Boolean {
		val way = (if (onEngine && routes.marked.isNotEmpty()) times.at(point, tileBox) else null) ?: return false
		if (way.route !== application.routingHelper.route) {
			routes.choose(way.route)
		}
		return true
	}

	/** And the way that goes by there. */
	private fun takeWay(point: PointF, tileBox: RotatedTileBox): Boolean {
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
		const val FILL = 0xFFB4CBF5.toInt()
		const val EDGE = 0xFF6D8FD0.toInt()
		const val WIDTH_DP = 5.0
		const val EDGE_DP = 1.0
		const val REACH_DP = 16f
		/** OsmAnd's route line has 200000 (z-order -2); a higher order lies further down. */
		const val UNDER_ROUTE = 205_000
	}
}
