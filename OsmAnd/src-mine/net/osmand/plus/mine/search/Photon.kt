package net.osmand.plus.mine.search

import android.content.Context
import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.max

/** A place that goes by what was typed, and how well it does. */
internal class FarPlace(val place: OnlinePlace, val match: Match)

/**
 * Places anywhere in the world by all of what somebody has typed so far: an address, a hotel in the mountains, a name with the town behind it. Google Maps has them
 * with each letter, and the maps on the phone only what is in their area.
 *
 * Photon looks through all of OpenStreetMap for that. Unlike Nominatim it is made to be asked while somebody types (see [OnlineSearch]), and komoot runs a server of
 * it for everybody (https://photon.komoot.io), free and without a key, for as long as that is "fair". So it is asked only for what neither the phone nor the tiles of
 * the map nor Wikipedia knows, once the typing pauses, later the more there was to ask in the last minute, three times at most for a text, never twice for the same, and
 * not at all for a while when it says that it has had enough. What it said to the first letters serves for those that follow: see [remembered]. With the text goes the
 * middle of the map, to look there first, rounded to a tenth of a degree, some ten kilometres. Where the phone is, it is not told.
 *
 * It tells the names as they are on the spot, which is what stands on a door and on a letter. If these are not what was typed it is asked for those in the phone's
 * language as well: "Florence", "Golden Roof". If no map has the number of the house, for the same without that. And for a name without what kind of place it is,
 * which people say and few maps have: "ristorante cracco milano".
 */
class Photon(context: Context, private val answers: OnlineAnswers) {

	/** What was said to a text. [isAll]: no more begins so. */
	private class Told(val places: List<OnlinePlace>, val isAll: Boolean)

	/** What is known without a question, the best first. [isAll]: none has to go out. */
	internal class Known(val places: List<FarPlace>, val isAll: Boolean)

