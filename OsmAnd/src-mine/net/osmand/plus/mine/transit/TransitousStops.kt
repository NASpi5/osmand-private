package net.osmand.plus.mine.transit

import net.osmand.plus.mine.transit.TransitousReader.StopTime
import net.osmand.util.MapUtils
import java.io.IOException
import java.net.URLEncoder
import kotlin.math.abs

/**
 * What [Transitous] knows of stops outside London: what leaves them by the timetable, live where the operator says so, and all the
 * stops of each of these buses and trains.
 */
internal class TransitousStops(private val transitous: Transitous, private val reader: TransitousReader) : StopSource {

	override val service: TransitService get() = TransitService.TRANSITOUS

	/** It asks to be spared: once a minute is enough for what is mostly a timetable. */
	override val restMillis: Long get() = 60_000L

	/** It knows the stops by numbers of its own, so they are looked for around the spot. */
	@Throws(IOException::class)
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		val around = "center=${transitous.point(place.latLon)}"
		// The stop on the other side of the road has the same name, and its buses go the other way
		val all = if (place.isRail) ask("$around&radius=$STATION_RADIUS_M&n=$MANY&mode=$RAILS")
			else ask("$around&radius=$STOP_RADIUS_M&exactRadius=true&n=$FEW").let { times -> atOneStop(times, place) }
		val rows = all.groupBy { "${it.line.name}/${it.line.towards}" }.values.map { times -> BoardRow(times.first().line, times.map { it.departure }, this) }
		val lines = all.map { it.line }.distinctBy { it.name }.map { StopLine(it.lineId ?: it.name, it.name, it.mode, it.color) }.sortedWith(TflStops.LINE_ORDER)
		tell(Board(place.name, null, rows, lines))
	}

	/** Of all that are around the spot: the one that is looked for, or the nearest. */
	private fun atOneStop(times: List<StopTime>, place: BoardPlace): List<StopTime> {
		val stops = times.map { it.line.stop }
		val stop = stops.firstOrNull { it.id == place.stopId } ?: stops.filter { it.place != null }.minByOrNull { MapUtils.getDistance(it.place, place.latLon) }
		return times.filter { it.line.stop.id == stop?.id }
	}

	@Throws(IOException::class)
	override fun departures(line: LineAtStop): List<Departure>? {
		val stop = line.stop.id ?: return null
		return ask("stopId=${encoded(stop)}&n=$FEW&window=$WINDOW_S").filter { it.line.name == line.name && it.line.towards == line.towards }.map { it.departure }
	}

	private fun ask(wanted: String): List<StopTime> {
		val latest = System.currentTimeMillis() + LATEST_MS
		val times = reader.objects(transitous.ask("stoptimes", wanted).optJSONArray("stopTimes")).mapNotNull(reader::parseStopTime).filter { it.departure.at.time < latest }
		// A train that goes from one country to the next can be in the timetables of both. Then one of them may know where it is
		return times.groupBy { it.train ?: it }.values.map { same -> same.firstOrNull { it.departure.punctuality != Punctuality.PLANNED } ?: same.first() }
			.sortedBy { it.departure.at }
	}

	override fun knowsRun(line: LineAtStop, departure: Departure): Boolean = departure.run != null

	@Throws(IOException::class)
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) {
		val answer = transitous.ask("trip", "tripId=${encoded(departure.run ?: return)}")
		val ride = reader.objects(answer.optJSONArray("legs")).firstNotNullOfOrNull { reader.parseLeg(it, isStepFree = false) } ?: return
		val start = ride.from.let { Stop(it.name, it.place, it.stopId, it.at, it.planned, it.isLive, it.platform) }
		// If all of it does not come, that need not be said of each stop
		val stops = (listOf(start) + ride.stops).let { all -> if (ride.isCancelled) all.map { Stop(it.name, it.place, it.id, it.at, it.planned, it.isLive, it.platform, isCancelled = true) } else all }
		// It can come by there more than once
		val here = stops.indices.filter { stops[it].id == line.stop.id }.ifEmpty { stops.indices.filter { stops[it].name == line.stop.name } }
		val own = here.minByOrNull { abs((stops[it].at ?: departure.at).time - departure.at.time) } ?: return
		val now = System.currentTimeMillis()
		val next = if (ride.from.isLive) stops.indexOfFirst { (it.at?.time ?: 0L) > now }.takeIf { it > 0 } else null
		tell(Run(stops, own, next, null, ride.path, ride.notices, ride.company))
	}

	private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")

	private companion object {
		const val RAILS = "HIGHSPEED_RAIL,LONG_DISTANCE,NIGHT_RAIL,REGIONAL_RAIL,SUBURBAN,SUBWAY,TRAM,FUNICULAR,FERRY,AERIAL_LIFT"
		const val STATION_RADIUS_M = 250
		const val STOP_RADIUS_M = 60
		const val MANY = 60
		const val FEW = 30
		const val WINDOW_S = 5400
		/** What leaves later than that is of another day. */
		const val LATEST_MS = 20 * 3600_000L
	}
}
