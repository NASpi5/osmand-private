package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.PointDescription
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.TileAmenity
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.pow

/**
 * The address, the hours, the telephone number and the website of a place that no map on the phone has, and the line around
 * it. OpenStreetMap knows them, and is asked once the sheet of the place is open: this then tells them as well.
 */
class OnlineDetails(private val activity: MapActivity, private val services: OnlineSearch, private val places: OnlinePlaces,
	private val whole: WholePlace, private val cover: MapCover, private val language: () -> String) {

	/** For a place that the tiles of the map have named. One without a name cannot be asked for. */
	fun ask(place: TileAmenity) {
		val from = place.from
		// It is found by the name that it has there
		val name = from.name.ifEmpty { from.latinName }
		if (name.isEmpty() || !services.asks(SearchService.NAMES)) {
			return
		}
		val shown = OnlinePlace(place.name, from.names.filter { it != place.name }, "", "", place.location, PLACE_ZOOM, id = place.id)
		thread(name = "Online details") { find(shown, name, if (from.isTown) TOWN_METRES else SPOT_METRES) }
	}

	/** For a sight or a town that Wikipedia has named. Waits for the answer. */
	@WorkerThread
	fun find(place: OnlinePlace) {
		if (services.asks(SearchService.NAMES)) {
			// The larger it is, the farther apart its middles may be
			find(place, place.name, if (place.isTown) TOWN_METRES * 2.0.pow((TOWN_ZOOM - place.zoom).coerceIn(-1, MOST_STEPS)) else SIGHT_METRES)
		}
	}

	/** For a place of the search history that has only what Wikipedia said of it: OpenStreetMap was not asked then, or gave no answer. */
	fun complete(place: Amenity) {
		val zoom = place.getAdditionalInfo(OnlinePlaces.ZOOM)?.toIntOrNull() ?: return
		if (services.asks(SearchService.NAMES) && place.id == null && place.x.isEmpty() && place.getAdditionalInfo(OnlinePlaces.ADDRESS) == null) {
			val known = OnlinePlace(place.name, emptyList(), place.subType.orEmpty(), "", place.location, zoom,
				tags = place.wikidata?.let { mapOf(Amenity.WIKIDATA to it) }.orEmpty(), articleLength = 1)
			thread(name = "Online details") { find(known) }
		}
	}

	/**
	 * For a town that only the map of the whole world has: it knows no line around it, and no more of it than its name. [kind]: what it is in plain words.
	 * One that is on another map of the phone as well has all that from there.
	 */
	fun round(town: Amenity, kind: String, zoom: Int) {
		if (services.asks(SearchService.NAMES) && town.x.isEmpty()) {
			val known = OnlinePlace(town.name, emptyList(), kind, "", town.location, zoom,
				tags = town.wikidata?.let { mapOf(Amenity.WIKIDATA to it) }.orEmpty(), articleLength = 1)
			thread(name = "Online details") {
				if (!cover.has(town.location)) {
					find(known)
				}
			}
		}
	}

	private fun find(place: OnlinePlace, name: String, metres: Double) {
		val details = try {
			services.details(place, name, metres, language())
		} catch (e: IOException) {
			null
		}
		LOG.info("Search page: ${if (details == null) "no " else ""}details of a place from online")
		if (details != null) {
			activity.app.runInUIThread { show(place.with(details)) }
		}
	}

	/** Unless another place is open by now. */
	private fun show(place: OnlinePlace) {
		val menu = activity.contextMenu
		val at = menu.latLon ?: return
		if (menu.isVisible && at == place.location) {
			val told = places.open(place)
			val height = menu.currentMenuState
			menu.update(at, PointDescription(PointDescription.POINT_TYPE_POI, told.name), told)
			// For a place that the maps on the phone turn out to have OsmAnd begins anew, with a sheet that is down
			menu.menuController?.setCurrentMenuState(height)
			whole.onOutline()
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(OnlineDetails::class.java)
		const val PLACE_ZOOM = 17
		/** How far from there it may be at OpenStreetMap: Wikipedia can have a palace in the middle of its park. */
		const val SIGHT_METRES = 1000.0
		const val SPOT_METRES = 300.0
		const val TOWN_METRES = 15_000.0
		/** That is for a town as large as this, half as far for a part of one, and twice as far for each zoom from farther out. */
		const val TOWN_ZOOM = 12
		const val MOST_STEPS = 5
	}
}
