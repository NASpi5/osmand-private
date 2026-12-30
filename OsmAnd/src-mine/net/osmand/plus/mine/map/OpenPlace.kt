package net.osmand.plus.mine.map

import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.place.SheetRise

/** A place whose sheet was open, and how near the map was to it: it can be there again. [isRaised]: the sheet had come half up by itself. */
internal class OpenPlace private constructor(private val location: LatLon, private val description: PointDescription?, private val found: Any?,
	private val zoom: Int, private val isRaised: Boolean) {

	fun show(activity: MapActivity, sheetRise: SheetRise) {
		val menu = activity.contextMenu
		menu.setMapCenter(location)
		menu.setCenterMarker(true)
		menu.setMapZoom(zoom)
		if (isRaised) {
			sheetRise.open { menu.show(location, description, found) }
		} else {
			menu.show(location, description, found)
		}
	}

	companion object {
		/** The one whose sheet is open now. */
		fun of(menu: MapContextMenu, zoom: Int, sheetRise: SheetRise): OpenPlace? =
			menu.latLon?.let { OpenPlace(it, menu.pointDescription, menu.`object`, zoom, sheetRise.isRaised) }
	}
}
