package net.osmand.plus.mine.search

import android.content.Context
import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/** Who is asked while somebody searches, each with a switch of its own on the page on privacy. */
enum class SearchService(val key: String) {
	/** Nominatim. */
	NAMES("asks_nominatim"),
	POSTCODES("asks_postcodes"),
	/** Wikipedia. */
	ARTICLES("asks_wikipedia"),
	/** Photon. */
	FAR("asks_photon"),
	/** The tiles of the map. */
	TILES("asks_tiles")
}

/**
 * Whether a service online may be told of what stands in the field. A web address or a whole message is no place that one of them knows, and another app can have handed it over
 * without that anybody has read it here. The maps on the phone are looked through all the same.
 */
internal fun isToBeTold(text: String): Boolean = text.length <= MOST_TOLD && !NOT_TOLD.containsMatchIn(text)

private const val MOST_TOLD = 150

/** The last one is a page of a website without anything before it: "example.org/news". */
private val NOT_TOLD = Regex("://|\\bwww\\.|\\S@\\S+\\.\\S|[\\p{L}\\d-]+\\.[a-z]{2,}(?::\\d+)?[/?#]\\S", RegexOption.IGNORE_CASE)

/**
 * Looks online for what the maps on the phone do not have: places outside them, names spelt far from how they are
 * written, postcodes. Two services, and neither asks for a key ([WorldPlaces] and [Photon] ask two more, while somebody types):
 *
 * - Nominatim knows the names, addresses and outlines of all of OpenStreetMap. Its rules
 *   (https://operations.osmfoundation.org/policies/nominatim/) allow no search while a text is being typed and a
 *   request a second at most, and want to be told which app asks. So it is asked for what somebody sends off: by a
 *   tap on "Search online", or by the search key when nothing on the phone has that name. With the text goes the part
 *   of the map to look in first, its middle rounded to a tenth of a degree, some ten kilometres: where the phone is, it
 *   is not told. And it is asked for the address and the hours of a place that [WorldPlaces], [Photon] or [TilePlaces] have named,
 *   once that is opened, and for the address of a pin that somebody drops where the phone has no map: see [PinAddress].
 *   The rules also want an app to be able to go to another server without an update: see [server].
 * - postcodes.io knows the postcodes of the United Kingdom, few of which OpenStreetMap has. It is asked for one as
 *   soon as that is typed, and gets nothing else.
 *
 * Its switch is on our settings page, and turns [WorldPlaces], [Photon] and [TilePlaces] off as well. The page on privacy has one for each: see [asks].
 */
class OnlineSearch @JvmOverloads constructor(context: Context, private val answers: OnlineAnswers = OnlineAnswers()) {

