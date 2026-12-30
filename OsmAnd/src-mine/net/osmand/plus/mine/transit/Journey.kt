package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import java.util.Date
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** One way to get there by public transport, as a [JourneySource] plans it. */
class Journey(
	/** One after the other, at least one. */
	val legs: List<Leg>,
	/** What it costs, as it is shown; null where that is not known. */
	val fare: String? = null,
	/** It is to be without steps, and the walks are, but the timetable does not say it of the vehicles. */
	val isUnsure: Boolean = false,
	/** Nor is it known of one of the changes. */
	val isChangeUnsure: Boolean = false,
	/** One of its later rides was chosen by hand: the service would plan another one. */
	val isByHand: Boolean = false,
	/** The same as it was planned, if its trains are live: see [LiveTrains]. */
	val plan: Journey? = null
) {
	val start: LegEnd get() = legs.first().from
	val end: LegEnd get() = legs.last().to
	val minutes: Int = minutesBetween(start.at, end.at)

	/** The first ride, which decides when to leave; null for a way on foot. */
	val firstRide: Leg? = legs.firstOrNull { !it.isWalk }

	/** What one walks before that, or is driven. */
	val walkBefore: Int = legs.takeWhile { it.isWalk }.sumOf { it.minutes }

	/** The same in milliseconds, for somebody who has no time to lose. */
	val wayToRide: Long = legs.takeWhile { it.isWalk }.withIndex().sumOf { (index, leg) -> leg.leastAfter(legs.getOrNull(index - 1)) }

	/** What one walks in all. */
	val walk: Int = legs.filter { it.isWalk && !it.isDriven }.sumOf { it.minutes }

	/** The first stop is too far to walk to, or the last one to walk from. */
	val driven: Set<TripEnd> = setOfNotNull(TripEnd.START.takeIf { legs.takeWhile { it.isWalk }.any { it.isDriven } },
		TripEnd.DESTINATION.takeIf { legs.takeLastWhile { it.isWalk }.any { it.isDriven } })

	/** How many buses or trains one gets into. */
	val rides: Int = legs.count { !it.isWalk }

	/** The lines and where one gets on: journeys that have them in common are one way, at several times. */
	val lines: List<String> = legs.filter { !it.isWalk }.map { "${it.lineName ?: it.lineId}/${it.from.name}/${it.to.name}" }

	/** What the service has to say of the way, the most serious first. */
	val notices: List<Notice> = legs.flatMap { it.notices }.distinctBy { it.text to it.title }.sortedByDescending { it.weight }

	/** Who runs what one rides on, where the service says. */
	val companies: List<String> = legs.mapNotNull { it.company }.distinct()

	/** Nobody gets there this way today: one of its trains does not come, does not stop where it should, or leaves before one can be there. */
	val isBroken: Boolean = legs.any { it.isCancelled || it.leavesOut || it.isMissed }

	/** That journey, or the same at another hour. By the timetable, whatever is known live: one of the two may know nothing of that. */
	fun isAsAt(other: Journey): Boolean {
		val one = firstRide?.from ?: start
		val two = other.firstRide?.from ?: other.start
		val planned = one.planned
		val otherwise = two.planned
		return abs(if (planned != null && otherwise != null) planned.time - otherwise.time else one.at.time - two.at.time) < SAME_RIDE_MS
	}

	private companion object {
		const val SAME_RIDE_MS = 45_000L
	}
}

/** What the service says of a ride or of one of its stops: that it is late, that it stops elsewhere, that a lift is out of order. */
class Notice(
	/** In a few words; null if there is only the text. */
	val title: String?,
	val text: String,
	val weight: Weight,
	/** Where there is more to read. */
	val link: String? = null
) {
	/** A mere [WORD] is on the page of a journey only, the list of the journeys has the others. */
	enum class Weight { WORD, WARNING, SEVERE }

	companion object {
		/** That bus or train does not come. [reason]: why, if anybody says. */
		fun cancelled(reason: String?) = Notice("Cancelled", reason.orEmpty(), Weight.SEVERE)

		/** It comes, and leaves out the stop where one wants to get off. */
		fun passes(stop: String, reason: String?) = Notice("Does not stop at $stop today", reason.orEmpty(), Weight.SEVERE)
	}
}