	private val preferences = (context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** By the text that was asked for. */
	private val told = object : LinkedHashMap<String, Told>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<String, Told>) = size > MOST_KEPT
	}

	/** When the last questions went out. */
	private val asked = ArrayDeque<Long>()
	private var quietUntil = 0L

	/** Another server than komoot's, if there is to be one. */
	private val server: String get() = preferences.getString(SERVER, null) ?: KOMOOT

	/** How long nothing is to be typed before a question goes out. */
	val pauseMillis: Long
		@Synchronized get() {
			val now = SystemClock.elapsedRealtime()
			return PAUSE_MILLIS + asked.count { now - it <= MINUTE_MILLIS } * MORE_PAUSE_MILLIS
		}

	/** Whether that is something to ask for: less may be the beginning of anything, and more is none that somebody types. */
	fun takes(text: String): Boolean =
		text.count(Char::isLetterOrDigit) >= LEAST_LETTERS && text.any(Char::isLetter) && text.length <= MOST_LETTERS && "://" !in text

	/** What is known of a text from what was said to it, or to its first letters. */
	@Synchronized
	internal fun remembered(whole: WholeText): Known {
		val key = keyOf(whole.text)
		told[key]?.let { return Known(ranked(it.places, whole), true) }
		val before = before(key) ?: return Known(emptyList(), false)
		val places = ranked(before.places, whole).filter { it.match.fit.isSure }
		// Of an address the next number is another one
		return Known(places, before.isAll && places.isNotEmpty() && whole.withoutNumbers == null)
	}

	/** What was said to the most of its first letters. */
	private fun before(key: String): Told? = (key.length - 1 downTo LEAST_LETTERS).firstNotNullOfOrNull { told[key.take(it)] }

	/** The places that go best by the text first, and those [around] there. Waits for the answer; an IOException if none comes. What is [remembered] if it may not be asked now. */
	@WorkerThread
	internal fun find(whole: WholeText, around: LatLon, language: String): List<FarPlace> {
		val key = keyOf(whole.text)
		val own = ask(key, LOCAL, around, language) ?: return remembered(whole).places
		val others = askAgain(key, own, whole, around, language)
		// By the names in the phone's language, if it was told these as well
		val again = others.asReversed().associateBy(::keyOf)
		val known = own.mapTo(HashSet(), ::keyOf)
		val places = own.map { place -> again[keyOf(place)]?.let { inBoth(place, it, whole) } ?: place } + others.filter { keyOf(it) !in known }.distinctBy(::keyOf)
		synchronized(this) {
			val more = before(key)?.places.orEmpty().filter { whole.matchOf(it)?.fit?.isSure == true }
			told[key] = Told(distinct(places + more), own.size <= MOST_OF_ALL)
		}
		return remembered(whole).places
	}

	/**
	 * Where none of its [own] answer goes well by the text: what it says to that without a number that nobody knows, by the names in the phone's language, or without
	 * the word for the kind of place.
	 */
	private fun askAgain(key: String, own: List<OnlinePlace>, whole: WholeText, around: LatLon, language: String): List<OnlinePlace> {
		val best = own.mapNotNull(whole::matchOf).minOrNull()
		if (isGood(best, whole)) {
			return emptyList()
		}
		val all = ArrayList<OnlinePlace>()
		try {
			if (isNumberUnknown(own, whole)) {
				return ask(keyOf(whole.withoutNumbers!!.text), LOCAL, around, language).orEmpty()
			}
			// Unless each of the words is there: then no other language tells more
			if (own.isNotEmpty() && best?.fit != Fit.MORE && best?.fit != Fit.THERE) {
				all += ask(key, if (language in LANGUAGES) language else "en", around, language).orEmpty()
			}
			if (!isGood(all.mapNotNull(whole::matchOf).minOrNull(), whole)) {
				whole.withoutKind?.let { all += ask(keyOf(it.text), LOCAL, around, language).orEmpty() }
			}
		} catch (e: IOException) {
			// What was said before is there all the same
		}
		return all
	}

	/** It is what was meant, as far as anybody can tell: a hotel that is only in the county of Venice may not be the one in Venice. */
	private fun isGood(best: Match?, whole: WholeText): Boolean = best != null
		&& (best.fit <= Fit.MORE && (best.more < FARTHER || whole.withoutKind == null) || best.fit == Fit.WITHOUT_NUMBER && best.more == 0)

	/** It is only the number of the house that keeps the places from going by the text, or that keeps any from being found. */
	private fun isNumberUnknown(places: List<OnlinePlace>, whole: WholeText): Boolean {
		val rest = whole.withoutNumbers ?: return false
		return places.isEmpty() || places.mapNotNull(rest::matchOf).any { it.fit != Fit.MISSPELT && it.fit != Fit.OTHERWISE }
	}

	private fun keyOf(text: String): String = text.trim().lowercase(Locale.ROOT)

	/** A place of one answer in another. All the houses of a street can have one number. */
	private fun keyOf(place: OnlinePlace): Any = place.id to place.whereabouts?.address?.number

	/** Null if it may not be asked now. [names]: the language to have the names in. */
	private fun ask(text: String, names: String, around: LatLon, language: String): List<OnlinePlace>? {
		val server = server
		val address = server + (if ('?' in server) '&' else '?') + "limit=$MOST_PLACES&lang=$names" +
			String.format(Locale.US, "&lat=%.1f&lon=%.1f", around.latitude, around.longitude) + "&q=" + URLEncoder.encode(text, "UTF-8")
		if (!answers.knows(address) && !mayAsk()) {
			return null
		}
		try {
			val found = JSONObject(answers.ask(address, TIMEOUT_MILLIS) ?: return emptyList()).optJSONArray("features") ?: return emptyList()
			return List(found.length()) { found.getJSONObject(it) }.mapNotNull { read(it, language) }
		} catch (e: RefusedException) {
			synchronized(this) { quietUntil = SystemClock.elapsedRealtime() + (e.waitSeconds ?: QUIET_SECONDS).coerceIn(10, MOST_QUIET_SECONDS) * 1000L }
			throw e
		} catch (e: JSONException) {
			throw IOException("no answer that can be read", e)
		}
	}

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

	/**
	 * The best first, and what goes by the text only for a guess where there is no other. An address is there once, as whoever types one wants to go there, and right
	 * after it, if it is the one that is meant, some of the places in that house.
	 */
	private fun ranked(places: List<OnlinePlace>, whole: WholeText): List<FarPlace> {
		val (there, others) = places.mapNotNull { place -> whole.matchOf(place)?.let { FarPlace(place, it) } }.partition { it.match.isAddress }
		val addresses = ArrayList<FarPlace>()
		for (found in there.sortedWith(compareBy({ it.match }, { !isAddress(it.place) }))) {
			val address = if (isAddress(found.place)) found.place else addressOf(found.place)
			if (addresses.none { isSame(it.place, address) }) {
				addresses.add(FarPlace(address, found.match))
			}
		}
		val all = (addresses + others).sortedBy { it.match }
		val sure = all.filter { it.match.fit.isSure }
		val first = sure.firstOrNull() ?: return all.take(MOST_GUESSES)
		val inside = if (!first.match.isAddress || sure.count { it.match.compareTo(first.match) == 0 } > 1) emptyList()
			else there.filter { !isAddress(it.place) && isNear(it.place, first.place, SAME_PLACE_METRES) }.take(MOST_INSIDE).map { FarPlace(it.place, Match(Fit.THERE, 0)) }
		return listOf(first) + inside + sure.drop(1)
	}

	/** It is called by its street and its number, as 10 Downing Street is, or has no other name. */
	private fun isAddress(place: OnlinePlace): Boolean = place.name.equals(place.whereabouts?.address?.street, ignoreCase = true)

	/** The house itself of a shop, an office or a museum. */
	private fun addressOf(place: OnlinePlace): OnlinePlace {
		val address = place.whereabouts!!.address
		return OnlinePlace(address.street, emptyList(), "", address.inShort(address.street), place.location, HOUSE_ZOOM, address = address.inFull(address.street),
			whereabouts = place.whereabouts)
	}

	/** A place can be on the map twice, as a point and as a building, and a road once for each of its parts. */
	private fun distinct(places: List<OnlinePlace>): List<OnlinePlace> {
		val all = ArrayList<OnlinePlace>()
		places.forEach { place -> if (all.none { isSame(it, place) }) all.add(place) }
		return all
	}

	private fun isSame(a: OnlinePlace, b: OnlinePlace): Boolean =
		a.name.equals(b.name, ignoreCase = true) && isNear(a, b, if (a.isRoad && b.isRoad) SAME_ROAD_METRES else SAME_PLACE_METRES)

	private fun isNear(a: OnlinePlace, b: OnlinePlace, metres: Double): Boolean = MapUtils.getDistance(a.location, b.location) <= metres

	/** By its name on the spot, or by the [other] one if that is what was typed, or if nobody here could read the first. It goes by both. */
	private fun inBoth(own: OnlinePlace, other: OnlinePlace, whole: WholeText): OnlinePlace {
		val isOwn = isLatin(own.name) && (whole.matchOf(own) ?: WORST) <= (whole.matchOf(other) ?: WORST)
		return if (isOwn) own.knownAs(other) else other.knownAs(own)
	}

	private fun isLatin(text: String): Boolean = text.none { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

	private fun read(found: JSONObject, language: String): OnlinePlace? {
		val told = found.optJSONObject("properties") ?: return null
		val spot = found.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
		val at = LatLon(spot.optDouble(1), spot.optDouble(0))
		if (at.latitude.isNaN() || at.longitude.isNaN()) {
			return null
		}
		val category = text(told, "osm_key")
		val type = text(told, "osm_value")
		// What it is to Photon: "house" for all that has a door, "street", "city", "other"
		val level = text(told, "type")
		val name = text(told, "name")
		val number = text(told, "housenumber")
		val parts = listOf("locality", "district").map { text(told, it) }
		val town = text(told, "city")
		val wide = listOf("county", "state").map { text(told, it) }
		val landCode = text(told, "countrycode")
		val land = Locale("", landCode).getDisplayCountry(Locale(language)).takeIf { it != landCode }.orEmpty().ifEmpty { text(told, "country") }
		// A village may have numbers and no streets
		val road = text(told, "street").ifEmpty { if (number.isEmpty()) "" else (parts + town).firstOrNull { it.isNotEmpty() }.orEmpty() }
		val address = OnlineAddress(number, road, parts.firstOrNull { it.isNotEmpty() }.orEmpty(), text(told, "postcode"),
			(listOf(town) + wide).firstOrNull { it.isNotEmpty() && it != name }.orEmpty(), land, landCode)
		val title = name.ifEmpty { address.street }
		if (title.isEmpty()) {
			return null
		}
		val isRoad = level == "street"
		val zoom = zoomOfRank(RANKS[if (category == "place") type else level] ?: RANKS[level] ?: OTHER_RANK).let { if (isRoad) it else zoomOf(told, it, at) }
		val isTown = zoom < LEAST_CLOSE && (category == "place" || category == "boundary")
		fun set(all: List<String>) = all.filterTo(LinkedHashSet()) { it.isNotEmpty() }
		return OnlinePlace(title, emptyList(), if (name.isEmpty()) "" else kindInWords(category, type, if (category == "place") type else level),
			address.inShort(title), at, zoom, id = osmNumber(text(told, "osm_type"), told.optLong("osm_id")), address = if (isTown) "" else address.inFull(title),
			isSpot = zoom < LEAST_CLOSE && !isTown, whereabouts = Whereabouts(address, set(listOf(road, if (isRoad) name else "")),
				set(parts + town + address.code + land + text(told, "country") + SHORT_LANDS[landCode.uppercase(Locale.ROOT)].orEmpty()), set(wide)))
	}

	/** One that shows all of a park or a lake. [closest]: for one that is no larger than others of its kind. */
	private fun zoomOf(told: JSONObject, closest: Int, at: LatLon): Int {
		val box = told.optJSONArray("extent")?.takeIf { it.length() == 4 } ?: return closest
		val (west, north) = box.optDouble(0) to box.optDouble(1)
		val (east, south) = box.optDouble(2) to box.optDouble(3)
		val metres = max(MapUtils.getDistance(at.latitude, west, at.latitude, east), MapUtils.getDistance(north, at.longitude, south, at.longitude))
		// France has islands on the other side of the world
		return if (metres.isNaN()) closest else zoomOfSize(metres, at.latitude, closest).coerceAtLeast(closest - MOST_WIDER)
	}

	private fun text(o: JSONObject, key: String): String = if (o.isNull(key)) "" else o.optString(key).trim()

	private companion object {
		const val PREFERENCES = "mapsand_search"
		const val SERVER = "photon"
		const val KOMOOT = "https://photon.komoot.io/api/"
		const val TIMEOUT_MILLIS = 3000
		const val LEAST_LETTERS = 4
		const val MOST_LETTERS = 150
		const val MOST_PLACES = 10
		/** With more it may keep some to itself, also where it says fewer than it was asked for. */
		const val MOST_OF_ALL = 4
		const val MOST_GUESSES = 5
		/** From there on it goes by the text less well than one could wish. */
		const val FARTHER = 2
		const val MOST_KEPT = 40
		const val PAUSE_MILLIS = 350L
		const val MORE_PAUSE_MILLIS = 25L
		const val MOST_A_MINUTE = 24
		const val MINUTE_MILLIS = 60_000L
		const val QUIET_SECONDS = 120
		const val MOST_QUIET_SECONDS = 1800
		const val HOUSE_ZOOM = 17
		/** From there on it is one place, and farther out a town, or something as large. */
		const val LEAST_CLOSE = 16
		const val MOST_WIDER = 6
		const val OTHER_RANK = 28
		/** How many of the places in a house have a row under its address. */
		const val MOST_INSIDE = 3
		const val SAME_PLACE_METRES = 150.0
		const val SAME_ROAD_METRES = 3000.0
		/** The names on the spot, and the languages that it has besides these. */
		const val LOCAL = "default"
		val LANGUAGES = setOf("en", "de", "fr")
		val SHORT_LANDS = mapOf("GB" to listOf("UK"), "US" to listOf("USA"))
		val WORST = Match(Fit.THERE, Int.MAX_VALUE)
		/** As Nominatim ranks what it is: see [zoomOfRank]. */
		val RANKS = mapOf("country" to 4, "state" to 8, "region" to 8, "province" to 8, "county" to 12, "municipality" to 14, "city" to 16, "island" to 17, "town" to 18,
			"borough" to 18, "village" to 19, "suburb" to 19, "district" to 19, "hamlet" to 20, "quarter" to 21, "islet" to 21, "neighbourhood" to 22, "locality" to 22,
			"isolated_dwelling" to 24, "farm" to 26, "street" to 26, "square" to 26, "house" to 30)
	}
}
