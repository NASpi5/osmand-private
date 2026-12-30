package net.osmand.plus.mine.directions

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import net.osmand.plus.R
import net.osmand.plus.mine.transit.TripTime
import net.osmand.plus.mine.transit.dayOf
import java.util.Date
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

private const val HOUR = 60
private const val DAY = 24 * HOUR

/** Whole minutes, as OsmAnd counts them: what is left of one is not told. A trip that is no longer than that is one of a minute. */
private fun minutesOf(seconds: Int) = maxOf(1, seconds / 60)

/** How long a trip takes, as Google Maps says it: "32 min", "1 hr 18 min", "7 hr", "1 d 3 hr". */
fun tripTime(context: Context, seconds: Int): String {
	val minutes = minutesOf(seconds)
	val rest = minutes % HOUR
	return when {
		minutes < HOUR -> context.getString(R.string.mine_time_min, minutes)
		minutes >= DAY -> daysOf(context, minutes)
		rest == 0 -> context.getString(R.string.mine_time_hr, minutes / HOUR)
		else -> context.getString(R.string.mine_time_hr_min, minutes / HOUR, rest)
	}
}

/** The same for a tab, of which several have to fit beside each other: "32 min", "1 hr 18", "12 hr". */
fun tabTime(context: Context, seconds: Int): String {
	val minutes = minutesOf(seconds)
	val rest = minutes % HOUR
	return when {
		minutes < HOUR -> context.getString(R.string.mine_time_min, minutes)
		minutes >= DAY -> daysOf(context, minutes)
		minutes >= LONG -> context.getString(R.string.mine_time_hr, (minutes / HOUR.toFloat()).roundToInt())
		rest == 0 -> context.getString(R.string.mine_time_hr, minutes / HOUR)
		else -> context.getString(R.string.mine_time_hr_short, minutes / HOUR, rest)
	}
}

private fun daysOf(context: Context, minutes: Int): String {
	val hours = (minutes % DAY) / HOUR
	return if (hours == 0) context.getString(R.string.mine_time_d, minutes / DAY)
		else context.getString(R.string.mine_time_d_hr, minutes / DAY, hours)
}

/** The same as a large number over a small one: "32" over "min", "6h" over "41m". */
class BigTime(val number: String, val rest: String)

fun bigTime(context: Context, seconds: Int): BigTime {
	val minutes = minutesOf(seconds)
	return when {
		minutes < HOUR -> BigTime(minutes.toString(), context.getString(R.string.mine_time_unit_min))
		minutes >= DAY -> BigTime(context.getString(R.string.mine_time_big_d, minutes / DAY),
			context.getString(R.string.mine_time_big_h, (minutes % DAY) / HOUR))
		else -> BigTime(context.getString(R.string.mine_time_big_h, minutes / HOUR),
			context.getString(R.string.mine_time_big_m, minutes % HOUR))
	}
}

/** From ten hours on nobody plans by the minute. */
private const val LONG = 10 * HOUR

/** "18:30", "Sun, 18:30" when that is not today, and which Sunday where there may be more than one. */
fun timeAndDay(context: Context, at: Date): String = DateUtils.formatDateTime(context, at.time, DateUtils.FORMAT_SHOW_TIME or dayOf(at))

/** The same for a full hour, as short as it goes: "6 PM", "Sun 6 PM". */
fun hourAndDay(context: Context, at: Date): String = DateUtils.formatDateTime(context, at.time, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_TIME or dayOf(at))

/** The hour of one end of a trip, with its day only if the [other] end is on another one: who drives all night arrives on "Fri, 06:10". */
fun timeBeside(context: Context, at: Date, other: Date): String {
	val zone = TimeZone.getDefault()
	return if (dayOf(at.time, zone) == dayOf(other.time, zone)) DateFormat.getTimeFormat(context).format(at) else timeAndDay(context, at)
}

/** An hour, for under a bar: "18:00", "6 PM", "6:30 PM". */
internal fun clockHour(context: Context, at: Date): String = if (DateFormat.is24HourFormat(context)) DateFormat.format("HH:mm", at).toString()
	else DateUtils.formatDateTime(context, at.time, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_TIME)

/** How a day is told: not at all if it is today. */
private fun dayOf(at: Date): Int = when {
	DateUtils.isToday(at.time) -> 0
	abs(at.time - System.currentTimeMillis()) < WEEK_MS -> WEEKDAY
	else -> WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
}

private const val WEEKDAY = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
private const val DAY_MS = 24 * 3600_000L
private const val WEEK_MS = 6 * DAY_MS

/** When to travel: "Leave now", "Depart at 18:30", "Arrive by Sun, 09:00", "Last connection, Fri". */
internal fun askedText(context: Context, time: TripTime): String {
	val at = time.at ?: return context.getString(R.string.mine_transit_now)
	if (time.isLast) {
		val last = context.getString(R.string.mine_when_last_one)
		// The day that ends with that night. That of the night to come needs no word
		val day = Date(at.time - TimeWindow.LAST_NIGHT_MS)
		return if (at.time - System.currentTimeMillis() <= DAY_MS) last else "$last, " + DateUtils.formatDateTime(context, day.time, WEEKDAY or dayOf(day))
	}
	return context.getString(if (time.arriving) R.string.mine_transit_arrive_by else R.string.mine_transit_depart_at) + " " + timeAndDay(context, at)
}
