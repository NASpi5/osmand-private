package net.osmand.plus.mine.ways

import net.osmand.data.LatLon
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode

/**
 * The way that a trip still follows after a stop was added to it or left out, or an option was changed: that of the trip as it was before. OsmAnd takes a route away before it looks for
 * the next one, since the phone finds that in a moment. Where only a server finds it ([OnlineWays]) there may be no connection, and then somebody would stand there without any.
 */
class KeptRoute {

	/** What it stops at from here on. Null as long as the route is that of the trip as it is. */
	private var stops: MutableList<LatLon>? = null

	/** The route is one for the trip as it was, and the next one is still to be found. */
	val isOld: Boolean get() = stops != null

	fun canKeep(route: RouteCalculationResult, mode: ApplicationMode): Boolean = route.isCalculated && route.appMode == mode
		&& PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.onlineWays?.hasTold(route) == true

	/** The trip changes. [ahead]: its stops until now. */
	fun keep(ahead: List<LatLon>?) {
		if (stops == null) {
			stops = ArrayList(ahead.orEmpty())
		}
	}

	/** Another route is there, or none. */
	fun forget() {
		stops = null
	}

	/**
	 * The next stop of the [route] is reached. True if the trip goes there no more, and nobody is to hear of it. Else it is the first one of those [ahead], as OsmAnd expects it: others can
	 * have come before it.
	 */
	fun isLeftOut(route: RouteCalculationResult, ahead: MutableList<LatLon>?): Boolean {
		val kept = stops ?: return false
		// The route passes one by itself once that lies behind, as where nobody knew in a tunnel where the phone was
		while (kept.size > route.intermediatePointsToPass) {
			ahead?.remove(kept.removeAt(0))
		}
		val stop = kept.removeFirstOrNull()
		if (stop != null && ahead?.remove(stop) == true) {
			ahead.add(0, stop)
			return false
		}
		route.passIntermediatePoint()
		return true
	}
}
