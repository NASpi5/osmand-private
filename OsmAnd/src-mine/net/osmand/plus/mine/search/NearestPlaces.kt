package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils

/** Finds the places of a kind that are nearest to a spot. A new search stops the one before it. */
class NearestPlaces(private val app: OsmandApplication, tiles: TilePlaces) {

	private val finder = TypeFinder(app, tiles)

	/** Calls [onFound] on the UI thread with those around the spot, the nearest first: some at least that [counts], if it is not null. */
	fun find(kind: PlaceKind, around: LatLon, counts: ((Amenity) -> Boolean)?, onFound: (List<Amenity>) -> Unit) {
		val box = app.osmandMap.mapView.rotatedTileBox
		box.setLatLonCenter(around.latitude, around.longitude)
		box.setZoom(ZOOM)
		finder.find(KindFilter(kind, app), box, LEAST, LEAST, counts) { places, _ ->
			onFound(places.sortedBy { MapUtils.getDistance(it.location, around) })
		}
	}

	fun cancel() = finder.cancel()

	private companion object {
		/** Some streets around it to begin with. */
		const val ZOOM = 16
		const val LEAST = 6
	}
}
