package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.ResultMatcher
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.util.MapUtils
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * Finds the places of one type (cafes, cash machines) in a part of the map: every one of them close up, and a
 * spread of them further out. A new search stops the one before it.
 */
class TypeFinder(private val app: OsmandApplication) {

	private class Search : ResultMatcher<Amenity> {
		@Volatile
		var cancelled = false

		override fun publish(place: Amenity): Boolean = !cancelled

		override fun isCancelled(): Boolean = cancelled
	}

	private var current: Search? = null

	/**
	 * Calls [onFound] on the UI thread with the places in [box], best first, or around it if it has fewer than [least]
	 * of them.
	 */
	fun find(type: PoiUIFilter, box: RotatedTileBox, least: Int = 1, onFound: (List<Amenity>) -> Unit) {
		cancel()
		val search = Search()
		current = search
		if (app.isApplicationInitializing) {
			// The maps are not open yet
			app.appInitializer.addOnFinishListener {
				app.runInUIThread { if (!search.cancelled) start(search, type, box, least, onFound) }
			}
		} else {
			start(search, type, box, least, onFound)
		}
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	private fun start(search: Search, type: PoiUIFilter, box: RotatedTileBox, least: Int, onFound: (List<Amenity>) -> Unit) {
		thread(name = "TypeFinder") {
			var places = emptyList<Amenity>()
			for (widening in WIDENINGS) {
				// Further out there is only a spread of them: those close by stay
				places = (places + read(search, type, box, widening)).distinctBy { (it.id ?: it.location) to it.type?.keyName }
				if (places.size >= least || search.cancelled) {
					break
				}
			}
			val ranked = rank(places, box.centerLatLon)
			LOG.info("Found ${ranked.size} places of the type ${type.filterId}")
			app.runInUIThread {
				if (!search.cancelled) {
					onFound(ranked)
				}
			}
		}
	}

	private fun read(search: Search, type: PoiUIFilter, box: RotatedTileBox, widening: Widening): List<Amenity> {
		val area = box.copy()
		area.increasePixelDimensions((box.pixWidth * widening.margin).roundToInt(),
			(box.pixHeight * widening.margin).roundToInt())
		val bounds = area.latLonBounds
		// Below zoom 16 the map files give one place per tile three zooms further in: every 16 dp here
		val zoom = (box.zoom + 1 - widening.zoomsOut).coerceAtLeast(1)
		return type.searchAmenities(bounds.top, bounds.left, bounds.bottom, bounds.right, zoom, search, true)
	}

	/** Places with a name first, and of those the ones known well enough for Wikidata; then the nearest. */
	private fun rank(places: List<Amenity>, center: LatLon): List<Amenity> =
		places.filter { it.location != null }.sortedWith(
			compareBy<Amenity> { it.name.isNullOrEmpty() }
				.thenBy { it.wikidata.isNullOrEmpty() }
				.thenBy { MapUtils.getDistance(it.location, center) })

	/** Part of the screen to add on each side, and how many zooms further out that looks. */
	private class Widening(val margin: Double, val zoomsOut: Int)

	private companion object {
		val LOG = PlatformUtil.getLog(TypeFinder::class.java)

		// A little more than the screen, so a small move shows pins too; further only if there are none
		val WIDENINGS = listOf(Widening(0.25, 0), Widening(1.5, 2), Widening(5.5, 4))
	}
}
