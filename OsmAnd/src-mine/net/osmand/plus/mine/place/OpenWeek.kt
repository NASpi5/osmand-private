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
class OpenWeek(val now: OpenNow, val days: List<OpenDay>)

/** Whether a place is open, and what comes next: "Closes 6 pm", or "Open 24 hours". */
class OpenNow(val isOpen: Boolean, val next: String)

/** What the week begins with, for the line under a name and the rows of a list: that takes few questions, where a week takes hundreds. */
fun openNow(context: Context, hours: PlaceHours, now: Calendar = Calendar.getInstance()): OpenNow {
	val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
	val times = OpenTimes(hours, now)
	val closes = times.openUntil(minute)
	if (closes != null) {
		return OpenNow(true, when {
			times.isAllDay(minute, closes) -> context.getString(R.string.mine_place_open_all_day)
			closes - minute <= SOON -> context.getString(R.string.mine_place_closes_soon, timeOf(context, closes))
			else -> context.getString(R.string.mine_place_closes, timeOf(context, closes))
		})
	}
	val opens = times.opensAfter(minute) ?: return OpenNow(false, "")
	val day = opens / DAY
	val at = timeOf(context, opens)
	return OpenNow(false, context.getString(R.string.mine_place_opens, if (day == 0) at else at + " " + namesOfDays().shortWeekdays[weekday(now, day)]))
}

private fun namesOfDays() = DateFormatSymbols.getInstance(Locale.getDefault())

private fun weekday(now: Calendar, day: Int) = (now.get(Calendar.DAY_OF_WEEK) - 1 + day) % 7 + 1

/** "6 pm", "6:30 pm", "18:30". */
private fun timeOf(context: Context, minute: Int): String {
	val of = Calendar.getInstance().apply { set(2024, Calendar.JANUARY, 1, 0, 0) }
	of.add(Calendar.MINUTE, Math.floorMod(minute, DAY))
	if (DateFormat.is24HourFormat(context)) {
		return SimpleDateFormat("HH:mm", Locale.getDefault()).format(of.time)
	}
	val pattern = if (of.get(Calendar.MINUTE) == 0) "h a" else "h:mm a"
	return SimpleDateFormat(pattern, Locale.getDefault()).format(of.time).lowercase(Locale.getDefault())
}

/** Reads the hours by asking when the place is open. */
fun openWeek(context: Context, hours: PlaceHours, now: Calendar = Calendar.getInstance()): OpenWeek {
	val spans = OpenTimes(hours, now).spans()
	val names = namesOfDays()

	fun isWhole(span: IntRange, day: Int) = span.first <= day * DAY && span.last >= (day + 1) * DAY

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
		OpenDay(names.weekdays[weekday(now, day)], when {
			own.isEmpty() -> context.getString(R.string.mine_place_closed)
			own.any { isWhole(it, day) } -> context.getString(R.string.mine_place_open_all_day)
			else -> own.joinToString(", ") { timeOf(context, it.first) + " – " + timeOf(context, it.last) }
		}, holiday(day, own.isEmpty()))
	}
	return OpenWeek(openNow(context, hours, now), days)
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

private const val DAY = OpenTimes.DAY
/** A place that closes in this many minutes closes soon. */
private const val SOON = 60
