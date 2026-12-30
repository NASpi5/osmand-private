package net.osmand.plus.mine.transit

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.utils.OsmAndFormatter
import java.util.Date
import java.util.Formatter
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** A journey in plain words, as it is given to somebody else: when one sets off, what one gets on where, and when one is there. */
internal class JourneyText(private val app: OsmandApplication) {

	private val context: Context get() = app

	fun write(journey: Journey, from: String, to: String): String {
		val lines = ArrayList<String>()
		lines += context.getString(R.string.mine_transit_text_title, from, to)
		val arrives = if (journey.end.day == journey.start.day) clockAt(journey.end) else "${dayAt(journey.end)}, ${clockAt(journey.end)}"
		lines += "${dayAt(journey.start)}, ${clockAt(journey.start)} – $arrives (${tripTime(context, journey.minutes * 60)})"
		lines += ""
		for (leg in journey.legs) {
			when {
				leg.isStep -> continue
				leg.isWalk -> lines += walk(context, leg, OsmAndFormatter.getFormattedDistance(leg.metres.toFloat(), app))
				else -> {
					val towards = leg.towards?.let { " " + context.getString(R.string.mine_transit_towards, it) }.orEmpty()
					val stop = listOfNotNull(leg.from.name, leg.from.platform).joinToString(", ")
					lines += "${clockAt(leg.from)} ${leg.lineName ?: leg.mode}$towards ${context.getString(R.string.mine_transit_from_stop, stop)}"
					lines += "${clockAt(leg.to)} ${leg.to.name}"
				}
			}
		}
		journey.fare?.let { lines += "\n" + context.getString(R.string.mine_transit_fare, it) }
		return lines.joinToString("\n")
	}

	private fun clockAt(end: LegEnd): String = clock(context, end.at, end.zone)

	private fun dayAt(end: LegEnd): String = DateUtils.formatDateRange(context, Formatter(StringBuilder(), Locale.getDefault()), end.at.time,
		end.at.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL, end.zone.id).toString()
}

/** "Walk 8 min (0.4 mi)", or how long one is driven. [distance]: that of the leg, if it is known. */
internal fun walk(context: Context, leg: Leg, distance: String): String {
	val time = tripTime(context, leg.minutes * 60)
	return if (leg.metres == 0) context.getString(if (leg.isDriven) R.string.mine_transit_drive else R.string.mine_transit_walk, time)
		else context.getString(if (leg.isDriven) R.string.mine_transit_drive_far else R.string.mine_transit_walk_far, time, distance)
}

/** "11:02 – 11:34", and which day that is if it is not today. Both days, if one gets there on another one. */
internal fun hours(context: Context, journey: Journey, now: Long): String {
	val start = journey.start
	val end = journey.end
	val from = clock(context, start.at, start.zone)
	val to = clock(context, end.at, end.zone)
	return when {
		start.day != end.day -> "$from (${weekday(context, start)}) – $to (${weekday(context, end)})"
		start.day != dayOf(now, start.zone) -> "$from – $to (${weekday(context, start)})"
		else -> "$from – $to"
	}
}

/** "11:34", "Thu, 11:34" if that is not today. */
internal fun clockAndDay(context: Context, end: LegEnd, now: Long): String =
	clock(context, end.at, end.zone).let { if (end.day == dayOf(now, end.zone)) it else "${weekday(context, end)}, $it" }

/** "Wed", by the clocks there. */
internal fun weekday(context: Context, end: LegEnd): String = DateUtils.formatDateRange(context, Formatter(StringBuilder(), Locale.getDefault()), end.at.time, end.at.time,
	DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY, end.zone.id).toString()

/** The time of day by the clocks there. */
internal fun clock(context: Context, at: Date, zone: TimeZone): String = DateFormat.getTimeFormat(context).apply { timeZone = zone }.format(at)

/** "On time", "3 min late", "Live", "Scheduled". */
internal fun standing(context: Context, at: Date, planned: Date?, punctuality: Punctuality): String {
	val minutes = abs(((at.time - (planned ?: at).time) / 60_000.0).roundToInt())
	fun by(@StringRes some: Int, @StringRes counted: Int) = if (minutes == 0) context.getString(some) else context.getString(counted, minutes)
	return when (punctuality) {
		Punctuality.ON_TIME -> context.getString(R.string.mine_transit_state_on_time)
		Punctuality.EARLY -> by(R.string.mine_transit_state_early, R.string.mine_transit_state_early_by)
		Punctuality.LATE -> by(R.string.mine_transit_state_late, R.string.mine_transit_state_late_by)
		Punctuality.LIVE -> context.getString(R.string.mine_transit_state_live)
		Punctuality.PLANNED -> context.getString(R.string.mine_transit_state_planned)
	}
}
