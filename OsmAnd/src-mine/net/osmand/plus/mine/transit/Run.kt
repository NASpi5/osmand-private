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

	/** What the stop has on its board to filter by: the line, wherever it goes. */
	val lineKey: String get() = lineId ?: name
}

/** The line of a ride, as it leaves the stop where one gets on. */
fun Leg.atStop() = LineAtStop(mode, lineId, lineName ?: mode, color, towards, direction,
	Stop(from.name, from.place, from.stopId, platform = from.platform), from.zone, Stop(to.name, to.place, to.stopId))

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
	val isWhole: Boolean = true
)

/** A station or a stop whose departures are looked for. */
class BoardPlace(
	val latLon: LatLon,
	val name: String,
	val isRail: Boolean,
	val isBus: Boolean,
	/** Under which the service knows it. Null: it has to look for what stands around the spot. */
	val stopId: String? = null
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

/**
 * Who knows what leaves a stop, and where each of these buses and trains is then. It is asked over the network, so never on the
 * main thread.
 */
interface StopSource {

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
