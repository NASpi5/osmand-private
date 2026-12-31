package net.osmand.plus.mine.directions

import android.graphics.PointF
import net.osmand.data.RotatedTileBox
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules

/**
 * What a finger does on the map while the directions are open, as in Google Maps: a tap on the sign of a place opens that beside
 * them, a long press drops a pin, and a tap on nothing leaves the whole map to the route, until the next one brings the sheet back.
 *
 * The page of a line that was looked for has the map in the same way: a place takes its room, and a tap on nothing lowers it.
 */
class RouteTaps(private val activity: MapActivity, private val screen: Screen) : OtherRoutesLayer.Taps {

	/** The map with the directions, of which this knows no more. */
	interface Screen {
		/** The directions have the map, with their sheet or without. */
		val hasDirections: Boolean

		/** Where a bus or a train goes lies over them, or one of the steps of the way ([StepPage]). */
		val isCovered: Boolean

		/** A line of public transport does, and no directions. */
		val hasLine: Boolean

		/** They are of a trip that has not begun. */
		val isPlanning: Boolean

		/** Opens a place by what [open] does, which tells whether it has found one. The directions are there again once it is closed. */
		fun openBeside(open: () -> Boolean): Boolean

		fun onNothing()
	}

	override val areAsked: Boolean get() = screen.hasDirections || screen.hasLine

	override fun onPlace(point: PointF, box: RotatedTileBox): Boolean = when {
		screen.hasLine -> activity.mapLayers.contextMenuLayer.showContextMenu(point, box, false)
		screen.isCovered -> true
		!screen.isPlanning || isOnRoute(point, box) -> false
		else -> screen.openBeside { activity.mapLayers.contextMenuLayer.showContextMenu(point, box, false) }
	}

	override fun onNothing() = screen.onNothing()

	override fun onPress(point: PointF, box: RotatedTileBox): Boolean = when {
		!screen.isPlanning -> false
		screen.isCovered -> true
		else -> screen.openBeside {
			// OsmAnd's layer drops no pin while the sheet of the directions is there
			activity.mapRouteInfoMenu.hide()
			activity.mapLayers.contextMenuLayer.onLongPressEvent(point, box)
		}
	}

	/** On one of the route's own pins, or on the dot where the phone is. */
	private fun isOnRoute(point: PointF, box: RotatedTileBox): Boolean {
		val touched = MapSelectionResult(activity.getApp(), box, point)
		val rules = MapSelectionRules()
		activity.mapLayers.navigationLayer.collectObjectsFromPoint(touched, rules)
		activity.mapLayers.locationLayer.collectObjectsFromPoint(touched, rules)
		return !touched.isEmpty
	}
}
