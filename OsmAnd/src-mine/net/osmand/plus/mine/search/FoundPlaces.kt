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
	/** Of a place along the route of a trip: "3 mi ahead". Empty for all others. */
	val ahead: String = "",
	/** Of the same: "200 yd off your route". */
	val off: String = ""
) {
	/** "Closes 6 pm": worked out once the row is on the screen. */
	var next by mutableStateOf<String?>(null)

	/** "+4 min": what a stop there costs the trip, worked out then as well. */
	var cost by mutableStateOf<String?>(null)
}

/** Reads what the rows of the list and its filters tell of places. */
class FoundPlaces(private val app: OsmandApplication) {

	/** What the filters are called for the parts of a trip that the places are in. */
	val parts: List<String> by lazy { TripPart.entries.map(::nameOf) }

	private val types = app.poiTypes
	private val coffeeShop by lazy { types.getAnyPoiAdditionalTypeByKey(COFFEE_SHOP)?.translation }

	/**
	 * [origin]: what the search was near to. [here]: where the phone is, if that is not far from there: nobody asks how far
	 * it is to a café from the middle of the map. There can be a thousand places, which take a moment.
	 */
	@WorkerThread
	fun read(places: List<Amenity>, origin: LatLon, here: LatLon?, onWay: Map<Amenity, PlaceOnWay> = emptyMap(),
		wishes: Set<Wish> = emptySet()): List<FoundPlace> {
		val now = Calendar.getInstance()
		return places.map { place ->
			val all = cuisines(place)
			// "Cafe · Coffee shop" says it twice
			val (same, cuisines) = all.partition { place.subType == CAFE && it == coffeeShop }
			val kind = same.firstOrNull() ?: placeKind(place)
			val name = shownName(app, place)
			FoundPlace(place, name.ifEmpty { kind },
				listOf(if (name.isEmpty()) "" else kind, cuisines.take(MOST_CUISINES).joinToString(", "), streetAddress(place))
					.filter { it.isNotEmpty() }.joinToString(" · "),
				here?.let { OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(it, place.location).toFloat(), app) }.orEmpty(),
				MapUtils.getDistance(origin, place.location), isOpen(place, now),
				offers(place) + all + wishes.filter { it != Wish.OPEN_NOW && has(place, setOf(it), now) }.map(::filterOf)
					+ listOfNotNull(onWay[place]?.part?.let(::nameOf)),
				onWay[place]?.let { aheadOnWay(app, it) }.orEmpty(), onWay[place]?.let { offWay(app, it) }.orEmpty())
		}
	}

	private fun nameOf(part: TripPart): String = app.getString(when (part) {
		TripPart.SOON -> R.string.mine_way_soon
		TripPart.HALFWAY -> R.string.mine_way_halfway
		TripPart.LATE -> R.string.mine_way_late
	})

	private fun offers(place: Amenity): Set<String> =
		placeFacts(app, place).filter { it.mark == PlaceFact.Mark.HAS }.mapTo(LinkedHashSet()) { it.text }

	/** Whether the map says of the place that it has all of that. */
	fun has(place: Amenity, wishes: Set<Wish>, now: Calendar): Boolean {
		val told by lazy { offers(place) }
		return wishes.all { wish ->
			when (wish) {
				Wish.OPEN_NOW -> isOpen(place, now) == true
				Wish.OPEN_LATE -> isOpen(place, if (now.get(Calendar.HOUR_OF_DAY) < EARLY) now else at(now, 0, LATE)) == true
				// "Mo-Su 00:00-24:00" is a way to write it as well
				Wish.OPEN_ALWAYS -> isOpen(place, now) == true && isOpen(place, at(now, 1, EARLY - 1)) == true
				else -> wordsFor(wish).any { app.getString(it) in told }
			}
		}
	}

	private fun at(now: Calendar, days: Int, hour: Int): Calendar = (now.clone() as Calendar).apply {
		add(Calendar.DAY_OF_MONTH, days)
		set(Calendar.HOUR_OF_DAY, hour)
		set(Calendar.MINUTE, 0)
	}

	/** What the filter of the list is called that stands for it. */
	fun filterOf(wish: Wish): String = app.getString(wordsFor(wish)[0])

	/** What our words are for a place that has it: see [placeFacts]. */
	private fun wordsFor(wish: Wish): List<Int> = when (wish) {
		Wish.OPEN_NOW -> listOf(R.string.mine_found_open_now)
		Wish.OPEN_LATE -> listOf(R.string.mine_found_open_late)
		Wish.OPEN_ALWAYS -> listOf(R.string.mine_found_open_always)
		Wish.FREE -> listOf(R.string.mine_fact_free, R.string.mine_fact_free_entry)
		Wish.OUTDOOR -> listOf(R.string.mine_fact_outdoor)
		Wish.WIFI -> listOf(R.string.mine_fact_wifi, R.string.mine_fact_wifi_free)
		Wish.MUSIC -> listOf(R.string.mine_fact_music)
		Wish.DOGS -> listOf(R.string.mine_fact_dogs, R.string.mine_fact_dogs_lead)
		Wish.WHEELCHAIR -> listOf(R.string.mine_fact_wheelchair)
		Wish.VEGETARIAN -> listOf(R.string.mine_fact_vegetarian, R.string.mine_fact_vegetarian_only, R.string.mine_fact_vegan_only)
		Wish.VEGAN -> listOf(R.string.mine_fact_vegan, R.string.mine_fact_vegan_only)
		Wish.GLUTEN_FREE -> listOf(R.string.mine_fact_gluten_free)
		Wish.HALAL -> listOf(R.string.mine_fact_halal)
		Wish.TAKEAWAY -> listOf(R.string.mine_fact_takeaway)
		Wish.DELIVERY -> listOf(R.string.mine_fact_delivery)
		Wish.COVERED -> listOf(R.string.mine_fact_covered)
		Wish.BABY_CHANGING -> listOf(R.string.mine_fact_changing_table)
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
		/** Open late is open then, and before the hour of [EARLY] it is open now. */
		const val LATE = 23
		const val EARLY = 5
		const val CUISINE = "cuisine"
		const val CAFE = "cafe"
		const val COFFEE_SHOP = "cuisine_coffee_shop"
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
