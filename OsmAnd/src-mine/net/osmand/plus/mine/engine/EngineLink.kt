package net.osmand.plus.mine.engine

import android.graphics.Matrix
import android.view.MotionEvent

/** What OsmAnd's map view asks of the new map engine while that draws the map. See [MapEngine]. */
interface EngineLink {

	/** OsmAnd has moved the map, or may have. From any thread. */
	fun onMapRefresh()

	/** A touch on the map. True while fingers zoom or turn the map: OsmAnd's layers are left out of that. */
	fun onTouchEvent(event: MotionEvent): Boolean

	/**
	 * OsmAnd's layers have all drawn over the map. Those that hand their drawing to the engine (the location,
	 * the route) have told it what shows: what was not told this time is no longer there.
	 */
	fun onLayersDrawn()

	/** One of OsmAnd's layers has drawn over the map, in [nanos]: for the log of what a movement by hand costs. */
	fun onLayerDrawn(layer: Any, nanos: Long)

	/**
	 * Whether one of OsmAnd's layers is left out of this round of drawing over the map: one that draws
	 * nothing and only sets views, asked again too soon while fingers move the map.
	 */
	fun skipsLayer(layer: Any): Boolean

	/**
	 * While the engine's map leans back: how OsmAnd's flat picture of the map lies on the screen, for what the
	 * layers paint over the map by that picture. Null on a level map, where the picture is the screen.
	 */
	fun flatToScreen(): Matrix?
}
