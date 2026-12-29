package net.osmand.plus.mine.place

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiType
import net.osmand.plus.R
import net.osmand.plus.mine.search.FilterGroup

/** Something worth knowing of a place: that it has it, that it lacks it, or just that it is so. */
class PlaceFact(val text: String, val mark: Mark) {
	enum class Mark { HAS, LACKS, SAYS }
}

/**
 * What a place offers, in words such as Google Maps has for it: "Free entry", "Takeaway". OpenStreetMap says
 * "fee=no", and OsmAnd shows that as a row "Fee: No". Only what somebody chooses a place by: all else that the map
 * knows is behind "More details".
 */
fun placeFacts(context: Context, place: Amenity): List<PlaceFact> {
	val told = told(place)
	fun value(key: String) = told[key]
	fun fact(words: Words) = PlaceFact(context.getString(words.textId), words.mark)

	val facts = ArrayList<PlaceFact>()
	val isParking = isParking(place)
	val spaces = value("capacity")?.toIntOrNull() ?: 0
	if (isParking && spaces > 0) {
		facts.add(PlaceFact(context.resources.getQuantityString(R.plurals.mine_fact_spaces, spaces, spaces), PlaceFact.Mark.SAYS))
	}
	when (value("fee")) {
		"no" -> facts.add(fact(has(if (isParking) R.string.mine_fact_free else R.string.mine_fact_free_entry)))
		"yes" -> facts.add(fact(says(if (isParking) R.string.mine_fact_fee else R.string.mine_fact_fee_entry)))
	}
	for ((key, words) in FACTS) {
		val value = value(key) ?: continue
		(words[value] ?: words[ANY].takeIf { value !in NAY })?.let { facts.add(fact(it)) }
	}
	if ((value("internet_access") ?: value("internet_access_type")) in WIRELESS) {
		facts.add(fact(has(if (value("internet_access_fee") == "no") R.string.mine_fact_wifi_free else R.string.mine_fact_wifi)))
	}
	return facts
}

private fun isParking(place: Amenity) = place.subType.orEmpty().contains("parking")

/** How a wheelchair gets into a place. */
enum class WheelchairAccess(@StringRes val textId: Int) {
	FULL(R.string.mine_fact_wheelchair), PARTLY(R.string.mine_fact_wheelchair_partly), NONE(R.string.mine_fact_wheelchair_no)
}

/** Something that people choose a place by, and whether it has that or is known not to. */
class PlaceOffer(val text: String, val group: FilterGroup, val isThere: Boolean)

/** Of a place what [placeOffers] tells. [wheelchair]: null where the map does not say. */
class PlaceOffers(val all: List<PlaceOffer>, val wheelchair: WheelchairAccess?)

/**
 * What the map says about all that a place can be chosen by, the filters of a list: "Outdoor seating", yes or no. What it does not
 * tell of the place is not among them, nor is what stays open: whether a wheelchair gets in that has it hard there.
 */
fun placeOffers(context: Context, place: Amenity): PlaceOffers {
	val told = told(place)
	val offers = ArrayList<PlaceOffer>()
	fun tell(@StringRes text: Int, group: FilterGroup, isThere: Boolean) = offers.add(PlaceOffer(context.getString(text), group, isThere))

	when (told["fee"]) {
		"no" -> tell(R.string.mine_fact_free, FilterGroup.SERVICE, true)
		"yes" -> tell(R.string.mine_fact_free, FilterGroup.SERVICE, false)
	}
	for ((key, words) in FACTS) {
		val all = OFFERS[key]?.ifEmpty { null } ?: continue
		val value = told[key] ?: continue
		val there = if (value in NAY) emptyList() else (words[value] ?: words[ANY])?.offers ?: continue
		all.forEach { tell(it, groupOf(key), it in there) }
	}
	if (told["diet_vegan"] == "only" && told["diet_vegetarian"] == null) {
		tell(R.string.mine_fact_vegetarian, FilterGroup.DIET, true)
	}
	val internet = told["internet_access"] ?: told["internet_access_type"]
	if (internet in WIRELESS || internet in NAY) {
		tell(R.string.mine_fact_wifi, FilterGroup.SERVICE, internet in WIRELESS)
		val fee = told["internet_access_fee"]
		if (fee != null || internet in NAY) {
			tell(R.string.mine_fact_wifi_free, FilterGroup.SERVICE, internet in WIRELESS && fee == "no")
		}
	}
	return PlaceOffers(offers, when (told["wheelchair"]) {
		null -> null
		"no" -> WheelchairAccess.NONE
		"limited" -> WheelchairAccess.PARTLY
		else -> WheelchairAccess.FULL
	})
}

private fun groupOf(key: String): FilterGroup = when {
	key.startsWith("diet_") -> FilterGroup.DIET
	key.startsWith("payment_") -> FilterGroup.PAYMENT
	key.endsWith("wheelchair") -> FilterGroup.ACCESS
	else -> FilterGroup.SERVICE
}

/**
 * What the map says of the place that is asked for here, by the keys of OpenStreetMap, with "_" for ":". OsmAnd's maps
 * have a key of their own for every value of such a key: "fee_no" is "no".
 */
