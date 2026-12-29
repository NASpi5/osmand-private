package net.osmand.plus.mine.transit

import org.json.JSONObject
import java.util.Calendar
import java.util.Date

/** The board of a railway station. */
class RailBoard(val trains: List<RailTrain>, val notices: List<Notice>)

/** A train as the board of a station has it, or the bus that goes in its place. */
data class RailTrain(
	/** Who runs it: "South Western Railway". */
	val company: String,
	val isBus: Boolean,
	/** "Dartford via Bexleyheath". All its ends for one that is parted on the way: "Portsmouth Harbour & Bognor Regis". */
	val towards: String,
	/** The stations where it ends, by their letters. */
	val ends: List<String>,
	val departure: Departure,
	/** Where it calls after that, for each of its ends. Empty where only the board was asked for. */
	val ways: List<List<Stop>>,
	/** Why it is late or does not come, where that is told. */
	val reason: String?,
	val coaches: Int
) {
	/** Its way to that station, or if it does not call there that to its first end. */
	fun way(to: String?): List<Stop> = ways.firstOrNull { way -> way.any { it.id == to } } ?: ways.firstOrNull().orEmpty()

	fun callsAt(code: String): Boolean = ways.any { way -> way.any { it.id == code } }

	/** Where the coaches go that are not on this [way] to its end. */
	fun partsBeside(way: List<Stop>): List<RunPart> = ways.filter { it !== way }.map { other ->
		RunPart(way.zip(other).takeWhile { (a, b) -> a.id == b.id }.lastOrNull()?.first?.name, other.last().name)
	}
}

/** Reads what National Rail answers. Its boards have times without a day, and words in place of some of them. */
internal class RailReader(private val stations: RailStations) {

	fun read(o: JSONObject, now: Long): RailBoard {
		val trains = objects(o, "trainServices").mapNotNull { parseTrain(it, false, now) } + objects(o, "busServices").mapNotNull { parseTrain(it, true, now) }
		return RailBoard(trains.sortedBy { it.departure.at }, objects(o, "nrccMessages").mapNotNull { parseMessage(text(it, "Value")) })
	}

	private fun parseTrain(o: JSONObject, isBus: Boolean, now: Long): RailTrain? {
		val planned = near(text(o, "std"), now) ?: return null
		// One that is cut short or sent elsewhere has both
		val ends = objects(o, "currentDestinations").ifEmpty { objects(o, "destination") }
		val company = text(o, "operator")
		val expected = text(o, "etd")
		val at = near(expected, planned.time)
		val isCancelled = o.optBoolean("isCancelled") || isWord(expected, CANCELLED)
		val isHeld = !isCancelled && isWord(expected, DELAYED)
		val towards = ends.joinToString(" & ") { end -> listOf(text(end, "locationName"), text(end, "via")).filter { it.isNotEmpty() }.joinToString(" ") }
		val codes = ends.map { text(it, "crs") }.filter { it.isNotEmpty() }
		val punctuality = when {
			isCancelled -> Punctuality.PLANNED
			isHeld -> Punctuality.LATE
			at != null -> Punctuality.of(at, planned)
			isWord(expected, ON_TIME) -> Punctuality.ON_TIME
			else -> Punctuality.PLANNED
		}
		// Its own number is another one at each station, and the end can be another one than an hour ago: this one stays what it is
		val run = "${text(o, "std")}/${objects(o, "destination").joinToString("+") { text(it, "crs") }}/$company"
		val platform = if (isBus) INSTEAD else text(o, "platform").ifEmpty { null }?.let { "Platform $it" }
		val departure = Departure(if (isCancelled) planned else at ?: planned, punctuality, platform, planned, run, towards = towards.ifEmpty { null }, isCancelled = isCancelled, isHeld = isHeld)
		val lists = objects(o, "subsequentCallingPoints").filter { !it.optBoolean("assocIsCancelled") }.map { parseStops(objects(it, "callingPoint"), planned) }.filter { it.isNotEmpty() }
		return RailTrain(company, isBus, towards, codes, departure, lists.mapIndexed { index, stops -> if (index == 0) stops else whole(lists.first(), stops) },
			(if (isCancelled) text(o, "cancelReason") else text(o, "delayReason")).ifEmpty { null }, o.optInt("length"))
	}

