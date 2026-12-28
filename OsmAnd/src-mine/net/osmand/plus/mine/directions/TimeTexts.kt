package net.osmand.plus.mine.directions

import android.content.Context
import net.osmand.plus.R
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
