package net.osmand.plus.mine.saved

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.AmenityExtensionsHelper
import net.osmand.plus.mine.distanceText
import net.osmand.plus.mine.place.onlineAddress
import net.osmand.plus.mine.place.placeSavedWith
import net.osmand.plus.mine.search.FoundPlace
import net.osmand.plus.mine.search.FoundPlaces
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.mine.search.OnlinePlaces
import net.osmand.plus.mine.search.shownName
import net.osmand.plus.mine.search.streetAddress
import net.osmand.util.MapUtils
import java.text.Collator

/** One saved place, as its row tells of it. */
class SavedPlace(
	val point: FavouritePoint,
	val name: String,
	/** What the user wrote about it. */
	val note: String,
	/** Where it is, as that was saved with it. */
	val address: String,
	val metres: Double
) {
	/** From the phone. Empty where nobody knows where that is. */
	var distance by mutableStateOf("")

	/** What the maps know of it, or knew when it was saved. Null for a spot where there is nothing, and until that is read. */
	var known by mutableStateOf<KnownPlace?>(null)

	/** When that was read, 0 before and once it is to be read again: whether it is open is another matter later on. */
	var readAt = 0L

	/** "0.3 mi · Restaurant · Italian · 14 Villiers Street". A name that says what it is need not be followed by that. */
	val about: String
		get() {
			val known = known
			val words = if (known == null) listOf(distance, address)
				else listOf(distance, known.kind.takeIf { it != name }.orEmpty(), known.found.detail, known.where ?: address)
			return words.filter { it.isNotEmpty() }.joinToString(" · ")
		}
}

/** What the maps tell of a saved place. [where]: null if only what was saved with it can tell that, and empty if its other words do. */
class KnownPlace(val found: FoundPlace, val kind: String, val where: String?)

/** The order of the places in a list. */
enum class SavedOrder(@StringRes val titleId: Int) {
	NEAREST(R.string.mine_saved_nearest), NEWEST(R.string.mine_saved_newest), NAME(R.string.mine_saved_by_name)
}

/** Reads what the rows of saved places tell of them. */
class SavedRows(private val app: OsmandApplication, private val lastFix: LastFix) {

	private val reader = FoundPlaces(app)
	private val maps = AmenityExtensionsHelper(app)

	fun of(point: FavouritePoint): SavedPlace {
		val here = lastFix.get()
		val from = here ?: app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }
		val metres = MapUtils.getDistance(from, point.latitude, point.longitude)
		return SavedPlace(point, point.getDisplayName(app), point.description.orEmpty().trim(), savedAddress(app, point), metres).apply {
			if (here != null) {
				distance = distanceText(app, metres)
			}
		}
	}

	/** With what was read of the place for its row [before], which is to be read again if that was some minutes ago. */
	fun of(point: FavouritePoint, before: SavedPlace?): SavedPlace = of(point).apply {
		if (before != null) {
			known = before.known
			readAt = if (before.readAt > SystemClock.elapsedRealtime() - FRESH_MILLIS) before.readAt else 0
		}
	}

	/** The places of a list in that [order], and what is known of them from the rows [before]. */
	fun of(points: List<FavouritePoint>, order: SavedOrder, before: List<SavedPlace>): List<SavedPlace> {
		val rows = before.associateBy { keyOf(it.point) }
		val places = points.map { of(it, rows[keyOf(it)]) }
		return when (order) {
			SavedOrder.NEAREST -> places.sortedBy { it.metres }
			SavedOrder.NEWEST -> places.sortedByDescending { it.point.timestamp }
			SavedOrder.NAME -> Collator.getInstance().let { collator -> places.sortedWith { one, other -> collator.compare(one.name, other.name) } }
		}
	}

	/** How far they are from [here]. They stay in their order: a finger may be on its way to one of them. */
	fun measure(places: List<SavedPlace>, here: LatLon) = places.forEach {
		it.distance = distanceText(app, MapUtils.getDistance(here, it.point.latitude, it.point.longitude))
	}

	/** The same for the row of a place after it was changed. */
	internal fun keyOf(point: FavouritePoint): Any = Triple(point.latitude, point.longitude, point.amenityOriginName)

	/** Looks the place up in the maps on the phone, as its sheet does, and else goes by what was saved with it. */
	@WorkerThread
	fun read(point: FavouritePoint): KnownPlace? {
		val at = LatLon(point.latitude, point.longitude)
		val place = maps.findAmenityByIdentity(point.amenityOriginName, at.latitude, at.longitude, point.amenityExtensions)?.takeIf { it.location != null }
			?: placeSavedWith(point) ?: return null
		val found = reader.read(listOf(place), at, null).first()
		if (found.isOpen != null) {
			found.next = reader.next(place)
		}
		// The street that is nearest to the middle of a town is not where that is
		val where = if (streetAddress(place).isNotEmpty() || OnlinePlaces.isTown(place)) "" else onlineAddress(place).ifEmpty { null }
		// What has no name in the maps is called what it is
		return KnownPlace(found, if (shownName(app, place).isEmpty()) found.name else found.kind, where)
	}

	companion object {
		/** Later on it is asked again whether a place is open. */
		const val FRESH_MILLIS = 5 * 60_000L
	}
}
