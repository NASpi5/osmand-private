package net.osmand.plus.mine.transit

import android.content.Context
import android.os.SystemClock
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.mine.patience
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

/** A TfL stop or station. */
class StopPoint(
	val id: String,
	val name: String,
	/** A bus stop's letter, like "Stop K". */
	val indicator: String?,
	val type: String,
	val distance: Double,
	val lines: List<StopLine>,
	val place: LatLon? = null
)

/** A line that calls at a stop, as TfL names it: "Victoria", "Thameslink", "N73". */
class StopLine(val id: String, val name: String, val mode: String, val color: Int = TflColors.of(id, mode)) {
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
	val at: Date,
	/** The stop that it is due at. */
	val stopId: String,
	val stopName: String,
	/** The number that it has today, which another line can have in use as well; null if it has none, as on the DLR. */
	val vehicle: String?,
	/** Null where it ends. */
	val direction: String?,
	val destinationId: String?,
	/** Where it is now: "Between Seven Sisters and Finsbury Park". Only the Tube says that. */
	val whereabouts: String?
) {
	/** Where it goes as Google says it: the branch when the line splits, the end of the line otherwise. */
	val heading: String
		get() = if (towards.contains(" via ")) towards else Tfl.shortName(destination).ifEmpty { towards }

	/** Nobody can ride on from there. The Circle line passes the station where it ends once before. */
	val endsHere: Boolean
		get() = direction == null && (destinationId == stopId || destination.isNotEmpty() && Tfl.shortName(destination) == Tfl.shortName(stopName))
}

/** A train at a station, by the timetable and as it really comes. TfL has that of three companies only: see [Tfl.TIMETABLED]. */
class TimetabledTrain(val destination: String, val destinationId: String?, val platform: String?, val arrival: Date?, val departure: Date?,
	val planned: Date?, val isCancelled: Boolean)

/** The ways that a line takes in one direction. */
class LineRoutes(
	/** All stops of all its ways, by their ids. */
	val stops: Map<String, Stop>,
	/** The ids of the stops of each way in their order. */
	val ways: List<List<String>>,
	/** The streets that the buses take. For trains they have a point for each station and no more. */
	val lines: List<List<LatLon>>,
	/** What TfL calls each of the ways: "Edgware &harr; Morden via Bank". */
	val names: List<String> = emptyList()
) {
	/** By what the names of the stops are compared, see [stationKey]. */
	val keys: Map<String, String> by lazy { stops.mapValues { stationKey(it.value.name) } }

	/** The streets that a bus takes, from the first of these [places] to the last. */
	fun streets(places: List<LatLon>): List<LatLon> {
		if (places.size < 2) {
			return places
		}
		val ends = listOf(places.first(), places.last())
		val (line, _) = lines.map { it to LinePlaces(it).find(ends).sumOf { spot -> spot.metres } }.minByOrNull { it.second }
			?.takeIf { it.second < OFF_LINE_M } ?: return places
		val along = LinePlaces(line)
		val spots = along.find(places)
		return along.part(spots.first(), spots.last())
	}

	private companion object {
		const val OFF_LINE_M = 300.0
	}
}

/** How a line runs: nothing in [notices] if it does as it should. */
class LineState(val id: String, val name: String, val mode: String, val notices: List<Notice>)

/**
 * TfL's Unified API, called from the phone. Without a key it allows about 50 requests a minute. Nothing is sent unless it [mayAsk]. [onAnswer] hears of each answer whether it was
 * a refusal, and says whether that is about whoever asks, and not about the question: see [AddressRefusedException].
 */
class Tfl(private val appKey: String?, private val mayAsk: () -> Boolean = { true }, private val onAnswer: (Boolean) -> Boolean = { it }) : JourneySource {

	override val stops: StopSource get() = lineStops

	/** The same with what it knows of whole lines. */
	internal val lineStops by lazy { TflStops(this) }

	override fun covers(place: LatLon): Boolean = Companion.covers(place)

