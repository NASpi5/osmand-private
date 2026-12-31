package net.osmand.plus.mine.search

import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.dialogs.selectlocation.ILocationSelectionHandler
import net.osmand.plus.dialogs.selectlocation.SelectLocationController
import net.osmand.plus.dialogs.selectlocation.extractor.CenterMapLatLonExtractor
import net.osmand.plus.routepreparationmenu.data.PointType

/**
 * A [point] of a way that is chosen by moving the map under a pin: OsmAnd's screen for that. It has directions open for it, and knows the ends of those and one more stop;
 * here there are none yet, or it is a certain one of the stops. [onChosen] gets the activity that is there by then, and null if the screen was left without a choice.
 */
class SpotOnMap(private val point: PointType?, private val onChosen: (MapActivity, LatLon?) -> Unit) : ILocationSelectionHandler<LatLon> {

	private var spot: LatLon? = null

	fun ask(activity: MapActivity) = SelectLocationController.showDialog(activity, CenterMapLatLonExtractor(), this)

	override fun getCenterPointIcon(mapActivity: MapActivity): Any = mapActivity.mapLayers.navigationLayer.let {
		when (point) {
			PointType.START -> it.startPointIcon
			PointType.INTERMEDIATE -> it.intermediatePointIcon
			else -> it.pointToNavigateIcon
		}
	}

	override fun getCenterPointLabel(mapActivity: MapActivity): String? = null

	override fun getDialogTitle(mapActivity: MapActivity): String = mapActivity.getString(when (point) {
		PointType.START -> R.string.mine_choose_start
		PointType.INTERMEDIATE -> R.string.mine_choose_stop
		else -> R.string.mine_choose_destination
	})

	override fun onLocationSelected(mapActivity: MapActivity, location: LatLon) {
		spot = location
	}

	/**
	 * OsmAnd tells it while its screen is being taken away, and the sheet of the directions cannot come before that is done: the app ended there. Without a choice the page
	 * that asked is there again at once. Later on it would lie over what has the map by then, such as the way that a link asks for.
	 */
	override fun onScreenClosed(mapActivity: MapActivity, selected: Boolean) {
		val chosen = spot
		if (chosen == null) onChosen(mapActivity, null) else mapActivity.getApp().runInUIThread { onChosen(mapActivity, chosen) }
	}
}

/** Something else has the map now: whatever was to come of the spot under the pin comes to nothing. */
internal object NoSpot : ILocationSelectionHandler<Any> {
	override fun getCenterPointIcon(mapActivity: MapActivity): Any? = null
	override fun getCenterPointLabel(mapActivity: MapActivity): String? = null
	override fun getDialogTitle(mapActivity: MapActivity): String = ""
	override fun onLocationSelected(mapActivity: MapActivity, location: Any) = Unit
	override fun onScreenClosed(mapActivity: MapActivity, selected: Boolean) = Unit
}
