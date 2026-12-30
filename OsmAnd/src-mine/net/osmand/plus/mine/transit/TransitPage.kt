package net.osmand.plus.mine.transit

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.data.LatLon
import net.osmand.plus.mine.directions.RouteTrouble

/** What lies on the [TransitSheet]. */
sealed class TransitPage(val source: StopSource) {

	/** When the service told what is there, by the phone's clock; 0 as long as it has not. */
	var toldAt by mutableLongStateOf(0L)
		protected set

	/** Why it has not. */
	var trouble by mutableStateOf<RouteTrouble?>(null)

	/** When it was asked last. */
	var askedAt = 0L

	/** The map has gone to what the page is about. After that it is moved by hand. */
	var isLookedAt = false

	/** Where its list stands: it is there again when one comes back to it. */
	val rows = LazyListState()

	/** What is folded at first is shown: the stops before the own one, or all that is the matter at a station. */
	var isUnfolded by mutableStateOf(false)

	/** There is something on it: not if all that was told has left since. */
	internal open fun isFilled(now: Long): Boolean = toldAt > 0

	/** Nobody has told anything for so long that what leaves next may well be something else. */
	internal fun isOld(now: Long): Boolean = now - toldAt > source.restMillis * 2
}

/** One bus or train with all its stops, and beside it those of its line that leave before and after it. */
class RunPage(
	source: StopSource,
	/** The line, and the stop that one looks from. */
	val line: LineAtStop,
	departure: Departure,
	departures: List<Departure> = emptyList(),
	/** The ride of a journey that it was opened from; null for one from a stop. */
	val ride: Leg? = null
) : TransitPage(source) {

	/** The one whose stops are there. */
	var departure by mutableStateOf(departure)
		private set

	/** All that are known to leave there, soonest first. */
	var departures by mutableStateOf(departures.ifEmpty { listOf(departure) })
		private set

	/** Null as long as its stops are not known. */
	var run by mutableStateOf(onTrack(departure.known))
		private set

	/** The service was asked for them, and does not say. */
	var isUnknown by mutableStateOf(false)
		private set

	/** The one that the journey goes by. */
	private var counted by mutableStateOf(departure)

	/** Another one than that is there. */
	val isOther: Boolean get() = ride != null && !departure.isSameAs(counted)

	/** Those that were looked at before are there at once. */
	private val runs = HashMap<String, Run>()

	/** Which of its stops is the one where one gets off; null if that is open. */
	val off: Int? get() = run?.let(::offOf)

	private fun offOf(run: Run): Int? = line.until?.let(run::indexOf)

	/** National Rail knows only the stations. Between those where one gets on and off the journey has the track. */
	private fun onTrack(run: Run?): Run? {
		val track = ride?.path.orEmpty()
		if (run == null || source.service != TransitService.NATIONAL_RAIL || track.size < 2) {
			return run
		}
		val off = offOf(run) ?: return run
		return run.copy(path = track + run.stops.drop(off + 1).mapNotNull { it.place })
	}

	fun turnTo(next: Departure) {
		departure = next
		run = runs[keyOf(next)] ?: onTrack(next.known)
		isUnknown = false
		trouble = null
		askedAt = 0
		isLookedAt = false
	}

	fun hear(told: Run) {
		run = onTrack(told)
		isUnknown = false
		trouble = null
		toldAt = System.currentTimeMillis()
		replace(departure.asIn(told))
		run?.let { runs[keyOf(departure)] = it }
	}

	fun hear(due: List<Departure>) {
		val same = find(departure, due)
		if (same != null && run == null) {
			replace(same)
		}
		// What is not among them any more has left. It stays as long as somebody looks at it
		departures = if (same == null) (due + departure).sortedBy { it.at } else due.map { if (it === same) departure else it }
	}

	fun hearNothing() {
		isUnknown = run == null
	}

	private fun replace(newer: Departure) {
		val before = departure
		if (counted.isSameAs(before)) {
			counted = newer
		}
		departure = newer
		departures = departures.map { if (it.isSameAs(before)) newer else it }
	}

	private fun keyOf(departure: Departure): String = departure.run?.let { "$it/${departure.destination}" } ?: "${(departure.planned ?: departure.at).time}"

	companion object {
		private const val EARLY_MS = 60_000L

		/** That one among those that are [due]. If only the timetable has it, and they come as they like, it is the next one then. */
		fun find(wanted: Departure, due: List<Departure>): Departure? = due.firstOrNull { it.isSameAs(wanted) }
			?: due.takeIf { wanted.run == null && it.isNotEmpty() && it.last().at > wanted.at }?.firstOrNull { it.at.time > wanted.at.time - EARLY_MS }
	}
}

