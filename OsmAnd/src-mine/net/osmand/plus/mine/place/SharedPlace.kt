package net.osmand.plus.mine.place

import androidx.annotation.WorkerThread
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils

/**
 * The place a shared link points at. A Google Maps link gives only a pin and a name; when the map has
 * a place of that name near the pin, its sheet shows that place, with its kind, hours and phone, as
 * Google's would, instead of a bare point.
 */
class SharedPlace(private val app: OsmandApplication) {

	/**
	 * The open place called [name] near the pin, if there is one: the closest name first ("National Gallery"
	 * before "National Gallery Shop"), then the nearest. Reads the maps: not on the UI thread.
	 */
	@WorkerThread
	fun find(name: String?, lat: Double, lon: Double): Amenity? {
		val wanted = words(name ?: return null)
		if (wanted.isEmpty()) {
			return null
		}
		val resources = app.resourceManager
		val area = MapUtils.calculateLatLonBbox(lat, lon, RADIUS_M)
		// Without the place, the link still opens as a point
		val near = try {
			resources.amenitySearcher.searchAmenities(BinaryMapIndexReader.ACCEPT_ALL_POI_TYPE_FILTER, area,
				false, resources.defaultAmenitySearchSettings.fileVisibility(), null)
		} catch (e: Exception) {
			LOG.error("No places read for a shared link", e)
			return null
		}
		val pin = LatLon(lat, lon)
		return near.asSequence()
			.filter { it.location != null && !it.isClosed }
			.mapNotNull { place -> mismatch(place, wanted)?.let { place to it } }
			.minWithOrNull(compareBy<Pair<Amenity, Int>> { it.second }
				.thenBy { MapUtils.getDistance(it.first.location, pin) })
			?.first
	}

	/** How the sheet and the history name the place. */
	fun describe(place: Amenity): PointDescription =
		PointDescription(PointDescription.POINT_TYPE_POI, place.name)

	/**
	 * How many words one of the place's names has more or fewer than the link's, when one of them holds all
	 * the words of the other ("National Gallery" and "The National Gallery" are 0 apart); null when none does.
	 */
	private fun mismatch(place: Amenity, wanted: Set<String>): Int? =
		(listOf(place.name) + place.otherNames).mapNotNull { name ->
			val words = words(name)
			if (words.isNotEmpty() && (words.containsAll(wanted) || wanted.containsAll(words))) {
				abs(words.size - wanted.size)
			} else {
				null
			}
		}.minOrNull()

	private companion object {
		val LOG = PlatformUtil.getLog(SharedPlace::class.java)

		/** Google's pin on a large building can be well away from the map's point for it. */
		const val RADIUS_M = 150

		val MARKS = Regex("\\p{M}+")
		val APOSTROPHES = Regex("['’ʼ]")
		val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
		val FILLERS = setOf("the", "a", "an", "of", "and", "at", "le", "la", "les", "el", "il", "der", "die", "das")

		fun words(text: String?): Set<String> = if (text.isNullOrBlank()) emptySet()
		else Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
			.replace(APOSTROPHES, "").split(SEPARATORS).filter { it.isNotEmpty() && it !in FILLERS }.toSet()
	}
}