/** A stop that a bus or a train makes on its way. */
class Stop(
	val name: String,
	/** Null where the service does not say. */
	val place: LatLon?,
	/** By which the service knows what leaves there. */
	val id: String? = null,
	/** When one gets on or off there; null where only the time at the ends of a ride is known. */
	val at: Date? = null,
	/** The same as the timetable has it. */
	val planned: Date? = null,
	val isLive: Boolean = false,
	/** Which of the stops or platforms of that name. */
	val platform: String? = null,
	/** It was to stop there, and does not today. */
	val isCancelled: Boolean = false,
	/** It is late, and nobody says how much: [at] is when it was to be there. */
	val isHeld: Boolean = false
) {
	val punctuality: Punctuality get() = if (isHeld) Punctuality.LATE else if (isLive && at != null) Punctuality.of(at, planned) else Punctuality.PLANNED
}

/** One part of a journey: a walk, or a ride on one line. */
class Leg(
	/** As TfL calls it: walking, bus, tube, dlr, overground, elizabeth-line, national-rail, tram, river-bus, cable-car, coach. And [DRIVE]. */
	val mode: String,
	val lineId: String?,
	/** The name of the line or the number of the bus; null for a walk. */
	val lineName: String?,
	/** The colour of the line. */
	val color: Int,
	/** The end of the line that the ride goes to. */
	val towards: String?,
	/** Which way along the line that is, in the word that the service knows it by. */
	val direction: String?,
	val from: LegEnd,
	val to: LegEnd,
	/** Where the ride stops, the last one included. */
	val stops: List<Stop>,
	/** The length of a walk; 0 where that is not known. */
	val metres: Int,
	val path: List<LatLon>,
	val notices: List<Notice>,
	/** Who runs it; null where the service does not say. */
	val company: String? = null,
	/** By which the service knows this one bus or train on its way from end to end; null if it has no such number. */
	val run: String? = null,
	/** It does not come. */
	val isCancelled: Boolean = false,
	/** It leaves before one can be there: what one comes by is late. */
	val isMissed: Boolean = false,
	/** It comes, and does not stop today where one is to get off. */
	val leavesOut: Boolean = false,
	/** Who tells where it is, if that is not the service that planned the journey. */
	val teller: TransitService? = null
) {
	/** One goes by oneself, whenever one likes: on foot, by bicycle, or [isDriven]. */
	val isWalk: Boolean get() = mode == WALKING || mode == CYCLE || isDriven

	/** By car or by taxi: no stop is near enough to walk. No timetable knows who drives. */
	val isDriven: Boolean get() = mode == DRIVE

	/** A ride from station to station, and not on the road: a station is large, and where its way is can be known to some two hundred metres only. */
	val isRail: Boolean get() = !isWalk && mode !in ON_THE_ROAD

	/** A walk of a few steps, from the door of a station into it: nothing to tell of. */
	val isStep: Boolean get() = isWalk && (minutes == 0 || metres in 1..STEP_M)

	val minutes: Int = minutesBetween(from.at, to.at)

	/** The same line from the same stop, at whatever time. */
	fun isAs(other: Leg): Boolean = !isWalk && lineId == other.lineId && from.name == other.from.name

	companion object {
		const val WALKING = "walking"
		const val CYCLE = "cycle"
		const val DRIVE = "car"
		const val BUS = "bus"
		private const val STEP_M = 50
		private val ON_THE_ROAD = setOf(BUS, "coach", "replacement-bus", "tram")
	}
}

