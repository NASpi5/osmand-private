package net.osmand.plus.mine.search

import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2

/**
 * The towns, sights and stations of the world by the beginning of their names, while these are typed: "barcel", "eiffel".
 * Google Maps has them with the first letters, and the maps on the phone have only what is in their area.
 *
 * Wikipedia knows where the places are that it has articles on, and its search of titles is made for this. It wants no
 * more than one question at a time, and to know who is behind an app that asks often (clientName). So a question goes
 * out when the typing pauses, later the more there were in the last minute, never twice, and not at all for a while when
 * it says that it has had enough. What it said to the first letters serves for those that follow: see [remembered]. What is
 * typed goes with a question, and nothing else: not where the phone or the map is. A text with a number in it, which may be
 * somebody's address, does not go there.
 *
 * [covers]: whether the phone has a map of a part of the world. Waits.
 */
class WorldPlaces(private val answers: OnlineAnswers, private val covers: (LatLon) -> Boolean) {

	/** Places by the beginning of their names. [isAll]: there are no others to ask for. */
	class Told(val places: List<OnlinePlace>, val isAll: Boolean)

	/** What was said, by the beginning that was asked for. What is all for one beginning is all for any longer one. */
	private val told = object : LinkedHashMap<String, Told>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<String, Told>) = size > MOST_KEPT
	}

	/** When the last questions went out. */
	private val asked = ArrayDeque<Long>()
	private var quietUntil = 0L

	/** How long nothing is to be typed before a question goes out. */
	val pauseMillis: Long
		@Synchronized get() {
			val now = SystemClock.elapsedRealtime()
			val count = asked.count { now - it <= MINUTE_MILLIS }
			return PAUSES[(count / 10).coerceAtMost(PAUSES.lastIndex)]
		}

	/** Whether that may be such a name. Not "the": nothing can be told by that. */
	fun takes(name: String): Boolean = name.length >= LEAST_LETTERS && name.none { it.isDigit() } && name.any { it.isLetter() }
		&& !name.trim().equals("the", ignoreCase = true)

	/** What is known of such names without a question, from what was said to the name or to its first letters. */
	@Synchronized
	fun remembered(name: String): Told {
		val key = keyOf(name)
		told[key]?.let { return Told(it.places, true) }
		val ranking = NameRanking(key)
		var places = emptyList<OnlinePlace>()
		for (length in key.length - 1 downTo LEAST_LETTERS) {
			val before = told[key.take(length)] ?: continue
			val fitting = before.places.filter { place -> ranking.fits(place.name) || place.otherNames.any(ranking::fits) }
			if (before.isAll) {
				return Told(fitting, true)
			}
			places = places.ifEmpty { fitting }
		}
		return Told(places, false)
	}

	/** Best known first. Waits for the answer; an IOException if none comes. What is [remembered] if it may not be asked now. */
	@WorkerThread
	fun begunBy(name: String, language: String): List<OnlinePlace> {
		val key = keyOf(name)
		val address = address(key, if (LANGUAGE.matches(language)) language else "en")
		if (!answers.knows(address) && !mayAsk()) {
			return remembered(name).places
		}
		try {
			val answer = read(answers.ask(address, TIMEOUT_MILLIS) ?: return emptyList())
			synchronized(this) { told[key] = answer }
			return answer.places
		} catch (e: RefusedException) {
			quietUntil = SystemClock.elapsedRealtime() + (e.waitSeconds ?: QUIET_SECONDS).coerceIn(5, MOST_QUIET_SECONDS) * 1000L
			throw e
		}
	}

	private fun keyOf(name: String): String = inLongWords(name).trim().lowercase()

	@Synchronized
	private fun mayAsk(): Boolean {
		val now = SystemClock.elapsedRealtime()
		while (asked.isNotEmpty() && now - asked.first() > MINUTE_MILLIS) {
			asked.removeFirst()
		}
		if (now < quietUntil || asked.size >= MOST_A_MINUTE) {
			return false
		}
		asked.addLast(now)
		return true
	}

	private fun address(name: String, language: String): String =
		"https://$language.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1" +
			"&generator=prefixsearch&gpsnamespace=0&gpslimit=$MOST_PAGES&gpssearch=" + URLEncoder.encode(name, "UTF-8") +
			"&prop=coordinates%7Cdescription%7Cpageprops%7Cinfo&ppprop=wikibase_item%7Cdisambiguation" +
			"&colimit=max&coprimary=all&coprop=type%7Cdim%7Cglobe&maxage=86400&smaxage=86400"

	private fun read(json: String): Told {
		try {
			val told = JSONObject(json).optJSONObject("query") ?: return Told(emptyList(), true)
			val pages = told.optJSONArray("pages") ?: JSONArray()
			val ways = told.optJSONArray("redirects") ?: JSONArray()
			val names = namesOf(ways)
			val places = List(pages.length()) { pages.getJSONObject(it) }.sortedBy { it.optInt("index", MOST_PAGES) }
				.mapNotNull { readPlace(it, names[it.optString("title")].orEmpty()) }
			return Told(places.mapIndexed { i, place -> asAirport(place, places.take(i)) }, pages.length() + ways.length() < MOST_PAGES)
		} catch (e: JSONException) {
			throw IOException("no answer that can be read", e)
		}
	}

	/**
	 * What else leads to an article: "NYC", or "Paris, France". Not what leads to a part of one, which is about more than that, nor
	 * what has to say which it is: "North Greenwich (O2 site)", "Royal Opera House (Stockholm)".
	 */
	private fun namesOf(ways: JSONArray): Map<String, List<String>> =
		List(ways.length()) { ways.getJSONObject(it) }.filter { !it.has("tofragment") && !it.optString("from").endsWith(')') }
			.groupBy({ it.optString("to") }, { it.optString("from") })

	/** "Heathrow" is the airport, and not the hamlet that was there before. But Luton is the town, which is told of [before] its airport. */
	private fun asAirport(place: OnlinePlace, before: List<OnlinePlace>): OnlinePlace {
		val name = place.name.removeSuffix(AIRPORT)
		return if (name == place.name || before.any { it.name == name }) place else place.called(name)
	}

	/**
	 * Where the thing is that an article is about. Most say so. One that does not may still have a single spot in its text, and of
	 * an airport or an "Ancient rock-cut historical city in Jordan" that is where it is: Petra's article is like that. Of a person it
	 * could be a birthplace.
	 */
	private fun spotOf(page: JSONObject): JSONObject? {
		val spots = page.optJSONArray("coordinates")?.let { all -> List(all.length()) { all.getJSONObject(it) } }.orEmpty()
		return spots.firstOrNull { it.optBoolean("primary") }
			?: spots.singleOrNull()?.takeIf { it.optString("type") in PLACES || PLACE.containsMatchIn(page.optString("description")) }
	}

	private fun readPlace(page: JSONObject, otherNames: List<String>): OnlinePlace? {
		val at = spotOf(page) ?: return null
		val properties = page.optJSONObject("pageprops") ?: JSONObject()
		val about = page.optString("description")
		if (properties.has("disambiguation") || at.optString("globe", "earth") != "earth" || at.optString("type") == "event"
			|| NO_PLACE.containsMatchIn(about)) {
			return null
		}
		val latitude = at.optDouble("lat")
		val longitude = at.optDouble("lon")
		if (latitude.isNaN() || longitude.isNaN()) {
			return null
		}
		val title = page.optString("title")
		val number = properties.optString("wikibase_item")
		// "Victoria (state)", "Victoria, British Columbia": the line under the name tells which
		val name = title.substringBefore(" (").let { if (about.isEmpty()) it else it.substringBefore(", ") }.trim()
		// "Liverpool Street station" is what one goes to at Liverpool Street
		val short = name.replace(STATION, "")
		val location = LatLon(latitude, longitude)
		return OnlinePlace(name.ifEmpty { title }, (listOf(title, short) + otherNames).filter { it.isNotEmpty() && it != name }.distinct(), "",
			about.replaceFirstChar { it.titlecase() }, location,
			zoom(at.optDouble("dim", UNTOLD_METRES).takeIf { it != UNTOLD_METRES } ?: sizeOf(about), latitude),
			tags = if (number.isEmpty()) emptyMap() else mapOf(Amenity.WIKIDATA to number), articleLength = page.optInt("length"),
			isOnPhone = covers(location), isSpot = !AREA.containsMatchIn(about) && (at.optString("type") in SPOTS || PLACE.containsMatchIn(about)))
	}

	/**
	 * How many metres of the world a town or a country needs, by what Wikipedia calls it: "Capital and largest city of Germany". It has
	 * a number for that as well, but for Berlin and for Soho that is the thousand of any place that nobody gave one. 0 for all else.
	 */
	private fun sizeOf(about: String): Double {
		val word = AREA.find(about)?.groupValues?.get(1)?.lowercase() ?: return 0.0
		return SIZES.entries.first { word in it.value }.key
	}

	/** By how many metres of the world a place needs. */
	private fun zoom(metres: Double, latitude: Double): Int {
		if (metres <= 0) {
			return LANDMARK_ZOOM
		}
		val screens = SCREEN_TILES * EARTH_METRES * cos(latitude * PI / 180) / metres
		return log2(screens.coerceAtLeast(1.0)).toInt().coerceIn(4, LANDMARK_ZOOM)
	}

	private companion object {
		const val LEAST_LETTERS = 3
		const val MOST_PAGES = 10
		const val TIMEOUT_MILLIS = 3000
		/** Wikimedia allows two hundred to those who say who they are. */
		const val MOST_A_MINUTE = 60
		const val MINUTE_MILLIS = 60_000L
		/** By how many tens of questions there were in the last minute: who types slowly pauses after each letter. */
		val PAUSES = longArrayOf(150, 150, 200, 300, 450, 600)
		const val MOST_KEPT = 60
		const val QUIET_SECONDS = 60
		const val MOST_QUIET_SECONDS = 600
		/** What Wikipedia says of a place if nobody has told it more. */
		const val UNTOLD_METRES = 1000.0
		const val LANDMARK_ZOOM = 16
		const val AIRPORT = " Airport"
		const val EARTH_METRES = 40_075_017.0
		/** How many tiles are side by side on a phone. */
		const val SCREEN_TILES = 1.6
		val LANGUAGE = Regex("[a-z]{2,3}")
		val SIZES = mapOf(1_000_000.0 to setOf("country"), 150_000.0 to setOf("state", "region", "province"), 60_000.0 to setOf("county"),
			30_000.0 to setOf("island", "archipelago"), 15_000.0 to setOf("city", "city-state", "capital", "municipality"),
			5000.0 to setOf("town", "township", "borough", "commune", "resort"),
			2000.0 to setOf("district", "area", "suburb", "village", "hamlet", "neighborhood", "neighbourhood", "quarter", "enclave", "parish",
				"settlement", "community", "locality"))
		/** "Area of London, England", "Market town in Kent". But not "Park in the town of Windsor", and no "City hall". */
		val AREA = Regex("^(?:(?!(?:in|of|at|near|on|within|by|for|from|the|and|that|which|serving|school|theme)\\b)[\\p{L}-]+ ){0,4}(" +
			SIZES.values.flatten().joinToString("|") { if (it == "resort") "(?<=seaside |coastal |ski |spa )resort" else it } +
			")(?= (?:in|of|on|off|within|and|to)\\b|,|$)", RegexOption.IGNORE_CASE)
		val STATION = Regex(" (tube |underground |railway |metro |train |bus |coach |light rail |tram |overground |dlr )*station$", RegexOption.IGNORE_CASE)
		/** What Wikipedia calls the kinds of things that have just one spot. */
		val PLACES = setOf("airport", "city", "isle", "mountain", "railwaystation", "waterbody")
		/** The same of things to go to: people are at one of these, and in a town. */
		val SPOTS = PLACES - setOf("city", "isle") + setOf("edu", "forest", "glacier", "landmark", "pass", "river")
		/** "Opera house in Vienna, Austria", "Road junction in London". */
		val PLACE = Regex("^(?:[\\p{L}'’-]+ ){0,4}(?:city|town|village|street|road|thoroughfare|avenue|boulevard|stretch|square|junction|park|" +
			"gardens?|museum|gallery|theat(?:re|er)|opera|house|stadium|arena|venue|station|airport|church|cathedral|basilica|chapel|mosque|" +
			"temple|synagogue|abbey|monastery|building|skyscraper|tower|high-rise|bridge|hotel|school|college|university|hospital|market|" +
			"mall|cent(?:re|er)|palace|castle|fort|fortress|monument|memorial|beach|bay|island|lake|river|mountain|hill|waterfall|zoo|" +
			"aquarium|library|cemetery|prison|mission|embassy|site|reservoir|canal|pier|harbou?r|tunnel)(?= (?:in|of|on|at|near|within)\\b|,|$)",
			RegexOption.IGNORE_CASE)
		/** Articles that have a spot on the map and are none: clubs, chains of shops, elections, battles, what happened in a year. */
		val NO_PLACE = Regex("^\\d{4}\\b|\\bfire at\\b|(?<!mountain |island )\\bchain\\b(?! of (islands|islets|mountains|hills|lakes))|" +
			"\\b(club|team|league|council(?! area)|constituency|electoral|election|battle|siege|war|attacks?|bombing|" +
			"massacre|murders?|riots?|protests?|disaster|accident|incident|shootings?|crash|collision|derailment|explosion|earthquake|" +
			"festival|event|tournament|championships?|season|film|album|song|novel|series|company|brand|retailer|corporation|multinational|" +
			"conglomerate|manufacturer|airline|franchise|newspaper|magazine|regiment|brigade|dynasty|" +
			"treaty|revolution|revolutionary|uprising|programme|program|surname|person|people|language)\\b", RegexOption.IGNORE_CASE)
	}
}
