package net.osmand.plus.mine.search

import android.content.Context
import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.binary.ObfConstants
import net.osmand.data.LatLon
import net.osmand.osm.edit.Entity.EntityType
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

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
	/** What OpenStreetMap says of it, by OsmAnd's keys: its hours, its website, its number at Wikidata. */
	val tags: Map<String, String> = emptyMap()
)

/** A service answers, but not with what was asked for. */
class RefusedException(code: Int) : IOException("answer $code")

/**
 * Looks online for what the maps on the phone do not have: places outside them, names spelt far from how they are
 * written, postcodes. Two services, and neither asks for a key:
 *
 * - Nominatim knows the names and addresses of all of OpenStreetMap. Its rules
 *   (https://operations.osmfoundation.org/policies/nominatim/) allow no search while a text is being typed and a
 *   request a second at most, and want to be told which app asks. So it is asked for what somebody sends off: by a
 *   tap on "Search online", or by the search key when nothing on the phone has that name. With the text goes the part
 *   of the map to look in first, its middle rounded to a tenth of a degree, some ten kilometres: never the phone's
 *   own place. The rules also want an app to be able to go to another server without an update: see [server].
 * - postcodes.io knows the postcodes of the United Kingdom, few of which OpenStreetMap has. It is asked for one as
 *   soon as that is typed, and gets nothing else.
 *
 * Its switch is on our settings page. What was answered is kept while the app runs, so that the same question does
 * not go out twice.
 */
class OnlineSearch(context: Context) {

	private val preferences =
		(context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** The last answers, by what was asked. */
	private val answers = object : LinkedHashMap<String, String>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > MOST_ANSWERS
	}

	/** When Nominatim was last asked. */
	private var askedAt = -GAP_MILLIS

	var isOn: Boolean
		get() = preferences.getBoolean(ON, true)
		set(on) = preferences.edit().putBoolean(ON, on).apply()

	/** The address of the server that is asked for names: Nominatim's own, or another one that speaks its language. */
	var server: String
		get() = preferences.getString(SERVER, null) ?: NOMINATIM
		set(address) {
			val given = address.trim()
			preferences.edit().apply {
				if (given.isEmpty() || given == NOMINATIM) remove(SERVER) else putString(SERVER, given)
			}.apply()
		}

	/** Whether the text is a postcode of the United Kingdom, or the first half of one. */
	fun isPostcode(text: String): Boolean = postcodePath(text) != null

	/** The postcode, if there is one of that name. Waits for the answer; an IOException if none comes. */
	@WorkerThread
	fun postcode(text: String): List<OnlinePlace> {
		val path = postcodePath(text.trim()) ?: return emptyList()
		val answer = ask(POSTCODES + path) ?: return emptyList()
		return listOfNotNull(readPostcode(answer))
	}

	/** Places of that name or address, those [around] first. Waits for the answer; an IOException if none comes. */
	@WorkerThread
	fun places(text: String, around: LatLon, language: String): List<OnlinePlace> {
		val address = placesAddress(text.trim(), around, language)
		if (address !in answers) {
			val wait = askedAt + GAP_MILLIS - SystemClock.elapsedRealtime()
			if (wait > 0) {
				Thread.sleep(wait)
			}
			askedAt = SystemClock.elapsedRealtime()
		}
		return readPlaces(ask(address) ?: return emptyList(), text)
	}

	private fun postcodePath(text: String): String? {
		POSTCODE.matchEntire(text)?.let {
			return "postcodes/" + (it.groupValues[1] + it.groupValues[2]).uppercase(Locale.ROOT)
		}
		return if (OUTCODE.matches(text)) "outcodes/" + text.uppercase(Locale.ROOT) else null
	}

	private fun placesAddress(text: String, around: LatLon, language: String): String {
		val latitude = (around.latitude * 10).roundToInt() / 10.0
		val longitude = (around.longitude * 10).roundToInt() / 10.0
		val server = server
		return server + (if ('?' in server) '&' else '?') +
			"format=jsonv2&addressdetails=1&namedetails=1&extratags=1&limit=$MOST_PLACES&q=" + URLEncoder.encode(text, "UTF-8") +
			String.format(Locale.US, "&viewbox=%.1f,%.1f,%.1f,%.1f", longitude - REACH, latitude - REACH,
				longitude + REACH, latitude + REACH) +
			"&accept-language=" + URLEncoder.encode(language, "UTF-8")
	}

