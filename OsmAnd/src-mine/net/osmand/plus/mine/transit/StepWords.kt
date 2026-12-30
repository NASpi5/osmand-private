package net.osmand.plus.mine.transit

import android.content.Context
import androidx.annotation.DrawableRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.utils.OsmAndFormatter
import kotlin.math.max
import kotlin.math.roundToInt

/** What there is to do now on a journey, in words: at the head of its sheet and in the notification. */
internal class StepWords(private val app: OsmandApplication) {

	class Words(
		val title: String,
		val text: String,
		/** The same in some seven letters, for the status bar; null if there is nothing to count. */
		val short: String?,
		@DrawableRes val icon: Int,
		/** The ride that it is about; null for a walk, and where something stands in the way. */
		val ride: Leg? = null,
		/** Something is wrong. */
		val isHitch: Boolean = false
	)

	private val context: Context get() = app

	/** [to]: where the journey goes. What stands in the way of the next ride, or of the one that is under way, takes the place of what there would be to do. */
	fun of(journey: Journey, progress: Progress, hitch: Pair<Hitch, Int>?, to: String, now: Long): Words {
		val index = progress.index
		if (hitch != null && hitch.second <= ((index..journey.legs.lastIndex).firstOrNull { !journey.legs[it].isWalk } ?: index)) {
			return of(hitch, journey)
		}
		val leg = journey.legs[index]
		val next = journey.legs.drop(if (leg.isWalk) index + 1 else index).firstOrNull { !it.isWalk }
		return when (progress.doing) {
			Doing.LEAVE -> {
				val left = whole(leg.from.at.time - now)
				Words(if (left == 0) context.getString(R.string.mine_transit_now) else context.getString(R.string.mine_follow_leave_in, tripTime(context, left * 60)),
					listOfNotNull(clock(context, leg.from.at, leg.from.zone), next?.let(::leaving), next?.let(::standing)).joinToString(DOT), short(left), R.drawable.mine_ic_clock)
			}
			Doing.WALK -> {
				val left = max(1, minutes(leg.to.at.time - now))
				val isChange = next != null && journey.legs.getOrNull(index - 1)?.isWalk == false && stationKey(leg.from.name) == stationKey(leg.to.name)
				Words(if (next != null && isChange) context.getString(R.string.mine_follow_change, taken(next))
						else context.getString(if (leg.isDriven) R.string.mine_follow_drive_to else R.string.mine_follow_walk_to, next?.from?.name ?: to),
					listOfNotNull(progress.metres.takeIf { it > 0 }?.let { OsmAndFormatter.getFormattedDistance(it.toFloat(), app) }, tripTime(context, left * 60), next?.let(::leaving)).joinToString(DOT),
					short(left), modeIcon(leg.mode))
			}
			Doing.WAIT -> {
				val left = whole(leg.from.at.time - now)
				val towards = leg.towards
				Words(if (towards == null) context.getString(R.string.mine_follow_take, taken(leg)) else context.getString(R.string.mine_follow_take_to, taken(leg), towards),
					(if (leg.from.isHeld) listOf(context.getString(R.string.mine_transit_state_late), leg.from.platform)
						else listOf(if (left == 0) context.getString(R.string.mine_transit_leaves_now) else if (left < COUNTED) context.getString(R.string.mine_transit_in_min, left) else null,
							clock(context, leg.from.at, leg.from.zone), leg.from.platform, standing(leg))).filterNotNull().joinToString(DOT),
					if (leg.from.isHeld) null else short(left), modeIcon(leg.mode), leg)
			}
			Doing.RIDE, Doing.GET_OFF -> {
				val left = max(1, leg.stops.size - progress.next)
				val there = context.getString(R.string.mine_follow_there_at, clock(context, leg.to.at, leg.to.zone))
				if (progress.doing == Doing.GET_OFF) {
					Words(context.getString(R.string.mine_follow_get_off_next), "${leg.to.name}$DOT$there", context.getString(R.string.mine_follow_get_off), modeIcon(leg.mode), leg)
				} else {
					val stops = context.resources.getQuantityString(if (progress.isByClock) R.plurals.mine_follow_about_stops_left else R.plurals.mine_follow_stops_left, left, left)
					Words(context.getString(R.string.mine_follow_get_off_at, leg.to.name), if (leg.stops.isEmpty()) there else "$stops$DOT$there",
						if (leg.stops.isEmpty()) short(minutes(leg.to.at.time - now)) else context.resources.getQuantityString(R.plurals.mine_follow_stops, left, left), modeIcon(leg.mode), leg)
				}
			}
			Doing.THERE -> Words(context.getString(R.string.mine_notice_there), to, null, R.drawable.mine_ic_flag)
		}
	}

