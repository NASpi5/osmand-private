package net.osmand.plus.mine.transit

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

	private fun offOf(run: Run): Int? {
		val until = line.until ?: return null
		val name = stationKey(until.name)
		return (run.own + 1..run.stops.lastIndex).firstOrNull { run.stops[it].id == until.id || stationKey(run.stops[it].name) == name }
	}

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
		// It knows better than the board of the stop when it is there
		val own = told.stops[told.own]
		own.at?.let {
			replace(departure.copy(at = it, planned = own.planned ?: departure.planned, punctuality = own.punctuality, platform = own.platform ?: departure.platform,
				isCancelled = departure.isCancelled || own.isCancelled, isHeld = own.isHeld))
		}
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
