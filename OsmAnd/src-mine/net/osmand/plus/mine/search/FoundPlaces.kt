package net.osmand.plus.mine.search

import android.text.format.DateUtils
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
import net.osmand.plus.mine.directions.hourAndDay
import net.osmand.plus.mine.place.Holiday
import net.osmand.plus.mine.place.HolidaysAround
import net.osmand.plus.mine.place.PlaceHours
import net.osmand.plus.mine.place.SunTimes
import net.osmand.plus.mine.place.WheelchairAccess
import net.osmand.plus.mine.place.isClockOurs
import net.osmand.plus.mine.place.openNow
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.mine.place.placeOffers
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.util.MapUtils
import java.util.Calendar
import java.util.Date

/** One of the places found, as its row in the list tells of it. */
class FoundPlace(
	val place: Amenity,
	val name: String,
	/** What it is. Empty where it goes by that. */
	val kind: String,
	/** "Italian · 15 Old Compton Street". */
	val detail: String,
	/** From the phone. Empty where that is not near. */
	val distance: String,
	/** From what the search was near to. */
	val metres: Double,
	/** Null where the map does not know when it is open, or the phone's clock cannot tell. */
	private val hours: PlaceHours?,
	/** Now. */
	val isOpen: Boolean?,
	/** What it has, and what it is known not to have, of all that the list can be narrowed down to. */
	private val told: Map<FoundFilter, Boolean>,
	/** The cuisines it has. With one known it has no other. */
	private val cuisines: Set<FoundFilter>,
	/** Whether a wheelchair gets in. Null where the map does not tell. */
	val wheelchair: WheelchairAccess?,
	/** Of a place along the route of a trip: "3 mi ahead". Empty for all others. */
	val ahead: String = "",
	/** Of the same: "200 yd off your route". */
	val off: String = "",
	/** What the map says of it in words, if it is only there for that: see [PlaceKind.mentionIn]. */
	val mention: String? = null
) {
	/** The holiday which that day is, where the hours of the place do not count on it. */
	fun unsureHoliday(day: Calendar): Holiday? = hours?.holidayOn(day)?.let { (holiday, isTold) -> holiday.takeIf { !isTold } }

	/** All that it surely has. */
	val filters: Set<FoundFilter> get() = told.filterValues { it }.keys + cuisines

	/** Whether it has that. Null where the map does not tell. */
	fun has(filter: FoundFilter): Boolean? = when {
		filter.at != null -> hours?.isOpen(Calendar.getInstance().apply { timeInMillis = filter.at })
		filter.group == FilterGroup.CUISINE -> if (cuisines.isEmpty()) null else filter in cuisines
		// It is in one part of the trip, and so in no other
		filter.group == FilterGroup.WAY -> told[filter] == true
		else -> told[filter]
	}

	/** "Closes 6 pm": worked out once the row is on the screen. */
	var next by mutableStateOf<String?>(null)

	/** "+4 min": what a stop there costs the trip, worked out then as well. */
	var cost by mutableStateOf<String?>(null)
}

/** Reads what the rows of the list and its filters tell of places. */
class FoundPlaces(private val app: OsmandApplication) {

	/** The filters for the parts of a trip that the places are in, as they come one after the other. */
	val parts: List<FoundFilter> by lazy { TripPart.entries.map(::filterOf) }
	val openNow: FoundFilter by lazy { filterOf(Wish.OPEN_NOW) }
	val stepFree: FoundFilter by lazy { filterOf(Wish.WHEELCHAIR) }

	/** Told as cuisines as well, but beside them a place may well be Italian. */
	private val diets: Map<String, FoundFilter> by lazy {
		listOf(R.string.mine_fact_vegetarian_only, R.string.mine_fact_vegan_only, R.string.mine_fact_halal, R.string.mine_fact_kosher)
			.map(app::getString).associateWith { FoundFilter(it, FilterGroup.DIET) }
	}

	private val holidays = HolidaysAround(app)
	private val types = app.poiTypes
	private val coffeeShop by lazy { types.getAnyPoiAdditionalTypeByKey(COFFEE_SHOP)?.translation }

