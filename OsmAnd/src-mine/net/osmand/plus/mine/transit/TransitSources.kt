package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication

/** Who is asked about public transport: TfL in and around London, and everywhere else [Transitous] once it is turned on. */
class TransitSources(app: OsmandApplication) {

	private val tfl by lazy { Tfl.forApp(app) }
	val transitous by lazy { Transitous(app) }

	/** Who plans a trip between these places; null if nobody does yet. */
	fun between(from: LatLon, to: LatLon): JourneySource? = if (Tfl.covers(from) && Tfl.covers(to)) tfl else transitous.takeIf { it.isOn }

	/** Who knows what leaves a stop there; null if nobody does yet. */
	fun at(place: LatLon): StopSource? = if (Tfl.covers(place)) tfl.stops else transitous.takeIf { it.isOn }?.stops
}
