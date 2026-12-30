package net.osmand.plus.mine.search

import net.osmand.data.LatLon

/** The line around a place, corner after corner and back to the first, in OsmAnd's numbers for places at zoom 31. */
class Outline(val x: IntArray, val y: IntArray)

/** A place that the online search found. */
class OnlinePlace(
	/** As it is called where the phone's language is spoken, or in its own country if that fits what was typed. */
	val name: String,
	val otherNames: List<String>,
	/** What it is, in plain words: "Restaurant", "Postcode". Empty where the service does not say. */
	val kind: String,
	/** Where it is: street, town, country. */
	val detail: String,
	val location: LatLon,
	/** The zoom that shows a place of its size. */
	val zoom: Int,
	/** Of a postcode that was typed: nothing else was meant. */
	val isPostcode: Boolean = false,
	/** OpenStreetMap's number for it, as OsmAnd's maps have it. */
	val id: Long? = null,
	/** Street and number, town and postcode, country, as they are written there. */
	val address: String = "",
	/** What is known of it, by OsmAnd's keys: its hours, its website, its number at Wikidata. */
	val tags: Map<String, String> = emptyMap(),
	/** Of a place that Wikipedia has named: how much it has to say on it, in letters, which tells how well known it is. */
	val articleLength: Int = 0,
	/** The same: whether a map on the phone has that part of the world. */
	val isOnPhone: Boolean = false,
	val outline: Outline? = null,
	/** Something to go to and not to be in, whatever its size: an airport, a park, a lake. */
	val isSpot: Boolean = false,
	/** Of a place that [Photon] has named: by which words a text can say where it is. */
	val whereabouts: Whereabouts? = null
) {
	/** Each way to write one of its names, word for word. */
	internal val nameWays: List<List<String>> by lazy { (listOf(name) + otherNames).flatMap(::waysToWrite) }

	val isFromWikipedia: Boolean get() = articleLength > 0

	/** A street, without the number of a house. */
	val isStreet: Boolean get() = kind == "Street"

	/** The same or a square. */
	val isRoad: Boolean get() = isStreet || kind == "Square"

	/** Whether that is what it is: a pub, a hotel. OpenStreetMap's word for it is mostly OsmAnd's as well: see [AS_ON_PHONE]. */
	fun isOf(kind: PlaceKind): Boolean {
		val word = this.kind.lowercase().replace(' ', '_')
		return word.isNotEmpty() && (listOf(word, "craft_$word", "aerialway_$word") + AS_ON_PHONE[word].orEmpty()).any(kind::mayBe)
	}

	/** OpenStreetMap has more to say on it than was told by now: its hours, its website, the line around it. A house or a street has nothing of that. */
	val hasMore: Boolean get() = isFromWikipedia || whereabouts != null && id != null && kind.isNotEmpty() && !isStreet

	/** It is no more, or not yet: "Former hamlet in Harmondsworth, site of Heathrow Airport". */
	val isPast: Boolean get() = isFromWikipedia && PAST.containsMatchIn(detail)

	/**
	 * A town, a part of one or a country, or something else that is as large: see [isSpot]. Wikipedia has a zoom of 15 for a sight that it
	 * knows no size of.
	 */
	val isTown: Boolean get() = zoom < (if (isFromWikipedia) SIGHT_ZOOM else 16) && !isPast

	/** One to be in. An airport and a park have an address, and are on the phone's maps like other places. */
	val isArea: Boolean get() = isTown && !isSpot

	/** The same place with one more name. */
	fun called(another: String) = OnlinePlace(name, otherNames + another, kind, detail, location, zoom, isPostcode, id, address, tags,
		articleLength, isOnPhone, outline, isSpot, whereabouts)

	/** The same place where the map has it. */
	fun at(spot: LatLon) = OnlinePlace(name, otherNames, kind, detail, spot, zoom, isPostcode, id, address, tags, articleLength, isOnPhone, outline,
		isSpot, whereabouts)

	/** The same place by what it and its street are called in another language as well. */
	fun knownAs(other: OnlinePlace) = OnlinePlace(name, (otherNames + other.name + other.otherNames).filter { it != name }.distinct(), kind, detail, location,
		zoom, isPostcode, id, address, tags, articleLength, isOnPhone, outline, isSpot, whereabouts?.with(other.whereabouts))

	/** The same place with what OpenStreetMap knows of it. Of a town Wikipedia has more to say than "City", and it has no address. */
	fun with(details: OnlinePlace) = OnlinePlace(name, otherNames, if (isArea) kind else details.kind, detail, location, zoom, id = id,
		address = if (isArea) "" else details.address.ifEmpty { address }, tags = details.tags + tags, articleLength = articleLength, isOnPhone = isOnPhone,
		outline = details.outline, isSpot = isSpot, whereabouts = whereabouts)

	companion object {
		/** Wikipedia's places from there on are none to be in. */
		const val SIGHT_ZOOM = 15

		/** What OsmAnd's maps call a kind of places that has another word in OpenStreetMap. */
		private val AS_ON_PHONE = mapOf("station" to listOf("railway_station", "public_transport_station"), "train_station" to listOf("railway_station"),
			"place_of_worship" to listOf("christian_church", "mosque", "synagogue", "hindu_temple", "buddhist_temple"), "church" to listOf("christian_church"),
			"cathedral" to listOf("christian_church"), "chapel" to listOf("christian_church"), "temple" to listOf("hindu_temple", "buddhist_temple"),
			"diplomatic" to listOf("embassy"), "swimming_pool" to listOf("swimming"), "swimming_area" to listOf("swimming"), "spa" to listOf("sauna"),
			"ruins" to listOf("historic_ruins"), "memorial" to listOf("monument"), "winter_sports" to listOf("ski_resort"), "gym" to listOf("fitness_centre"),
			"wine" to listOf("alcohol"), "tour_operator" to listOf("travel_agency"))

		private val PAST = Regex("^(former|demolished|defunct|disused|closed|abandoned|destroyed|ruined|proposed|planned|unbuilt)\\b|" +
			"\\bdemolished\\b|, \\d{4}[–-]\\d{4}$", RegexOption.IGNORE_CASE)
	}
}

/** The search online for a text: switched off or the text too short, offered, under way, or what came of it. */
enum class Online {
	OFF, OFFERED, ASKING, ANSWERED, NOTHING, NO_CONNECTION, NO_ANSWER;

	/** The question went out, or tried to. */
	val isAsked: Boolean get() = this != OFF && this != OFFERED

	/** A tap can ask, for the first time or once more. */
	val canAsk: Boolean get() = this == OFFERED || this == NO_CONNECTION || this == NO_ANSWER
}