	/** What stands in the way, and why. */
	fun of(hitch: Pair<Hitch, Int>, journey: Journey): Words {
		val leg = journey.legs[hitch.second]
		val from = leg.from
		val time = clock(context, from.planned ?: from.at, from.zone)
		val look = context.getString(R.string.mine_follow_look)
		// Whoever knows of it may know why
		val reason = leg.notices.firstOrNull { it.weight == Notice.Weight.SEVERE }?.text?.ifEmpty { null }
		return when (hitch.first) {
			Hitch.CANCELLED -> hitch(context.getString(R.string.mine_transit_cancelled, nameOf(leg), time), reason ?: look)
			Hitch.PASSES -> hitch(context.getString(R.string.mine_follow_passes, leg.to.name), reason ?: look)
			Hitch.MISSED -> hitch(context.getString(R.string.mine_follow_late, taken(leg), time), look)
			Hitch.LEFT -> hitch(context.getString(R.string.mine_follow_left, nameOf(leg), clock(context, from.at, from.zone)), look)
			Hitch.ASTRAY -> hitch(context.getString(R.string.mine_follow_astray), context.getString(R.string.mine_follow_astray_about))
		}
	}

	/** When one is there, and in how long. */
	fun arrival(journey: Journey, now: Long): String =
		context.getString(R.string.mine_notice_arrival, clock(context, journey.end.at, journey.end.zone), tripTime(context, minutes(journey.end.at.time - now) * 60))

	private fun hitch(title: String, about: String) = Words(title, about, null, R.drawable.mine_ic_alert, isHitch = true)

	private fun leaving(ride: Leg): String = context.getString(R.string.mine_follow_at, nameOf(ride), clock(context, ride.from.at, ride.from.zone))

	/** Nothing where only the timetable has it. */
	private fun standing(ride: Leg): String? = ride.from.punctuality.takeIf { it != Punctuality.PLANNED && it != Punctuality.LIVE }?.let { standing(context, ride.from.at, ride.from.planned, it) }

	/** "Bus 43", "Victoria line", "DLR", "Great Western Railway". */
	private fun nameOf(ride: Leg): String {
		val name = ride.lineName ?: ride.mode
		return if (ride.mode in ON_THE_ROAD && name.any(Char::isDigit)) context.getString(R.string.mine_follow_bus_named, name) else if (isColour(ride, name)) context.getString(R.string.mine_follow_line, name) else name
	}

	/** The same after "Take", "Change to" and "Too late for": "bus 43", "the Victoria line", "U2", "the train". */
	private fun taken(ride: Leg): String {
		val name = ride.lineName ?: ride.mode
		return when {
			ride.mode in ON_THE_ROAD && name.any(Char::isDigit) -> context.getString(R.string.mine_follow_bus, name)
			ride.mode == RailStops.RAIL -> context.getString(R.string.mine_follow_the_train)
			name.any(Char::isDigit) -> name
			else -> context.getString(R.string.mine_follow_the, nameOf(ride))
		}
	}

	/** The lines of London's Tube and Overground have names that say nothing without that word. */
	private fun isColour(ride: Leg, name: String): Boolean = ride.mode in NAMED && name.none(Char::isDigit) && !name.contains(LINE, ignoreCase = true) && !name.contains(NETWORK, ignoreCase = true)

	private fun short(minutes: Int): String? = if (minutes in 1 until COUNTED) context.getString(R.string.mine_time_min, minutes) else null

	private fun minutes(millis: Long): Int = max(0, (millis / 60_000.0).roundToInt())

	/** Of the time that is left until something leaves: it is not to look like more than it is. */
	private fun whole(millis: Long): Int = (max(0L, millis) / 60_000).toInt()

	private companion object {
		const val DOT = " · "
		const val LINE = "line"
		const val NETWORK = "overground"
		val NAMED = setOf("tube", "overground")
		val ON_THE_ROAD = setOf(Leg.BUS, "coach")
	}
}
