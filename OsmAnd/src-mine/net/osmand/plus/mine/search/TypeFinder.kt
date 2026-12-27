package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.ResultMatcher
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.util.MapUtils
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * Finds the places of one type (cafes, cash machines) in a part of the map: every one of them close up, and a
 * spread of them further out. Where no map on the phone has any, the [tiles] of the map may know them. A new search
 * stops the one before it.
 */
class TypeFinder(private val app: OsmandApplication, private val tiles: TilePlaces) {

	private class Search : ResultMatcher<Amenity> {
		@Volatile
		var cancelled = false

		override fun publish(place: Amenity): Boolean = !cancelled

		override fun isCancelled(): Boolean = cancelled
	}

	private var current: Search? = null

	/**
	 * Calls [onFound] on the UI thread with the places in [box], best first, or around it if it has fewer than [least]
	 * that [counts]; and whether there may be others, which only a connection would have told. No more tiles of the map are
	 * read once they had [enough].
	 */
	fun find(type: PoiUIFilter, box: RotatedTileBox, least: Int = 1, enough: Int = ENOUGH_IN_TILES,
		counts: (Amenity) -> Boolean = { true }, onFound: (places: List<Amenity>, isUnsure: Boolean) -> Unit) {
		cancel()
		val search = Search()
		current = search
		if (app.isApplicationInitializing) {
			// The maps are not open yet
			app.appInitializer.addOnFinishListener {
				app.runInUIThread { if (!search.cancelled) start(search, type, box, least, enough, counts, onFound) }
			}
		} else {
			start(search, type, box, least, enough, counts, onFound)
		}
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	private fun start(search: Search, type: PoiUIFilter, box: RotatedTileBox, least: Int, enough: Int, counts: (Amenity) -> Boolean,
		onFound: (places: List<Amenity>, isUnsure: Boolean) -> Unit) {
		thread(name = "TypeFinder") {
			var places = emptyList<Amenity>()
			var isUnsure = false
			for (widening in WIDENINGS) {
				// Further out there is only a spread of them: those close by stay
				places = (places + read(search, type, box, widening)).distinctBy { (it.id ?: it.location) to it.type?.keyName }
				if (widening === WIDENINGS.first() && type is KindFilter && !search.cancelled && tiles.isFor(box.centerLatLon)) {
					try {
						places = (places + readTiles(search, type.kind, box, enough)).distinctBy { it.id ?: it.location }
					} catch (e: IOException) {
						isUnsure = true
					}
				}
				if (search.cancelled || places.size >= least && places.count(counts) >= least) {
					break
				}
			}
			val ranked = rank(places, box.centerLatLon)
			LOG.info("Found ${ranked.size} places of the type ${type.filterId}")
			app.runInUIThread {
				if (!search.cancelled) {
					onFound(ranked, isUnsure)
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

	/** The tiles have a city's restaurants by the thousand: further out one of them stands for those next to it, as above. */
	private fun readTiles(search: Search, kind: PlaceKind, box: RotatedTileBox, enough: Int): List<Amenity> {
		val places = tiles.ofKind(kind, box.centerLatLon, enough, search::isCancelled)
		if (box.zoom >= CLOSE_ZOOM) {
			return places
		}
		val taken = HashSet<Pair<Int, Int>>()
		val zoom = (box.zoom + 4).toFloat()
		return places.filter { place ->
			taken.add(MapUtils.getTileNumberX(zoom, place.location.longitude).toInt() to
				MapUtils.getTileNumberY(zoom, place.location.latitude).toInt())
		}
	}

	/** Places with a name first, and of those the ones known well enough for Wikidata, best known first; then the nearest. */
	private fun rank(places: List<Amenity>, center: LatLon): List<Amenity> =
		places.filter { it.location != null }.sortedWith(
			compareBy<Amenity> { it.name.isNullOrEmpty() }
				.thenBy { it.wikidata.isNullOrEmpty() }
				.thenByDescending { if (it.wikidata.isNullOrEmpty()) 0 else it.travelEloNumber }
				.thenBy { MapUtils.getDistance(it.location, center) })

	/** Part of the screen to add on each side, and how many zooms further out that looks. */
	private class Widening(val margin: Double, val zoomsOut: Int)

	private companion object {
		val LOG = PlatformUtil.getLog(TypeFinder::class.java)

		// A little more than the screen, so a small move shows pins too; further only if there are none
		val WIDENINGS = listOf(Widening(0.25, 0), Widening(1.5, 2), Widening(5.5, 4))
		const val CLOSE_ZOOM = 16
		const val ENOUGH_IN_TILES = 40
	}
}
