package net.osmand.plus.mine.transit

import java.util.Date
import kotlin.math.max
import kotlin.math.min

/** What is known by now of one of the rides that a journey was planned with. */
internal class RideNews(
	val departure: Departure,
	/** Its stops after the one where one gets on, up to the one where one gets off. Null where nobody says when it is there: as much later as it leaves later. */
	val stops: List<Stop>?,
	val notices: List<Notice> = emptyList(),
	val company: String? = null,
	/** The words on its front, where the plan has none. */
	val towards: String? = null,
	/** Who says so, if that is not who planned the journey. */
	val teller: TransitService? = null,
	/** It is another bus or train than the one that the journey was planned with. */
	val isAnother: Boolean = false
) {
	/** When it leaves is known. */
	val isTimed: Boolean get() = !departure.isCancelled && !departure.isHeld
}

/**
 * The parts of a journey at the times that are known of its rides by now. What comes after a late ride is later too, as far as it waits for one: a walk
 * does and so does the Tube, but not the next train. Whoever is driven to that has some minutes in hand at the station, and may need them.
 *
 * [news]: what is known of each part, null for a walk and where nothing is. [from]: the part that is under way; those before it are as they were.
 * [ready]: when one is at the end of that, if it is a walk, and [begun]: when it began, 0 if that was with the end of the part before it. [frequent]: what
 * goes so often that the next one is as good.
 */
internal fun List<Leg>.asOf(news: List<RideNews?>, from: Int = 0, ready: Long? = null, begun: Long = 0, frequent: Set<String> = FREQUENT): List<Leg> {
	val written = ArrayList<Leg>(size)
	// How much later than by the plan one is at the end of what is written so far. If the first train is late, one can leave later too
	val first = indexOfFirst { !it.isWalk }
	val begins = news.getOrNull(first)?.takeIf { it.isTimed && from <= first }
	val isAnother = begins?.isAnother == true
	val by = if (begins == null) 0L else begins.departure.at.time - this[first].from.at.time
	var later = if (isAnother) by else max(0L, by)
	for ((index, leg) in withIndex()) {
		val there = written.lastOrNull()?.to?.at?.time ?: 0L
		// Of one that comes so often it does not matter that this one leaves before one is there
		val known = news.getOrNull(index)?.takeUnless { index > from && leg.mode in frequent && it.isTimed && there > it.departure.at.time + SPARE_MS }
		val waits = there - leg.from.at.time
		val next = when {
			index < from -> leg
			known != null -> ride(leg, known, isMissed = index > from && known.isTimed && there > known.departure.at.time + SPARE_MS)
			leg.isWalk -> when {
				index == from && ready != null -> leg.between(if (begun > 0) Date(begun) else if (there > 0) Date(there) else leg.from.at, Date(ready))
				later > 0 && index > from && this[index - 1].isDriven -> leg.between(Date(there), Date(max(leg.to.at.time, there + leg.leastAfter(this[index - 1]))))
				else -> leg.moved(later)
			}
			index == from -> leg
			// With one that leaves before the planned one there is one before the planned one here too
			waits <= SPARE_MS -> if (isAnother && later < 0 && leg.mode in frequent) leg.moved(later) else leg
			leg.mode in frequent -> leg.moved(waits)
			else -> leg.missed()
		}
		later = next.to.at.time - leg.to.at.time
		written += next
	}
	return written
}

/**
 * The same way by another bus or train than the one it was planned with: [departure] is one of its first ride. It takes as long as that one would have. Null if
 * that is not known, as of the trains of a timetable, or if one after it would be missed that is not [frequent].
 */
internal fun Journey.goingBy(departure: Departure, frequent: Set<String> = FREQUENT): Journey? {
	val first = legs.indexOfFirst { !it.isWalk }
	if (first < 0 || legs[first].mode !in FREQUENT) {
		return null
	}
	val news = List(legs.size) { index -> if (index == first) RideNews(departure, null, isAnother = true) else null }
	return Journey(legs.asOf(news, frequent = frequent), fare, isUnsure, isChangeUnsure).takeUnless { it.isBroken }
}

