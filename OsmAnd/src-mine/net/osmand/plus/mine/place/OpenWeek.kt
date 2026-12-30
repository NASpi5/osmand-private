package net.osmand.plus.mine.place

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.StringRes
import net.osmand.plus.R
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** One day, and when the place is open on it: "10 am – 6 pm". [holiday]: "New Year's Day: hours may differ". */
class OpenDay(val name: String, val hours: String, val holiday: String?)

/**
 * When a place is open: whether it is now, what comes next, and the week from today on, as Google Maps tells it.
 * OpenStreetMap writes the hours as rules ("Mo-Th 10:00-18:00; PH off"), and OsmAnd shows the rules.
 */
class OpenWeek(val isOpen: Boolean, val next: String, val days: List<OpenDay>)

/** Reads the hours by asking when the place is open. */
fun openWeek(context: Context, hours: PlaceHours, now: Calendar = Calendar.getInstance()): OpenWeek {
	val spans = OpenSpans(hours, now).spans
	val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
	val names = DateFormatSymbols.getInstance(Locale.getDefault())
	val today = now.get(Calendar.DAY_OF_WEEK)
	fun weekday(day: Int) = (today - 1 + day) % 7 + 1

	fun time(at: Int): String {
		val of = Calendar.getInstance().apply { set(2024, Calendar.JANUARY, 1, 0, 0) }
		of.add(Calendar.MINUTE, Math.floorMod(at, DAY))
		if (DateFormat.is24HourFormat(context)) {
			return SimpleDateFormat("HH:mm", Locale.getDefault()).format(of.time)
		}
		// "6 pm", "6:30 pm"
		val pattern = if (of.get(Calendar.MINUTE) == 0) "h a" else "h:mm a"
		return SimpleDateFormat(pattern, Locale.getDefault()).format(of.time).lowercase(Locale.getDefault())
	}

	fun isWhole(span: IntRange, day: Int) = span.first <= day * DAY && span.last >= (day + 1) * DAY

	val current = spans.firstOrNull { minute >= it.first && minute < it.last }
	val next = if (current != null) {
		val left = current.last - minute
		when {
			left >= DAY || isWhole(current, 0) -> context.getString(R.string.mine_place_open_all_day)
			left <= SOON -> context.getString(R.string.mine_place_closes_soon, time(current.last))
			else -> context.getString(R.string.mine_place_closes, time(current.last))
		}
	} else {
		spans.firstOrNull { it.first > minute }?.let {
			val day = it.first / DAY
			val at = if (day == 0) time(it.first) else time(it.first) + " " + names.shortWeekdays[weekday(day)]
			context.getString(R.string.mine_place_opens, at)
		}.orEmpty()
	}
	fun holiday(day: Int, isClosed: Boolean): String? {
		val (holiday, isTold) = hours.holidayOn((now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, day) }) ?: return null
		return when {
			isTold -> context.getString(nameOf(holiday))
			// Closed on each such day of the week, and so on this one
			isClosed -> null
			else -> mayDiffer(context, holiday)
		}
	}

	val days = (0 until 7).map { day ->
		// A night that runs into the next day belongs to the day it began on
		val own = spans.filter { it.first >= day * DAY && it.first < (day + 1) * DAY || isWhole(it, day) }
		OpenDay(names.weekdays[weekday(day)], when {
			own.isEmpty() -> context.getString(R.string.mine_place_closed)
			own.any { isWhole(it, day) } -> context.getString(R.string.mine_place_open_all_day)
			else -> own.joinToString(", ") { time(it.first) + " – " + time(it.last) }
		}, holiday(day, own.isEmpty()))
	}
	return OpenWeek(current != null, next, days)
}

/** "New Year's Day: hours may differ". */
fun mayDiffer(context: Context, holiday: Holiday): String = context.getString(R.string.mine_holiday_may_differ, context.getString(nameOf(holiday)))

@StringRes
private fun nameOf(holiday: Holiday): Int = when (holiday) {
	Holiday.NEW_YEARS_EVE -> R.string.mine_holiday_new_years_eve
	Holiday.NEW_YEARS_DAY -> R.string.mine_holiday_new_years_day
	Holiday.GOOD_FRIDAY -> R.string.mine_holiday_good_friday
	Holiday.EASTER_SUNDAY -> R.string.mine_holiday_easter_sunday
	Holiday.EASTER_MONDAY -> R.string.mine_holiday_easter_monday
	Holiday.BANK_HOLIDAY -> R.string.mine_holiday_bank
	Holiday.CHRISTMAS_EVE -> R.string.mine_holiday_christmas_eve
	Holiday.CHRISTMAS_DAY -> R.string.mine_holiday_christmas_day
	Holiday.BOXING_DAY -> R.string.mine_holiday_boxing_day
}

private const val DAY = 24 * 60
/** A place that closes in this many minutes closes soon. */
private const val SOON = 60

/** The stretches of time in which a place is open, from yesterday to a week from today, in minutes from today's midnight. */
private class OpenSpans(private val hours: PlaceHours, now: Calendar) {

	private val year = now.get(Calendar.YEAR)
	private val month = now.get(Calendar.MONTH)
	private val date = now.get(Calendar.DAY_OF_MONTH)
	private val moment = now.clone() as Calendar

	val spans: List<IntRange> = ArrayList<IntRange>().also { found ->
		var start = if (isOpen(FIRST)) FIRST else null
		for (at in FIRST + STEP..LAST step STEP) {
			val open = isOpen(at)
			if (open && start == null) {
				start = change(at)
			} else if (!open && start != null) {
				// OsmAnd's parser counts the last minute in: open until 18:00 is closed from 18:01 on
				val end = change(at)
				found.add(start..end - end % 5)
				start = null
			}
		}
		start?.let { found.add(it..LAST) }
	}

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

	private companion object {
		const val FIRST = -DAY
		const val LAST = 8 * DAY
		/** No place opens for less than this. */
		const val STEP = 30
	}
}
