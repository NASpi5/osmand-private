package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import java.io.IOException
import java.util.Date
import kotlin.math.abs

/** Stations and stops at landmarks, some of each kind of line that TfL runs. */
private val PLACES = listOf(
	BoardPlace(LatLon(51.5304, -0.1239), "King's Cross St. Pancras", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5073, -0.1223), "Embankment", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5226, -0.1571), "Baker Street", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5393, -0.1427), "Camden Town", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5165, -0.1310), "Tottenham Court Road", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5178, -0.0823), "Liverpool Street", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5281, -0.1337), "Euston", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5461, -0.1040), "Highbury & Islington", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5133, -0.0886), "Bank", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5046, -0.0187), "Canary Wharf", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5416, -0.0042), "Stratford", isRail = true, isBus = false),
	BoardPlace(LatLon(51.5203, -0.1050), "Farringdon", isRail = true, isBus = false),
	BoardPlace(LatLon(51.4925, -0.2233), "Hammersmith", isRail = true, isBus = false),
	BoardPlace(LatLon(51.4950, -0.1833), "Gloucester Road", isRail = true, isBus = false),
	BoardPlace(LatLon(51.3757, -0.0924), "East Croydon", isRail = true, isBus = false),
	BoardPlace(LatLon(51.4965, -0.1408), "Victoria", isRail = true, isBus = false),
	// One that is found by the number on its post: another is nearer to the spot
	BoardPlace(LatLon(51.5080, -0.1262), "Trafalgar Square / Charing Cross Station", isRail = false, isBus = true, code = "48121"),
	BoardPlace(LatLon(51.51251, -0.12871), "Cambridge Circus", isRail = false, isBus = true),
	BoardPlace(LatLon(51.5398, -0.14135), "Camden Town Station", isRail = false, isBus = true),
	BoardPlace(LatLon(51.50187, -0.12637), "Westminster Station / Parliament Square", isRail = false, isBus = true),
	BoardPlace(LatLon(51.49566, -0.14303), "Victoria Station", isRail = false, isBus = true),
)

private val TFL = Tfl(null)
private val stops = TFL.stops

private var asked = 0
private var right = 0
private var wrong = 0
private var unsure = 0

/**
 * The transit lab: the app's own classes ask TfL what leaves some stations and stops, and where each of these buses and trains goes.
 * Whether that holds together is told by the answers themselves: the stop one looks from is on the way, that ends where the
 * departure says, and no stop comes before the one ahead of it.
 */
fun main() {
	for (place in PLACES) {
		println("\n== ${place.name}, ${if (place.isBus) "bus" else "trains"}")
		var board = Board.NONE
		val took = millis { patiently { stops.board(place) { board = it } } }
		println("   ${board.stopName}${board.indicator?.let { ", $it" }.orEmpty()}: ${board.rows.size} rows in $took ms, lines ${board.lines.joinToString(" ") { it.shortName }}")
		board.notices.forEach { println("   ! ${it.weight} ${it.title}: ${it.text.take(120)}") }
		for (row in board.rows) {
			println("   ${row.line.name} > ${row.line.towards} (${row.line.direction}) ${row.departures.take(4).joinToString { "${inMinutes(it.at)} ${it.punctuality} ${it.platform.orEmpty()} ${it.run ?: "-"}" }}")
		}
		// One of each line in each direction, the next to leave and one later on
		for ((_, rows) in board.rows.groupBy { it.line.lineId to it.line.direction }) {
			val row = rows.first()
			for (departure in listOfNotNull(row.departures.first(), row.departures.getOrNull(2))) {
				if (stops.knowsRun(row.line, departure)) {
					open(row.line, departure)
				}
			}
		}
	}
	lastOnes()
	println("\n$right ways as wanted, $wrong not, $unsure of which nobody knows them, $asked questions")
}

/** The last connection of tonight, from Trafalgar Square to King's Cross and to a place further out. */
private fun lastOnes() {
	val london = java.util.TimeZone.getTimeZone("Europe/London")
	val at = java.util.Calendar.getInstance(london).apply {
		add(java.util.Calendar.DAY_OF_YEAR, 1)
		set(java.util.Calendar.HOUR_OF_DAY, 4)
		set(java.util.Calendar.MINUTE, 0)
	}.time
	val clock = java.text.SimpleDateFormat("HH:mm").apply { timeZone = london }
	fun told(journey: Journey) = "${clock.format(journey.start.at)} to ${clock.format(journey.end.at)} by ${journey.legs.filter { !it.isWalk }.joinToString("+") { it.lineName ?: it.mode }}, ${journey.walk} min on foot"
	for ((name, to) in listOf("King's Cross" to LatLon(51.5309, -0.1233), "Alexandra Palace" to LatLon(51.5942, -0.1307))) {
		println("\n== the last connection to $name")
		val search = JourneySearch(TFL, LatLon(51.5080, -0.1281), to, TripTime(at, arriving = true, isLast = true), TransitWish())
		var first = emptyList<Journey>()
		var more: List<Journey>? = null
		patiently { first = search.first() }
		patiently { more = search.more(first) }
		first.forEach { println("   ${told(it)}") }
		println("   and later")
		more?.forEach { println("   ${told(it)}") }
		val last = first.maxOfOrNull { it.start.at }
		val isRight = last != null && first.all { it.firstRide != null && it.end.at <= at } && (more == null || first.none { all -> all.legs.any { it.mode == Leg.BUS } } && more.orEmpty().all { it.start.at >= last })
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} the last connection to $name")
	}
}

