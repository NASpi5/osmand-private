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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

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
	val shortName: String get() = shortLineName(name, mode)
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

/** TfL's Unified API, called from the phone. Without a key it allows about 50 requests a minute. */
class Tfl(private val appKey: String?) : JourneySource {

	/** What a train says that it goes to, if it calls at the end of a ride: by the ride's line and its two stops. */
	private val calling = ConcurrentHashMap<String, Set<String>>()

	override fun covers(place: LatLon): Boolean = Companion.covers(place)

	@Throws(IOException::class)
	override fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish): List<Journey> =
		journeys(from, to, time, wish, when (wish.route) {
			RouteWish.FEWER_CHANGES -> FEWEST_CHANGES
			RouteWish.LESS_WALKING -> "leastwalking"
			RouteWish.BEST, RouteWish.STEP_FREE -> QUICKEST
		})

	/**
	 * With a change less they can take a little longer, and TfL leaves them out of its first answer. And that can be the same bus three
	 * times: then those without a bus are asked for as well, or those by nothing else. Whoever wants fewer changes or less to walk has
	 * that first, and under it what is quicker.
	 */
	@Throws(IOException::class)
	override fun others(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, known: List<Journey>, count: Int): List<Journey>? {
		if (count == 0) {
			return journeys(from, to, time, wish, if (wish.route == RouteWish.BEST || wish.route == RouteWish.STEP_FREE) FEWEST_CHANGES else QUICKEST)
		}
		val rides = known.map { journey -> journey.legs.filter { !it.isWalk } }.filter { it.isNotEmpty() }
		return when {
			count > 1 || rides.isEmpty() || wish.rides.isNotEmpty() -> null
			rides.none { all -> all.none { it.mode == Leg.BUS } } -> journeys(from, to, time, wish, QUICKEST, MODES - Leg.BUS)
			rides.none { all -> all.all { it.mode == Leg.BUS } } -> journeys(from, to, time, wish, QUICKEST, listOf(Leg.BUS))
			else -> null
		}
	}

	private fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, preference: String,
		modes: List<String> = wish.rides.flatMap { it.tfl }.distinct().ifEmpty { MODES }): List<Journey> {
		val at = time.at?.let { "&date=${londonTime("yyyyMMdd", it)}&time=${londonTime("HHmm", it)}" }.orEmpty()
		val url = "$BASE/Journey/JourneyResults/${point(from)}/to/${point(to)}" +
			"?mode=${(modes + Leg.WALKING).joinToString(",")}&journeyPreference=$preference" +
			(if (wish.route == RouteWish.STEP_FREE) "&accessibilityPreference=stepFreeToVehicle" else "") +
			"&timeIs=${if (time.arriving) "Arriving" else "Departing"}" + at + key('&')
		val journeys = json { JSONObject(get(url)).optJSONArray("journeys") } ?: return emptyList()
		val isStepFree = wish.route == RouteWish.STEP_FREE
		return objects(journeys).mapNotNull { parseJourney(it, isStepFree) }
	}

	/**
	 * Where buses and trains are, not where the timetable has them. National Rail tells TfL nothing of the kind. A line that
	 * splits has trains that do not go to the end of the ride: those that are due there say what the right ones call themselves.
	 */
	@Throws(IOException::class)
	override fun departures(ride: Leg): List<Departure>? {
		val line = ride.lineId
		val stop = ride.from.stopId
		if (line == null || stop == null || ride.mode !in LIVE_MODES) {
			return null
		}
		val due = arrivals(line, stop, ride.direction)
		val right = if (ride.mode == Leg.BUS) null else calling(line, ride)
		val now = System.currentTimeMillis()
		return due.filter { right == null || it.heading in right }
			// The Elizabeth line can have several trains at one platform within a second
			.distinctBy { it.heading to it.seconds / SAME_TRAIN_S }
			.map { Departure(Date(now + it.seconds * 1000L), Punctuality.LIVE, it.platform) }
	}

	private fun calling(line: String, ride: Leg): Set<String> {
		val key = "$line/${ride.from.stopId}/${ride.to.stopId}"
		calling[key]?.let { return it }
		val named = setOfNotNull(ride.towards)
		val end = ride.to.stopId ?: return named
		val there = arrivals(line, end, ride.direction).map { it.heading }.toSet()
		// None is due there in the next half hour: what the journey says, until some are
		return if (there.isEmpty()) named else (there + named).also { calling[key] = it }
	}

	@Throws(IOException::class)
	private fun arrivals(line: String, stop: String, direction: String?): List<Arrival> =
		parseArrivals("$BASE/Line/${encoded(line)}/Arrivals/${encoded(stop)}" +
			(if (direction == null) key('?') else "?direction=${encoded(direction)}" + key('&')))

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
	fun arrivals(stopId: String): List<Arrival> = parseArrivals("$BASE/StopPoint/${encoded(stopId)}/Arrivals" + key('?'))

	private fun parseArrivals(url: String): List<Arrival> {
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
		if (appKey.isNullOrEmpty()) "" else separator + "app_key=" + encoded(appKey)

	private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")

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
				throw SourceException(code)
			}
			return connection.inputStream.bufferedReader().use { it.readText() }
		} finally {
			connection.disconnect()
		}
	}

	private fun parseJourney(o: JSONObject, isStepFree: Boolean): Journey? {
		val legs = objects(o.optJSONArray("legs")).mapNotNull { parseLeg(it, isStepFree) }
		if (legs.isEmpty()) {
			return null
		}
		val pence = o.optJSONObject("fare")?.takeIf { it.has("totalCost") && !it.isNull("totalCost") }?.optInt("totalCost") ?: 0
		return Journey(legs, if (pence > 0) String.format(Locale.UK, "£%.2f", pence / 100.0) else null)
	}

	private fun parseLeg(o: JSONObject, isStepFree: Boolean): Leg? {
		val mode = o.optJSONObject("mode")?.let { text(it, "id") }.orEmpty()
		val isWalk = mode == Leg.WALKING || mode == Leg.CYCLE
		val option = o.optJSONArray("routeOptions")?.optJSONObject(0)
		val line = option?.optJSONObject("lineIdentifier")
		val lineId = line?.let { text(it, "id") }?.ifEmpty { null }
		val name = line?.let { text(it, "name") }?.ifEmpty { null } ?: option?.let { text(it, "name") }?.ifEmpty { null }
		val path = o.optJSONObject("path")
		return Leg(
			mode = mode,
			lineId = lineId,
			lineName = if (isWalk) null else name?.let { shortLineName(it, mode) },
			color = if (isWalk) TflColors.WALK else TflColors.of(lineId, mode),
			towards = option?.optJSONArray("directions")?.let { if (it.isNull(0)) null else it.optString(0) }
				?.ifEmpty { null }?.let { shortName(it) },
			direction = option?.let { text(it, "direction") }?.ifEmpty { null },
			from = parseEnd(o, "departurePoint", "departureTime", "scheduledDepartureTime") ?: return null,
			to = parseEnd(o, "arrivalPoint", "arrivalTime", "scheduledArrivalTime") ?: return null,
			stops = if (isWalk) emptyList() else objects(path?.optJSONArray("stopPoints"))
				.map { Stop(shortName(text(it, "name")), null, text(it, "id").ifEmpty { null }) }.filter { it.name.isNotEmpty() },
			metres = if (isWalk) o.optDouble("distance", 0.0).toInt() else 0,
			path = parseLine(path?.let { text(it, "lineString") }),
			notices = parseNotices(o, isStepFree))
	}

	private fun parseEnd(leg: JSONObject, point: String, time: String, planned: String): LegEnd? {
		val at = parseTime(text(leg, time)) ?: return null
		val timetable = parseTime(text(leg, planned))
		val stop = leg.optJSONObject(point)
		// The post of a bus stop has a number of its own, and only by that TfL knows its buses. A station has one for all
		val post = stop?.let { text(it, "individualStopId") }.orEmpty()
		val id = if (post.startsWith(POST)) post else stop?.let { text(it, "naptanId") }.orEmpty()
		val letter = stop?.let { text(it, "stopLetter") }.orEmpty()
		val name = stop?.let { text(it, "commonName") }.orEmpty()
		val latitude = stop?.optDouble("lat") ?: Double.NaN
		val longitude = stop?.optDouble("lon") ?: Double.NaN
		return LegEnd(
			name = shortName(name),
			stopId = id.ifEmpty { null },
			// "->N" tells which way the bus goes, for a stop without a letter
			platform = letter.takeIf { post.startsWith(POST) && it.isNotEmpty() && it.length <= 2 }?.let { "Stop $it" },
			at = at,
			planned = timetable,
			// TfL does not say so, but only a time that is known live differs from the timetable
			isLive = timetable != null && timetable != at,
			zone = LONDON,
			place = if (latitude.isNaN() || longitude.isNaN()) null else LatLon(latitude, longitude),
			address = if (id.isEmpty() && letter.isEmpty()) tidied(name.replace(IN_LONDON, "")).ifEmpty { null } else null)
	}

	/**
	 * TfL also calls a leg disrupted for a word on where the lifts are, or if one of them is out of order. That is for those who asked
	 * for a way without steps.
	 */
	private fun parseNotices(leg: JSONObject, isStepFree: Boolean): List<Notice> = objects(leg.optJSONArray("disruptions")).mapNotNull { o ->
		val text = text(o, "description").replace(SPACES, " ").trim()
		val isWord = text(o, "category") == "Information"
		if (text.isEmpty() || (isWord || LIFTS.containsMatchIn(text)) && !isStepFree) {
			return@mapNotNull null
		}
		// "BANK AND MONUMENT STATIONS: From Monday ..."
		val head = text.substringBefore(": ", "").takeIf { it.length in 1..LONGEST_HEAD && ". " !in it }
		Notice(head?.let(::tidied), if (head == null) text else text.substring(head.length + 2),
			if (isWord) Notice.Weight.WORD else if (HARD.containsMatchIn(text)) Notice.Weight.SEVERE else Notice.Weight.WARNING)
	}

	/** Not all in capitals: "5 TRAFALGAR SQUARE" is "5 Trafalgar Square". */
	private fun tidied(text: String): String {
		val words = text.replace(SPACES, " ").trim()
		if (words.any { it.isLowerCase() }) {
			return words
		}
		return words.split(' ').mapIndexed { index, word ->
			val small = word.lowercase(Locale.UK)
			val first = word.indexOfFirst { it.isLetter() }
			// Not a postcode
			if (first < 0 || word.any { it.isDigit() }) word
			else if (index > 0 && small in SMALL_WORDS) small
			else small.replaceRange(first, first + 1, word.substring(first, first + 1))
		}.joinToString(" ")
	}

	private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }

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
		private const val BASE = "https://api.tfl.gov.uk"
		private val MODES = listOf("tube", "dlr", "overground", "elizabeth-line", "tram", Leg.BUS, "national-rail", "cable-car", "river-bus")
		private const val QUICKEST = "leasttime"
		private const val FEWEST_CHANGES = "leastinterchange"
		const val STATIONS = "NaptanMetroStation,NaptanRailStation"
		const val BUS_STOPS = "NaptanPublicBusCoachTram"
		private const val TIMEOUT_MS = 15000
		/** What the numbers of the posts of bus stops begin with. */
		private const val POST = "490"
		private val LIVE_MODES = setOf(Leg.BUS, "tube", "dlr", "overground", "elizabeth-line", "tram", "river-bus")
		private const val SAME_TRAIN_S = 30
		private const val TIME_PATTERN = "yyyy-MM-dd'T'HH:mm:ss"
		private val LONDON: TimeZone = TimeZone.getTimeZone("Europe/London")

		private val STATION_SUFFIX = Regex(" (Underground|Rail|DLR|Overground|Tram) Station$| Station$| \\(London\\)$")
		private val SPACES = Regex("\\s+")
		/** Some stops of buses have names as if each letter cost something: "Tottenham Ct Rd Stn  / Gt Russell St". */
		private val SHORT_WORD = Regex("\\b(Stn|Ct|Rd|Gt|Sq)\\b")
		private val SHORT_WORDS = mapOf("Stn" to "Station", "Ct" to "Court", "Rd" to "Road", "Gt" to "Great", "Sq" to "Square")
		private val SMALL_WORDS = setOf("and", "of", "the", "at", "to", "for", "in", "on", "via")
		private val IN_LONDON = Regex(", London$", RegexOption.IGNORE_CASE)
		private val LIFTS = Regex("step.free|\\blifts?\\b", RegexOption.IGNORE_CASE)
		/** Words for what upsets a journey, and not only makes it a little longer. */
		private val HARD = Regex("severe delay|suspended|no service|part closure|station closed|will not stop|not stopping", RegexOption.IGNORE_CASE)
		private const val LONGEST_HEAD = 60

		/** "Charing Cross Underground Station" as people say it: "Charing Cross". */
		fun shortName(name: String): String = name.replace(SPACES, " ").trim()
			.replace(SHORT_WORD) { SHORT_WORDS.getValue(it.value) }.replace(STATION_SUFFIX, "")

		/** With the key the release build got from its TFL_APP_KEY secret, if any. */
		fun forApp(context: Context): Tfl = Tfl(context.getString(R.string.mine_tfl_key).trim().ifEmpty { null })

		/** Where TfL plans journeys: Greater London and the lines running out of it. Of the rest of the country it knows nothing. */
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

	const val WALK = 0xFF80868B.toInt()
	private const val OTHER = 0xFF3C4043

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
