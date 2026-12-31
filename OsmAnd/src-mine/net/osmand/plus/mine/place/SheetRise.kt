package net.osmand.plus.mine.place

import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.search.OnlinePlaces
import net.osmand.plus.mine.search.isStation

/** The head of a sheet that may come half up by itself. [cameHalfUp]: it did, whatever has happened since. */
interface RisingHead {
	val cameHalfUp: Boolean
}

/**
 * The sheet of a place that was looked for comes half up, as in Google Maps: with its pictures, its hours and what else there is
 * to tell of it. A tap on the map only asks what is there, and that sheet comes with no more than a name and its buttons.
 *
 * Back takes a sheet that was pulled up to where it came up to, and closes it from there.
 *
 * [isMoreToCome]: of a place like that a service online has more to tell, and is asked.
 */
class SheetRise(private val activity: MapActivity, private val wikipedia: Wikipedia, private val isMoreToCome: (Amenity) -> Boolean) {

	private val menu get() = activity.contextMenu

	/** The place whose sheet has come half up by itself. */
	private var raised: LatLon? = null

	val isRaised: Boolean get() = raised != null && menu.latLon == raised

	/** Where the open sheet goes back to before it closes. */
	val restState: Int get() = if (isRaised || (menu.menuController as? RisingHead)?.cameHalfUp == true) MenuState.HALF_SCREEN else MenuState.HEADER_ONLY

	/** As those of the parked car and of a dropped pin do, unless they are on a route. */
	private fun comesHalfUp(): Boolean = menu.menuController?.takeIf { it is RisingHead }?.initialMenuState == MenuState.HALF_SCREEN

	/** A place that was looked for gets its sheet by what [show] does. On a trip it leaves the map to that. */
	fun open(show: () -> Unit) {
		val before = menu.menuController.takeIf { menu.isVisible }
		raised = null
		show()
		if (!menu.isActive) {
			return
		}
		val shown = menu.`object`
		val place = shown as? Amenity ?: (shown as? BaseDetailsObject)?.syntheticAmenity
			?: (shown as? FavouritePoint)?.let { menu.menuController?.builder?.amenity ?: placeSavedWith(it) }
		val isHalf = place != null && !activity.app.routingHelper.isFollowingMode && hasMore(place)
		if (menu.menuController === before) {
			// The sheet of the place before has become that of this one
			if (isHalf || comesHalfUp()) menu.openMenuHalfScreen() else menu.openMenuHeaderOnly()
		} else if (isHalf && menu.currentMenuState == MenuState.HEADER_ONLY) {
			// It is not on the screen yet, and comes in the state that it has by then. One of the same place may be half up already
			menu.slideUp()
		}
		raised = menu.latLon.takeIf { isHalf }
	}

	/** There is more on the sheet than when it came, as the departures of a station. */
	fun raise() {
		if (menu.currentMenuState == MenuState.HEADER_ONLY) {
			menu.openMenuHalfScreen()
			raised = menu.latLon
		}
	}

	/** More than a name, a kind and the buttons. Of a town one wants to see the map. */
	private fun hasMore(place: Amenity): Boolean = !OnlinePlaces.isTown(place) && (isStation(place) || wikipedia.knows(place)
		|| isMoreToCome(place) || listOf(place.openingHours, place.phone, place.site).any { !it.isNullOrBlank() })
}
