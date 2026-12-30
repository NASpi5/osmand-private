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
				start = begin(change(at))
			} else if (!open && start != null) {
				found.add(start..end(change(at)))
				start = null
			}
		}
		start?.let { found.add(it..LAST) }
	}

	/**
	 * What is told of each of so many days, from today on. A night that runs into the next day belongs to the day it began on, but what goes on for longer than a day
	 * has its part in each.
	 */
	fun days(count: Int): List<List<IntRange>> = spans().let { spans -> (0 until count).map { day -> spans.mapNotNull { partOf(it, day * DAY) } } }

	private fun partOf(span: IntRange, from: Int): IntRange? {
		val isLong = span.last - span.first > DAY
		return when {
			isLong && span.first < from + DAY && span.last > from -> maxOf(span.first, from)..minOf(span.last, from + DAY)
			!isLong && span.first in from until from + DAY -> span
			else -> null
		}
	}

	/** When it closes, or the end of all that time where it does not. Null if it is closed at [minute]. */
	fun openUntil(minute: Int): Int? {
		val from = if (!isOpen(minute) && begin(minute + 1) == minute) minute + 1 else minute
		return if (isOpen(from)) (if (hours.isAlways) LAST else next(from, false)?.let { end(it) } ?: LAST).takeIf { it > minute } else null
	}

	/** Null if it does not open again. */
	fun opensAfter(minute: Int): Int? = next(minute + 1, true)?.let { begin(it) }

	/** A place that is open at [minute] and closes at [until] was open since midnight and is until the next one, or for a day from now. */
	fun isAllDay(minute: Int, until: Int): Boolean =
		hours.isAlways || until - minute >= DAY || until >= DAY && (0..minute step STEP).all { isOpen(it) }

	private fun next(from: Int, open: Boolean): Int? =
		if (isOpen(from) == open) from else (from + STEP..LAST step STEP).firstOrNull { isOpen(it) == open }?.let { change(it) }

	/** OsmAnd's parser counts the last minute in: open until 18:00 is closed from 18:01 on. */
	private fun end(closed: Int) = closed - closed % 5

	/** And so where a break is a rule of its own: "13:00-14:00 off" is over from 14:01 on. */
	private fun begin(opened: Int) = if (Math.floorMod(opened, 5) == 1) opened - 1 else opened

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
		/** No place opens for less than this, nor has a break that is shorter. */
		private const val STEP = 15
	}
}
