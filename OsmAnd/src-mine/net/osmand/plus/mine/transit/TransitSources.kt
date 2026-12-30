package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import java.io.IOException

/**
 * Who is asked about public transport: TfL in and around London, everywhere else [Transitous] unless that is switched off, and about the trains of Great Britain
 * [NationalRail] once there is a key for it.
 */
class TransitSources(private val app: OsmandApplication) {

	/** Who knows where the bus or the train of a ride is, and the line as that service calls it. */
	class OfRide(val source: StopSource, val line: LineAtStop)

	private val tfl by lazy { Tfl.forApp(app) }

	/** What TfL knows of whole lines. */
	internal val lines: TflStops get() = tfl.lineStops
	val transitous by lazy { Transitous(app) }
	val rail = NationalRail(app)
	private val liveTrains by lazy { LiveTrains(rail.stops) }

	/** One for each of the others, so that it stays the same one. */
	private val joined = HashMap<StopSource?, StopsWithTrains>()

	/** Who plans a trip between these places; null if nobody may. */
	fun between(from: LatLon, to: LatLon): JourneySource? = if (Tfl.covers(from) && Tfl.covers(to)) tfl else transitous.takeIf { it.isOn }

	/** Who knows what leaves a stop there; null if nobody may tell. */
	fun at(place: BoardPlace): StopSource? {
		val base = if (Tfl.covers(place.latLon)) tfl.stops else transitous.takeIf { it.isOn }?.stops
		return if (rail.isOn && hasTrains(place)) synchronized(joined) { joined.getOrPut(base) { StopsWithTrains(base, rail.stops, ::noTrains) } } else base
	}

	/** The same for a stop on the way of a bus or a train. That it stops there [teller] said, and so the stop has the number that it has with them. */
	fun at(place: BoardPlace, teller: StopSource): StopSource = at(place)?.takeIf { it is StopsWithTrains || it.service == teller.service } ?: teller

	/** It is a railway station of Great Britain. */
	fun hasTrains(place: BoardPlace): Boolean = rail.stops.stationsAt(place).isNotEmpty()

	/** Who tells of a ride of one of these [journeys]: National Rail of a train of Great Britain, and else whoever planned it. */
	fun of(ride: Leg, journeys: JourneySource): OfRide {
		val line = ride.atStop()
		val train = if (rail.isOn) rail.stops.lineOf(line) else null
		return if (train != null) OfRide(rail.stops, train) else OfRide(journeys.stops, line)
	}

	/** The journey as its trains are known by now: see [LiveTrains.read]. */
	fun withTrains(journey: Journey, isWaiting: (() -> Boolean)?): Journey = if (rail.isOn) liveTrains.read(journey, isWaiting) else journey

	/** What National Rail knows of the train of a ride; null if it is none of Great Britain. [isAsking]: false if what is known already is good enough. */
	internal fun trainOf(ride: Leg, isAsking: Boolean): RideNews? = if (rail.isOn) liveTrains.find(ride, isAsking) else null

	/** The same, asked now: whoever does not answer throws. */
	@Throws(IOException::class)
	internal fun askTrain(ride: Leg): RideNews? = if (rail.isOn) liveTrains.ask(ride) else null

	/** What the board of a station has in place of the trains. */
	private fun noTrains(error: IOException): Notice = if (error is KeyRefusedException) Notice(app.getString(R.string.mine_rail_refused), app.getString(R.string.mine_rail_refused_about), Notice.Weight.WARNING)
		else Notice(app.getString(R.string.mine_rail_no_answer), app.getString(R.string.mine_rail_no_answer_about), Notice.Weight.WORD)
}
