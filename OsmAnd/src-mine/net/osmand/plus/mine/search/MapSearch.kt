package net.osmand.plus.mine.search

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.map.IMapLocationListener
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.map.MapCategory
import net.osmand.plus.mine.map.MapScreenState
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.views.corenative.NativeCoreContext
import net.osmand.util.MapUtils
import java.io.IOException
import java.util.Calendar
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * The search that is shown on the map: pins for the places found by name, or for those of one type, and a list of them
 * over the lower half. Meanwhile the map itself only shows the icons of bike parking and stations.
 */
class MapSearch(private val activity: MapActivity, private val pins: SearchPinsLayer, private val list: FoundList,
	private val kinds: PlaceKinds, known: KnownMaps, private val tiles: TilePlaces, private val lastFix: LastFix, private val state: MapScreenState) {

	private val app = activity.getApp()
	private val mapView = app.osmandMap.mapView
	private val finder = PlaceFinder(app, kinds, known)
	private val typeFinder = TypeFinder(app, tiles)
	private val routeSearch = RouteSearch(app)
	private val reader = FoundPlaces(app)
	private val handler = Handler(Looper.getMainLooper())

	/** Whether the map shows only bike parking and stations, for the pins. */
	private var fewIcons = false

	/** The name that the pins are the results of, or null if there are none or they show a type. */
	@Volatile
	var query: String? = null
		private set

	/** What the pins are all places of, or null if there are none or they are what [query] found. */
	@Volatile
	private var type: PoiUIFilter? = null

	/** The places found are along the route of a trip. */
	@Volatile
	private var isAlongRoute = false

	/**
	 * The search has begun on a trip: what it finds lies over the map of that, which does not follow the location
	 * meanwhile, and goes when the trip is over.
	 */
	@Volatile
	var isOnTrip = false
		private set

	private val isOnMap: Boolean get() = query != null || type != null || isAlongRoute

	/** How many pixels of the map's top our bar and chips cover: the places found are shown below them. */
	var covered: () -> Int = { 0 }

	// The search itself moves the map to its results until then
	@Volatile
	private var settledAt = 0L

	// Not always on the UI thread, and many times a second while the map is dragged
	private val offerArea = IMapLocationListener { _, _, _ -> offer() }

	// The new map engine tells of a movement by hand that OsmAnd's listeners do not hear of: a pinch on a map
	// that follows the location, a double tap, a tap with two fingers
	private val movedByHand: () -> Unit = { offer() }

	private fun offer() {
		if (isOnTrip && app.mapViewTrackingUtilities.isMapLinkedToLocation) {
			// The trip moves it
			return
		}
		if (isOnMap && SystemClock.uptimeMillis() > settledAt
			&& (list.isInTheWay || !state.areaOffered && !state.searchingArea)) {
			app.runInUIThread {
				if (isOnMap) {
					// Not for a map that goes to the place whose sheet opens: the list is there again after it
					if (!activity.contextMenu.isVisible) {
						list.makeRoom()
					}
					state.areaOffered = !state.searchingArea
				}
			}
		}
	}

	/** Where the map was when a place of the list was opened. */
	private var left: Left? = null

	// A chip's places are there in no time, as a rule: no word about searching then
	private val showSearching = Runnable { state.searchingArea = true }

	fun attach() {
		list.onPart = { fitPart() }
		mapView.addMapLocationListener(offerArea)
		MapEngine.onMovedByHand = movedByHand
	}

	fun detach() {
		mapView.removeMapLocationListener(offerArea)
		if (MapEngine.onMovedByHand === movedByHand) {
			MapEngine.onMovedByHand = null
		}
		clear()
	}

	/** On a trip the map goes on with that, and what was found stays. */
	fun followTrip() = app.mapViewTrackingUtilities.setTrackingPaused(false)

	fun showCategory(category: MapCategory) {
		val title = app.getString(category.titleId)
		// The same places as for the word that is typed: groceries are more than supermarkets
		val kind = kinds.named(title)
		if (kind != null) {
			show(KindSearch(kind, title))
		} else {
			showType(title, PoiUIFilter(app.poiTypes.getAnyPoiTypeByKey(category.poiKey) ?: return, app, ""))
		}
	}

	/** The places of a kind: in view, or around what it says. On a trip those along the route, if it says nothing. */
	fun show(search: KindSearch) {
		if (search.around == null && routeSearch.isOnTrip) {
			showAlongRoute(search.title, search.wishes, { routeSearch.ofKind(search.kind, it) }) {
				app.showShortToastMessage(R.string.mine_way_none)
				clear()
			}
			return
		}
		// A map of the whole country has no room for all of its cafés
		val around = search.around ?: if (mapView.zoom < LEAST_ZOOM) lastFix.origin() else null
		LOG.info("Map search: a kind of places" + (if (search.around != null) " around a spot" else if (around != null) ", closer up" else "") +
			toldOf(search.wishes))
		showType(search.title, KindFilter(search.kind, app), around, if (search.around == null) LEAST_ZOOM else search.zoom,
			search.wishes)
	}

	private fun toldOf(wishes: Set<Wish>): String = wishes.joinToString("") { ", those ${it.words}" }

	/** Pins on the places of a type in view, or those [around] a place, which the map then moves to, no further out than [zoom]. */
	fun showType(title: String, type: PoiUIFilter, around: LatLon? = null, zoom: Int = AREA_ZOOM, wishes: Set<Wish> = emptySet()) {
		drop()
		begin(title, wishes)
		this.type = type
		val box = mapView.rotatedTileBox
		if (around != null) {
			box.setLatLonCenter(around.latitude, around.longitude)
			box.setZoom(zoom)
			// Its middle comes to the middle of what the list leaves of the map
			val centre = box.getLatLonFromPixel(box.centerPixelX.toFloat(),
				2f * box.centerPixelY - (covered() + box.pixHeight - list.covered) / 2f)
			mapView.animatedDraggingThread.startMoving(centre.latitude, centre.longitude, zoom)
		}
		waitForMap()
		handler.postDelayed(showSearching, QUICK_MILLIS)
		val now = Calendar.getInstance()
		// With a petrol station or two in view the next ones are wanted as well, and so are those further out that are open
		val counts: ((Amenity) -> Boolean)? = if (wishes.isEmpty()) null else { place -> reader.has(place, wishes, now) }
		// "Museums in London" are those that everybody goes to, "museums near Victoria station" are the nearest
		findType(type, box, around, LEAST_PLACES, counts, isNearest = around != null && zoom >= AREA_ZOOM) { found ->
			// The list leaves out what is closed, and all that is not wished for
			val places = if (counts == null) found else list.shown
			// On its way to that area, the map has nothing to fit
			if (around == null || places.count { box.containsLatLon(it.location) } < minOf(LEAST_SEEN, places.size)) {
				fitPins(around, LEAST_SEEN)
			}
		}
	}

	/**
	 * Pins on places that were found. [name]: what is looked for in another part of the map. On a trip those of that name
	 * along the route are meant, if there are any and it is all that was asked for.
	 */
	fun showPlaces(title: String, places: List<Amenity>, name: String = title, wishes: Set<Wish> = emptySet()) {
		if (name == title && routeSearch.isOnTrip) {
			showAlongRoute(title, wishes, { routeSearch.named(name, it) }) { showFound(title, places, name, wishes) }
		} else {
			showFound(title, places, name, wishes)
		}
	}

	private fun showFound(title: String, places: List<Amenity>, name: String, wishes: Set<Wish>) {
		drop()
		begin(title, wishes)
		query = name
		// One Starbucks in view is not what somebody looks for all of them for
		list.show(places, byDistance = false) { fitPins(least = LEAST_SEEN, bestFirst = true) }
	}

	/** What [find] knows along the route of the trip, in the order in which that comes by. [onNone]: there is nothing. */
	private fun showAlongRoute(title: String, wishes: Set<Wish>, find: (onFound: (List<PlaceOnWay>) -> Unit) -> Unit, onNone: () -> Unit) {
		drop()
		LOG.info("Map search: along the route" + toldOf(wishes))
		isAlongRoute = true
		begin(title, wishes)
		find { found ->
			if (found.isEmpty()) {
				onNone()
			} else {
				list.show(found.map { it.place }, byDistance = false, onWay = found) {
					fitPins()
					activity.refreshMap()
				}
			}
		}
	}

	/** The sheet of a place opens, and the map moves to that by itself: no other part of it is looked at. */
	fun onPlaceOpened() = waitForMap()

	/** A place of the list is opened, and the map goes there. */
	fun leave(place: Amenity) {
		left = Left(mapView.rotatedTileBox, state.areaOffered, place.location)
	}

	/**
	 * Called as the map's controls come and go. [hasRoom]: nothing but the search is on the map. With the list the part of the
	 * map is there again that it is about, as in Google Maps, unless a finger has moved the map on from the place.
	 */
	fun follow(hasRoom: Boolean) {
		val from = left ?: return
		if (!hasRoom) {
			from.isOver = true
		} else if (from.isOver) {
			left = null
			if (from.isAtPlace(mapView.currentRotatedTileBox)) {
				waitForMap()
				state.areaOffered = from.isAreaOffered
				from.box.run { mapView.animatedDraggingThread.startMoving(latitude, longitude, zoom, zoomFloatPart.toFloat()) }
			}
		}
	}

	/** After how many of its stops a trip comes to that place. */
	fun stopsBefore(at: LatLon): Int = routeSearch.stopsBefore(at)

	/** Repeats the search in the part of the map that is in view. */
	fun searchArea() {
		// The map does not go back to where it was before
		left = null
		val box = mapView.rotatedTileBox
		val type = type
		val text = query
		if (type != null) {
			startAreaSearch()
			findType(type, box, from = box.centerLatLon) { places ->
				if (places.none { box.containsLatLon(it.location) }) {
					fitPins()
				}
			}
		} else if (text != null) {
			startAreaSearch()
			findPlaces(text, box)
		}
	}

	private fun startAreaSearch() {
		state.areaOffered = false
		state.searchingArea = true
	}

	private fun findType(type: PoiUIFilter, box: RotatedTileBox, around: LatLon? = null, least: Int = 1,
		counts: ((Amenity) -> Boolean)? = null, isNearest: Boolean = around != null, from: LatLon = around ?: lastFix.origin(),
		onShown: (List<Amenity>) -> Unit) {
		val kind = (type as? KindFilter)?.kind
		typeFinder.find(type, box, least, counts = counts, from = from) { places, isUnsure ->
			handler.removeCallbacks(showSearching)
			state.searchingArea = false
			// The museums that everybody goes to, but the nearest petrol station. For meat a butcher before the supermarket at the corner
			list.show(places, byDistance = kind?.isMixed != true && (isNearest || kind?.isByFame != true), around, kind = kind) {
				if (places.isEmpty()) {
					app.showShortToastMessage(if (isUnsure) R.string.mine_no_map_no_connection else R.string.mine_nothing_found)
				} else {
					onShown(places)
				}
				activity.refreshMap()
			}
		}
	}

	/** By the name: in the tiles of the map first, where no map on the phone has that part of the world. */
	private fun findPlaces(text: String, box: RotatedTileBox) {
		thread(name = "Tile places") {
			val centre = box.centerLatLon
			val places = try {
				if (tiles.isFor(centre)) tiles.named(text, centre) { query != text } else emptyList()
			} catch (e: IOException) {
				emptyList()
			}
			app.runInUIThread {
				if (query != text) {
					return@runInUIThread
				}
				if (places.isEmpty()) {
					findOnPhone(text, box)
				} else {
					state.searchingArea = false
					list.show(places.sortedBy { MapUtils.getDistance(it.location, centre) }, byDistance = false) {
						if (places.none { box.containsLatLon(it.location) }) {
							fitPins()
						}
						activity.refreshMap()
					}
				}
			}
		}
	}

	private fun findOnPhone(text: String, box: RotatedTileBox) {
		// The space tells the engine that the last word is complete
		finder.find("$text ", box.centerLatLon) { found ->
			val finished = found.finished
			val places = (if (found.fitting > 0) found.results.take(found.fitting) else found.best)
				.mapNotNull { it.`object` as? Amenity }.filter { it.location != null }
			val (inside, outside) = places.partition { box.containsLatLon(it.location) }
			if (inside.isNotEmpty() || finished) {
				list.show(inside + outside, byDistance = false) {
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
		}
	}

	fun clear() {
		drop()
		list.clear()
		state.searchTitle = null
		showFewIcons(false)
		if (isOnTrip) {
			isOnTrip = false
			val tracking = app.mapViewTrackingUtilities
			tracking.setTrackingPaused(false)
			if (app.routingHelper.isFollowingMode && !activity.isDestroyed) {
				tracking.backToLocationImpl()
			}
		}
		activity.refreshMap()
	}

	/** Some of the places come into view, with the spot [around] which they are, or on a trip with the phone. */
	private fun fitPins(around: LatLon? = null, least: Int = 1, bestFirst: Boolean = least == 1) {
		waitForMap()
		pins.fit(covered(), list.covered,
			if (isAlongRoute) app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) } else around, least, bestFirst)
	}

	/** The map goes to that part of the trip which the list is about, or shows all of it again. */
	private fun fitPart() {
		if (list.isOfPart) {
			waitForMap()
			pins.fit(covered(), list.covered, least = LEAST_SEEN, bestFirst = true)
		} else {
			fitPins()
		}
	}

	/** No offer to search another area while the search itself moves the map. */
	private fun waitForMap() {
		settledAt = SystemClock.uptimeMillis() + FIT_MILLIS
	}

	private fun begin(title: String, wishes: Set<Wish>) {
		if (routeSearch.isOnTrip) {
			isOnTrip = true
			val tracking = app.mapViewTrackingUtilities
			// Not back to the location after some seconds, as on a trip whose map was moved
			tracking.setTrackingPaused(true)
			tracking.isMapLinkedToLocation = false
		}
		list.begin(wishes, title.takeIf { isOnTrip })
		state.searchTitle = title
		showFewIcons(true)
		activity.refreshMap()
	}

	private fun drop() {
		left = null
		finder.cancel()
		typeFinder.cancel()
		routeSearch.cancel()
		isAlongRoute = false
		handler.removeCallbacks(showSearching)
		query = null
		type = null
		state.areaOffered = false
		state.searchingArea = false
	}

	private fun showFewIcons(few: Boolean) {
		NativeCoreContext.getMapRendererContext()?.setFewIcons(few)
		// The new map engine has places of its own to keep away
		EngineOverlays.setQuiet(EngineOverlays.Quiet.SEARCH, few)
		if (fewIcons != few) {
			fewIcons = few
			LOG.info(if (few) "Quiet map: bike parking and stations only" else "Quiet map off")
		}
	}

	/**
	 * The part of the map that the list is about, or that was looked at since ([isAreaOffered]), and the [place] of the list
	 * that the map has gone to. [isOver]: that is on the map now.
	 */
	private class Left(val box: RotatedTileBox, val isAreaOffered: Boolean, private val place: LatLon) {
		var isOver = false

		/** The sheet of the place has put it in the middle between the edges. */
		fun isAtPlace(now: RotatedTileBox): Boolean =
			abs(now.getPixXFromLatLon(place.latitude, place.longitude) - now.centerPixelX) < now.pixWidth * ASIDE
	}

	private companion object {
		val LOG = PlatformUtil.getLog(MapSearch::class.java)
		/** So far from the middle, in screens, the map was moved by hand. */
		const val ASIDE = 0.08f
		const val FIT_MILLIS = 2000L
		const val QUICK_MILLIS = 600L
		const val AREA_ZOOM = 14
		/** A town with its places. */
		const val LEAST_ZOOM = 12
		/** With fewer places of a kind than this in the part of the map that is searched, a wider one is. */
		const val LEAST_PLACES = 8
		/** The map goes further out until this many are in view. */
		const val LEAST_SEEN = 5
	}
}
