package net.osmand.plus.mine.parking

import net.osmand.data.FavouritePoint
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.myplaces.favorites.FavoritesListener

/**
 * The parked car is one of the saved places, which can be moved or deleted in OsmAnd's own lists as well, and its street is found a moment after it was left there: the
 * alarms and what the open sheet says ([onStreet]) go by that.
 */
internal class ParkingWatch(private val app: OsmandApplication, private val onStreet: (FavouritePoint) -> Unit) : FavoritesListener {

	override fun onFavoritesLoaded() = ParkingSpot(app).follow()

	/** On the thread that has written them down. */
	override fun onSavingFavoritesFinished(success: Boolean) {
		app.runInUIThread { ParkingSpot(app).follow() }
	}

	override fun onFavoriteDataUpdated(point: FavouritePoint) {
		if (point.specialPointType == SpecialPointType.PARKING) {
			ParkingSpot(app).follow()
			onStreet(point)
		}
	}
}