	/** Each time is the next one after that of the stop before: a train can be under way at midnight. */
	private fun parseStops(points: List<JSONObject>, from: Date): List<Stop> {
		var last = from.time
		return points.map { o ->
			val planned = near(text(o, "st"), last)
			last = planned?.time ?: last
			// Where it has been already, it is told when that was
			val told = text(o, "at").ifEmpty { text(o, "et") }
			val at = near(told, last)
			val isCancelled = o.optBoolean("isCancelled") || isWord(told, CANCELLED)
			val code = text(o, "crs")
			Stop(text(o, "locationName"), stations[code]?.place, code.ifEmpty { null }, at ?: planned, planned, isLive = !isCancelled && (at != null || isWord(told, ON_TIME)),
				isCancelled = isCancelled, isHeld = !isCancelled && isWord(told, DELAYED))
		}
	}

	/** The way of a part that is taken off on the way: up to there it is that of the train. */
	private fun whole(main: List<Stop>, part: List<Stop>): List<Stop> {
		val from = main.indexOfFirst { it.id == part.first().id }
		val begins = part.first().planned
		return (if (from >= 0) main.take(from) else main.takeWhile { stop -> stop.planned.let { it != null && begins != null && it < begins } }) + part
	}

	/** "09:05" by the clocks of Britain, on the day that is nearest to [at]. A star behind it says that it is not sure. */
	private fun near(clock: String, at: Long): Date? {
		val (hour, minute) = CLOCK.matchEntire(clock.trim())?.destructured ?: return null
		val calendar = Calendar.getInstance(Tfl.LONDON)
		calendar.timeInMillis = at
		calendar.set(Calendar.HOUR_OF_DAY, hour.toInt())
		calendar.set(Calendar.MINUTE, minute.toInt())
		calendar.set(Calendar.SECOND, 0)
		calendar.set(Calendar.MILLISECOND, 0)
		val apart = calendar.timeInMillis - at
		if (apart > HALF_DAY_MS) {
			calendar.add(Calendar.DAY_OF_YEAR, -1)
		} else if (apart < -HALF_DAY_MS) {
			calendar.add(Calendar.DAY_OF_YEAR, 1)
		}
		return calendar.time
	}

	/** What the station has to say, a piece of a web page: "<p>Disruption between ...". */
	private fun parseMessage(html: String): Notice? {
		val link = LINK.find(html)?.groupValues?.get(1)
		var text = html.replace(TAG, " ")
		for ((name, letter) in LETTERS) {
			text = text.replace(name, letter)
		}
		text = text.replace(MORE, "").replace(SPACES, " ").replace(" .", ".").trim()
		return if (text.isEmpty()) null else Notice(null, text, if (HARD.containsMatchIn(text)) Notice.Weight.WARNING else Notice.Weight.WORD, link)
	}

	private fun isWord(text: String, word: String): Boolean = text.trim().equals(word, ignoreCase = true)

	/** Android's optString turns a JSON null into "null". */
	private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name)

	private fun objects(o: JSONObject, name: String): List<JSONObject> = o.optJSONArray(name).let { array -> (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) } }

	private companion object {
		const val ON_TIME = "On time"
		const val DELAYED = "Delayed"
		const val CANCELLED = "Cancelled"
		/** Such a bus has no platform, and that it is one has to be said. */
		const val INSTEAD = "Replacement bus"
		const val HALF_DAY_MS = 12 * 3600_000L
		val CLOCK = Regex("(\\d{1,2}):?(\\d{2})\\*?")
		val TAG = Regex("<[^>]*>")
		val LINK = Regex("href\\s*=\\s*[\"'](https://[^\"']+)[\"']", RegexOption.IGNORE_CASE)
		val SPACES = Regex("\\s+")
		val LETTERS = listOf("&nbsp;" to " ", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">", "&amp;" to "&")
		/** The link says that. */
		val MORE = Regex("(More|Further|Latest) (details|information|info) (can be found|is available|are available)[^.]*\\.?", RegexOption.IGNORE_CASE)
		/** Words for what upsets a trip, and not only is good to know. */
		val HARD = Regex("disrupt|delay|cancel|no (train )?service|suspend|strike|industrial action|blocked|closed|not (call|stop)|severe|do not travel", RegexOption.IGNORE_CASE)
	}
}