	/**
	 * [origin]: what the search was near to. [here]: where the phone is, if that is not far from there: nobody asks how far
	 * it is to a café from the middle of the map. [kind]: what was looked for. There can be a thousand places, which take a moment.
	 */
	@WorkerThread
	fun read(places: List<Amenity>, origin: LatLon, here: LatLon?, onWay: Map<Amenity, PlaceOnWay> = emptyMap(),
		wishes: Set<Wish> = emptySet(), kind: PlaceKind? = null): List<FoundPlace> {
		val now = Calendar.getInstance()
		val ofHours = (wishes + Wish.OPEN_NOW).filter { it.isOfHours }.associateWith(::filterOf)
		return places.map { place ->
			val all = cuisines(place, kind)
			// "Cafe · Coffee shop" says it twice
			val (same, cuisines) = all.partition { place.subType == CAFE && it == coffeeShop }
			val what = same.firstOrNull() ?: placeKind(place)
			val name = shownName(app, place)
			val offers = placeOffers(app, place)
			val hours = hoursOf(place)
			val told = LinkedHashMap<FoundFilter, Boolean>()
			offers.all.associateTo(told) { FoundFilter(it.text, it.group) to it.isThere }
			all.forEach { name -> diets[name]?.let { told[it] = true } }
			if (hours != null) {
				ofHours.forEach { (wish, filter) -> told[filter] = isOpen(hours, wish, now) }
			}
			onWay[place]?.part?.let { told[filterOf(it)] = true }
			FoundPlace(place, name.ifEmpty { what }, if (name.isEmpty()) "" else what,
				listOf(cuisines.take(MOST_CUISINES).joinToString(", "), streetAddress(place)).filter { it.isNotEmpty() }.joinToString(" · "),
				here?.let { OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(it, place.location).toFloat(), app) }.orEmpty(),
				MapUtils.getDistance(origin, place.location), hours, hours?.isOpen(now), told,
				all.filter { it !in diets }.mapTo(LinkedHashSet()) { FoundFilter(it, FilterGroup.CUISINE) }, offers.wheelchair,
				onWay[place]?.let { aheadOnWay(app, it) }.orEmpty(), onWay[place]?.let { offWay(app, it) }.orEmpty(),
				kind?.mentionIn(place))
		}
	}

	private fun filterOf(part: TripPart) = FoundFilter(app.getString(when (part) {
		TripPart.SOON -> R.string.mine_way_soon
		TripPart.HALFWAY -> R.string.mine_way_halfway
		TripPart.LATE -> R.string.mine_way_late
	}), FilterGroup.WAY)

	/** Whether the map says of the place that it has all of that. */
	fun has(place: Amenity, wishes: Set<Wish>, now: Calendar): Boolean {
		val offers by lazy { placeOffers(app, place).all.filter { it.isThere }.mapTo(HashSet()) { it.text } }
		val hours by lazy { hoursOf(place) }
		return wishes.all { wish -> if (wish.isOfHours) hours?.let { isOpen(it, wish, now) } == true else filterOf(wish).name in offers }
	}

	private fun isOpen(hours: PlaceHours, wish: Wish, now: Calendar): Boolean = when (wish) {
		Wish.OPEN_LATE -> hours.isOpen(if (now.get(Calendar.HOUR_OF_DAY) < EARLY) now else at(now, 0, LATE))
		// "Mo-Su 00:00-24:00" is a way to write it as well
		Wish.OPEN_ALWAYS -> hours.isOpen(now) && hours.isOpen(at(now, 1, EARLY - 1))
		else -> hours.isOpen(now)
	}

	private fun at(now: Calendar, days: Int, hour: Int): Calendar = (now.clone() as Calendar).apply {
		add(Calendar.DAY_OF_MONTH, days)
		set(Calendar.HOUR_OF_DAY, hour)
		set(Calendar.MINUTE, 0)
	}

	/** The filter of the list that stands for it: with the word that [placeOffers] has for it. */
	fun filterOf(wish: Wish): FoundFilter = when (wish) {
		Wish.OPEN_NOW -> R.string.mine_found_open_now to FilterGroup.HOURS
		Wish.OPEN_LATE -> R.string.mine_found_open_late to FilterGroup.HOURS
		Wish.OPEN_ALWAYS -> R.string.mine_found_open_always to FilterGroup.HOURS
		Wish.FREE -> R.string.mine_fact_free to FilterGroup.SERVICE
		Wish.OUTDOOR -> R.string.mine_fact_outdoor to FilterGroup.SERVICE
		Wish.WIFI -> R.string.mine_fact_wifi to FilterGroup.SERVICE
		Wish.MUSIC -> R.string.mine_fact_music to FilterGroup.SERVICE
		Wish.DOGS -> R.string.mine_fact_dogs to FilterGroup.SERVICE
		Wish.WHEELCHAIR -> R.string.mine_fact_wheelchair to FilterGroup.ACCESS
		Wish.VEGETARIAN -> R.string.mine_fact_vegetarian to FilterGroup.DIET
		Wish.VEGAN -> R.string.mine_fact_vegan to FilterGroup.DIET
		Wish.GLUTEN_FREE -> R.string.mine_fact_gluten_free to FilterGroup.DIET
		Wish.HALAL -> R.string.mine_fact_halal to FilterGroup.DIET
		Wish.TAKEAWAY -> R.string.mine_fact_takeaway to FilterGroup.SERVICE
		Wish.DELIVERY -> R.string.mine_fact_delivery to FilterGroup.SERVICE
		Wish.COVERED -> R.string.mine_fact_covered to FilterGroup.SERVICE
		Wish.BABY_CHANGING -> R.string.mine_fact_changing_table to FilterGroup.SERVICE
	}.let { (name, group) -> FoundFilter(app.getString(name), group) }

	/** Open at that moment. */
	fun openAt(at: Long) = FoundFilter(app.getString(if (DateUtils.isToday(at)) R.string.mine_found_open_at else R.string.mine_found_open_on, hourAndDay(app, Date(at))),
		FilterGroup.HOURS, at)

	/** Null where the map does not know when it is open, or the phone's clock is not the place's. */
	private fun hoursOf(place: Amenity): PlaceHours? =
		if (isClockOurs(app, place.location)) PlaceHours.of(place.openingHours, holidays.at(place.location), SunTimes(place.location)) else null

	/** "Closes 6 pm", or nothing where there is nothing to add to its being open or closed. */
	@WorkerThread
	fun next(place: Amenity): String = hoursOf(place)?.let { openNow(app, it) }?.next.orEmpty()

	/** The map has a key of its own for each of the cuisines that OsmAnd knows by name. The one that is looked for goes first: a row has two. */
	private fun cuisines(place: Amenity, kind: PlaceKind?): List<String> = place.additionalInfoKeys
		.mapNotNull { key -> (types.getAnyPoiAdditionalTypeByKey(key) as? PoiType)?.takeIf { it.osmTag == CUISINE && it.keyName != CUISINE } }
		.sortedByDescending { kind?.isFor(CUISINE, it.osmValue.orEmpty()) == true }.mapNotNull { it.translation?.ifBlank { null } }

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
