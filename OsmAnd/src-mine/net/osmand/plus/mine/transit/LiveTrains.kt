package net.osmand.plus.mine.transit

import java.io.IOException
import java.util.Date
import kotlin.math.max

/**
 * Makes the trains of a journey live. Who planned it goes by the timetable; National Rail knows when each of them really leaves and when it is
 * there, from which platform, and which does not come. What comes after a late train is later too, as far as it waits for one: a walk
 * does and so does the Tube, but not the next train.
 */
internal class LiveTrains(private val trains: RailStops) {

	/**
	 * The journey as its trains are known by now, or the same one if nothing is. [isWaiting]: whether somebody still waits for it. Null: nobody is asked, what
	 * is known already is good enough.
	 */
	fun read(journey: Journey, isWaiting: (() -> Boolean)?): Journey {
		val now = System.currentTimeMillis()
		val plan = journey.plan ?: journey
		val known = plan.legs.map { leg ->
			val isNear = leg.from.at.time - now < LATEST_MS && leg.to.at.time > now - PAST_MS
			if (isNear && isWaiting?.invoke() != false) find(leg, isWaiting != null) else null
		}
		return if (known.all { it == null }) journey
			else Journey(written(plan.legs, known), plan.fare, plan.isUnsure, plan.isChangeUnsure, plan.isByHand, plan)
	}

	/** The train of a ride and the letters of the station where one gets off. */
	private class Found(val train: RailTrain, val to: String) {
		val departure: Departure get() = train.departure

		/** When it leaves is known. */
		val isTimed: Boolean get() = !departure.isCancelled && !departure.isHeld
	}

	private fun find(ride: Leg, isAsking: Boolean): Found? {
		val line = trains.lineOf(ride.atStop()) ?: return null
		val to = line.until?.id ?: return null
		val planned = ride.from.planned ?: ride.from.at
		val train = try {
			trains.train(line, planned, ride.towards, isAsking)
		} catch (e: IOException) {
			trains.train(line, planned, ride.towards, isAsking = false)
		}
		return train?.takeIf { it.callsAt(to) }?.let { Found(it, to) }
	}

	private fun written(legs: List<Leg>, known: List<Found?>): List<Leg> {
		val written = ArrayList<Leg>(legs.size)
		// How much later than by the plan one is at the end of what is written so far. If the first train is late, one can leave later too
		val first = legs.indexOfFirst { !it.isWalk }
		var later = known.getOrNull(first)?.takeIf { it.isTimed }?.let { max(0L, it.departure.at.time - legs[first].from.at.time) } ?: 0L
		for ((index, leg) in legs.withIndex()) {
			val found = known[index]
			val ready = written.lastOrNull()?.to?.at?.time ?: 0L
			val waits = ready - leg.from.at.time
			val next = when {
				found != null -> ride(leg, found, isMissed = found.isTimed && ready > found.departure.at.time + SPARE_MS)
				leg.isWalk -> moved(leg, later)
				waits <= SPARE_MS -> leg
				leg.mode in FREQUENT -> moved(leg, waits)
				else -> missed(leg)
			}
			later = next.to.at.time - leg.to.at.time
			written += next
		}
		return written
	}

	private fun ride(leg: Leg, found: Found, isMissed: Boolean): Leg {
		val train = found.train
		val departure = found.departure
		val way = train.way(found.to)
		val stops = way.take(way.indexOfFirst { it.id == found.to } + 1)
		val end = stops.last()
		val isPassed = end.isCancelled && !departure.isCancelled
		val from = leg.from.let { LegEnd(it.name, it.stopId, departure.platform ?: it.platform, departure.at, departure.planned, departure.punctuality != Punctuality.PLANNED, it.zone, it.place,
			it.address, departure.isHeld) }
		val to = leg.to.let { LegEnd(it.name, it.stopId, it.platform, if (end.isCancelled) it.at else end.at ?: it.at, end.planned ?: it.planned, end.isLive, it.zone, it.place, it.address, end.isHeld) }
		return Leg(leg.mode, leg.lineId, leg.lineName, leg.color, leg.towards ?: train.towards, leg.direction, from, to, stops, leg.metres, leg.path,
			(if (isPassed) listOf(Notice.passes(leg.to.name, train.reason)) else trains.noticesOf(train)) + leg.notices, train.company, departure.run, departure.isCancelled, isMissed, isPassed,
			TransitService.NATIONAL_RAIL)
	}

	/** Later by so much, or earlier. What is known live of it is so no more. */
	private fun moved(leg: Leg, by: Long): Leg = if (by == 0L) leg else Leg(leg.mode, leg.lineId, leg.lineName, leg.color, leg.towards, leg.direction,
		leg.from.atTime(Date(leg.from.at.time + by), isLive = false), leg.to.atTime(Date(leg.to.at.time + by), isLive = false),
		leg.stops.map { stop -> Stop(stop.name, stop.place, stop.id, stop.at?.let { Date(it.time + by) }, stop.planned, platform = stop.platform, isCancelled = stop.isCancelled) },
		leg.metres, leg.path, leg.notices, leg.company, isCancelled = leg.isCancelled)

	private fun missed(leg: Leg): Leg = Leg(leg.mode, leg.lineId, leg.lineName, leg.color, leg.towards, leg.direction, leg.from, leg.to, leg.stops, leg.metres, leg.path, leg.notices,
		leg.company, leg.run, leg.isCancelled, isMissed = true)

	private companion object {
		/** The boards know nothing of what leaves later than that. */
		const val LATEST_MS = 2 * 3600_000L
		/** One that should have been there by now can be that late. */
		const val PAST_MS = 3600_000L
		/** So late one is still there in time: the times are in whole minutes. */
		const val SPARE_MS = 60_000L
		/** Whoever misses one of these takes the next, a few minutes later. */
		val FREQUENT = setOf(Leg.BUS, "tube", "dlr", "overground", "elizabeth-line", "tram", "cable-car")
	}
}
