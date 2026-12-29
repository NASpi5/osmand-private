package net.osmand.plus.mine.transit

import java.io.IOException

/**
 * Makes the trains of a journey live. Who planned it goes by the timetable; National Rail knows when each of them really leaves and when it is
 * there, from which platform, and which does not come. The rest of the journey goes by that: see [asOf].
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
			else Journey(plan.legs.asOf(known), plan.fare, plan.isUnsure, plan.isChangeUnsure, plan.isByHand, plan)
	}

	/** What is known of the train of a ride; null if that is no train of Great Britain, or its board does not have it. */
	fun find(ride: Leg, isAsking: Boolean): RideNews? {
		val line = trains.lineOf(ride.atStop()) ?: return null
		val to = line.until?.id ?: return null
		val planned = ride.from.planned ?: ride.from.at
		val train = try {
			trains.train(line, planned, ride.towards, isAsking)
		} catch (e: IOException) {
			trains.train(line, planned, ride.towards, isAsking = false)
		}
		if (train == null || !train.callsAt(to)) {
			return null
		}
		val way = train.way(to)
		return RideNews(train.departure, way.take(way.indexOfFirst { it.id == to } + 1), trains.noticesOf(train), train.company, train.towards, TransitService.NATIONAL_RAIL)
	}

	private companion object {
		/** The boards know nothing of what leaves later than that. */
		const val LATEST_MS = 2 * 3600_000L
		/** One that should have been there by now can be that late. */
		const val PAST_MS = 3600_000L
	}
}
