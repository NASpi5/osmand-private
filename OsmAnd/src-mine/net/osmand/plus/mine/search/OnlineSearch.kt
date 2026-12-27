package net.osmand.plus.mine.search

import android.content.Context
import net.osmand.data.LatLon
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** A place that the online search found. */
class OnlinePlace(
	val name: String,
	/** What it is, in plain words: "Restaurant", "Postcode". Empty where the service does not say. */
	val kind: String,
	/** Where it is: street, town, country. */
	val detail: String,
	val location: LatLon,
	/** The zoom that shows a place of its size. */
	val zoom: Int,
	/** A postcode typed in full: nothing else was meant. */
	val exact: Boolean = false
)

/**
 * Searches the world online, for what the maps on the phone do not know or do not find: places outside
 * them, names spelt far from how they are written, postcodes. Off until its switch in the settings is turned
 * on, as it sends what is typed to a service: Photon (photon.komoot.io, OpenStreetMap's data) for names, and
 * postcodes.io for a postcode of the United Kingdom. With the text goes where to look first, rounded to a
 * hundredth of a degree, which is about a kilometre: never the phone's own spot. Nothing else is sent, and
 * neither service is given a name or a key of the phone.
 */
internal object OnlineSearch {

	private const val PREFERENCES = "mapsand_search"
	private const val ON = "online"
	private const val PHOTON = "https://photon.komoot.io/api/"
	private const val POSTCODES = "https://api.postcodes.io/"
	private const val TIMEOUT_MS = 4000
	private const val LIMIT = 8
	// A shorter text is the beginning of anything
	const val LEAST_LETTERS = 3
	// The languages Photon has names in, besides each place's own
	private val LANGUAGES = setOf("en", "de", "fr")

	private val POSTCODE = Regex("^([A-Za-z]{1,2}\\d[A-Za-z\\d]?)\\s*(\\d[A-Za-z]{2})$")
	private val OUTCODE = Regex("^[A-Za-z]{1,2}\\d[A-Za-z\\d]?$")

	fun isOn(context: Context): Boolean = preferences(context).getBoolean(ON, false)

	fun setOn(context: Context, on: Boolean) = preferences(context).edit().putBoolean(ON, on).apply()

	private fun preferences(context: Context) =
		(context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/**
	 * What the services find for [text], best first, looking around [around] first. Waits for the answer.
	 * Throws an IOException without a connection or where a service does not answer in time.
	 */
	fun find(text: String, around: LatLon?, language: String): List<OnlinePlace> {
		val typed = text.trim()
		val code = postcode(typed)
		val byCode = if (code != null) {
			try {
				parsePostcode(get(POSTCODES + code))
			} catch (e: IOException) {
				// No such postcode, as a rule: the text is searched as a name
				null
			}
		} else null
		if (byCode?.exact == true) {
			return listOf(byCode)
		}
		return listOfNotNull(byCode) + parsePhoton(get(photonUrl(typed, around, language)))
	}

	/** The path at postcodes.io for a text that is a postcode or the first half of one, else null. */
	fun postcode(text: String): String? {
		POSTCODE.matchEntire(text)?.let { return "postcodes/" + (it.groupValues[1] + it.groupValues[2]).uppercase(Locale.ROOT) }
		return if (OUTCODE.matches(text)) "outcodes/" + text.uppercase(Locale.ROOT) else null
	}

	fun photonUrl(text: String, around: LatLon?, language: String): String {
		val url = StringBuilder(PHOTON).append("?q=").append(URLEncoder.encode(text, "UTF-8")).append("&limit=").append(LIMIT)
		if (around != null) {
			url.append(String.format(Locale.US, "&lat=%.2f&lon=%.2f", around.latitude, around.longitude))
		}
		val short = language.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
		if (short in LANGUAGES) {
			url.append("&lang=").append(short)
		}
		return url.toString()
	}

	/** Photon answers in GeoJSON: a feature a place, its coordinates longitude first. */
	fun parsePhoton(json: String): List<OnlinePlace> {
		val places = ArrayList<OnlinePlace>()
		try {
			val features = JSONObject(json).optJSONArray("features") ?: return places
			for (i in 0 until features.length()) {
				val feature = features.optJSONObject(i) ?: continue
				val at = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
				val about = feature.optJSONObject("properties") ?: continue
				if (at.length() < 2) {
					continue
				}
				val street = listOf(text(about, "housenumber"), text(about, "street")).filter { it.isNotEmpty() }.joinToString(" ")
				val name = text(about, "name").ifEmpty { street }
				if (name.isEmpty()) {
					continue
				}
				val town = text(about, "city").ifEmpty { text(about, "county") }
				val detail = listOf(street, text(about, "district"), town, text(about, "country"))
					.filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }.distinct().joinToString(", ")
				places.add(OnlinePlace(name, kind(text(about, "osm_key"), text(about, "osm_value")), detail,
					LatLon(at.getDouble(1), at.getDouble(0)), zoom(text(about, "type"))))
			}
		} catch (e: JSONException) {
			// Half an answer: the places read so far
		}
		return places
	}

	/** One postcode or the first half of one, as postcodes.io answers, or null. */
	fun parsePostcode(json: String): OnlinePlace? {
		try {
			val result = JSONObject(json).optJSONObject("result") ?: return null
			if (result.isNull("latitude") || result.isNull("longitude")) {
				return null
			}
			val whole = text(result, "postcode")
			val name = whole.ifEmpty { text(result, "outcode") }
			if (name.isEmpty()) {
				return null
			}
			// A whole postcode lies in one district, the first half of one in several
			val district = result.optJSONArray("admin_district")?.optString(0) ?: text(result, "admin_district")
			val country = result.optJSONArray("country")?.optString(0) ?: text(result, "country")
			return OnlinePlace(name, "Postcode", listOf(district, country).filter { it.isNotEmpty() }.joinToString(", "),
				LatLon(result.getDouble("latitude"), result.getDouble("longitude")),
				if (whole.isEmpty()) 14 else 17, whole.isNotEmpty())
		} catch (e: JSONException) {
			return null
		}
	}

	// OpenStreetMap's word for what a place is, as a person would write it: "bus_stop" is "Bus stop"
	private fun kind(key: String, value: String): String = when {
		value.isEmpty() || value == "yes" -> ""
		key == "highway" && value != "bus_stop" -> "Street"
		else -> value.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
	}

	private fun zoom(type: String): Int = when (type) {
		"country" -> 5
		"state" -> 7
		"county" -> 10
		"city" -> 12
		"district", "locality" -> 14
		"street" -> 16
		else -> 17
	}

	private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name).trim()

	private fun get(url: String): String {
		val connection = URL(url).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = TIMEOUT_MS
			connection.readTimeout = TIMEOUT_MS
			connection.setRequestProperty("Accept", "application/json")
			// The same for every phone
			connection.setRequestProperty("User-Agent", "Mapsand")
			val code = connection.responseCode
			if (code != HttpURLConnection.HTTP_OK) {
				throw IOException("answer $code")
			}
			return connection.inputStream.bufferedReader().use { it.readText() }
		} finally {
			connection.disconnect()
		}
	}
}
