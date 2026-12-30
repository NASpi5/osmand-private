package net.osmand.plus.mine.place

import android.net.Uri
import androidx.annotation.WorkerThread
import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.search.OnlinePlace
import net.osmand.plus.mine.search.shownName
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.util.MapUtils

/**
 * The place a shared link points at. A Google Maps link gives only a pin and a name; when the map has
 * a place of that name near the pin, its sheet shows that place, with its kind, hours and phone, as
 * Google's would, instead of a bare point.
 */
class SharedPlace(private val app: OsmandApplication) {

	/**
	 * What a Google Maps link calls its place: "/maps/place/British+Museum,+Great+Russell+St,+London/data=...",
	 * where the address follows the name. OsmAnd's parser only reads the pin. Null when there is no name: a pin
	 * dropped on the map has its coordinates there.
	 */
	fun nameIn(link: String): String? {
		val part = NAME_IN_LINK.find(link)?.groupValues?.get(1) ?: return null
		val text = try {
			URLDecoder.decode(part, "UTF-8")
		} catch (e: IllegalArgumentException) {
			return null
		}
		return text.substringBefore(',').trim().takeIf { name -> name.any { it.isLetter() } && '\u00B0' !in name }
	}

	/**
	 * The spot of "geo:51.5,-0.12?q=King's Arms": OsmAnd's parser has only the words then. None in "geo:0,0?q=...", by which an app hands over
	 * an address that it knows no more of.
	 */
	fun spotIn(link: String): LatLon? {
		val (lat, lon) = SPOT_IN_LINK.find(link)?.destructured ?: return null
		return LatLon(lat.toDouble(), lon.toDouble()).takeIf { (it.latitude != 0.0 || it.longitude != 0.0) && MapUtils.isValidLatLon(it.latitude, it.longitude) }
	}

	/**
	 * What is to be looked for by "geo:0,0?q=1+Strand" and "google.navigation:q=1+Strand". OsmAnd's parser ends "Marks & Spencer" at the "&", and has nothing
	 * at all where a quotation mark stands in it. A label in brackets at the end is none of it.
	 */
	fun wordsIn(link: String): String? = WORDS_IN_LINK.find(link)?.let { found ->
		Uri.decode(found.groupValues[1].replace('+', ' ')).filter { it != UNREADABLE }.replace(LABEL_AT_END, "").trim()
	}

	/** The place there that is called just [name]. The words beside a spot can be a whole address too, and no part of that is meant. */
	@WorkerThread
	fun findCalled(name: String?, at: LatLon): Amenity? = find(name, at.latitude, at.longitude)?.takeIf { match(it, words(name.orEmpty()))?.extra == 0 }

	/**
	 * The open place called [name] near the pin, if there is one. The closest name comes first ("National
	 * Gallery" before "National Gallery Shop"); then a name that ends with the link's ("London King's Cross",
	 * the station, before "King's Cross Clock", a clock there); then a place with a Wikipedia article, which
	 * is what people share; then the nearest. A stop or a platform, which has the name of its station, comes
	 * last of all. Reads the maps: not on the UI thread.
	 */
	@WorkerThread
	fun find(name: String?, lat: Double, lon: Double): Amenity? {
		val wanted = words(name ?: return null)
		if (wanted.isEmpty()) {
			return null
		}
		val pin = LatLon(lat, lon)
		return near(pin).asSequence()
			.mapNotNull { place -> match(place, wanted)?.let { place to it } }
			.filter { (place, match) -> MapUtils.getDistance(place.location, pin) <= NEAR_M
				|| match.headed && !place.wikidata.isNullOrEmpty() }
			.minWithOrNull(compareBy<Pair<Amenity, Match>> { isStationPart(it.first) }
				.thenBy { it.second.extra }
				.thenBy { !it.second.headed }
				.thenBy { it.first.wikidata.isNullOrEmpty() }
				.thenBy { it.first.subType == HISTORIC_BUILDING }
				.thenBy { MapUtils.getDistance(it.first.location, pin) })
			?.first
	}

	/**
	 * The phone's own version of a place that a service online has told of: what has its number at Wikidata or OpenStreetMap, or else just
	 * its name, right there. A restaurant called 45 Park Lane is not Park Lane, and nor is the bus stop there.
	 */
	@WorkerThread
	fun find(place: OnlinePlace): Amenity? {
		val near = near(place.location).filter { !it.isRouteTrack }
		val number = place.tags[Amenity.WIKIDATA]
		val wanted = words(place.name)
		return near.firstOrNull { number != null && it.wikidata == number } ?: near.firstOrNull { place.id != null && it.id == place.id }
			?: near.filter { (number == null || it.wikidata.isNullOrEmpty()) && !isStationPart(it) && match(it, wanted)?.extra == 0
				&& MapUtils.getDistance(it.location, place.location) <= NEAR_M }
				.minByOrNull { MapUtils.getDistance(it.location, place.location) }
	}