	/** What the address answers; null when it knows nothing of the kind. */
	private fun ask(address: String): String? {
		answers[address]?.let { return it }
		val connection = URL(address).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = TIMEOUT_MILLIS
			connection.readTimeout = TIMEOUT_MILLIS
			connection.setRequestProperty("Accept", "application/json")
			// Which app asks, and the same for every phone
			connection.setRequestProperty("User-Agent", "Mapsand, a map app for Android")
			val code = connection.responseCode
			if (code == HttpURLConnection.HTTP_NOT_FOUND) {
				return null
			}
			if (code != HttpURLConnection.HTTP_OK) {
				throw RefusedException(code)
			}
			return connection.inputStream.bufferedReader().use { it.readText() }.also { answers[address] = it }
		} finally {
			connection.disconnect()
		}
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
		val address = found.optJSONObject("address") ?: JSONObject()
		val street = listOf(text(address, "house_number"), first(address, STREETS)).filter { it.isNotEmpty() }.joinToString(" ")
		val names = LinkedHashSet<String>()
		names.add(text(found, "name"))
		found.optJSONObject("namedetails")?.let { all -> NAMES.forEach { names.add(text(all, it)) } }
		names.remove("")
		// The Sagrada Família is the Basilica of the Holy Family in English, but that is not what was typed
		val name = names.firstOrNull { ranking.fits(it) } ?: names.firstOrNull()
			?: street.ifEmpty { text(found, "display_name").substringBefore(',') }
		if (name.isEmpty()) {
			return null
		}
		val where = listOf(street.ifEmpty { first(address, PARTS) }, first(address, TOWNS), text(address, "country"))
			.filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }.distinct().joinToString(", ")
		return OnlinePlace(name, names.filter { it != name }, kind(found), where, LatLon(latitude, longitude),
			zoom(found.optInt("place_rank", HOUSE_RANK)), id = number(found), address = written(address, name),
			tags = tags(found.optJSONObject("extratags") ?: JSONObject()))
	}

	/** OpenStreetMap numbers points, lines and areas apart, and OsmAnd puts that into the number. */
	private fun number(found: JSONObject): Long? {
		val type = when (text(found, "osm_type")) {
			"node" -> EntityType.NODE
			"way" -> EntityType.WAY
			"relation" -> EntityType.RELATION
			else -> return null
		}
		val id = found.optLong("osm_id")
		return if (id > 0) ObfConstants.createMapObjectIdFromCleanOsmId(id, type) else null
	}

	/** "221B Baker Street, London NW1 6XE, United Kingdom", or "Carrer de Mallorca 401, 08013 Barcelona, Spain". */
	private fun written(address: JSONObject, name: String): String {
		val country = text(address, "country_code")
		val number = text(address, "house_number")
		val road = first(address, STREETS)
		// A town has all of its postcodes there
		val code = text(address, "postcode").takeIf { ';' !in it && ',' !in it }.orEmpty()
		val town = first(address, TOWNS)
		val street = if (country in NUMBER_FIRST) listOf(number, road) else listOf(road, number)
		val place = if (country in CODE_LAST) listOf(town, code) else listOf(code, town)
		return listOf(if (road.isEmpty()) "" else street.joinToString(" ").trim(), place.joinToString(" ").trim(), text(address, "country"))
			.filter { it.isNotEmpty() && it != name }.joinToString(", ")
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

	/** OpenStreetMap's word for what a place is, as a person would write it: "bus_stop" is "Bus stop". */
	private fun kind(found: JSONObject): String {
		val category = text(found, "category")
		val type = text(found, "type")
		val word = when {
			category == "highway" && type != "bus_stop" -> "street"
			category == "boundary" || category == "place" -> text(found, "addresstype")
			type == "yes" -> if (category == "building") "" else category
			else -> type
		}
		return if (word == "house" || word == "house_number") ""
			else word.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
	}

	/** By Nominatim's ranks: 4 is a country, 8 a state, 12 a county, 16 a town, 19 a part of one, 26 a street, 30 a house. */
	private fun zoom(rank: Int): Int = when {
		rank <= 5 -> 5
		rank <= 9 -> 7
		rank <= 13 -> 10
		rank <= 16 -> 12
		rank <= 21 -> 14
		rank <= 25 -> 15
		rank <= 27 -> 16
		else -> 17
	}

	private fun first(o: JSONObject, keys: Array<String>): String =
		keys.firstNotNullOfOrNull { key -> text(o, key).takeIf { it.isNotEmpty() } }.orEmpty()

	private fun text(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()

	companion object {
		/** A shorter text is the beginning of anything. */
		const val LEAST_LETTERS = 3

		private const val PREFERENCES = "mapsand_search"
		private const val ON = "online"
		private const val SERVER = "server"
		private const val NOMINATIM = "https://nominatim.openstreetmap.org/search"
		private const val POSTCODES = "https://api.postcodes.io/"
		private const val TIMEOUT_MILLIS = 6000
		/** Between two requests to Nominatim, which allows one a second. */
		private const val GAP_MILLIS = 1100L
		private const val MOST_PLACES = 10
		private const val MOST_ANSWERS = 40
		/** How far the part of the map that is looked in first goes to each side, in degrees. */
		private const val REACH = 0.2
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
		/** Where the number of a house goes before its street, and where a postcode goes after its town. */
		private val NUMBER_FIRST = setOf("gb", "ie", "us", "ca", "au", "nz", "fr", "lu", "mc", "za", "in", "sg", "hk", "my", "ph")
		private val CODE_LAST = setOf("gb", "ie", "us", "ca", "au", "nz", "in", "sg", "hk", "ph")
		private val SITES = arrayOf("website", "contact:website", "url")
		private val PHONES = arrayOf("phone", "contact:phone", "contact:mobile", "mobile")
		private val TAGS = setOf("opening_hours", "description", "wikipedia", "wikidata", "wikimedia_commons", "email", "cuisine",
			"brand", "operator", "fee", "charge", "access", "covered", "capacity", "bicycle_parking", "takeaway", "delivery",
			"outdoor_seating", "reservation", "live_music", "dog", "toilets", "changing_table", "wheelchair",
			"toilets_wheelchair", "air_conditioning", "population", "height", "ele", "architect", "start_date")
		private val TAG_KINDS = arrayOf("diet_", "payment_", "internet_access")
	}
}