/** Where a part of a journey begins or ends, and when. */
class LegEnd(
	val name: String,
	/** The stop, by the number under which the service knows what leaves there. */
	val stopId: String?,
	/** Which of the stops or platforms of that name: "Stop C", "Platform 2". */
	val platform: String?,
	val at: Date,
	/** The same as the timetable has it. */
	val planned: Date?,
	/** [at] is where the bus or the train really is, not only the timetable. */
	val isLive: Boolean,
	/** Its clocks. */
	val zone: TimeZone,
	val place: LatLon? = null,
	/** What the service knows the spot by, for a start or an end that is no stop: "5 Trafalgar Square". */
	val address: String? = null,
	/** It is late, and nobody says how much: [at] is when it was to be there. */
	val isHeld: Boolean = false
) {
	val punctuality: Punctuality get() = if (isHeld) Punctuality.LATE else if (isLive) Punctuality.of(at, planned) else Punctuality.PLANNED

	/** Which day it is there by then: see [dayOf]. */
	val day: Long get() = dayOf(at.time, zone)

	/** The same at another time, as that is known by now. */
	fun atTime(at: Date, isLive: Boolean = this.isLive) = LegEnd(name, stopId, platform, at, planned, isLive, zone, place, address)
}

/** How a departure stands to the timetable. */
enum class Punctuality {
	ON_TIME, EARLY, LATE,
	/** It is known live, but not when it should have been. */
	LIVE,
	/** Only the timetable has it. */
	PLANNED;

	companion object {
		/** A minute later than it should be is on time. A minute early is not: one misses it. */
		fun of(at: Date, planned: Date?): Punctuality {
			val minutes = ((at.time - (planned ?: return LIVE).time) / 60_000.0).roundToInt()
			return if (minutes < 0) EARLY else if (minutes > 1) LATE else ON_TIME
		}
	}
}

/** A bus or a train as it leaves a stop. */
data class Departure(
	val at: Date,
	val punctuality: Punctuality,
	val platform: String? = null,
	/** When it is to leave by the timetable; null where nobody says. */
	val planned: Date? = null,
	/** The number that the service knows this one bus or train by on its way; null if it has none. */
	val run: String? = null,
	/** Where it ends, as the service calls that: numbers can be in use more than once. */
	val destination: String? = null,
	val destinationId: String? = null,
	/** The words on its front. Null: as the line has them. */
	val towards: String? = null,
	val isCancelled: Boolean = false,
	/** All its stops, where the service tells them with the departure. */
	val known: Run? = null,
	/** It is late, and nobody says how much: [at] is when it was to leave. */
	val isHeld: Boolean = false
) {
	/** That one, or the same as it is known by now. */
	fun isSameAs(other: Departure): Boolean =
		if (run != null && other.run != null) run == other.run && destination == other.destination
		else abs((planned ?: at).time - (other.planned ?: other.at).time) < SAME_MS

	private companion object {
		const val SAME_MS = 90_000L
	}
}

/** When to travel: now, or so as to leave or to arrive at a time. [isLast]: by the last connection that is there by then. */
class TripTime(val at: Date?, val arriving: Boolean, val isLast: Boolean = false) {

	/** The same hour by the clocks where one wants to be then, or to set off: whoever asks for six means six there, whatever the clock of the [phone] says. [journey]: one of the same trip. */
	fun there(journey: Journey, phone: TimeZone = TimeZone.getDefault()): TripTime {
		val at = at ?: return this
		val zone = if (arriving) journey.end.zone else journey.start.zone
		val by = phone.getOffset(at.time) - zone.getOffset(at.time)
		return if (by == 0) this else TripTime(Date(at.time + by), arriving, isLast)
	}

	companion object {
		val NOW = TripTime(null, false)
	}
}

private fun minutesBetween(from: Date, to: Date): Int = maxOf(0, ((to.time - from.time) / 60_000.0).roundToInt())

/** The days by the clocks of that [zone], counted one after the other. */
internal fun dayOf(at: Long, zone: TimeZone): Long = Math.floorDiv(at + zone.getOffset(at), DAY_MS)

private const val DAY_MS = 24 * 3600_000L
