package net.osmand.plus.mine.engine

import android.view.MotionEvent

/** What OsmAnd's map view asks of the new map engine while that draws the map. See [MapEngine]. */
interface EngineLink {

	/** OsmAnd has moved the map, or may have. From any thread. */
	fun onMapRefresh()

	/** A touch on the map. True while fingers zoom or turn the map: OsmAnd's layers are left out of that. */
	fun onTouchEvent(event: MotionEvent): Boolean
}