	/** All that the phone's maps have to tell of a place of which only a part is at hand. */
	@WorkerThread
	fun complete(place: Amenity): Amenity = try {
		app.resourceManager.let { it.amenitySearcher.searchDetailedObject(place, it.defaultAmenitySearchSettings) }?.syntheticAmenity
	} catch (e: Exception) {
		LOG.error("A place cannot be read", e)
		null
	} ?: place

	/** What is on the phone's maps around there and has not closed. Nothing if they cannot be read: a link still opens as a point. */
	private fun near(pin: LatLon): List<Amenity> = try {
		val resources = app.resourceManager
		resources.amenitySearcher.searchAmenities(BinaryMapIndexReader.ACCEPT_ALL_POI_TYPE_FILTER,
			MapUtils.calculateLatLonBbox(pin.latitude, pin.longitude, RADIUS_M), false,
			resources.defaultAmenitySearchSettings.fileVisibility(), null).filter { it.location != null && !it.isClosed }
	} catch (e: Exception) {
		LOG.error("No places read around a pin", e)
		emptyList()
	}

	/**
	 * How the sheet and the history name the place: its name, and what it is apart from that. OsmAnd makes one of the two, and
	 * nobody looks for a "Tourist attraction 10 Downing Street".
	 */
	fun describe(place: Amenity): PointDescription {
		val name = shownName(app, place)
		// Nothing at all, and not an empty text, is what the history reads back
		val kind = placeKind(place).replace('#', ' ').ifBlank { null }
		return PointDescription(PointDescription.POINT_TYPE_POI, kind.takeIf { name.isNotEmpty() }, name.ifEmpty { kind })
			.apply { iconName = QuickSearchListItem.getAmenityIconName(app, place) }
	}

	/**
	 * How one of the place's names compares with the link's, when one of them holds all the words of the
	 * other; null when none does.
	 */
	private fun match(place: Amenity, wanted: List<String>): Match? =
		(listOf(place.name) + place.otherNames).mapNotNull { name ->
			val words = words(name)
			when {
				words.isEmpty() -> null
				words.containsAll(wanted) ->
					Match(words.size - wanted.size, words.takeLast(wanted.size).toSet() == wanted.toSet())
				wanted.containsAll(words) -> Match(wanted.size - words.size, true)
				else -> null
			}
		}.minWithOrNull(compareBy<Match> { it.extra }.thenBy { if (it.headed) 0 else 1 })

	/** A stop, platform or entrance. */
	private fun isStationPart(place: Amenity): Boolean =
		place.subType.orEmpty().let { it.contains("stop_position") || it.contains("platform") || it.contains("entrance") }

	/**
	 * [extra]: how many words one name has more than the other ("National Gallery" and "The National Gallery"
	 * are 0 apart). [headed]: the place's own extra words, if any, come before the link's, as a qualifier
	 * ("London King's Cross"), not after them, as the name of something else there ("King's Cross Clock").
	 */
	private class Match(val extra: Int, val headed: Boolean)

	private companion object {
		val LOG = PlatformUtil.getLog(SharedPlace::class.java)

		/** Google's pin on a large building can be well away from the map's point for it. */
		const val RADIUS_M = 300

		/** Further off than this only a place with a Wikipedia article: a chain has its name on the next corner too. */
		const val NEAR_M = 150

		val SPOT_IN_LINK = Regex("^geo:([+-]?\\d+(?:\\.\\d+)?)(?:,|%2C)\\s*([+-]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
		val WORDS_IN_LINK = Regex("^(?:(?:osmand\\.)?geo:[^?]*\\?|google\\.navigation:)(?:.*&)?q=(.*?)(?=&[a-z]+=|$)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
		val LABEL_AT_END = Regex("(?<=[^\\s(])\\s*\\([^()]*\\)\\s*$")
		/** What Android makes of a sign that is not written as it should be, as the one in "100% Juice". */
		const val UNREADABLE = '\uFFFD'
		val NAME_IN_LINK = Regex("/maps/place/(?!data=)([^/@?]+)")
		val MARKS = Regex("\\p{M}+")
		val APOSTROPHES = Regex("['’ʼ]")
		val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
		val FILLERS = setOf("the", "a", "an", "of", "and", "at", "le", "la", "les", "el", "il", "der", "die", "das")

		/** In their order, each once. */
		fun words(text: String?): List<String> = if (text.isNullOrBlank()) emptyList()
		else Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
			.replace(APOSTROPHES, "").split(SEPARATORS).filter { it.isNotEmpty() && it !in FILLERS }.distinct()
	}
}