private fun open(line: LineAtStop, departure: Departure) {
	var run: Run? = null
	var count = 0
	var first = 0L
	val began = System.nanoTime()
	val took = millis {
		patiently {
			stops.run(line, departure) {
				if (count++ == 0) {
					first = (System.nanoTime() - began) / 1_000_000
				}
				run = it
			}
		}
	}
	val name = "${line.name} from ${line.stop.name} to ${line.towards} ${inMinutes(departure.at)} (${departure.run ?: "no number"})"
	val found = run
	val isSure = !departure.destination.isNullOrEmpty()
	if (found == null) {
		// Where one goes that does not say so is not always known
		if (isSure) wrong++ else unsure++
		println("${if (isSure) "WRONG" else "not known"} $name: no stops, $took ms")
		departure.run?.let(::told)
		return
	}
	val faults = ArrayList<String>()
	val own = found.stops[found.own]
	if (own.id != line.stop.id && stationKey(own.name) != stationKey(line.stop.name)) {
		faults += "it is not on it, but ${own.name}"
	}
	if (found.isWhole != isSure) {
		faults += if (isSure) "where it ends is not on its way" else "it ends, and does not say so"
	} else if (isSure && line.mode != Leg.BUS && Goal(departure.destinationId, departure.destination, false).find(listOf(""), LineRoutes(mapOf("" to found.stops.last()), emptyList(), emptyList()), 0) == null
		&& found.stops.last().id != departure.destinationId) {
		faults += "it ends at ${found.stops.last().name}, not at ${departure.destination}"
	}
	if (found.stops.mapNotNull { it.at }.zipWithNext().any { (a, b) -> b.before(a) }) {
		faults += "the times go back"
	}
	val without = found.stops.drop(found.own).filter { it.at == null }
	if (without.isNotEmpty()) {
		faults += "no time for ${without.size} stops from ${without.first().name} on"
	}
	if (found.next != null && found.next !in found.stops.indices) {
		faults += "it is at stop ${found.next}"
	}
	if (found.stops.any { it.name.isEmpty() }) {
		faults += "a stop without a name"
	}
	val far = listOfNotNull(found.path.firstOrNull()?.let { a -> found.stops.first().place?.let { MapUtils.getDistance(a, it) } },
		found.path.lastOrNull()?.let { a -> found.stops.last().place?.let { MapUtils.getDistance(a, it) } })
	if (far.size < 2 || far.any { it > 450 }) {
		faults += "the line begins or ends ${far.map { it.toInt() }} m off"
	}
	val places = found.stops.mapNotNull { it.place }
	if (found.path.size > 1) {
		val off = LinePlaces(found.path).find(places).maxByOrNull { it.metres }
		if (off != null && off.metres > 450) {
			faults += "a stop is ${off.metres.toInt()} m off the line"
		}
	}
	if (faults.isEmpty()) right++ else wrong++
	println("${if (faults.isEmpty()) "right" else "WRONG"} $name: ${found.stops.size} stops, own ${found.own}, next ${found.next} ${found.whereabouts.orEmpty()}, " +
		"${found.stops.count { it.isLive }} live, ${found.stops.count { it.at != null && !it.isLive }} by the timetable, ${found.path.size} points, " +
		"$count parts, $first and $took ms ${faults.joinToString("; ")}")
	if (faults.isNotEmpty()) {
		println("      " + found.stops.joinToString(" | ") { "${it.name}${it.at?.let { at -> " " + inMinutes(at) }.orEmpty()}${if (it.isLive) "" else "?"}" })
		departure.run?.let(::told)
	}
}

/** What TfL says of it itself. */
private fun told(number: String) = patiently {
	println("      told: " + TFL.vehicle(number).joinToString(" | ") { "${it.lineId} ${it.stopName} ${it.stopId} ${inMinutes(it.at)} ${it.direction} to ${it.destination} (${it.towards})" })
}

/** TfL answers some fifty questions a minute to those without a key. */
private fun patiently(act: () -> Unit) {
	for (go in 1..3) {
		try {
			asked++
			act()
			break
		} catch (e: SourceException) {
			println("   ${e.message}")
			if (e.code != 429) {
				break
			}
			Thread.sleep(60_000)
		} catch (e: IOException) {
			println("   $e")
			break
		}
	}
	Thread.sleep(3_000)
}

private fun millis(act: () -> Unit): Long {
	val began = System.nanoTime()
	act()
	return (System.nanoTime() - began) / 1_000_000 - 3_000
}

private fun inMinutes(at: Date): String {
	val seconds = (at.time - System.currentTimeMillis()) / 1000
	return "${if (seconds < 0) "-" else ""}${abs(seconds) / 60}:${(abs(seconds) % 60).toString().padStart(2, '0')}"
}
