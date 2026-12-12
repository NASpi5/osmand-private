package net.osmand.plus.mine.search

import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.map.IMapLocationListener
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.map.MapCategory
import net.osmand.plus.mine.map.MapScreenState
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.views.corenative.NativeCoreContext

/**
 * The search that is shown on the map: pins for the places found or the icons of one category.
 * Meanwhile the map itself only shows the icons of bike parking and stations.
 */
class MapSearch(private val activity: MapActivity, private val pins: SearchPinsLayer, private val state: MapScreenState) {

	private val app = activity.getApp()
	private val mapView = app.osmandMap.mapView
	private val finder = PlaceFinder(app)
	private var filter: PoiUIFilter? = null

	/** Whether the map shows only bike parking and stations, for the pins. */
	private var fewIcons = false

	/** What the pins are the results of, or null if there are none or they show a category. */
	@Volatile
	var query: String? = null
		private set

	// The search itself moves the map to its results until then
	@Volatile
	private var settledAt = 0L

	// Not always on the UI thread, and many times a second while the map is dragged
	private val offerArea = IMapLocationListener { _, _, _ ->
		if (query != null && !state.areaOffered && !state.searchingArea && SystemClock.uptimeMillis() > settledAt) {
			app.runInUIThread { state.areaOffered = query != null && !state.searchingArea }
		}
	}

	fun attach() = mapView.addMapLocationListener(offerArea)

	fun detach() {
		mapView.removeMapLocationListener(offerArea)
		clear()
	}

	fun showCategory(category: MapCategory) {
		val type = app.poiTypes.getAnyPoiTypeByKey(category.poiKey) ?: return
		showType(app.getString(category.titleId), PoiUIFilter(type, app, ""))
		state.category = category
	}

	fun showType(title: String, type: PoiUIFilter) {
		drop()
		filter = type
		app.poiFilters.replaceSelectedPoiFilters(type)
		begin(title)
	}

	fun showPlaces(title: String, places: List<Amenity>) {
		drop()
		query = title
		pins.show(places)
		fitPins()
		begin(title)
	}

	/** Repeats the search in the part of the map that is in view. */
	fun searchArea() {
		val text = query ?: return
		val box = mapView.rotatedTileBox
		state.areaOffered = false
		state.searchingArea = true
		// The space tells the engine that the last word is complete
		finder.find("$text ", box.centerLatLon) { results, finished ->
			val places = results.mapNotNull { it.`object` as? Amenity }.filter { it.location != null }
			val (inside, outside) = places.partition { box.containsLatLon(it.location) }
			if (inside.isNotEmpty() || finished) {
				pins.show(inside + outside)
			}
			if (finished) {
				state.searchingArea = false
				if (places.isEmpty()) {
					app.showShortToastMessage(R.string.mine_nothing_found)
				} else if (inside.isEmpty()) {
					fitPins()
				}
			}
			activity.refreshMap()
		}
	}

	/** OsmAnd's own search page can put another category on the map. */
	fun followOtherSearches() {
		val type = filter
		if (type != null && !app.poiFilters.isPoiFilterSelected(type)) {
			filter = null
			clear()
		}
	}

	fun clear() {
		drop()
		state.searchTitle = null
		showFewIcons(false)
		activity.refreshMap()
	}

	private fun fitPins() {
		settledAt = SystemClock.uptimeMillis() + FIT_MILLIS
		pins.fit()
	}

	private fun begin(title: String) {
		state.searchTitle = title
		showFewIcons(true)
		activity.refreshMap()
	}

	private fun drop() {
		finder.cancel()
		if (filter != null) {
			filter = null
			app.poiFilters.restoreSelectedPoiFilters()
		}
		query = null
		pins.clear()
		state.category = null
		state.areaOffered = false
		state.searchingArea = false
	}

	private fun showFewIcons(few: Boolean) {
		NativeCoreContext.getMapRendererContext()?.setFewIcons(few)
		if (fewIcons != few) {
			fewIcons = few
			LOG.info(if (few) "Quiet map: bike parking and stations only" else "Quiet map off")
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(MapSearch::class.java)
		const val FIT_MILLIS = 2000L
	}
}
