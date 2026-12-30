package net.osmand.plus.mine.transit

/**
 * Knows when nobody is on a journey any more although nobody has said so: some time after one is there, and once it was given up on the way. Without that the
 * phone would stay awake and go on asking. [frequent]: what goes so often that one takes the next one.
 */
internal class JourneyEnd(journey: Journey, private val frequent: Set<String>) {

	/** It can be begun some hours ahead. Until then it is no sign of anything where somebody is, or that they do nothing about a train that is cancelled. */
	private val startsAt = journey.start.at.time
	private val plannedEnd = journey.end.at.time

	/** When one is there, as that was known when there last was something else to do. */
	private var endsAt = plannedEnd

	/** Since when one is there, and since when something stands in the way; 0 if not. */
	private var thereAt = 0L
	private var wrongAt = 0L

	/** How it is at that time. [ride]: the one that somebody sits in, or the next one. [isNew]: there is something else to do than before. */
	fun isOver(now: Long, journey: Journey, progress: Progress, hitch: Pair<Hitch, Int>?, ride: Int?, isNew: Boolean): Boolean {
		val doing = progress.doing
		thereAt = if (doing != Doing.THERE) 0 else if (thereAt == 0L) now else thereAt
		// Whoever still sits in the first train has not given up because of the second one
		val isAtHand = hitch != null && now >= startsAt
				&& (hitch.first == Hitch.ASTRAY || (doing == Doing.WALK || doing == Doing.WAIT) && (ride == null || hitch.second <= ride))
		wrongAt = if (!isAtHand) 0 else if (wrongAt == 0L) now else wrongAt
		// As long as somebody does not walk on, or lets one bus after the other go, all that is ahead moves along with the clock
		val isMoving = doing == Doing.WALK || doing == Doing.WAIT && journey.legs[progress.index].mode in frequent
		if (isNew || !isMoving) {
			endsAt = journey.end.at.time
		}
		return thereAt > 0 && now - thereAt > THERE_MS || wrongAt > 0 && now - wrongAt > GIVEN_UP_MS || now > maxOf(endsAt, plannedEnd) + FORGOTTEN_MS
	}

	private companion object {
		/** So long it says that one is there. */
		const val THERE_MS = 60_000L
		/** Whoever has done nothing about it for so long is on another way. */
		const val GIVEN_UP_MS = 45 * 60_000L
		const val FORGOTTEN_MS = 90 * 60_000L
	}
}
