package net.osmand.plus.mine.place

import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mapcontextmenu.controllers.PointDescriptionMenuController

/** The head of the sheet of a spot that is no place of its own: a pin that somebody has dropped, or what a link has pointed at. */
class PinController(activity: MapActivity, description: PointDescription) : PointDescriptionMenuController(activity, description), RisingHead {

	override val cameHalfUp: Boolean = initialMenuState == MenuState.HALF_SCREEN

	init {
		// "Avoid road" is under "More" as well
		leftTitleButtonController = null
		builder.setHasOwnCoordinates()
	}

	/** What there is to know of a dropped pin is in view at once, as in Google Maps. On a route the map comes first. Asked before anything of this class is there. */
	override fun getInitialMenuStatePortrait(): Int {
		val routing = mapActivity?.app?.routingHelper
		val isOnRoute = routing != null && (routing.isFollowingMode || routing.isRoutePlanningMode)
		return if (pointDescription.isLocation && !isOnRoute) MenuState.HALF_SCREEN else MenuState.HEADER_ONLY
	}

	override fun getCommonTypeStr(): String =
		if (pointDescription.isLocation) mapActivity?.getString(R.string.mine_dropped_pin).orEmpty() else super.getCommonTypeStr()
}
