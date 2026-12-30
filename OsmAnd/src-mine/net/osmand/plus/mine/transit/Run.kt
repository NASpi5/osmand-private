package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import java.io.IOException
import java.util.TimeZone

/** A line as it leaves a stop in one of its directions. */
class LineAtStop(
	/** See [Leg.mode]. */
	val mode: String,
	val lineId: String?,
	/** Its name, or the number of the bus. */
	val name: String,
	val color: Int,
	/** Where it goes, in the words on the front of the bus or the train. */
	val towards: String?,
	/** Which way along the line that is, in the word that the service knows it by. */
	val direction: String?,
	val stop: Stop,
	/** The clocks there. */
	val zone: TimeZone,
	/** Where one gets off: what does not go there does not count. Null as long as that is open. */
	val until: Stop? = null
) {
	/** What tells it from all else that leaves there. */
	val key: String get() = "$lineId/$name/$towards"
}

/** The line of a ride, as it leaves the stop where one gets on. */
fun Leg.atStop() = LineAtStop(mode, lineId, lineName ?: mode, color, towards, direction,
	Stop(from.name, from.place, from.stopId, platform = from.platform), from.zone, Stop(to.name, to.place, to.stopId))

/** The bus or the train of a ride, as the journey has it. */
val Leg.departure: Departure get() = Departure(from.at, from.punctuality, from.platform, from.planned, run, isCancelled = isCancelled, isHeld = from.isHeld)

/** A train is parted at a station on its way, and some of its coaches go somewhere else from there. [at]: null for the stop where one gets on. */
class RunPart(val at: String?, val to: String)

/** One bus or train on its way. */
data class Run(
	/** All its stops, from the first one to the last. Without a time where nobody knows one. */
	val stops: List<Stop>,
	/** Which of them one looks from. */
	val own: Int,
	/** Which of them it comes to next; null if nobody knows where it is. */
	val next: Int?,
	/** Where it is, as the service puts it: "Between Victoria and Pimlico". */
	val whereabouts: String?,
	/** The way it takes, from the first of these stops to the last. Empty where that is not known. */
	val path: List<LatLon>,
	val notices: List<Notice> = emptyList(),
	/** Who runs it; null where the service does not say. */
	val company: String? = null,
	/** False where it goes further than the last of these stops, and nobody says where to. */
	val isWhole: Boolean = true,
	/** Where parts of it go that are not on this way. */
	val parts: List<RunPart> = emptyList(),
	/** Of how many coaches it is made up; 0 if nobody says. */
	val coaches: Int = 0
) {
	/** How many stops it has still to go until it is at the one that one looks from: 0 if that is the next one. Null if it has been there, or nobody knows. */
	val away: Int? get() = next?.let { own - it }?.takeIf { it >= 0 }

	/** It has left the stop that one looks from. */
	val hasLeft: Boolean get() = next != null && next > own

	/** How far it has got to the [next] stop from the one before that, from 0 to 1: as far as the times tell it. Null if nobody knows. */
	fun progress(now: Long): Float? {
		val next = next?.takeIf { it > 0 } ?: return null
		val there = stops[next].at?.time ?: return null
		val before = stops[next - 1].at?.time
		val after = stops.getOrNull(next + 1)?.at?.time
		// Of what lies behind mostly nobody tells a time: it takes about as long from there to the one behind it
		val lasts = if (before != null && before < there) there - before else if (after != null) after - there else 0L
		return (1 - (there - now).toFloat() / lasts.coerceIn(LEAST_MS, MOST_MS)).coerceIn(0f, 1f)
	}

	private companion object {
		const val LEAST_MS = 60_000L
		const val MOST_MS = 30 * 60_000L
	}
}

/** Which of its stops that is, of those after the one that one looks from: by the number of it, or by its name. Null if it does not go there. */
internal fun Run.indexOf(stop: Stop): Int? {
	val name = stationKey(stop.name)
	return (own + 1..stops.lastIndex).firstOrNull { stops[it].id != null && stops[it].id == stop.id || stationKey(stops[it].name) == name }
}

/** That departure as its [run] has it, which knows better than the board of the stop when it is there. */
internal fun Departure.asIn(run: Run): Departure {
	val own = run.stops[run.own]
	val at = own.at ?: return this
	return copy(at = at, planned = own.planned ?: planned, punctuality = own.punctuality, platform = own.platform ?: platform, isCancelled = isCancelled || own.isCancelled, isHeld = own.isHeld)
}

/** A station or a stop whose departures are looked for. */
data class BoardPlace(
	val latLon: LatLon,
	val name: String,
	val isRail: Boolean,
	val isBus: Boolean,
	/** Under which the service knows it. Null: it has to look for what stands around the spot. */
	val stopId: String? = null,
	/** The number on the post of a bus stop, where the map has it: in London those are TfL's. */
	val code: String? = null,
	/** Boats leave there. */
	val isPier: Boolean = false
)

/** What leaves a station or a stop next. */
data class Board(
	/** What the service calls it; null if it knows none there. */
	val stopName: String?,
	/** Which of the stops of that name: "Stop C". */
	val indicator: String?,
	/** Each line with each place that it goes to, the one that leaves first at the top. */
	val rows: List<BoardRow>,
	/** All lines that call there, also those of which nothing is known. */
	val lines: List<StopLine>,
	/** What the service has to say of these lines and of the stop, the most serious first. */
	val notices: List<Notice> = emptyList()
) {
	companion object {
		val NONE = Board(null, null, emptyList(), emptyList())
	}
}

/** A line towards one place, and when it leaves next: at least one departure, soonest first. */
class BoardRow(val line: LineAtStop, val departures: List<Departure>, val source: StopSource)

/** Who tells of buses and trains. Each of them wants to be named beside what it told. */
enum class TransitService { TFL, TRANSITOUS, NATIONAL_RAIL }

/**
 * Who knows what leaves a stop, and where each of these buses and trains is then. It is asked over the network, so never on the
 * main thread.
 */
interface StopSource {

	val service: TransitService

	/** So long an answer is good enough before it is worth to ask again. */
	val restMillis: Long

	/** What leaves that place. It is [tell] who hears of it, first of the departures, then also of what is the matter there. */
	@Throws(IOException::class)
	fun board(place: BoardPlace, tell: (Board) -> Unit)

	/** What leaves next, soonest first; null if the service does not know that of such a line. */
	@Throws(IOException::class)
	fun departures(line: LineAtStop): List<Departure>?

	/** Whether there is a chance that [run] finds its stops. */
	fun knowsRun(line: LineAtStop, departure: Departure): Boolean

	/**
	 * All the way of that one bus or train. It is [tell] who hears of it, first of what is known soonest, then of all; nothing if the
	 * service does not know its stops.
	 */
	@Throws(IOException::class)
	fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit)
}
