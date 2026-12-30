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
import net.osmand.plus.mine.place.placeSavedWith
import net.osmand.plus.mine.search.FoundPlace
import net.osmand.plus.mine.search.FoundPlaces
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import java.text.Collator

/** One saved place, as its row tells of it. */
class SavedPlace(
	val point: FavouritePoint,
	val name: String,
	/** What the user wrote about it. */
	val note: String,
	val address: String,
	val metres: Double,
	/** From the phone. Empty where nobody knows where that is. */
	val distance: String
) {
	/** What the maps know of it, or knew when it was saved. Null for a spot where there is nothing, and until that is read. */
	var found by mutableStateOf<FoundPlace?>(null)

	/** When that was read, 0 before: whether it is open is another matter later on. */
	var readAt = 0L
}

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
		return SavedPlace(point, point.getDisplayName(app), point.description.orEmpty().trim(), point.address.orEmpty().trim(), metres,
			if (here == null) "" else OsmAndFormatter.getFormattedDistance(metres.toFloat(), app))
	}

	/** The places of a list in that [order]. What was read of them a moment ago, for the rows [before], they still have. */
	fun of(points: List<FavouritePoint>, order: SavedOrder, before: List<SavedPlace>): List<SavedPlace> {
		val since = SystemClock.elapsedRealtime() - FRESH_MILLIS
		val known = before.filter { it.readAt > maxOf(since, 0) }.associateBy { keyOf(it.point) }
		val places = points.map { point ->
			of(point).apply {
				known[keyOf(point)]?.let {
					found = it.found
					readAt = it.readAt
				}
			}
		}
		return when (order) {
			SavedOrder.NEAREST -> places.sortedBy { it.metres }
			SavedOrder.NEWEST -> places.sortedByDescending { it.point.timestamp }
			SavedOrder.NAME -> Collator.getInstance().let { collator -> places.sortedWith { one, other -> collator.compare(one.name, other.name) } }
		}
	}

	private fun keyOf(point: FavouritePoint): Any = Triple(point.latitude, point.longitude, point.amenityOriginName)

	/** Looks the place up in the maps on the phone, as its sheet does, and else goes by what was saved with it. */
	@WorkerThread
	fun read(point: FavouritePoint): FoundPlace? {
		val at = LatLon(point.latitude, point.longitude)
		val place = maps.findAmenityByIdentity(point.amenityOriginName, at.latitude, at.longitude, point.amenityExtensions)?.takeIf { it.location != null }
			?: placeSavedWith(point) ?: return null
		return reader.read(listOf(place), at, null).first().also {
			if (it.isOpen != null) {
				it.next = reader.next(place)
			}
		}
	}

	private companion object {
		const val FRESH_MILLIS = 5 * 60_000L
	}
}
