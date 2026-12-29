package net.osmand.plus.mine.transit

import android.content.Context
import android.graphics.Color
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.clientName
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Transitous plans trips outside London: volunteers run it, on the timetables and the live times that the operators of some
 * ninety countries publish. It costs nothing, and wants an app to be open source, to say its name, its version and how to
 * reach its makers, and to send no more than some hundred questions a day.
 *
 * It gets the start and the end of a trip, so it is off until the owner of the phone turns it on: the card of public
 * transport says what is sent, and has the button. The switch is on our settings page too.
 */
class Transitous(private val app: OsmandApplication) : JourneySource {

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	var isOn: Boolean
		get() = preferences.getBoolean(ON, false)
		set(on) = preferences.edit().putBoolean(ON, on).apply()

	/** Of most places somebody has put a timetable there. Where not, it finds no journey. */
	override fun covers(place: LatLon): Boolean = true

	@Throws(IOException::class)
	override fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish): List<Journey> {
		if (!isOn) {
			return emptyList()
		}
		return when (wish.route) {
			// It knows no wish for less walking, but how far one walks at most to the first stop and from the last
			RouteWish.LESS_WALKING -> journeys(from, to, time, wish, SHORT_WALK_S).ifEmpty { journeys(from, to, time, wish, LONGEST_WALK_S) }
			// Then it takes only what the timetable says one gets into without a step, and few timetables say that of anything. Without that the
			// walks are still without steps
			RouteWish.STEP_FREE -> journeys(from, to, time, wish, LONGEST_WALK_S)
				.ifEmpty { journeys(from, to, time, wish, LONGEST_WALK_S, isUnsure = true) }
			else -> journeys(from, to, time, wish, LONGEST_WALK_S)
		}
	}

	private fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, walk: Int, isUnsure: Boolean = false): List<Journey> {
		val address = StringBuilder(preferences.getString(ADDRESS, null) ?: SERVER)
			.append("?fromPlace=").append(point(from)).append("&toPlace=").append(point(to))
			.append("&numItineraries=").append(MOST).append("&maxPreTransitTime=").append(walk)
			.append("&maxPostTransitTime=").append(walk)
		if (wish.rides.isNotEmpty()) {
			address.append("&transitModes=").append(wish.rides.flatMap { it.transitous }.joinToString(","))
		}
		if (wish.route == RouteWish.STEP_FREE) {
			// Where it does not look for the ways between two rides either, it has times for these that only somebody quick on foot can keep
			address.append("&pedestrianProfile=WHEELCHAIR").append(if (isUnsure) "&transferTimeFactor=$SLOW" else "&useRoutedTransfers=true")
		}
		time.at?.let { address.append("&time=").append(format(ASKED, it)).append("&arriveBy=").append(time.arriving) }
		val answer = try {
			JSONObject(get(address.toString()))
		} catch (e: JSONException) {
			throw IOException(e)
		}
		val isStepFree = wish.route == RouteWish.STEP_FREE
		return objects(answer.optJSONArray("itineraries")).mapNotNull { parseJourney(it, isUnsure, isStepFree) }
	}

	/** It gives all it has at once. */
	override fun others(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, known: List<Journey>, count: Int): List<Journey>? = null

	/** They are among the journeys, live where the operator says so: asking again is asking for those. */
	override fun departures(ride: Leg): List<Departure>? = null

	private fun get(address: String): String {
		val connection = URL(address).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = TIMEOUT_MS
			connection.readTimeout = TIMEOUT_MS
			connection.setRequestProperty("Accept", "application/json")
			connection.setRequestProperty("User-Agent", clientName(app))
			val code = connection.responseCode
			if (code != HttpURLConnection.HTTP_OK) {
				throw SourceException(code)
			}
			return connection.inputStream.bufferedReader().use { it.readText() }
		} finally {
			connection.disconnect()
		}
	}

	/** [isUnsure]: it is to be without steps, and nothing is known of the vehicles. Null if there is a change that cannot be made then. */
	private fun parseJourney(o: JSONObject, isUnsure: Boolean, isStepFree: Boolean): Journey? {
		val parts = objects(o.optJSONArray("legs"))
		val legs = parts.map { parseLeg(it, isStepFree) ?: return null }
		val changes = if (isUnsure) (1 until legs.lastIndex).filter { legs[it].isWalk } else emptyList()
		// Without a length: it knows of no way there without steps. And for some the timetable has no more time than somebody quick on foot needs
		if (legs.isEmpty() || changes.any { parts[it].isNull("distance") || isTooQuick(legs[it].metres, legs[it - 1].to.at, legs[it + 1].from.at) }) {
			return null
		}
		// Both platforms are at one spot in the timetable: that says nothing of the way between them
		return Journey(legs, isUnsure = isUnsure && legs.any { !it.isWalk }, isChangeUnsure = changes.any { legs[it].metres == 0 })
	}

	private fun isTooQuick(metres: Int, from: Date, to: Date): Boolean = metres > WHEELCHAIR_M_S * (to.time - from.time) / 1000

	private fun parseLeg(o: JSONObject, isStepFree: Boolean): Leg? {
		val mode = MODES[text(o, "mode")] ?: OTHER
		val isWalk = mode == Leg.WALKING
		val from = parseEnd(o, "from", "startTime", "scheduledStartTime") ?: return null
		val to = parseEnd(o, "to", "endTime", "scheduledEndTime") ?: return null
		val name = if (isWalk) null else lineName(o, mode)
		return Leg(
			mode = mode,
			lineId = text(o, "routeId").ifEmpty { null },
			lineName = name,
			color = if (name == null) TflColors.WALK else parseColour(text(o, "routeColor")) ?: colourOf(name, mode),
			towards = text(o, "headsign").ifEmpty { null },
			direction = text(o, "directionId").ifEmpty { null },
			from = from,
			to = to,
			stops = if (isWalk) emptyList() else objects(o.optJSONArray("intermediateStops")).map { parseStop(it, isLive = o.optBoolean("realTime")) } +
				Stop(to.name, to.place, to.stopId, to.at, to.planned, to.isLive),
			metres = if (isWalk) o.optDouble("distance", 0.0).toInt() else 0,
			path = o.optJSONObject("legGeometry")?.let { decode(text(it, "points"), it.optInt("precision", 6)) }.orEmpty(),
			notices = if (isWalk) emptyList() else parseNotices(o, isStepFree),
			company = if (isWalk) null else text(o, "agencyName").ifEmpty { null },
			run = text(o, "tripId").ifEmpty { null })
	}

	private fun parseStop(o: JSONObject, isLive: Boolean) = Stop(name(o), placeOf(o), text(o, "stopId").ifEmpty { null },
		parse(text(o, "departure").ifEmpty { text(o, "arrival") }), parse(text(o, "scheduledDeparture").ifEmpty { text(o, "scheduledArrival") }), isLive)

	/** Of the ride, and of the two stops where one gets on and off. */
	private fun parseNotices(leg: JSONObject, isStepFree: Boolean): List<Notice> {
		val cancelled = if (leg.optBoolean("cancelled")) listOf(Notice(CANCELLED, "", Notice.Weight.SEVERE)) else emptyList()
		return cancelled + listOfNotNull(leg, leg.optJSONObject("from"), leg.optJSONObject("to")).flatMap { objects(it.optJSONArray("alerts")) }.mapNotNull { o ->
			val title = text(o, "headerText").trim()
			val text = text(o, "descriptionText").trim()
			val effect = text(o, "effect")
			// A lift out of order matters to those who asked for a way without steps
			if (title.isEmpty() && text.isEmpty() || effect == "ACCESSIBILITY_ISSUE" && !isStepFree) {
				return@mapNotNull null
			}
			Notice(title.ifEmpty { null }, text, when {
				text(o, "severityLevel") == "SEVERE" || effect == "NO_SERVICE" -> Notice.Weight.SEVERE
				text(o, "severityLevel") == "INFO" || effect in HARMLESS -> Notice.Weight.WORD
				else -> Notice.Weight.WARNING
			}, text(o, "url").takeIf { it.startsWith("https://") })
		}.distinctBy { it.title to it.text }
	}

	private fun placeOf(stop: JSONObject): LatLon? {
		val latitude = stop.optDouble("lat")
		val longitude = stop.optDouble("lon")
		return if (latitude.isNaN() || longitude.isNaN()) null else LatLon(latitude, longitude)
	}

	/**
	 * The number of a bus, the name of a tram's line. For trains the companies of Britain put a code of theirs there, which is
	 * on no board: "TPE", "NT910400". There the company's name is the line's.
	 */
	private fun lineName(o: JSONObject, mode: String): String {
		val short = text(o, "displayName").ifEmpty { text(o, "routeShortName") }
		val company = text(o, "agencyName")
		val isCode = mode == RAIL && company.isNotEmpty() && (short.isEmpty() || TRAIN_CODE.matches(short) || text(o, "routeLongName") == company)
		return shortLineName(if (isCode) company else short.ifEmpty { text(o, "routeLongName").ifEmpty { company } }, mode)
	}

	private fun parseEnd(leg: JSONObject, end: String, time: String, planned: String): LegEnd? {
		val at = parse(text(leg, time)) ?: return null
		val stop = leg.optJSONObject(end)
		return LegEnd(
			name = stop?.let(::name).orEmpty(),
			stopId = stop?.let { text(it, "stopId") }?.ifEmpty { null },
			platform = stop?.let { text(it, "track") }?.ifEmpty { null }?.let { "Platform $it" },
			at = at,
			planned = parse(text(leg, planned)),
			isLive = leg.optBoolean("realTime"),
			zone = stop?.let { text(it, "tz") }?.ifEmpty { null }?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault(),
			place = stop?.let(::placeOf))
	}

	/** "Deansgate-Castlefield (Manchester Metrolink)" is there to tell it from the railway's station. The line does that. */
	private fun name(stop: JSONObject): String = text(stop, "name").replace(IN_BRACKETS, "")

	/** Android's optString turns a JSON null into "null". */
	private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name)

	private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }

	/** "09a4ec". White, which some give for a line without a colour, is none: it would not be seen on the map. */
	private fun parseColour(text: String): Int? = try {
		if (text.length == 6) Color.parseColor("#$text").takeIf { it != Color.WHITE } else null
	} catch (e: IllegalArgumentException) {
		null
	}

	/** Of a line that comes without one: many are called after theirs, as the trams of Manchester ("Yellow Line"). */
	private fun colourOf(name: String, mode: String): Int {
		val words = name.lowercase(Locale.UK).split(' ')
		return COLOURS[words.first()]?.takeIf { words.size == 1 || words[1] == "line" } ?: if (mode == RAIL) RAIL_COLOUR else LINE_COLOUR
	}

	/** The way of a leg, in few letters as Google's maps write it: each point as the step from the one before. */
	private fun decode(text: String, precision: Int): List<LatLon> {
		val points = ArrayList<LatLon>()
		var unit = 1.0
		repeat(precision) { unit *= 10 }
		var at = 0
		var latitude = 0L
		var longitude = 0L
		fun next(): Long {
			var value = 0L
			var shift = 0
			while (at < text.length) {
				val bits = text[at++].code - 63
				value = value or ((bits and 0x1F).toLong() shl shift)
				shift += 5
				if (bits < 0x20) {
					break
				}
			}
			return if (value and 1L == 0L) value shr 1 else (value shr 1).inv()
		}
		while (at < text.length) {
			latitude += next()
			longitude += next()
			points.add(LatLon(latitude / unit, longitude / unit))
		}
		return points
	}

	private fun point(place: LatLon): String = String.format(Locale.US, "%.5f,%.5f", place.latitude, place.longitude)

	private fun format(pattern: String, at: Date): String =
		SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(at)

	private fun parse(text: String): Date? = try {
		if (text.isEmpty()) null else SimpleDateFormat(ANSWERED, Locale.US).parse(text)
	} catch (e: ParseException) {
		null
	}

	companion object {
		/** Where the wishes of [TransitOptions] are kept too. */
		const val PREFERENCES = "mapsand_transit"
		private const val ON = "transitous"
		/** Another address in place of Transitous' own: only the test writes one, which has a server of its own. */
		private const val ADDRESS = "address"
		private const val SERVER = "https://api.transitous.org/api/v6/plan"
		private const val TIMEOUT_MS = 20_000
		/** Several for each way to go: the later ones are its next departures. */
		private const val MOST = 10
		private const val LONGEST_WALK_S = 1500
		private const val SHORT_WALK_S = 480
		/** So many times as long as it says a change takes is the pace of a wheelchair, as it has that for the first walk and the last. */
		private const val SLOW = 2.5
		/** That pace: the walks that it works out itself have 0.5 to 0.8. */
		private const val WHEELCHAIR_M_S = 0.7
		private const val ASKED = "yyyy-MM-dd'T'HH:mm:ss'Z'"
		private const val ANSWERED = "yyyy-MM-dd'T'HH:mm:ssXXX"
		private const val CANCELLED = "Cancelled"
		private val HARMLESS = setOf("NO_EFFECT", "ADDITIONAL_SERVICE")

		private const val RAIL = "national-rail"
		private const val OTHER = "bus"
		/** Its names for them, and TfL's, by which the rest of the app knows them. */
		private val MODES = mapOf("WALK" to Leg.WALKING, "BIKE" to Leg.CYCLE, "BUS" to Leg.BUS, "COACH" to "coach", "TRAM" to "tram", "SUBWAY" to "tube",
			"SUBURBAN" to RAIL, "RAIL" to RAIL, "REGIONAL_RAIL" to RAIL, "REGIONAL_FAST_RAIL" to RAIL, "LONG_DISTANCE" to RAIL,
			"HIGHSPEED_RAIL" to RAIL, "NIGHT_RAIL" to RAIL, "METRO" to RAIL, "FERRY" to "river-bus", "AERIAL_LIFT" to "cable-car", "CABLE_CAR" to "tram",
			"FUNICULAR" to "tram")
		private const val RAIL_COLOUR = 0xFF3C4043.toInt()
		private const val LINE_COLOUR = 0xFF1B6FE4.toInt()
		private val COLOURS = mapOf("red" to 0xFFD93025, "yellow" to 0xFFFFD300, "green" to 0xFF00843D, "blue" to 0xFF0072CE, "navy" to 0xFF1B2A6B,
			"purple" to 0xFF7B3FA0, "pink" to 0xFFE76BA6, "orange" to 0xFFEE7C0E, "brown" to 0xFF8A5A2B, "silver" to 0xFF9AA0A6,
			"grey" to 0xFF80868B, "gold" to 0xFFC99700, "black" to 0xFF1F1F1F, "teal" to 0xFF00897B).mapValues { it.value.toInt() }
		private val TRAIN_CODE = Regex("[A-Z]{2,4}\\d{4,}")
		private val IN_BRACKETS = Regex(" \\([^)]*\\)$")
	}
}
