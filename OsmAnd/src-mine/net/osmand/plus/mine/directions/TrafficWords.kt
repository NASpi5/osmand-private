package net.osmand.plus.mine.directions

import android.content.Context
import androidx.annotation.ColorRes
import net.osmand.plus.R
import net.osmand.plus.mine.traffic.Load
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationResult

/** What the cars do on a way, in words. Without a [load] it is asked for, and nobody has answered yet. */
class WayTraffic(val load: Load?, val about: String?)

/** Null for a way of which nobody tells that. */
internal fun TrafficTimes.wordsFor(route: RouteCalculationResult, context: Context): WayTraffic? {
	val known = of(route) ?: return if (isComing(route)) WayTraffic(null, null) else null
	val more = tripTime(context, known.delay)
	return WayTraffic(known.load, when {
		known.isClosed -> context.getString(R.string.mine_way_closed)
		known.load == Load.HEAVY -> context.getString(R.string.mine_way_heavy, more)
		known.load == Load.SOME -> context.getString(R.string.mine_way_some, more)
		else -> context.getString(R.string.mine_way_light)
	})
}

/** The colour of the time that a car takes, from green to red. Green as well where nobody knows the traffic. */
@ColorRes
internal fun timeColor(load: Load?, night: Boolean): Int = when (load) {
	Load.HEAVY -> if (night) R.color.mine_late_dark else R.color.mine_late_light
	Load.SOME -> if (night) R.color.mine_early_dark else R.color.mine_early_light
	Load.LIGHT, null -> if (night) R.color.mine_eta_dark else R.color.mine_eta_light
}