/** All that leaves a station or a stop next, one after the other. */
class BoardPage(source: StopSource, val place: BoardPlace, line: String?, board: Board?, toldAt: Long) : TransitPage(source) {

	/** Null as long as nothing is known. */
	var board by mutableStateOf(board)
		private set

	/** The names of the lines that are to be seen. None: all of them. */
	var chosen by mutableStateOf(setOfNotNull(line))
		private set

	init {
		this.toldAt = toldAt
		askedAt = toldAt
	}

	override fun isFilled(now: Long): Boolean = board?.rows.orEmpty().any { it.departures.due(now).isNotEmpty() }

	fun hear(told: Board) {
		board = told
		trouble = null
		toldAt = System.currentTimeMillis()
	}

	fun toggle(line: String) {
		chosen = if (line in chosen) chosen - line else chosen + line
	}

	fun showAll() {
		chosen = emptySet()
	}
}

/**
 * A line of London's public transport: what it has next at its stations near here, how it runs, and all that it comes by. [around]: where
 * near is.
 */
internal class LinePage(val stops: TflStops, val line: TransitLine, val around: LatLon) : TransitPage(stops) {

	/** What the service knows it by, and its colour. One of them has "line" in its name there. */
	val asked = StopLine(line.id, if (line.id == Tfl.ELIZABETH) line.title else line.name, line.mode)

	/** Null as long as it is not known where it goes. */
	var ways by mutableStateOf<LineWays?>(null)
		private set

	/** The nearest one first. */
	var near by mutableStateOf<List<LineStation>>(emptyList())
		private set

	/** That one of them whose departures are there. */
	var station by mutableStateOf<LineStation?>(null)
		private set

	/** A row for each place that it goes to from there. Null as long as nobody has told. */
	var due by mutableStateOf<List<BoardRow>?>(null)
		private set

	/** Which of its ways has its stops there. */
	var way by mutableStateOf<LineWay?>(null)
		private set

	/** What the service has to say of it: nothing if it runs as it should. Null as long as nobody has told. */
	var notices by mutableStateOf<List<Notice>?>(null)
		private set

	/** The tracks of its ways, as far as they are known. Empty for one that the service has none of. */
	var tracks: Map<LineWay, List<LatLon>> = emptyMap()
		private set

	/** It on the map, see [LineWays.paths]. */
	var paths: List<List<LatLon>> = emptyList()
		private set

	/** The map goes to all of it at first, and to a station once that is turned to. */
	var isWhole = true
		private set

	private class Told(val rows: List<BoardRow>, val at: Long)

	/** Those that were looked at before are there at once. */
	private val boards = HashMap<LineStation, Told>()

	override fun isFilled(now: Long): Boolean = due.orEmpty().any { it.departures.due(now).isNotEmpty() }

	fun hear(told: LineWays, near: List<LineStation>, paths: List<List<LatLon>>) {
		ways = told
		this.near = near
		this.paths = paths
		station = near.firstOrNull()
		way = station?.let(told::wayBy) ?: told.all.first()
	}

	fun hear(at: LineStation, told: List<BoardRow>) {
		val now = System.currentTimeMillis()
		boards[at] = Told(told, now)
		if (at === station) {
			due = told
			trouble = null
			toldAt = now
		}
	}

	fun hear(told: List<Notice>) {
		notices = told
	}

	fun hear(told: Map<LineWay, List<LatLon>>, paths: List<List<LatLon>>) {
		tracks = told
		this.paths = paths
	}

	fun turnTo(next: LineStation) {
		station = next
		val before = boards[next]
		due = before?.rows
		toldAt = before?.at ?: 0L
		trouble = null
		askedAt = 0
		isLookedAt = false
		isWhole = false
		val ways = ways ?: return
		if (way?.stops.orEmpty().none { ways.isAt(it, next) }) {
			way = ways.wayBy(next) ?: way
		}
	}

	fun turnTo(next: LineWay) {
		way = next
	}
}

/** How all the lines of London run but the buses: those first that have a trouble. [around]: where the stations are to be near of one that is looked at from here. */
internal class StatesPage(val stops: TflStops, val around: LatLon) : TransitPage(stops) {

	/** Null as long as nobody has told. */
	var lines by mutableStateOf<List<LineState>?>(null)
		private set

	fun hear(told: List<LineState>) {
		lines = told.sortedWith(compareByDescending<LineState> { line -> line.notices.maxOfOrNull { it.weight.ordinal } ?: -1 }
			.thenBy(TflStops.LINE_ORDER) { StopLine(it.id, it.name, it.mode) })
		trouble = null
		toldAt = System.currentTimeMillis()
	}
}
