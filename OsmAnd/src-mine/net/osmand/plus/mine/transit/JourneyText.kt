package net.osmand.plus.mine.transit

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.utils.OsmAndFormatter
import java.util.Formatter
import java.util.Locale

/** A journey in plain words, as it is given to somebody else: when one sets off, what one gets on where, and when one is there. */
internal class JourneyText(private val app: OsmandApplication) {

	private val context: Context get() = app

	fun write(journey: Journey, from: String, to: String): String {
		val lines = ArrayList<String>()
		lines += context.getString(R.string.mine_transit_text_title, from, to)
		lines += "${dayAt(journey.start)}, ${clockAt(journey.start)} – ${clockAt(journey.end)} (${tripTime(context, journey.minutes * 60)})"
		lines += ""
		for (leg in journey.legs) {
			when {
				leg.isStep -> continue
				leg.isWalk -> {
					val time = tripTime(context, leg.minutes * 60)
					lines += if (leg.metres == 0) context.getString(R.string.mine_transit_walk, time)
						else context.getString(R.string.mine_transit_walk_far, time, OsmAndFormatter.getFormattedDistance(leg.metres.toFloat(), app))
				}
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

	private fun clockAt(end: LegEnd): String = DateFormat.getTimeFormat(context).apply { timeZone = end.zone }.format(end.at)

	private fun dayAt(end: LegEnd): String = DateUtils.formatDateRange(context, Formatter(StringBuilder(), Locale.getDefault()), end.at.time,
		end.at.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL, end.zone.id).toString()
}
