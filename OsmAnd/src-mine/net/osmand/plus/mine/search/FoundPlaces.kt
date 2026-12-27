package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.osm.PoiType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.LocaleHelper
import net.osmand.plus.mine.place.PlaceFact
import net.osmand.plus.mine.place.isClockOurs
import net.osmand.plus.mine.place.openWeek
import net.osmand.plus.mine.place.placeFacts
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import net.osmand.util.OpeningHoursParser
import java.util.Calendar

/** One of the places found, as its row in the list tells of it. */
class FoundPlace(
	val place: Amenity,
	val name: String,
	/** "Restaurant · Italian · 15 Old Compton Street". */
	val detail: String,
	/** From the phone. Empty where that is not near. */
	val distance: String,
	/** From what the search was near to. */
	val metres: Double,
	/** Null where the map does not know when it is open, or the phone's clock cannot tell. */
	val isOpen: Boolean?,
	/** What it can be chosen by: "Outdoor seating", "Italian". */
	val offers: Set<String>,
	/** Of a place along the route of a trip: "3 mi ahead · 200 yd off your route". */
	val onWay: String = ""
) {
	/** "Closes 6 pm": worked out once the row is on the screen. */
	var next by mutableStateOf<String?>(null)
}

/** Reads what the rows of the list and its filters tell of places. */
class FoundPlaces(private val app: OsmandApplication) {

	private val types = app.poiTypes

	/**
	 * [origin]: what the search was near to. [here]: where the phone is, if that is not far from there: nobody asks how far
	 * it is to a café from the middle of the map. There can be a thousand places, which take a moment.
	 */
	@WorkerThread
	fun read(places: List<Amenity>, origin: LatLon, here: LatLon?, onWay: Map<Amenity, PlaceOnWay> = emptyMap()): List<FoundPlace> {
		val now = Calendar.getInstance()
		return places.map { place ->
			val kind = placeKind(place)
			val cuisines = cuisines(place)
			val name = shownName(app, place)
			FoundPlace(place, name.ifEmpty { kind },
				listOf(if (name.isEmpty()) "" else kind, cuisines.take(MOST_CUISINES).joinToString(", "), streetAddress(place))
					.filter { it.isNotEmpty() }.joinToString(" · "),
				here?.let { OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(it, place.location).toFloat(), app) }.orEmpty(),
				MapUtils.getDistance(origin, place.location), isOpen(place, now),
				placeFacts(app, place).filter { it.mark == PlaceFact.Mark.HAS }.mapTo(LinkedHashSet()) { it.text } + cuisines,
				onWay[place]?.let(::tell).orEmpty())
		}
	}

	private fun tell(found: PlaceOnWay): String {
		val ahead = app.getString(R.string.mine_way_ahead, OsmAndFormatter.getFormattedDistance(found.ahead.toFloat(), app))
		val off = if (found.off <= BY_ROUTE_METRES) app.getString(R.string.mine_way_on)
			else app.getString(R.string.mine_way_off, OsmAndFormatter.getFormattedDistance(found.off.toFloat(), app))
		return "$ahead · $off"
	}

	/** Null where the map does not know, or the phone's clock is not the place's. */
	fun isOpen(place: Amenity, now: Calendar): Boolean? {
		val rules = place.openingHours?.ifBlank { null } ?: return null
		val hours = OpeningHoursParser.parseOpenedHours(rules) ?: return null
		if (hours.rules.isNullOrEmpty() || hours.rules.any { it is OpeningHoursParser.UnparseableRule }
			|| !isClockOurs(app, place.location)) {
			return null
		}
		return hours.isOpenedForTime(now)
	}

	/** "Closes 6 pm", or nothing where there is nothing to add to its being open or closed. */
	@WorkerThread
	fun next(place: Amenity): String = openWeek(app, place.openingHours)?.next.orEmpty()

	/** The map has a key of its own for each of the cuisines that OsmAnd knows by name. */
	private fun cuisines(place: Amenity): List<String> = place.additionalInfoKeys.mapNotNull { key ->
		(types.getAnyPoiAdditionalTypeByKey(key) as? PoiType)
			?.takeIf { it.osmTag == CUISINE && it.keyName != CUISINE }?.translation?.ifBlank { null }
	}

	private companion object {
		const val CUISINE = "cuisine"
		/** The other side of a road, or the forecourt beside it. */
		const val BY_ROUTE_METRES = 60
		const val MOST_CUISINES = 2
	}
}

/** The name of a place as the map shows it. A cash machine has none, but a bank. Empty where there is neither. */
internal fun shownName(app: OsmandApplication, place: Amenity): String =
	place.getName(LocaleHelper.getPreferredPlacesLanguage(app), app.settings.MAP_TRANSLITERATE_NAMES.get()).orEmpty()
		.ifEmpty { place.getAdditionalInfo(Amenity.BRAND) ?: place.getAdditionalInfo(Amenity.OPERATOR).orEmpty() }

/** "14 Villiers Street", or nothing for a place without a street. */
internal fun streetAddress(place: Amenity): String {
	val street = place.streetName?.trim().orEmpty()
	return if (street.isEmpty()) "" else listOf(place.housenumber?.trim().orEmpty(), street).filter { it.isNotEmpty() }.joinToString(" ")
}
