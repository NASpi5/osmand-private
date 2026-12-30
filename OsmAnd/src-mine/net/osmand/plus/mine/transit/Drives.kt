package net.osmand.plus.mine.transit

import java.io.IOException
import kotlin.math.abs

/** One of the two ends of a trip. */
enum class TripEnd { START, DESTINATION }

/**
 * A village without a bus, or a castle on its hill: no stop is near enough to walk, and a service finds nothing, or nothing that is there before the next day. Then somebody has to
 * drive to the station, or from it. Which of the two ends is so far away the service does not say. It is asked for the end of the trip first, where one is a stranger: a stop that one
 * can walk to is better than any car.
 *
 * [before]: the ends where that was so when the same was asked a while ago, none if it was so at neither, null if nobody knows. [isWanted]: somebody still waits for that. [ask]: what
 * there is if somebody drives at these ends.
 */
internal class Drives(private val before: Set<TripEnd>?, private val isWanted: () -> Boolean, private val ask: (Set<TripEnd>) -> List<Journey>) {

	/** The ends that it was asked for with success, or none. Null as long as it was not asked. */
	var ends: Set<TripEnd>? = null
		private set

	/** What there is with a car where there is nothing without one. */
	@Throws(IOException::class)
	fun all(): List<Journey> = find { it }

	/**
	 * If all the [others] take until another day: those with a car that are hours better, and no more of them than leave room for the others. They are an extra, and whatever goes wrong
	 * with that is no reason to go without what is there. [time]: when one wants to set off or to be there. The last connection of a day is one that needs no car.
	 */
	fun better(others: List<Journey>, time: TripTime, now: Long): List<Journey> {
		val usable = others.filter { !it.isBroken }.ifEmpty { others }
		val best = (if (time.arriving) usable.maxByOrNull { it.start.at } else usable.minByOrNull { it.end.at }) ?: return emptyList()
		val edge = if (time.arriving) best.start else best.end
		val asked = time.at?.time ?: now
		if (time.isLast || before?.isEmpty() == true || abs(edge.at.time - asked) < LONG_MS || edge.day == dayOf(asked, edge.zone)) {
			return emptyList()
		}
		val found = try {
			find { journeys ->
				journeys.filter { it.driven.isNotEmpty() && !it.isBroken && (if (time.arriving) it.start.at.time - edge.at.time else edge.at.time - it.end.at.time) >= BETTER_MS }
			}
		} catch (e: IOException) {
			emptyList()
		}
		return (if (time.arriving) found.sortedByDescending { it.start.at } else found.sortedBy { it.end.at }).take(MOST)
	}

	private fun find(choose: (List<Journey>) -> List<Journey>): List<Journey> {
		var error: SourceException? = null
		for (ends in (listOfNotNull(before?.ifEmpty { null }) + ALL).distinct()) {
			if (!isWanted()) {
				return emptyList()
			}
			val found = try {
				choose(ask(ends))
			} catch (e: SourceException) {
				if (e.isPassing) {
					throw e
				}
				// The service calls this an experiment, and may know of it no longer. Anything else is told once the other ends had nothing either
				error = error ?: e.takeIf { it.code !in NOT_KNOWN }
				emptyList()
			}
			if (found.isNotEmpty()) {
				this.ends = ends
				return found
			}
		}
		error?.let { throw it }
		ends = emptySet()
		return emptyList()
	}

	private companion object {
		val ALL = listOf(setOf(TripEnd.DESTINATION), setOf(TripEnd.START), setOf(TripEnd.START, TripEnd.DESTINATION))
		/** What a service says to a question that it does not understand, or has nothing for. */
		val NOT_KNOWN = setOf(400, 404, 422)
		const val LONG_MS = 4 * 3600_000L
		const val BETTER_MS = 2 * 3600_000L
		const val MOST = 4
	}
}