/** Only as far as the last of its stops before the end that it does not leave out, and that is still ahead of it. Null if there is none. */
internal fun Leg.untilServed(now: Long): Leg? {
	val last = stops.indexOfLast { !it.isCancelled && it.place != null && (it.at?.time ?: 0L) > now }
	val stop = stops.getOrNull(last) ?: return null
	val place = stop.place ?: return null
	val end = LegEnd(stop.name, stop.id, stop.platform, stop.at ?: return null, stop.planned, stop.isLive, to.zone, place)
	val way = if (path.size < 2) path else LinePlaces(path).let { line -> line.find(listOf(path.first(), place)).let { (from, to) -> line.part(from, to) } }
	return Leg(mode, lineId, lineName, color, towards, direction, from, end, stops.take(last + 1), metres, way, notices.filter { it.weight != Notice.Weight.SEVERE }, company, run, teller = teller)
}

private fun ride(leg: Leg, news: RideNews, isMissed: Boolean): Leg {
	val departure = news.departure
	val by = departure.at.time - leg.from.at.time
	val stops = news.stops ?: leg.stops.map { it.moved(by) }
	val end = news.stops?.lastOrNull()
	val isPassed = end?.isCancelled == true && !departure.isCancelled
	// Everybody has numbers of their own for the same train
	val run = departure.run ?: leg.run.takeIf { news.teller == null && !news.isAnother }
	val from = leg.from.let { LegEnd(it.name, it.stopId, departure.platform ?: it.platform, departure.at, departure.planned ?: it.planned.takeUnless { news.isAnother },
		departure.punctuality != Punctuality.PLANNED, it.zone, it.place, it.address, departure.isHeld) }
	val to = leg.to.let { LegEnd(it.name, it.stopId, it.platform, if (end?.isCancelled == true) it.at else end?.at ?: Date(it.at.time + by),
		end?.planned ?: it.planned.takeUnless { news.isAnother }, end?.isLive == true, it.zone, it.place, it.address, end?.isHeld == true) }
	return Leg(leg.mode, leg.lineId, leg.lineName, leg.color, leg.towards ?: news.towards, leg.direction, from, to, stops, leg.metres, leg.path,
		(if (isPassed) listOf(Notice.passes(leg.to.name, news.notices.firstOrNull()?.text)) else news.notices) + leg.notices, news.company ?: leg.company, run,
		departure.isCancelled, isMissed, isPassed, news.teller ?: leg.teller)
}

/** Later by so much, or earlier. What was known live of it is so no more, unless [isLive] says so. */
internal fun Stop.moved(by: Long, isLive: Boolean = false): Stop =
	if (by == 0L) this else Stop(name, place, id, at?.let { Date(it.time + by) }, planned, isLive, platform, isCancelled)

private fun Leg.moved(by: Long): Leg = if (by == 0L) this else Leg(mode, lineId, lineName, color, towards, direction,
	from.atTime(Date(from.at.time + by), isLive = false), to.atTime(Date(to.at.time + by), isLive = false), stops.map { it.moved(by) },
	metres, path, notices, company, isCancelled = isCancelled)

private fun Leg.between(begin: Date, end: Date): Leg = Leg(mode, lineId, lineName, color, towards, direction, from.atTime(minOf(begin, end)), to.atTime(end), stops, metres, path, notices, company)

/**
 * How long that takes in milliseconds if there is no time to lose. Who is driven to a station has five minutes for the few steps to the train, as a rule, and can wait for it there or come later.
 * [before]: the part before it.
 */
internal fun Leg.leastAfter(before: Leg?): Long {
	val lasts = to.at.time - from.at.time
	return if (isWalk && !isDriven && before?.isDriven == true && metres > 0) min(lasts, (metres / SLOW_WALK).toLong()) else lasts
}

private fun Leg.missed(): Leg = Leg(mode, lineId, lineName, color, towards, direction, from, to, stops, metres, path, notices, company, run, isCancelled, isMissed = true)

/** So late one is still there in time: the times are in whole minutes. */
private const val SPARE_MS = 60_000L

/** Of somebody who takes their time on foot, in metres a millisecond. */
internal const val SLOW_WALK = 0.0009

/** Whoever misses one of these in London takes the next, a few minutes later. */
internal val FREQUENT = setOf(Leg.BUS, "tube", "dlr", "overground", "elizabeth-line", "tram", "cable-car")

/** Elsewhere a bus can be the only one of the hour. */
internal val FREQUENT_ANYWHERE = setOf("tube", "cable-car")
