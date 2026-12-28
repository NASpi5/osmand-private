package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import kotlin.math.abs
import kotlin.math.max

/**
 * Shows all of a place that is opened from the search, as Google Maps does: the map comes no nearer than the line around the
 * place allows. A park is more than the lawn in its middle, and Paris more than its town hall.
 */
class WholePlace(private val activity: MapActivity) {

	private val menu get() = activity.contextMenu
	private val mapView get() = activity.app.osmandMap.mapView

	/**
	 * How near the map comes to a town whose line nobody knows yet. OsmAnd has one zoom for each of the towns, and that of a
	 * café for those that its map of the world has. Null for all else.
	 */
	fun zoomOf(place: Any?): Int? = when (place) {
		is City -> when (place.type) {
			CityType.CITY -> CITY_ZOOM
			CityType.TOWN, CityType.BOROUGH, CityType.BOUNDARY -> TOWN_ZOOM
			else -> PART_ZOOM
		}
		is Amenity -> place.subType.orEmpty().split(';').firstNotNullOfOrNull(ZOOMS::get)
		else -> null
	}

	/** A place has been asked for. Its sheet takes the map there as soon as it knows its height, with the zoom that is set here. */
	fun onOpened() {
		menu.mapZoom = zoomFor(menu.mapZoom) ?: return
		LOG.info("Search page: all of the place is shown, by its line, zoom ${menu.mapZoom}")
	}

	/** The line around the open place has come after its sheet. The map goes to all of it, unless it was moved by hand meanwhile. */
	fun onOutline() {
		val at = menu.latLon ?: return
		val flight = mapView.animatedDraggingThread
		val box = mapView.rotatedTileBox
		val isThere = flight.isAnimating && flight.targetIntZoom == menu.mapZoom
			|| box.zoom == menu.mapZoom && abs(box.getPixXFromLatLon(at.latitude, at.longitude) - box.centerPixelX) < box.pixWidth * ASIDE
		val zoom = zoomFor(NEAREST_ZOOM) ?: return
		// One step nearer is not worth a second way of the map
		if (isThere && zoom !in menu.mapZoom..menu.mapZoom + 1) {
			menu.mapZoom = zoom
			menu.centerMarkerLocation()
			LOG.info("Search page: all of the place is shown, by its line that has come, zoom $zoom")
		}
	}

	/** The nearest that shows the line on that part of the map which the sheet and the search bar leave. Null without a line. */
	private fun zoomFor(nearest: Int): Int? {
		val shown = menu.`object`
		val place = shown as? Amenity ?: (shown as? BaseDetailsObject)?.syntheticAmenity
		val at = menu.latLon
		if (place == null || at == null || place.x.size() < LEAST_CORNERS) {
			return null
		}
		val height = if (menu.currentMenuState == MenuState.HEADER_ONLY) HEIGHT else HEIGHT_OVER_HALF
		val box = mapView.rotatedTileBox
		box.rotate = 0f
		box.setLatLonCenter(at.latitude, at.longitude)
		return (nearest downTo FARTHEST_ZOOM).firstOrNull { zoom ->
			// The sheet takes the map to a whole step of the zoom, wherever between two of them it is now
			box.setZoomAndAnimation(zoom, 0.0, 0.0)
			val left = box.getPixXFrom31(place.x.min(), place.y.min())
			val right = box.getPixXFrom31(place.x.max(), place.y.max())
			val top = box.getPixYFrom31(place.x.min(), place.y.min())
			val bottom = box.getPixYFrom31(place.x.max(), place.y.max())
			max(box.centerPixelX - left, right - box.centerPixelX) <= box.pixWidth * WIDTH / 2
				&& max(box.centerPixelY - top, bottom - box.centerPixelY) <= box.pixHeight * height / 2
		} ?: FARTHEST_ZOOM
	}

	private companion object {
		val LOG = PlatformUtil.getLog(WholePlace::class.java)
		const val NEAREST_ZOOM = 17
		const val FARTHEST_ZOOM = 3
		const val CITY_ZOOM = 11
		const val TOWN_ZOOM = 13
		const val PART_ZOOM = 14
		val ZOOMS = mapOf("country" to 5, "state" to 7, "region" to 7, "province" to 7, "county" to 9, "city" to CITY_ZOOM, "town" to TOWN_ZOOM,
			"borough" to TOWN_ZOOM, "suburb" to PART_ZOOM, "district" to PART_ZOOM, "quarter" to PART_ZOOM, "neighbourhood" to PART_ZOOM,
			"village" to PART_ZOOM, "hamlet" to PART_ZOOM)
		const val LEAST_CORNERS = 3
		/** How much of the screen the line may take. */
		const val WIDTH = 0.92f
		const val HEIGHT = 0.5f
		/** The same over a sheet that is half up. */
		const val HEIGHT_OVER_HALF = 0.2f
		/** Farther from the middle than this the place is not where its sheet has put it. */
		const val ASIDE = 0.08f
	}
}
