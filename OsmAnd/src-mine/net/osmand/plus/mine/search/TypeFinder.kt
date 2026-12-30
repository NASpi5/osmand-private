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

		/** The same for those only that [counts]. */
		fun only(counts: (Amenity) -> Boolean) = object : ResultMatcher<Amenity> {
			override fun publish(place: Amenity): Boolean = !cancelled && counts(place)

			override fun isCancelled(): Boolean = cancelled
		}
	}

	private var current: Search? = null

	/**
	 * Calls [onFound] on the UI thread with the places in [box], best first, or around it if it has fewer than [least]
	 * that [counts], or fewer than that at all if it is null; and whether there may be others, which only a connection would
	 * have told. No more tiles of the map are read once they had [enough]. Of a kind that is mixed only those count that surely are
	 * one, and it depends on how far they are from the spot [from] which of them are best: see [PlaceKind.inOrder].
	 */
	fun find(type: PoiUIFilter, box: RotatedTileBox, least: Int = 1, enough: Int = ENOUGH_IN_TILES,
		counts: ((Amenity) -> Boolean)? = null, from: LatLon = box.centerLatLon, onFound: (places: List<Amenity>, isUnsure: Boolean) -> Unit) {
		cancel()
		val search = Search()
		current = search
		val mixed = (type as? KindFilter)?.kind?.takeIf { it.isMixed }
		if (mixed != null) {
			start(search, type, box, least, enough, { mixed.rankOf(it) == PlaceKind.SURE && counts?.invoke(it) != false },
				{ places -> mixed.inOrder(places.filter { it.location != null }, from) }, onFound)
		} else {
			start(search, type, box, least, enough, counts, { rank(it, box.centerLatLon) }, onFound)
		}
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	/** Once the maps are open. [order]: of all that was found the best first. */
	private fun start(search: Search, type: PoiUIFilter, box: RotatedTileBox, least: Int, enough: Int, counts: ((Amenity) -> Boolean)?,
		order: (List<Amenity>) -> List<Amenity>, onFound: (places: List<Amenity>, isUnsure: Boolean) -> Unit) {
		if (app.isApplicationInitializing) {
			// The maps are not open yet
			app.appInitializer.addOnFinishListener {
				app.runInUIThread { if (!search.cancelled) look(search, type, box, least, enough, counts, order, onFound) }
			}
		} else {
			look(search, type, box, least, enough, counts, order, onFound)
		}
	}

	private fun look(search: Search, type: PoiUIFilter, box: RotatedTileBox, least: Int, enough: Int, counts: ((Amenity) -> Boolean)?,
		order: (List<Amenity>) -> List<Amenity>, onFound: (places: List<Amenity>, isUnsure: Boolean) -> Unit) {
		thread(name = "TypeFinder") {
			val began = System.nanoTime()
			var places = emptyList<Amenity>()
			var counted = 0
			var isUnsure = false
			for (widening in WIDENINGS) {
				// Who asks for one part of the map does not mean the only place at the other end of the country that surely has it
				if (widening.isForNone && (counted > 0 || least == 1 && places.isNotEmpty())) {
					break
				}
				// Further out there is only a spread of them: those close by stay
				places = (places + read(search, type, box, widening, counts)).distinctBy { (it.id ?: it.location) to it.type?.keyName }
				if (widening === WIDENINGS.first() && type is KindFilter && !search.cancelled && tiles.isFor(box.centerLatLon)) {
					try {
						places = (places + readTiles(search, type.kind, box, enough)).distinctBy { it.id ?: it.location }
					} catch (e: IOException) {
						isUnsure = true
					}
				}
				counted = if (counts == null) places.size else places.count(counts)
				if (search.cancelled || places.size >= least && counted >= least) {
					break
				}
			}
			val ranked = order(places)
			LOG.info("Found ${ranked.size} places of the type ${type.filterId} in ${(System.nanoTime() - began) / 1_000_000} ms")
			app.runInUIThread {
				if (!search.cancelled) {
					onFound(ranked, isUnsure)
				}
			}
		}
	}

	private fun read(search: Search, type: PoiUIFilter, box: RotatedTileBox, widening: Widening, counts: ((Amenity) -> Boolean)?): List<Amenity> {
		val area = box.copy()
		area.increasePixelDimensions((box.pixWidth * widening.margin).roundToInt(),
			(box.pixHeight * widening.margin).roundToInt())
		val bounds = area.latLonBounds
		// Below zoom 16 the map files give one place per tile three zooms further in: every 16 dp here
		val zoom = (box.zoom + 1 - widening.zoomsOut).coerceAtLeast(1)
		fun read(matcher: ResultMatcher<Amenity>) =
			type.searchAmenities(bounds.top, bounds.left, bounds.bottom, bounds.right, zoom, matcher, true)
		val spread = read(search)
		// The one place may be closed, and that next to it open
		return if (counts == null || zoom >= CLOSE_ZOOM) spread else spread + read(search.only(counts))
	}

	/** The tiles have a city's restaurants by the thousand: further out one of them stands for those next to it, as above. */
	private fun readTiles(search: Search, kind: PlaceKind, box: RotatedTileBox, enough: Int): List<Amenity> {
		val places = tiles.ofKind(kind, box.centerLatLon, enough, search::isCancelled)
		if (box.zoom >= CLOSE_ZOOM) {
			return places
		}
		val taken = HashSet<Pair<Int, Int>>()
		val zoom = (box.zoom + 4).toFloat()
		// It takes a look at all that is said of a place to tell how surely it is one: once for each
		return (if (kind.isMixed) places.map { it to kind.rankOf(it) }.sortedBy { it.second }.map { it.first } else places).filter { place ->
			taken.add(MapUtils.getTileNumberX(zoom, place.location.longitude).toInt() to
				MapUtils.getTileNumberY(zoom, place.location.latitude).toInt())
		}
	}

	/** Places with a name first, and of those the ones known well enough for Wikidata, best known first; then the nearest. */
	private fun rank(places: List<Amenity>, center: LatLon): List<Amenity> =
		places.filter { it.location != null }.map { it to fameByArticle(it) }.sortedWith(
			compareBy<Pair<Amenity, Int>> { (place, _) -> place.name.isNullOrEmpty() }
				.thenByDescending { (_, fame) -> fame }
				.thenBy { (place, _) -> MapUtils.getDistance(place.location, center) }).map { it.first }

	/** Read as one of its kind, a place does not say that it has an article. */
	private fun fameByArticle(place: Amenity): Int =
		if (place.wikidata.isNullOrEmpty()) 0 else fameOf(place, place.subType.orEmpty().split(';') + ARTICLE)

	/** Part of the screen to add on each side, and how many zooms further out that looks. [isForNone]: only if there is nothing yet. */
	private class Widening(val margin: Double, val zoomsOut: Int, val isForNone: Boolean = false)

	private companion object {
		val LOG = PlatformUtil.getLog(TypeFinder::class.java)

		// A little more than the screen, so a small move shows pins too; further only if there are none. The last is all of a
		// town and more: for the zoo, and the pharmacy that is open at night
		val WIDENINGS = listOf(Widening(0.25, 0), Widening(1.5, 2), Widening(5.5, 4), Widening(25.0, 6, isForNone = true))
		const val CLOSE_ZOOM = 16
		const val ENOUGH_IN_TILES = 40
	}
}
