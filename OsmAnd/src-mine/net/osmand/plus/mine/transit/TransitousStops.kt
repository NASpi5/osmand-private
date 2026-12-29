package net.osmand.plus.mine.transit

import net.osmand.util.MapUtils
import java.io.IOException
import java.net.URLEncoder
import kotlin.math.abs

/**
 * What [Transitous] knows of stops outside London: what leaves them by the timetable, live where the operator says so, and all the
 * stops of each of these buses and trains.
 */
internal class TransitousStops(private val service: Transitous, private val reader: TransitousReader) : StopSource {

	/** It asks to be spared: once a minute is enough for what is mostly a timetable. */
	override val restMillis: Long get() = 60_000L

	/** It knows the stops by numbers of its own, so they are looked for around the spot. */
	@Throws(IOException::class)
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		val around = "center=${service.point(place.latLon)}"
		// The stop on the other side of the road has the same name, and its buses go the other way
		val all = if (place.isRail) ask("$around&radius=$STATION_RADIUS_M&n=$MANY&mode=$RAILS")
			else ask("$around&radius=$STOP_RADIUS_M&exactRadius=true&n=$FEW").let { times -> nearest(times, place) }
		val rows = all.groupBy { (line, _) -> "${line.name}/${line.towards}" }.values
			.map { times -> BoardRow(times.first().first, times.map { it.second }, this) }
		val lines = all.map { it.first }.distinctBy { it.name }.map { StopLine(it.lineKey, it.name, it.mode, it.color) }.sortedWith(TflStops.LINE_ORDER)
		tell(if (rows.isEmpty()) Board.NONE else Board(place.name, null, rows, lines))
	}

	private fun nearest(times: List<Pair<LineAtStop, Departure>>, place: BoardPlace): List<Pair<LineAtStop, Departure>> {
		val stop = times.map { it.first.stop }.filter { it.place != null }.minByOrNull { MapUtils.getDistance(it.place, place.latLon) }
		return times.filter { it.first.stop.id == stop?.id }
	}

	@Throws(IOException::class)
	override fun departures(line: LineAtStop): List<Departure>? {
		val stop = line.stop.id ?: return null
		return ask("stopId=${encoded(stop)}&n=$FEW&window=$WINDOW_S").filter { (other, _) -> other.name == line.name && other.towards == line.towards }
			.map { it.second }
	}

	private fun ask(wanted: String): List<Pair<LineAtStop, Departure>> {
		val latest = System.currentTimeMillis() + LATEST_MS
		return reader.objects(service.ask("stoptimes", wanted).optJSONArray("stopTimes")).mapNotNull(reader::parseStopTime)
			.filter { it.second.at.time < latest }.sortedBy { it.second.at }
	}

	override fun knowsRun(line: LineAtStop, departure: Departure): Boolean = departure.run != null

	@Throws(IOException::class)
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) {
		val answer = service.ask("trip", "tripId=${encoded(departure.run ?: return)}")
		val ride = reader.objects(answer.optJSONArray("legs")).firstNotNullOfOrNull { reader.parseLeg(it, isStepFree = false) } ?: return
		val start = ride.from.let { Stop(it.name, it.place, it.stopId, it.at, it.planned, it.isLive, it.platform) }
		val stops = listOf(start) + ride.stops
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
