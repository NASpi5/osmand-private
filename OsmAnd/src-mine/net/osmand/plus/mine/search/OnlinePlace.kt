package net.osmand.plus.mine.search

import net.osmand.data.LatLon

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
	val isOnPhone: Boolean = false
) {
	val isFromWikipedia: Boolean get() = articleLength > 0

	/** The same place with what OpenStreetMap knows of it. */
	fun with(details: OnlinePlace) = OnlinePlace(name, otherNames, details.kind, detail, location, zoom, id = id, address = details.address,
		tags = details.tags + tags, articleLength = articleLength, isOnPhone = isOnPhone)
}

/** The search online for a text: switched off or the text too short, offered, under way, or what came of it. */
enum class Online {
	OFF, OFFERED, ASKING, ANSWERED, NOTHING, NO_CONNECTION, NO_ANSWER;

	/** The question went out, or tried to. */
	val isAsked: Boolean get() = this != OFF && this != OFFERED

	/** A tap can ask, for the first time or once more. */
	val canAsk: Boolean get() = this == OFFERED || this == NO_CONNECTION || this == NO_ANSWER
}