private fun told(place: Amenity): Map<String, String> {
	val types = MapPoiTypes.getDefault()
	val told = HashMap<String, String>()
	for (key in place.additionalInfoKeys) {
		val tag = ((types.getAnyPoiAdditionalTypeByKey(key) as? PoiType)?.osmTag ?: key).replace(':', '_')
		if (tag in FACTS || tag in OTHERS) {
			place.getAdditionalInfo(key)?.trim()?.lowercase()?.ifEmpty { null }?.let { told[tag] = it }
		}
	}
	return told
}

/** Asked for besides those of [FACTS]. */
private val OTHERS = setOf("fee", "capacity", "internet_access", "internet_access_type", "internet_access_fee")

/** [offers]: what of the things that people choose a place by it has then. Null: that stays open. */
private class Words(@StringRes val textId: Int, val mark: PlaceFact.Mark, val offers: List<Int>?)

/** [by]: what the place is chosen by, if not by those words. */
private fun has(@StringRes textId: Int, @StringRes vararg by: Int) =
	Words(textId, PlaceFact.Mark.HAS, if (by.isEmpty()) listOf(textId) else by.toList())
private fun lacks(@StringRes textId: Int) = Words(textId, PlaceFact.Mark.LACKS, emptyList())
private fun says(@StringRes textId: Int, @StringRes vararg by: Int) = Words(textId, PlaceFact.Mark.SAYS, by.toList().ifEmpty { null })

/** Any value but no. */
private const val ANY = ""
private val NAY = setOf("no", "none", "false")
private val WIRELESS = setOf("wlan", "wifi", "yes")

/** What to say of a key of OpenStreetMap, by its value. Of a value that is not here, nothing is said. */
private val FACTS: Map<String, Map<String, Words>> = linkedMapOf(
	"access" to mapOf("customers" to says(R.string.mine_fact_customers), "private" to says(R.string.mine_fact_private),
		"permit" to says(R.string.mine_fact_permit)),
	"covered" to mapOf("yes" to has(R.string.mine_fact_covered), "no" to lacks(R.string.mine_fact_covered_no)),
	"bicycle_parking" to mapOf("stands" to says(R.string.mine_fact_stands), "wide_stands" to says(R.string.mine_fact_stands),
		"wall_loops" to says(R.string.mine_fact_wheel_loops), "rack" to says(R.string.mine_fact_wheel_loops),
		"two_tier" to says(R.string.mine_fact_two_tier), "lockers" to says(R.string.mine_fact_lockers),
		"shed" to says(R.string.mine_fact_shed), "building" to says(R.string.mine_fact_building),
		"anchors" to says(R.string.mine_fact_anchors)),
	"takeaway" to mapOf("only" to says(R.string.mine_fact_takeaway_only, R.string.mine_fact_takeaway), "no" to lacks(R.string.mine_fact_takeaway_no),
		ANY to has(R.string.mine_fact_takeaway)),
	"delivery" to mapOf("no" to lacks(R.string.mine_fact_delivery_no), ANY to has(R.string.mine_fact_delivery)),
	"outdoor_seating" to mapOf(ANY to has(R.string.mine_fact_outdoor)),
	"reservation" to mapOf("required" to says(R.string.mine_fact_booking_needed, R.string.mine_fact_booking), ANY to has(R.string.mine_fact_booking)),
	"diet_vegetarian" to mapOf("only" to has(R.string.mine_fact_vegetarian_only, R.string.mine_fact_vegetarian_only, R.string.mine_fact_vegetarian),
		ANY to has(R.string.mine_fact_vegetarian)),
	"diet_vegan" to mapOf("only" to has(R.string.mine_fact_vegan_only, R.string.mine_fact_vegan_only, R.string.mine_fact_vegan),
		ANY to has(R.string.mine_fact_vegan)),
	"diet_halal" to mapOf(ANY to has(R.string.mine_fact_halal)),
	"diet_kosher" to mapOf(ANY to has(R.string.mine_fact_kosher)),
	"diet_gluten_free" to mapOf(ANY to has(R.string.mine_fact_gluten_free)),
	"live_music" to mapOf(ANY to has(R.string.mine_fact_music)),
	"payment_cash" to mapOf("no" to lacks(R.string.mine_fact_cash_no)),
	"payment_contactless" to mapOf(ANY to has(R.string.mine_fact_contactless)),
	"payment_credit_cards" to mapOf("no" to lacks(R.string.mine_fact_cards_no)),
	"dog" to mapOf("no" to lacks(R.string.mine_fact_dogs_no), "leashed" to has(R.string.mine_fact_dogs_lead, R.string.mine_fact_dogs),
		ANY to has(R.string.mine_fact_dogs)),
	"toilets" to mapOf(ANY to has(R.string.mine_fact_toilets)),
	"changing_table" to mapOf(ANY to has(R.string.mine_fact_changing_table)),
	"wheelchair" to mapOf("no" to lacks(R.string.mine_fact_wheelchair_no),
		"limited" to says(R.string.mine_fact_wheelchair_partly), ANY to has(R.string.mine_fact_wheelchair)),
	"toilets_wheelchair" to mapOf(ANY to has(R.string.mine_fact_wheelchair_toilets)),
	"air_conditioning" to mapOf(ANY to has(R.string.mine_fact_air_conditioning)))

/** By key, all that people choose a place by, whichever its value is. */
private val OFFERS: Map<String, List<Int>> = FACTS.mapValues { (_, words) -> words.values.flatMap { it.offers.orEmpty() }.distinct() }