	@Throws(IOException::class)
	override fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, isWanted: () -> Boolean): List<Journey> =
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

	override fun departures(ride: Leg): List<Departure>? = stops.departures(ride.atStop())

	/** What is due at a stop of that line. */
	@Throws(IOException::class)
	fun arrivals(line: String, stop: String, direction: String?): List<Arrival> =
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
				o.optDouble("distance", Double.MAX_VALUE), parseLines(o), placeOf(o))
		}.sortedBy { it.distance }
	}

	/** Which bus stop has that number on its post, as the map has it too; null if it is none of TfL's. The answer says where to find it, and that is all it takes. */
	@Throws(IOException::class)
	fun stopWith(code: String): String? {
		val connection = open("$BASE/StopPoint/Sms/${encoded(code)}" + key('?'))
		connection.instanceFollowRedirects = false
		val found = connection.responseCode / 100
		(if (found < 4) connection.inputStream else connection.errorStream)?.use { it.readBytes() }
		return connection.getHeaderField("Location")?.takeIf { found == 3 }?.substringAfterLast('/')?.substringBefore('?')?.ifEmpty { null }
	}

	/** What is due at a stop or station, soonest first. */
	@Throws(IOException::class)
	fun arrivals(stopId: String): List<Arrival> = parseArrivals("$BASE/StopPoint/${encoded(stopId)}/Arrivals" + key('?'))

	/** Where that bus or train is due on the rest of its way, or in the next half hour of it. */
	@Throws(IOException::class)
	fun vehicle(number: String): List<Arrival> = parseArrivals("$BASE/Vehicle/${encoded(number)}/Arrivals" + key('?'))

	private fun parseArrivals(url: String): List<Arrival> {
		val array = json { JSONArray(get(url)) }
		val now = System.currentTimeMillis()
		val format = worldTime()
		return objects(array).mapNotNull { o ->
			val line = text(o, "lineName").ifEmpty { text(o, "lineId") }
			if (line.isEmpty()) null
			else Arrival(
				lineId = text(o, "lineId").ifEmpty { null },
				lineName = line,
				mode = text(o, "modeName"),
				destination = text(o, "destinationName"),
				towards = text(o, "towards"),
				platform = platformOf(o),
				at = parseTime(text(o, "expectedArrival"), format) ?: Date(now + o.optInt("timeToStation") * 1000L),
				stopId = text(o, "naptanId"),
				stopName = text(o, "stationName"),
				vehicle = text(o, "vehicleId").takeIf { number -> number.any { it != '0' } },
				direction = text(o, "direction").ifEmpty { null },
				destinationId = text(o, "destinationNaptanId").ifEmpty { null },
				whereabouts = text(o, "currentLocation").replace(SPACES, " ").trim().ifEmpty { null })
		}.sortedBy { it.at }
	}

	/** River buses have the way that they go there. */
	private fun platformOf(o: JSONObject): String? = text(o, "platformName").trim().takeIf { it.isNotEmpty() && it !in NO_PLATFORMS }

	/** The trains of a line of [TIMETABLED] at a station in the next two hours. */
	@Throws(IOException::class)
	fun timetabled(stop: String, line: String): List<TimetabledTrain> {
		val array = json { JSONArray(get("$BASE/StopPoint/${encoded(stop)}/ArrivalDepartures?lineIds=${encoded(line)}" + key('&'))) }
		val format = worldTime()
		return objects(array).map { o ->
			TimetabledTrain(text(o, "destinationName"), text(o, "destinationNaptanId").ifEmpty { null }, platformOf(o),
				parseTime(text(o, "estimatedTimeOfArrival"), format), parseTime(text(o, "estimatedTimeOfDeparture"), format),
				parseTime(text(o, "scheduledTimeOfDeparture"), format), text(o, "departureStatus") in NOT_THERE)
		}
	}

	@Throws(IOException::class)
	fun routes(line: String, direction: String): LineRoutes = json {
		val o = JSONObject(get("$BASE/Line/${encoded(line)}/Route/Sequence/${encoded(direction)}?serviceTypes=Regular,Night&excludeCrowding=true" + key('&')))
		val stops = HashMap<String, Stop>()
		// The stations are not all of them, nor are those of the parts of the line
		val points = objects(o.optJSONArray("stopPointSequences")).flatMap { objects(it.optJSONArray("stopPoint")) } + objects(o.optJSONArray("stations"))
		for (point in points) {
			val id = text(point, "id")
			if (id.isNotEmpty() && id !in stops) {
				stops[id] = Stop(shortName(text(point, "name")).replace(OF_LINE, ""), placeOf(point), id, platform = letterOf(text(point, "stopLetter")))
			}
		}
		val ways = objects(o.optJSONArray("orderedLineRoutes"))
		LineRoutes(stops, ways.map { texts(it.optJSONArray("naptanIds")) },
			texts(o.optJSONArray("lineStrings")).map { line -> parseLine(JSONArray(line).optJSONArray(0)) }.filter { it.size > 1 }, ways.map { text(it, "name") })
	}

	/**
	 * How many minutes after [stop] the line is at each of those behind it by the timetable, if it goes [to] there: a table for each
	 * of the ways it takes, by the ids of the stops.
	 */
	@Throws(IOException::class)
	fun timetable(line: String, stop: String, to: String): List<Map<String, Double>> = json {
		val o = JSONObject(get("$BASE/Line/${encoded(line)}/Timetable/${encoded(stop)}/to/${encoded(to)}" + key('?')))
		objects(o.optJSONObject("timetable")?.optJSONArray("routes")).flatMap { objects(it.optJSONArray("stationIntervals")) }.map { way ->
			val minutes = hashMapOf(stop to 0.0)
			for (stretch in objects(way.optJSONArray("intervals"))) {
				// A station comes twice, once for the train that comes and once for the one that goes
				val id = text(stretch, "stopId")
				if (id !in minutes) {
					minutes[id] = stretch.optDouble("timeToArrival", 0.0)
				}
			}
			minutes
		}
	}

	/**
	 * The tracks that the trains of a line take from one of its stations to another: a journey there by that line alone has them, the
	 * line's own answer has only the stations. [names]: what stations it has to call at, as [stationKey] has them. Empty if it finds none.
	 */
	@Throws(IOException::class)
	fun track(line: String, mode: String, from: String, to: String, names: Set<String>, at: Date): List<LatLon> {
		val url = "$BASE/Journey/JourneyResults/${encoded(from)}/to/${encoded(to)}?mode=${encoded(mode)}&journeyPreference=$FEWEST_CHANGES" +
			"&timeIs=Departing&date=${londonTime("yyyyMMdd", at)}&time=${londonTime("HHmm", at)}" + key('&')
		val journeys = json { JSONObject(get(url)).optJSONArray("journeys") } ?: return emptyList()
		return objects(journeys).mapNotNull { parseJourney(it, false) }.flatMap { it.legs }.filter { it.lineId == line && it.path.size > 1 }
			.map { leg -> leg to names.count { name -> stationKey(leg.from.name) == name || leg.stops.any { stationKey(it.name) == name } } }
			.maxByOrNull { it.second }?.takeIf { it.second >= names.size * SAME_WAY }?.first?.path.orEmpty()
	}

	/** How each of [lines] runs. */
	@Throws(IOException::class)
	fun states(lines: List<String>): List<LineState> = states("Line/${lines.joinToString(",") { encoded(it) }}/Status")

	/** How all lines run but the buses. */
	@Throws(IOException::class)
	fun states(): List<LineState> = states("Line/Mode/${STATED.joinToString(",")}/Status")

	private fun states(question: String): List<LineState> = json {
		val array = JSONArray(get("$BASE/$question" + key('?')))
		objects(array).map { line ->
			val name = lineTitle(text(line, "name"), text(line, "modeName"))
			LineState(text(line, "id"), text(line, "name"), text(line, "modeName"), objects(line.optJSONArray("lineStatuses")).mapNotNull { state ->
				val reason = text(state, "reason").replace(SPACES, " ").trim()
				val weight = when (state.optInt("statusSeverity", GOOD_SERVICE)) {
					in CLOSED -> Notice.Weight.SEVERE
					in WORSE -> Notice.Weight.WARNING
					GOOD_SERVICE, NO_ISSUES -> null
					else -> Notice.Weight.WORD
				}
				// "VICTORIA LINE: Minor delays between ..."
				weight?.let { Notice("$name: ${sentence(text(state, "statusSeverityDescription"))}", reason.substringAfter(": ").replaceFirstChar(Char::uppercaseChar), it) }
			}.distinctBy { it.text })
		}
	}

	/** "Part Closure" is "Part closure". */
	private fun sentence(text: String): String = text.take(1) + text.drop(1).lowercase(Locale.UK)

	/** What is the matter with stops: that one is closed, or that nothing calls there today. */
	@Throws(IOException::class)
	fun disruptions(stops: List<String>): List<Notice> {
		val array = json { JSONArray(get("$BASE/StopPoint/${stops.joinToString(",") { encoded(it) }}/Disruption" + key('?'))) }
		return objects(array).mapNotNull { o -> notice(text(o, "description"), isWord = false, isStepFree = false) }.distinctBy { it.text }
	}

	private inline fun <T> json(parse: () -> T): T = try {
		parse()
	} catch (e: JSONException) {
		throw IOException(e)
	}

	private fun key(separator: Char): String =
		if (appKey.isNullOrEmpty()) "" else separator + "app_key=" + encoded(appKey)

	private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")

	/** To a metre: nobody has to know more. */
	private fun coordinate(value: Double): String = String.format(Locale.US, "%.5f", value)

	private fun point(latLon: LatLon): String = "${coordinate(latLon.latitude)},${coordinate(latLon.longitude)}"

	private fun get(url: String): String = try {
		ask(url)
	} catch (e: SourceException) {
		if (e is AddressRefusedException || e.code < HttpURLConnection.HTTP_INTERNAL_ERROR && e.code != HttpURLConnection.HTTP_FORBIDDEN) {
			throw e
		}
		// Now and then it is not there for a moment
		SystemClock.sleep(AGAIN_MS)
		ask(url)
	}

	private fun open(url: String): HttpURLConnection {
		if (!mayAsk()) {
			throw IOException("TfL is off")
		}
		return (URL(url).openConnection() as HttpURLConnection).apply {
			connectTimeout = patience(TIMEOUT_MS)
			readTimeout = patience(TIMEOUT_MS)
			setRequestProperty("Accept", "application/json")
		}
	}

	private fun ask(url: String): String {
		val connection = open(url)
		val code = connection.responseCode
		val isTurnedAway = onAnswer(code == HttpURLConnection.HTTP_FORBIDDEN)
		// Read to its end, and not cut off, it serves the next question as well: that one need not greet the server anew
		if (code != HttpURLConnection.HTTP_OK) {
			connection.errorStream?.use { it.readBytes() }
			throw if (isTurnedAway) AddressRefusedException(code) else SourceException(code)
		}
		return connection.inputStream.bufferedReader().use { it.readText() }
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
		return LegEnd(
			name = shortName(name),
			stopId = id.ifEmpty { null },
			// "->N" tells which way the bus goes, for a stop without a letter
			platform = if (post.startsWith(POST)) letterOf(letter) else null,
			at = at,
			planned = timetable,
			// TfL does not say so, but only a time that is known live differs from the timetable
			isLive = timetable != null && timetable != at,
			zone = LONDON,
			place = stop?.let(::placeOf),
			address = if (id.isEmpty() && letter.isEmpty()) tidied(name.replace(IN_LONDON, "")).ifEmpty { null } else null)
	}

	private fun letterOf(letter: String): String? = letter.takeIf { it.isNotEmpty() && it.length <= 2 && it[0].isLetter() }?.let { "Stop $it" }

	/**
	 * TfL also calls a leg disrupted for a word on where the lifts are, or if one of them is out of order. That is for those who asked
	 * for a way without steps.
	 */
	private fun parseNotices(leg: JSONObject, isStepFree: Boolean): List<Notice> =
		objects(leg.optJSONArray("disruptions")).mapNotNull { notice(text(it, "description"), text(it, "category") == "Information", isStepFree) }

	private fun notice(description: String, isWord: Boolean, isStepFree: Boolean): Notice? {
		val text = description.replace(SPACES, " ").trim()
		if (text.isEmpty() || (isWord || LIFTS.containsMatchIn(text)) && !isStepFree) {
			return null
		}
		// "BANK AND MONUMENT STATIONS: From Monday ..."
		val head = text.substringBefore(": ", "").takeIf { it.length in 1..LONGEST_HEAD && ". " !in it }
		return Notice(head?.let(::tidied), if (head == null) text else text.substring(head.length + 2),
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

	private fun texts(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).mapNotNull { i -> array?.optString(i)?.ifEmpty { null } }

	private fun placeOf(o: JSONObject): LatLon? {
		val latitude = o.optDouble("lat")
		val longitude = o.optDouble("lon")
		return if (latitude.isNaN() || longitude.isNaN()) null else LatLon(latitude, longitude)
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
		return try {
			parseLine(JSONArray(text))
		} catch (e: JSONException) {
			emptyList()
		}
	}

	private fun parseLine(array: JSONArray?): List<LatLon> {
		val points = ArrayList<LatLon>(array?.length() ?: return emptyList())
		for (i in 0 until array.length()) {
			val pair = array.optJSONArray(i) ?: continue
			val a = pair.optDouble(0)
			val b = pair.optDouble(1)
			if (a.isNaN() || b.isNaN()) {
				continue
			}
			// Of a journey the latitude comes first, of a line the longitude. Around London it is far smaller
			points.add(if (abs(a) < abs(b)) LatLon(b, a) else LatLon(a, b))
		}
		return points
	}

	private fun londonTime(pattern: String, date: Date): String {
		val format = SimpleDateFormat(pattern, Locale.US)
		format.timeZone = LONDON
		return format.format(date)
	}

	/** Of a journey: by London's clocks. */
	private fun parseTime(text: String): Date? = parseTime(text, SimpleDateFormat(TIME_PATTERN, Locale.US).apply { timeZone = LONDON })

	private fun parseTime(text: String, format: SimpleDateFormat): Date? = try {
		if (text.isEmpty()) null else format.parse(text)
	} catch (e: ParseException) {
		null
	}

	/** Of what is due: "2026-12-29T07:35:00Z". */
	private fun worldTime() = SimpleDateFormat("$TIME_PATTERN'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

	companion object {
		private const val BASE = "https://api.tfl.gov.uk"
		private val MODES = listOf("tube", "dlr", "overground", "elizabeth-line", "tram", Leg.BUS, "national-rail", "cable-car", "river-bus")
		/** The lines of these are few enough to be looked at together. */
		private val STATED = listOf("tube", "elizabeth-line", "overground", "dlr", "tram")
		private const val QUICKEST = "leasttime"
		private const val FEWEST_CHANGES = "leastinterchange"
		const val STATIONS = "NaptanMetroStation,NaptanRailStation"
		const val BUS_STOPS = "NaptanPublicBusCoachTram"
		const val PIERS = "NaptanFerryPort"
		const val RIVER_BUS = "river-bus"
		private const val TIMEOUT_MS = 15000
		private const val AGAIN_MS = 500L
		/** What the numbers of the posts of bus stops begin with. */
		private const val POST = "490"
		/** Of these it knows where they are. National Rail tells it nothing of the kind. */
		val LIVE_MODES = setOf(Leg.BUS, "tube", "dlr", "overground", "elizabeth-line", "tram", "river-bus")
		const val THAMESLINK = "thameslink"
		/** It tells where the trains of this one are for an hour and more, and has no timetable of it. */
		const val ELIZABETH = "elizabeth"
		/** What it calls the heading of a train that does not say yet where it goes. */
		const val UNSURE = "Check Front of Train"
		/** The lines of which it also knows when they should leave: the Elizabeth line, the Overground, Thameslink. */
		val TIMETABLED = setOf(ELIZABETH, "liberty", "lioness", "mildmay", "suffragette", "weaver", "windrush", THAMESLINK)
		private const val TIME_PATTERN = "yyyy-MM-dd'T'HH:mm:ss"
		val LONDON: TimeZone = TimeZone.getTimeZone("Europe/London")
		private val NO_PLATFORMS = setOf("null", "inbound", "outbound", "Platform Unknown", "Unknown")
		private val NOT_THERE = setOf("Cancelled", "NotStoppingAtStation")
		/** So much of a train's stations another has to call at to take the same way. The Northern line's two ways have four of five in common. */
		private const val SAME_WAY = 0.9

		/** How it numbers what is the matter with a line: closed or suspended, late or in parts not there, and as it should be. */
		private val CLOSED = setOf(1, 2, 3, 4, 5, 6, 16)
		private val WORSE = setOf(7, 8, 9, 11, 14, 15, 17)
		private const val GOOD_SERVICE = 10
		private const val NO_ISSUES = 18

		private val STATION_SUFFIX = Regex(" (Underground|Rail|DLR|Overground|Tram) Station$| Station$| \\(London\\)$|-Underground$")
		/** Two stations have one name, and the line that one is on tells which of them it is. */
		private val OF_LINE = Regex(" \\((H&C|Dist&Picc|Circle|Central|Bakerloo)( Line)?\\)$")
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
		fun forApp(context: Context, mayAsk: () -> Boolean, onAnswer: (Boolean) -> Boolean): Tfl =
			Tfl(context.getString(R.string.mine_tfl_key).trim().ifEmpty { null }, mayAsk, onAnswer)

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
