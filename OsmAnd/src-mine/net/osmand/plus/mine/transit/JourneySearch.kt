package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import java.io.IOException
import kotlin.math.max

/**
 * The questions for the journeys of one trip, one after the other: [first], and then [more] until there is no more to ask for.
 *
 * No service tells the last connection of a day. It is among the journeys that are there by four in the morning after it, but the night buses go until then and
 * would be all of them. So the trains are asked for first, and what goes later than the last of them after that. [now]: what has left before is of no use.
 * [isWanted]: somebody still waits for them.
 */
internal class JourneySearch(private val source: JourneySource, private val from: LatLon, private val to: LatLon, private val time: TripTime, private val wish: TransitWish,
	private val now: Long = System.currentTimeMillis(), private val isWanted: () -> Boolean = { true }) {

	private var count = 0
	private var isByTrain = false

	@Throws(IOException::class)
	fun first(): List<Journey> {
		if (!time.isLast) {
			return source.journeys(from, to, time, wish, isWanted)
		}
		// Whoever has said what to go by gets the last one by that
		if (wish.rides.isEmpty()) {
			val trains = try {
				// A bus may go where the trains are too far away
				connections(source.journeys(from, to, time, wish.copy(rides = Ride.entries.toSet() - Ride.BUS, isOnFoot = true), isWanted))
			} catch (e: SourceException) {
				if (!e.isNothingFound) {
					throw e
				}
				emptyList()
			}
			if (trains.isNotEmpty()) {
				isByTrain = true
				return trains
			}
		}
		val all = source.journeys(from, to, time, wish, isWanted)
		return connections(all).ifEmpty { all }
	}

	/** Others than those that are [known]. Null: there is nothing more to ask for. */
	@Throws(IOException::class)
	fun more(known: List<Journey>): List<Journey>? {
		val number = count++
		return when {
			!time.isLast -> source.others(from, to, time, wish, known, number)
			isByTrain && number == 0 -> connections(source.journeys(from, to, time, wish, isWanted))
			else -> null
		}
	}

	/** Without those that are little more than a long walk, or slower than one: one can always leave later if one goes on foot in the end. */
	private fun connections(journeys: List<Journey>): List<Journey> {
		val onFoot = max(SHORT, MapUtils.getDistance(from, to) * ROUNDABOUT / WALKED)
		val rides = journeys.filter { it.firstRide != null && it.start.at.time > now - GONE_MS && it.minutes <= onFoot }
		val least = rides.minOfOrNull { it.walk } ?: 0
		return rides.filter { it.walk <= least + MORE_WALK }
	}

	private companion object {
		/** Minutes. */
		const val MORE_WALK = 15
		/** Minutes. Nobody walks for the sake of so few. */
		const val SHORT = 30.0
		/** Streets lead to a place by so much more than the way of a bird. */
		const val ROUNDABOUT = 1.3
		/** Metres in a minute. */
		const val WALKED = 80.0
		const val GONE_MS = 60_000L
	}
}
