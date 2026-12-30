package net.osmand.plus.mine.place

import java.util.Calendar

/** When a place is open, from yesterday to a week from today, in minutes from today's midnight. Found by asking whether it is open then. */
class OpenTimes(private val hours: PlaceHours, now: Calendar) {

	private val year = now.get(Calendar.YEAR)
	private val month = now.get(Calendar.MONTH)
	private val date = now.get(Calendar.DAY_OF_MONTH)
	private val moment = now.clone() as Calendar

	/** The stretches of time in which it is. */
	fun spans(): List<IntRange> = ArrayList<IntRange>().also { found ->
		var start = if (isOpen(FIRST)) FIRST else null
		for (at in FIRST + STEP..LAST step STEP) {
			val open = isOpen(at)
			if (open && start == null) {
				start = change(at)
			} else if (!open && start != null) {
				found.add(start..end(change(at)))
				start = null
			}
		}
		start?.let { found.add(it..LAST) }
	}

	/** When it closes, or the end of all that time where it does not. Null if it is closed at [minute]. */
	fun openUntil(minute: Int): Int? =
		if (isOpen(minute)) (next(minute, false)?.let { end(it) } ?: LAST).takeIf { it > minute } else null

	/** Null if it does not open again. */
	fun opensAfter(minute: Int): Int? = next(minute + 1, true)

	/** A place that is open at [minute] and closes at [until] was open since midnight and is until the next one, or for a day from now. */
	fun isAllDay(minute: Int, until: Int): Boolean =
		until - minute >= DAY || until >= DAY && (0..minute step STEP).all { isOpen(it) }

	private fun next(from: Int, open: Boolean): Int? =
		if (isOpen(from) == open) from else (from + STEP..LAST step STEP).firstOrNull { isOpen(it) == open }?.let { change(it) }

	/** OsmAnd's parser counts the last minute in: open until 18:00 is closed from 18:01 on. */
	private fun end(closed: Int) = closed - closed % 5

	private fun isOpen(minute: Int): Boolean {
		// Minutes beyond an hour or before the day run over into the next hours and days
		moment.set(year, month, date, 0, minute, 0)
		return hours.isOpen(moment)
	}

	/** The minute from which on it is as at [at], and not as a step before. */
	private fun change(at: Int): Int {
		val then = isOpen(at)
		var before = at - STEP
		var after = at
		while (after - before > 1) {
			val middle = (before + after) / 2
			if (isOpen(middle) == then) after = middle else before = middle
		}
		return after
	}

	companion object {
		const val DAY = 24 * 60
		private const val FIRST = -DAY
		private const val LAST = 8 * DAY
		/** No place opens for less than this. */
		private const val STEP = 30
	}
}
