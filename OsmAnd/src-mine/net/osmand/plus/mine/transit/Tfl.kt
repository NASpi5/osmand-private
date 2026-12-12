package net.osmand.plus.mine.transit

import android.content.Context
import net.osmand.data.LatLon
import net.osmand.plus.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** One way to get there, as TfL plans it. */
class Journey(
	val departure: Date,
	val arrival: Date,
	val minutes: Int,
	val legs: List<Leg>,
	/** In pence, when TfL knows it. */
	val fare: Int?
) {
	val disrupted: Boolean get() = legs.any { it.disrupted }

	/** The first ride, which decides when to leave. */
	val firstRide: Leg? get() = legs.firstOrNull { !it.isWalk }
}

/** One part of a journey: a walk, or a ride on one line. */
class Leg(
	/** TfL's mode id: walking, bus, tube, dlr, overground, elizabeth-line, national-rail, tram... */
	val mode: String,
	val lineId: String?,
	/** Line name or bus number; null for walks. */
	val lineName: String?,
	val direction: String?,
	val from: String,
	val to: String,
	val departure: Date,
	val arrival: Date,
	val minutes: Int,
	val stops: Int,
	val summary: String,
	val path: List<LatLon>,
	val disrupted: Boolean
) {
	val isWalk: Boolean get() = mode == Tfl.WALKING || mode == Tfl.CYCLE
}

/** When to travel: now, or so as to leave or to arrive at a time. */
class TripTime(val at: Date?, val arriving: Boolean) {
	companion object {
		val NOW = TripTime(null, false)
	}
}

/** A TfL stop or station. */
class StopPoint(
	val id: String,
	val name: String,
	/** A bus stop's letter, like "Stop K". */
	val indicator: String?,
	val type: String,
	val distance: Double,
	val lines: List<StopLine>
)

/** A line that calls at a stop, as TfL names it: "Victoria", "Thameslink", "N73". */
class StopLine(val id: String, val name: String, val mode: String) {
	/**
	 * As on Google's badges: a long railway's initials ("London North Eastern Railway" is LNER, "Great Western
	 * Railway" GWR), any other name in full.
	 */
	val shortName: String
		get() {
			val words = name.split(' ').filter { it.isNotEmpty() }
			return if (mode == "national-rail" && words.size >= 3 && words.last().startsWith("Railway")) {
				words.joinToString("") { it.take(1) }.uppercase(Locale.UK)
			} else {
				name
			}
		}
}

/** A bus or train due at a stop. */
class Arrival(
	val lineId: String?,
	val lineName: String,
	val mode: String,
	val destination: String,
	/** TfL's short form, like "Morden via Bank". */
	val towards: String,
	val platform: String?,
	val seconds: Int
) {
	/** Where it goes as Google says it: the branch when the line splits, the end of the line otherwise. */
	val heading: String
		get() = if (towards.contains(" via ")) towards else Tfl.shortName(destination).ifEmpty { towards }
}

/** TfL answered, but not with journeys. */
class TflException(val code: Int) : IOException("TfL answered $code")

/** TfL's Unified API, called from the phone. Without a key it allows about 50 requests a minute. */
class Tfl(private val appKey: String?) {

	@Throws(IOException::class)
	fun journeys(from: LatLon, to: LatLon, time: TripTime): List<Journey> {
		val at = time.at?.let { "&date=${londonTime("yyyyMMdd", it)}&time=${londonTime("HHmm", it)}" }.orEmpty()
		val url = "$BASE/Journey/JourneyResults/${point(from)}/to/${point(to)}" +
			"?mode=$MODES&journeyPreference=leasttime&timeIs=${if (time.arriving) "Arriving" else "Departing"}" +
			at + key('&')
		val journeys = json { JSONObject(get(url)).optJSONArray("journeys") } ?: return emptyList()
		return (0 until journeys.length()).mapNotNull { journeys.optJSONObject(it)?.let(::parseJourney) }
	}

	/** Stops and stations of the given NaPTAN types, nearest first. Flat: a hub or a stop cluster has no arrivals. */
	@Throws(IOException::class)
	fun stopsNear(latLon: LatLon, types: String, radiusMeters: Int): List<StopPoint> {
		val url = "$BASE/StopPoint?lat=${coordinate(latLon.latitude)}&lon=${coordinate(latLon.longitude)}" +
			"&stopTypes=$types&radius=$radiusMeters&useStopPointHierarchy=false&returnLines=true" + key('&')
		val stops = json { JSONObject(get(url)).optJSONArray("stopPoints") } ?: return emptyList()
		return (0 until stops.length()).mapNotNull { i ->
			val o = stops.optJSONObject(i) ?: return@mapNotNull null
			val id = text(o, "naptanId").ifEmpty { text(o, "id") }
			if (id.isEmpty()) null
			else StopPoint(id, text(o, "commonName"), text(o, "indicator").ifEmpty { null }, text(o, "stopType"),
				o.optDouble("distance", Double.MAX_VALUE), parseLines(o))
		}.sortedBy { it.distance }
	}

