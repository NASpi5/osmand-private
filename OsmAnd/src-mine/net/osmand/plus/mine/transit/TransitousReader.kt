package net.osmand.plus.mine.transit

import android.graphics.Color
import net.osmand.data.LatLon
import org.json.JSONArray
import org.json.JSONObject
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Reads what [Transitous] answers: journeys, trips from end to end, and what leaves its stops. */
internal class TransitousReader {

	/** [isUnsure]: it is to be without steps, and nothing is known of the vehicles. Null if there is a change that cannot be made then. */
	fun parseJourney(o: JSONObject, isUnsure: Boolean, isStepFree: Boolean): Journey? {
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

	fun parseLeg(o: JSONObject, isStepFree: Boolean): Leg? {
		val mode = MODES[text(o, "mode")] ?: OTHER
		val isWalk = mode == Leg.WALKING || mode == Leg.DRIVE
		val from = parseEnd(o, "from", "startTime", "scheduledStartTime") ?: return null
		val to = parseEnd(o, "to", "endTime", "scheduledEndTime") ?: return null
		val name = if (isWalk) null else lineName(o, mode)
		return Leg(
			mode = mode,
			lineId = text(o, "routeId").ifEmpty { null },
			lineName = name,
			color = if (mode == Leg.DRIVE) LINE_COLOUR else if (name == null) TflColors.WALK else parseColour(text(o, "routeColor")) ?: colourOf(name, mode),
			towards = text(o, "headsign").ifEmpty { null },
			direction = text(o, "directionId").ifEmpty { null },
			from = from,
			to = to,
			stops = if (isWalk) emptyList() else objects(o.optJSONArray("intermediateStops")).map { parseStop(it, isLive = o.optBoolean("realTime")) } +
				Stop(to.name, to.place, to.stopId, to.at, to.planned, to.isLive, to.platform),
			metres = if (isWalk) o.optDouble("distance", 0.0).toInt() else 0,
			path = o.optJSONObject("legGeometry")?.let { decode(text(it, "points"), it.optInt("precision", 6)) }.orEmpty(),
			notices = if (isWalk) emptyList() else parseNotices(o, isStepFree),
			company = if (isWalk) null else text(o, "agencyName").ifEmpty { null },
			run = text(o, "tripId").ifEmpty { null },
			isCancelled = !isWalk && o.optBoolean("cancelled"))
	}

	private fun parseStop(o: JSONObject, isLive: Boolean) = Stop(name(o), placeOf(o), text(o, "stopId").ifEmpty { null },
		parse(text(o, "departure").ifEmpty { text(o, "arrival") }), parse(text(o, "scheduledDeparture").ifEmpty { text(o, "scheduledArrival") }), isLive,
		platformOf(o), o.optBoolean("cancelled"))

	/** Of the ride, and of the two stops where one gets on and off. */
	private fun parseNotices(leg: JSONObject, isStepFree: Boolean): List<Notice> {
		val cancelled = if (leg.optBoolean("cancelled")) listOf(Notice.cancelled(null)) else emptyList()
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
			platform = stop?.let(::platformOf),
			at = at,
			planned = parse(text(leg, planned)),
			isLive = leg.optBoolean("realTime"),
			zone = zoneOf(stop),
			place = stop?.let(::placeOf))
	}

	/** What leaves a stop. [train]: what tells it from the others of its line, in more than one operator's timetable; null if nothing does. */
	class StopTime(val line: LineAtStop, val departure: Departure, val train: String?)

	/** Each with its line and with the platform or the side of the road that it leaves from. */
	fun parseStopTime(o: JSONObject): StopTime? {
		val stop = o.optJSONObject("place") ?: return null
		val at = parse(text(stop, "departure")) ?: return null
		val mode = MODES[text(o, "mode")] ?: OTHER
		val name = lineName(o, mode)
		val planned = parse(text(stop, "scheduledDeparture"))
		val platform = platformOf(stop)
		val line = LineAtStop(mode, text(o, "routeId").ifEmpty { null }, name, parseColour(text(o, "routeColor")) ?: colourOf(name, mode),
			text(o, "headsign").ifEmpty { null }, text(o, "directionId").ifEmpty { null },
			Stop(name(stop), placeOf(stop), text(stop, "stopId").ifEmpty { null }, platform = platform), zoneOf(stop))
		val number = text(o, "tripShortName")
		return StopTime(line, Departure(at, if (o.optBoolean("realTime")) Punctuality.of(at, planned) else Punctuality.PLANNED, platform, planned,
			text(o, "tripId").ifEmpty { null }, isCancelled = o.optBoolean("cancelled") || o.optBoolean("tripCancelled") || stop.optBoolean("cancelled")),
			if (mode == RAIL && number.isNotEmpty()) "$name/$number/${(planned ?: at).time}" else null)
	}

	private fun platformOf(stop: JSONObject): String? = text(stop, "track").ifEmpty { null }?.let { "Platform $it" }

	private fun zoneOf(stop: JSONObject?): TimeZone = stop?.let { text(it, "tz") }?.ifEmpty { null }?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()

	/** "Deansgate-Castlefield (Manchester Metrolink)" is there to tell it from the railway's station. The line does that. */
	private fun name(stop: JSONObject): String = text(stop, "name").replace(IN_BRACKETS, "")

	/** Android's optString turns a JSON null into "null". */
	fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name)

	fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }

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

	private fun parse(text: String): Date? = try {
		if (text.isEmpty()) null else SimpleDateFormat(ANSWERED, Locale.US).parse(text)
	} catch (e: ParseException) {
		null
	}

	private companion object {
		private const val ANSWERED = "yyyy-MM-dd'T'HH:mm:ssXXX"
		/** The pace of a wheelchair: the walks that it works out itself have 0.5 to 0.8. */
		private const val WHEELCHAIR_M_S = 0.7
		private val HARMLESS = setOf("NO_EFFECT", "ADDITIONAL_SERVICE")

		private const val RAIL = "national-rail"
		private const val OTHER = "bus"
		/** Its names for them, and TfL's, by which the rest of the app knows them. */
		private val MODES = mapOf("WALK" to Leg.WALKING, "BIKE" to Leg.CYCLE, "CAR" to Leg.DRIVE, "CAR_DROPOFF" to Leg.DRIVE, "BUS" to Leg.BUS, "COACH" to "coach",
			"TRAM" to "tram", "SUBWAY" to "tube", "SUBURBAN" to RAIL, "RAIL" to RAIL, "REGIONAL_RAIL" to RAIL, "REGIONAL_FAST_RAIL" to RAIL, "LONG_DISTANCE" to RAIL,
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
