package net.osmand.plus.mine.location

import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.controllers.MyLocationMenuController

/** The head of the sheet of the phone's own location: under its name stands the nearest address. */
class OwnLocationController(activity: MapActivity, description: PointDescription) : MyLocationMenuController(activity, description) {

	init {
		builder.setHasOwnCoordinates()
	}

	override fun getNameStr(): String = mapActivity?.getString(R.string.mine_your_location).orEmpty()

	override fun getTypeStr(): String = ""

	/** "Location" would stand before the address. */
	override fun getCommonTypeStr(): String = ""
}