	private val preferences =
		(context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** When Nominatim was last asked, or will be. */
	private var askedAt = -GAP_MILLIS

	/** Whether anybody is asked. Turned on, that is all of them. */
	var isOn: Boolean
		get() = preferences.getBoolean(ON, true)
		set(on) = preferences.edit().putBoolean(ON, on).apply { SearchService.entries.forEach { remove(it.key) } }.apply()

	fun asks(service: SearchService): Boolean = isOn && preferences.getBoolean(service.key, true)

	/** The first one that is turned on turns the search online on, for itself alone, and the last one that is turned off turns it off. */
	fun setAsks(service: SearchService, on: Boolean) {
		val asked = SearchService.entries.filter { if (it == service) on else asks(it) }
		preferences.edit().putBoolean(ON, asked.isNotEmpty()).apply { SearchService.entries.forEach { putBoolean(it.key, it in asked) } }.apply()
	}

	/** The address of the server that is asked for names: Nominatim's own, or another one that speaks its language. */
	var server: String
		get() = preferences.getString(SERVER, null) ?: NOMINATIM
		set(address) {
			val given = address.trim()
			preferences.edit().apply {
				if (given.isEmpty() || given == NOMINATIM) remove(SERVER) else putString(SERVER, given)
			}.apply()
		}

	/** Whether names like that can be asked for: a shorter text is the beginning of anything. */
	fun offers(text: String): Online = if (asks(SearchService.NAMES) && text.trim().length >= LEAST_LETTERS) Online.OFFERED else Online.OFF

	/** Whether the text is a postcode of the United Kingdom, or the first half of one, that may be asked for. */
	fun isPostcode(text: String): Boolean = asks(SearchService.POSTCODES) && postcodePath(text) != null

	/** The postcode, if there is one of that name. Waits for the answer; an IOException if none comes. */
	@WorkerThread
	fun postcode(text: String): List<OnlinePlace> {
		val path = postcodePath(text.trim()) ?: return emptyList()
		val answer = answers.ask(POSTCODES + path, TIMEOUT_MILLIS) ?: return emptyList()
		return listOfNotNull(readPostcode(answer))
	}

	/** Places of that name or address, those [around] first. Waits for the answer; an IOException if none comes. */
	@WorkerThread
	fun places(text: String, around: LatLon, language: String): List<OnlinePlace> {
		val coarse = LatLon((around.latitude * 10).roundToInt() / 10.0, (around.longitude * 10).roundToInt() / 10.0)
		return readPlaces(askForPlaces(placesAddress(text.trim(), coarse, REACH, language)) ?: return emptyList(), text)
	}

	/**
	 * What OpenStreetMap has on a place that the phone knows only by its [name]: its address, its hours, its website, the line
	 * around it. Null if it has none of that name within so many [metres]. Waits for the answer; an IOException if none comes.
	 */
	@WorkerThread
	fun details(place: OnlinePlace, name: String, metres: Double, language: String): OnlinePlace? {
		val reach = metres / METRES_OF_A_DEGREE / cos(place.location.latitude * PI / 180).coerceAtLeast(0.1)
		val address = placesAddress(name, place.location, reach, language) + "&bounded=1&polygon_geojson=1&polygon_threshold=" +
			String.format(Locale.US, "%.6f", reach / OUTLINE_STEPS)
		val found = readPlaces(askForPlaces(address) ?: return null, name)
		val names = (listOf(place.name) + place.otherNames).map(::wordsOf)
		return found.firstOrNull { it.id != null && it.id == place.id }
			?: found.firstOrNull { it.tags[Amenity.WIKIDATA].let { number -> number != null && number == place.tags[Amenity.WIKIDATA] } }
			?: found.firstOrNull { other -> MapUtils.getDistance(other.location, place.location) < metres
				&& (listOf(other.name) + other.otherNames).any { wordsOf(it) in names } }
	}

	/** The address at a spot of the map, by the house or the street that is nearest to it. Null where there is none. Waits for the answer; an IOException if none comes. */
	@WorkerThread
	fun addressAt(spot: LatLon, language: String): String? {
		val server = server
		if (!SEARCH_PATH.containsMatchIn(server)) {
			return null
		}
		val reverse = server.replace(SEARCH_PATH, "/reverse")
		val answer = askForPlaces(reverse + (if ('?' in reverse) '&' else '?') + "format=jsonv2&addressdetails=1&layer=address&zoom=18" +
			String.format(Locale.US, "&lat=%.5f&lon=%.5f", spot.latitude, spot.longitude) + "&accept-language=" + URLEncoder.encode(language, "UTF-8"))
		try {
			return answer?.let { JSONObject(it).optJSONObject("address") }?.let { addressOf(it).inShort("") }?.ifEmpty { null }
		} catch (e: JSONException) {
			throw IOException("no answer that can be read", e)
		}
	}

	private fun askForPlaces(address: String): String? {
		if (!answers.knows(address)) {
			val wait = synchronized(this) {
				val now = SystemClock.elapsedRealtime()
				askedAt = maxOf(now, askedAt + GAP_MILLIS)
				askedAt - now
			}
			if (wait > 0) {
				Thread.sleep(wait)
			}
		}
		return answers.ask(address, TIMEOUT_MILLIS)
	}

	private fun postcodePath(text: String): String? {
		POSTCODE.matchEntire(text)?.let {
			return "postcodes/" + (it.groupValues[1] + it.groupValues[2]).uppercase(Locale.ROOT)
		}
		return if (OUTCODE.matches(text)) "outcodes/" + text.uppercase(Locale.ROOT) else null
	}

	/** [reach]: how far the part of the map to look in goes to each side, in degrees. */
	private fun placesAddress(text: String, around: LatLon, reach: Double, language: String): String {
		val server = server
		return server + (if ('?' in server) '&' else '?') +
			"format=jsonv2&addressdetails=1&namedetails=1&extratags=1&limit=$MOST_PLACES&q=" + URLEncoder.encode(text, "UTF-8") +
			String.format(Locale.US, "&viewbox=%.3f,%.3f,%.3f,%.3f", around.longitude - reach, around.latitude - reach,
				around.longitude + reach, around.latitude + reach) +
			"&accept-language=" + URLEncoder.encode(language, "UTF-8")
	}

	private fun readPlaces(json: String, asked: String): List<OnlinePlace> {
		val ranking = NameRanking(asked)
		val places = ArrayList<OnlinePlace>()
		try {
			val found = JSONArray(json)
			val weight = found.optJSONObject(0)?.optDouble(WEIGHT, 0.0) ?: 0.0
			for (i in 0 until found.length()) {
				val told = found.optJSONObject(i) ?: continue
				// Who types the name of a landmark does not mean the villages of that name around the world
				if (told.optDouble(WEIGHT, 0.0) < weight * LEAST_SHARE) {
					continue
				}
				val place = readPlace(told, ranking) ?: continue
				// A place can be on the map twice, as a point and as a building
				if (places.none { it.name == place.name && MapUtils.getDistance(it.location, place.location) < SAME_PLACE_METRES }) {
					places.add(place)
				}
			}
		} catch (e: JSONException) {
			throw IOException("no answer that can be read", e)
		}
		return places
	}

	private fun readPlace(found: JSONObject, ranking: NameRanking): OnlinePlace? {
		val latitude = text(found, "lat").toDoubleOrNull() ?: return null
		val longitude = text(found, "lon").toDoubleOrNull() ?: return null
		val address = addressOf(found.optJSONObject("address") ?: JSONObject())
		val names = LinkedHashSet<String>()
		names.add(text(found, "name"))
		found.optJSONObject("namedetails")?.let { all -> NAMES.forEach { names.add(text(all, it)) } }
		names.remove("")
		// The Sagrada Família is the Basilica of the Holy Family in English, but that is not what was typed
		val name = names.firstOrNull { ranking.fits(it) } ?: names.firstOrNull()
			?: address.street.ifEmpty { text(found, "display_name").substringBefore(',') }
		if (name.isEmpty()) {
			return null
		}
		return OnlinePlace(name, names.filter { it != name }, kindInWords(text(found, "category"), text(found, "type"), text(found, "addresstype")),
			address.inShort(name), LatLon(latitude, longitude), zoomOfRank(found.optInt("place_rank", HOUSE_RANK)),
			id = osmNumber(text(found, "osm_type"), found.optLong("osm_id")), address = address.inFull(name),
			tags = tags(found.optJSONObject("extratags") ?: JSONObject()), outline = found.optJSONObject("geojson")?.let(::outline))
	}

	private fun addressOf(parts: JSONObject): OnlineAddress = OnlineAddress(text(parts, "house_number"), first(parts, STREETS), first(parts, PARTS), text(parts, "postcode"),
		first(parts, TOWNS), text(parts, "country"), text(parts, "country_code"))

	/** The line around the largest part of a place. A street has none. */
	private fun outline(shape: JSONObject): Outline? {
		val parts = shape.optJSONArray("coordinates") ?: return null
		// The first line of a part goes around it, the others around what is cut out of it
		val lines = when (text(shape, "type")) {
			"Polygon" -> listOf(parts.getJSONArray(0))
			"MultiPolygon" -> List(parts.length()) { parts.getJSONArray(it).getJSONArray(0) }
			else -> return null
		}
		val line = lines.maxByOrNull(::size)?.takeIf { it.length() in 4..MOST_CORNERS } ?: return null
		return Outline(IntArray(line.length()) { MapUtils.get31TileNumberX(line.getJSONArray(it).getDouble(0)) },
			IntArray(line.length()) { MapUtils.get31TileNumberY(line.getJSONArray(it).getDouble(1)) })
	}

	/** How much is inside of a line, which tells the mainland from its islands. */
	private fun size(line: JSONArray): Double {
		var sum = 0.0
		for (i in 1 until line.length()) {
			val from = line.getJSONArray(i - 1)
			val to = line.getJSONArray(i)
			sum += from.getDouble(0) * to.getDouble(1) - to.getDouble(0) * from.getDouble(1)
		}
		return abs(sum)
	}

	/** Those that a place's sheet has a use for. Nominatim has the keys as OpenStreetMap writes them: "diet:vegan". */
	private fun tags(told: JSONObject): Map<String, String> {
		val tags = LinkedHashMap<String, String>()
		for (key in told.keys()) {
			val value = text(told, key)
			if (value.isEmpty()) {
				continue
			}
			if (key.startsWith("wikipedia:")) {
				tags[key] = value
				continue
			}
			val own = key.replace(':', '_')
			if (own in TAGS || TAG_KINDS.any { own.startsWith(it) }) {
				tags[own] = value
			}
		}
		first(told, SITES).let { if (it.isNotEmpty()) tags["website"] = it }
		first(told, PHONES).let { if (it.isNotEmpty()) tags["phone"] = it }
		return tags
	}

	/** One postcode, or the first half of one. */
	private fun readPostcode(json: String): OnlinePlace? {
		try {
			val result = JSONObject(json).optJSONObject("result") ?: return null
			val name = text(result, "postcode").ifEmpty { text(result, "outcode") }
			if (name.isEmpty() || result.isNull("latitude") || result.isNull("longitude")) {
				return null
			}
			// A whole postcode lies in one district, the first half of one in several
			val where = listOf("admin_district", "country").map { key ->
				result.optJSONArray(key)?.let { all -> List(minOf(all.length(), 3)) { all.optString(it) }.joinToString(", ") }
					?: text(result, key)
			}
			return OnlinePlace(name, emptyList(), "Postcode", where.filter { it.isNotEmpty() }.joinToString(", "),
				LatLon(result.getDouble("latitude"), result.getDouble("longitude")),
				if (result.isNull("postcode")) 14 else 17, true)
		} catch (e: JSONException) {
			throw IOException("no answer that can be read", e)
		}
	}

	private fun first(o: JSONObject, keys: Array<String>): String =
		keys.firstNotNullOfOrNull { key -> text(o, key).takeIf { it.isNotEmpty() } }.orEmpty()

	private fun text(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()

	companion object {
		private const val LEAST_LETTERS = 3
		private const val PREFERENCES = "mapsand_search"
		private const val ON = "online"
		private const val SERVER = "server"
		private const val NOMINATIM = "https://nominatim.openstreetmap.org/search"
		/** Where a server is asked for names. In place of that word it has another one for what is at a spot. */
		private val SEARCH_PATH = Regex("/search(?=(\\.php)?/?(\\?|$))")
		private const val POSTCODES = "https://api.postcodes.io/"
		private const val TIMEOUT_MILLIS = 6000
		/** Between two requests to Nominatim, which allows one a second. */
		private const val GAP_MILLIS = 1100L
		private const val MOST_PLACES = 10
		/** How far the part of the map that is looked in first goes to each side, in degrees. */
		private const val REACH = 0.2
		private const val METRES_OF_A_DEGREE = 111_000.0
		/** How fine the line around a place is: this many times finer than the reach. */
		private const val OUTLINE_STEPS = 500
		private const val MOST_CORNERS = 1500
		private const val SAME_PLACE_METRES = 150.0
		/** How well known a place is, from 0 to 1, and how much of what the first one has another needs. */
		private const val WEIGHT = "importance"
		private const val LEAST_SHARE = 0.4
		private const val HOUSE_RANK = 30

		private val POSTCODE = Regex("^([A-Za-z]{1,2}\\d[A-Za-z\\d]?)\\s*(\\d[A-Za-z]{2})$")
		private val OUTCODE = Regex("^[A-Za-z]{1,2}\\d[A-Za-z\\d]?$")
		private val NAMES = arrayOf("name", "name:en", "alt_name", "short_name", "official_name", "loc_name")
		private val STREETS = arrayOf("road", "pedestrian", "footway", "square")
		private val PARTS = arrayOf("suburb", "quarter", "neighbourhood", "borough")
		private val TOWNS = arrayOf("city", "town", "village", "hamlet", "municipality", "county", "state")
		private val SITES = arrayOf("website", "contact:website", "url")
		private val PHONES = arrayOf("phone", "contact:phone", "contact:mobile", "mobile")
		private val TAGS = setOf("opening_hours", "description", "wikipedia", "wikidata", "wikimedia_commons", "email", "cuisine",
			"brand", "operator", "fee", "charge", "access", "covered", "capacity", "bicycle_parking", "takeaway", "delivery",
			"outdoor_seating", "reservation", "live_music", "dog", "toilets", "changing_table", "wheelchair",
			"toilets_wheelchair", "air_conditioning", "population", "height", "ele", "architect", "start_date")
		private val TAG_KINDS = arrayOf("diet_", "payment_", "internet_access")
	}
}