	/** What is due at a stop or station, soonest first. */
	@Throws(IOException::class)
	fun arrivals(stopId: String): List<Arrival> {
		val url = "$BASE/StopPoint/${URLEncoder.encode(stopId, "UTF-8")}/Arrivals" + key('?')
		val array = json { JSONArray(get(url)) }
		return (0 until array.length()).mapNotNull { i ->
			val o = array.optJSONObject(i) ?: return@mapNotNull null
			val line = text(o, "lineName").ifEmpty { text(o, "lineId") }
			if (line.isEmpty()) null
			else Arrival(
				lineId = text(o, "lineId").ifEmpty { null },
				lineName = line,
				mode = text(o, "modeName"),
				destination = text(o, "destinationName"),
				towards = text(o, "towards"),
				platform = text(o, "platformName").takeIf { it.isNotEmpty() && it != "null" },
				seconds = o.optInt("timeToStation"))
		}.sortedBy { it.seconds }
	}

	private inline fun <T> json(parse: () -> T): T = try {
		parse()
	} catch (e: JSONException) {
		throw IOException(e)
	}

	private fun key(separator: Char): String =
		if (appKey.isNullOrEmpty()) "" else separator + "app_key=" + URLEncoder.encode(appKey, "UTF-8")

	private fun coordinate(value: Double): String = String.format(Locale.US, "%.6f", value)

	private fun point(latLon: LatLon): String =
		String.format(Locale.US, "%.6f,%.6f", latLon.latitude, latLon.longitude)

	private fun get(url: String): String {
		val connection = URL(url).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = TIMEOUT_MS
			connection.readTimeout = TIMEOUT_MS
			connection.setRequestProperty("Accept", "application/json")
			val code = connection.responseCode
			if (code != HttpURLConnection.HTTP_OK) {
				throw TflException(code)
			}
			return connection.inputStream.bufferedReader().use { it.readText() }
		} finally {
			connection.disconnect()
		}
	}

	private fun parseJourney(o: JSONObject): Journey? {
		val array = o.optJSONArray("legs") ?: return null
		val legs = (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::parseLeg) }
		if (legs.isEmpty()) {
			return null
		}
		val fare = o.optJSONObject("fare")?.takeIf { it.has("totalCost") && !it.isNull("totalCost") }?.optInt("totalCost")
		return Journey(
			departure = parseTime(text(o, "startDateTime")) ?: legs.first().departure,
			arrival = parseTime(text(o, "arrivalDateTime")) ?: legs.last().arrival,
			minutes = o.optInt("duration"),
			legs = legs,
			fare = fare?.takeIf { it > 0 })
	}

	private fun parseLeg(o: JSONObject): Leg? {
		val departure = parseTime(text(o, "departureTime")) ?: return null
		val arrival = parseTime(text(o, "arrivalTime")) ?: return null
		val mode = o.optJSONObject("mode")?.let { text(it, "id") }.orEmpty()
		val option = o.optJSONArray("routeOptions")?.optJSONObject(0)
		val line = option?.optJSONObject("lineIdentifier")
		val walk = mode == WALKING || mode == CYCLE
		val path = o.optJSONObject("path")
		return Leg(
			mode = mode,
			lineId = line?.let { text(it, "id") }?.ifEmpty { null },
			lineName = if (walk) null else (line?.let { text(it, "name") }?.ifEmpty { null }
				?: option?.let { text(it, "name") }?.ifEmpty { null }),
			direction = option?.optJSONArray("directions")?.let { if (it.isNull(0)) null else it.optString(0) }
				?.ifEmpty { null }?.let { shortName(it) },
			from = shortName(o.optJSONObject("departurePoint")?.let { text(it, "commonName") }.orEmpty()),
			to = shortName(o.optJSONObject("arrivalPoint")?.let { text(it, "commonName") }.orEmpty()),
			departure = departure,
			arrival = arrival,
			minutes = o.optInt("duration"),
			stops = path?.optJSONArray("stopPoints")?.length() ?: 0,
			summary = o.optJSONObject("instruction")?.let { text(it, "summary") }.orEmpty(),
			path = parseLine(path?.let { text(it, "lineString") }),
			disrupted = o.optBoolean("isDisrupted"))
	}

	/** Android's optString turns a JSON null into "null". */
	private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name)

	/** A stop's lines, each with its mode ("tube", "bus", "national-rail"), which TfL gives in groups. */
	private fun parseLines(stop: JSONObject): List<StopLine> {
		val modes = HashMap<String, String>()
		val groups = stop.optJSONArray("lineModeGroups")
		for (g in 0 until (groups?.length() ?: 0)) {
			val group = groups?.optJSONObject(g) ?: continue
			val ids = group.optJSONArray("lineIdentifier") ?: continue
			for (i in 0 until ids.length()) {
				modes[ids.optString(i)] = text(group, "modeName")
			}
		}
		val lines = stop.optJSONArray("lines") ?: return emptyList()
		return (0 until lines.length()).mapNotNull { i ->
			val line = lines.optJSONObject(i) ?: return@mapNotNull null
			val id = text(line, "id")
			if (id.isEmpty()) null else StopLine(id, text(line, "name").ifEmpty { id }, modes[id].orEmpty())
		}
	}

	private fun parseLine(text: String?): List<LatLon> {
		if (text.isNullOrEmpty()) {
			return emptyList()
		}
		val array = try {
			JSONArray(text)
		} catch (e: JSONException) {
			return emptyList()
		}
		val points = ArrayList<LatLon>(array.length())
		for (i in 0 until array.length()) {
			val pair = array.optJSONArray(i) ?: continue
			val a = pair.optDouble(0)
			val b = pair.optDouble(1)
			if (a.isNaN() || b.isNaN()) {
				continue
			}
			// Latitude comes first. Around London it is far bigger than the longitude, so check anyway
			points.add(if (abs(a) < abs(b)) LatLon(b, a) else LatLon(a, b))
		}
		return points
	}

	private fun londonTime(pattern: String, date: Date): String {
		val format = SimpleDateFormat(pattern, Locale.US)
		format.timeZone = LONDON
		return format.format(date)
	}

	private fun parseTime(text: String): Date? {
		if (text.isEmpty()) {
			return null
		}
		val format = SimpleDateFormat(TIME_PATTERN, Locale.US)
		format.timeZone = LONDON
		return try {
			format.parse(text)
		} catch (e: ParseException) {
			null
		}
	}

	companion object {
		const val WALKING = "walking"
		const val CYCLE = "cycle"
		private const val BASE = "https://api.tfl.gov.uk"
		private const val MODES = "tube,dlr,overground,elizabeth-line,tram,bus,national-rail,cable-car,river-bus,walking"
		const val STATIONS = "NaptanMetroStation,NaptanRailStation"
		const val BUS_STOPS = "NaptanPublicBusCoachTram"
		private const val TIMEOUT_MS = 15000
		private const val TIME_PATTERN = "yyyy-MM-dd'T'HH:mm:ss"
		private val LONDON: TimeZone = TimeZone.getTimeZone("Europe/London")

		private val STATION_SUFFIX = Regex(" (Underground|Rail|DLR|Overground|Tram) Station$| Station$| \\(London\\)$")

		/** "Charing Cross Underground Station" as people say it: "Charing Cross". */
		fun shortName(name: String): String = name.replace(STATION_SUFFIX, "")

		/** With the key the release build got from its TFL_APP_KEY secret, if any. */
		fun forApp(context: Context): Tfl = Tfl(context.getString(R.string.mine_tfl_key).trim().ifEmpty { null })

		/** Where TfL plans journeys well: Greater London and the lines running out of it. */
		@JvmStatic
		fun covers(latLon: LatLon): Boolean =
			latLon.latitude in 51.2..51.8 && latLon.longitude in -1.05..0.45
	}
}

