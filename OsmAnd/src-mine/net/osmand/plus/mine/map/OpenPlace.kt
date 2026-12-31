package net.osmand.plus.mine.map

import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.place.SheetRise
import net.osmand.plus.mine.saved.describeUnsaved
import net.osmand.plus.mine.saved.savedIn

/**
 * A place whose sheet was open, and how near the map was to it: it can be there again. [place]: what the maps have there. [isRaised]: the sheet had
 * come half up by itself. [isUp]: a finger had pulled it up.
 */
internal class OpenPlace private constructor(private val location: LatLon, private val description: PointDescription?, private val found: Any?, private val place: Amenity?,
	private val zoom: Int, private val isRaised: Boolean, private val isUp: Boolean) {

	fun show(activity: MapActivity, sheetRise: SheetRise) {
		val menu = activity.contextMenu
		menu.setMapCenter(location)
		menu.setCenterMarker(true)
		menu.setMapZoom(zoom)
		if (isRaised) {
			sheetRise.open { show(activity) }
		} else {
			show(activity)
			// That of a pin comes half up by itself
			if (isUp && menu.isActive && menu.currentMenuState == MenuState.HEADER_ONLY) {
				menu.slideUp()
			}
		}
	}

	private fun show(activity: MapActivity) {
		val saved = savedIn(found)
		if (saved == null || activity.app.favoritesHelper.favouritePoints.any { it === saved }) {
			activity.contextMenu.show(location, description, found)
		} else {
			// It has been taken out of its list since
			activity.contextMenu.show(location, describeUnsaved(activity, saved, place), place)
		}
	}

	companion object {
		/** The one whose sheet is open now. */
		fun of(menu: MapContextMenu, zoom: Int, sheetRise: SheetRise): OpenPlace? = menu.latLon?.let {
			val found = menu.`object`
			OpenPlace(it, menu.pointDescription, found, menu.menuController?.builder?.amenity ?: (found as? BaseDetailsObject)?.syntheticAmenity, zoom, sheetRise.isRaised,
				!menu.isLandscapeLayout && menu.currentMenuState != MenuState.HEADER_ONLY)
		}
	}
}

/** What led to a list of saved places: the sheet of [place], which may have been that of one in the list [id], with what had led to that. */
internal class ListOpener(val place: OpenPlace, val id: String?, val before: ListOpener?)