/** TfL's line colours, for badges and the route on the map. */
object TflColors {

	private val LINES = mapOf(
		"bakerloo" to 0xFFB36305, "central" to 0xFFE32017, "circle" to 0xFFFFD300,
		"district" to 0xFF00782A, "hammersmith-city" to 0xFFF3A9BB, "jubilee" to 0xFFA0A5A9,
		"metropolitan" to 0xFF9B0056, "northern" to 0xFF000000, "piccadilly" to 0xFF003688,
		"victoria" to 0xFF0098D4, "waterloo-city" to 0xFF95CDBA, "dlr" to 0xFF00A4A7,
		"elizabeth" to 0xFF6950A1, "liberty" to 0xFF61686B, "lioness" to 0xFFF1B41C,
		"mildmay" to 0xFF437EC1, "suffragette" to 0xFF39B97A, "weaver" to 0xFF972861,
		"windrush" to 0xFFEF4D5E, "london-overground" to 0xFFEE7C0E, "tram" to 0xFF84B817,
		"london-cable-car" to 0xFFE21836)

	private val MODES = mapOf(
		"bus" to 0xFFDC241F, "tube" to 0xFF0019A8, "dlr" to 0xFF00A4A7, "overground" to 0xFFEE7C0E,
		"elizabeth-line" to 0xFF6950A1, "tram" to 0xFF84B817, "national-rail" to 0xFF3C4043,
		"river-bus" to 0xFF00A0E2, "cable-car" to 0xFFE21836, "coach" to 0xFF5F6368)

	private const val WALK = 0xFF80868B
	private const val OTHER = 0xFF3C4043

	fun of(leg: Leg): Int = if (leg.isWalk) WALK.toInt() else of(leg.lineId, leg.mode)

	fun of(lineId: String?, mode: String): Int = (lineId?.let { LINES[it] } ?: MODES[mode] ?: OTHER).toInt()

	/** Dark text on the light lines (Circle, Hammersmith & City, Waterloo & City, Lioness), white on the rest. */
	fun textOn(color: Int): Int {
		val r = (color shr 16) and 0xFF
		val g = (color shr 8) and 0xFF
		val b = color and 0xFF
		val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255
		return if (luminance > 0.62) 0xFF1F1F1F.toInt() else 0xFFFFFFFF.toInt()
	}
}
