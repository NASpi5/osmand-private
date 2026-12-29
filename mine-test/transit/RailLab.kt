package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

private var right = 0
private var wrong = 0

private fun check(what: String, isRight: Boolean, found: Any? = null) {
	if (isRight) right++ else wrong++
	println("${if (isRight) "right" else "WRONG"} $what${if (isRight || found == null) "" else ": $found"}")
}

private val CLOCK = SimpleDateFormat("HH:mm").apply { timeZone = TimeZone.getTimeZone("Europe/London") }
private const val MINUTE = 60_000L

/** The full minute that it is now: the trains of the lab are so many minutes from it. */
private val NOW = System.currentTimeMillis() / MINUTE * MINUTE

private fun inMinutes(minutes: Int) = Date(NOW + minutes * MINUTE)

/** A stop of a train that is made up, in minutes from now. [late]: so much later than planned; null: "Delayed", nobody says how much. */
private class Call(val code: String, val planned: Int, var late: Int? = 0, var isCancelled: Boolean = false)

private class Train(val company: String, val calls: List<Call>, val platform: String? = null, val isBus: Boolean = false, var reason: String? = null, val coaches: Int = 0,
	/** Where some of its coaches go from one of these stops. */
	val part: List<Call> = emptyList()) {
	var isCancelled = false
	var isWithout = false
}

/** National Rail's boards over trains that are made up, in the shape that its own have. */
private class MadeUp(override val stations: RailStations, val trains: MutableList<Train> = ArrayList()) : RailBoards {

	var failure: IOException? = null
	var asked = 0
	var messages = emptyList<String>()
	private val reader = RailReader(stations)

	override fun board(station: RailStation, to: RailStation?, offset: Int, isWhole: Boolean): RailBoard {
		asked++
		failure?.let { throw it }
		val here = trains.filter { train ->
			val index = train.calls.indexOfFirst { it.code == station.code }
			val call = train.calls.getOrNull(index)
			// It is there until two minutes after it has left
			index >= 0 && index < train.calls.lastIndex && call != null && call.planned >= offset - 60 && call.planned <= offset + 120 && (call.late == null || call.planned + (call.late ?: 0) > -2) &&
				call.planned + (call.late ?: 0) >= offset && (to == null || (train.calls.drop(index + 1) + train.part).any { it.code == to.code })
		}.sortedBy { it.calls.first { call -> call.code == station.code }.planned }
		val o = JSONObject().put("locationName", station.name).put("crs", station.code)
		for ((name, isBus) in listOf("trainServices" to false, "busServices" to true)) {
			o.put(name, JSONArray(here.filter { it.isBus == isBus }.take(if (isWhole) RailBoards.MOST_WHOLE else 100).map { service(it, station, isWhole) }))
		}
		o.put("nrccMessages", JSONArray(messages.map { JSONObject().put("Value", it) }))
		return reader.read(JSONObject(o.toString()), System.currentTimeMillis())
	}

	private fun service(train: Train, station: RailStation, isWhole: Boolean): JSONObject {
		val index = train.calls.indexOfFirst { it.code == station.code }
		val call = train.calls[index]
		val o = JSONObject().put("std", CLOCK.format(inMinutes(call.planned))).put("etd", if (train.isCancelled || call.isCancelled) "Cancelled" else word(call)).put("operator", train.company)
			.put("isCancelled", train.isCancelled || call.isCancelled).put("platform", train.platform ?: JSONObject.NULL).put("length", train.coaches)
			.put("destination", JSONArray(listOfNotNull(train.calls.last(), train.part.lastOrNull()).map { end(it.code) }))
		train.reason?.let { o.put(if (train.isCancelled) "cancelReason" else "delayReason", it) }
		if (isWhole) {
			val lists = listOf(train.calls.drop(index + 1), train.part).filter { it.isNotEmpty() }
			o.put("subsequentCallingPoints", JSONArray(lists.map { calls -> JSONObject().put("callingPoint", JSONArray(calls.map { point(it) })) }))
		}
		return o
	}

	private fun end(code: String) = JSONObject().put("locationName", stations[code]?.name).put("crs", code).put("via", JSONObject.NULL)

	private fun point(call: Call) = JSONObject().put("locationName", stations[call.code]?.name).put("crs", call.code).put("st", CLOCK.format(inMinutes(call.planned)))
		.put("et", if (call.isCancelled) "Cancelled" else word(call)).put("isCancelled", call.isCancelled)

	private fun word(call: Call): String = call.late.let { if (it == null) "Delayed" else if (it == 0) "On time" else CLOCK.format(inMinutes(call.planned + it)) }
}

private val ZONE = TimeZone.getTimeZone("Europe/London")

private fun end(boards: MadeUp, code: String, minutes: Int) = boards.stations[code].let { station -> LegEnd("${station?.name} Rail Station", "910G$code", null, inMinutes(minutes), inMinutes(minutes), false, ZONE,
	station?.place) }

private fun ride(boards: MadeUp, company: String, from: String, leaves: Int, to: String, comes: Int, mode: String = "national-rail"): Leg {
	val ends = end(boards, from, leaves) to end(boards, to, comes)
	return Leg(mode, company.lowercase().replace(' ', '-'), company, 0, null, null, ends.first, ends.second, listOf(Stop(ends.second.name, ends.second.place, ends.second.stopId)), 0,
		listOfNotNull(ends.first.place, ends.second.place), emptyList())
}

private fun walk(from: LegEnd, to: LegEnd) = Leg(Leg.WALKING, null, null, 0, null, null, from, to, emptyList(), 300, listOfNotNull(from.place, to.place), emptyList())

private fun spot(minutes: Int) = LegEnd("", null, null, inMinutes(minutes), null, false, ZONE, LatLon(51.5, -0.1))

private fun Journey.write(): String = legs.joinToString(" | ") { leg ->
	"${leg.mode} ${CLOCK.format(leg.from.at)}${if (leg.from.isLive) "!" else ""} > ${CLOCK.format(leg.to.at)}${if (leg.to.isLive) "!" else ""}" +
		listOfNotNull("cancelled".takeIf { leg.isCancelled }, "missed".takeIf { leg.isMissed }, "leaves out".takeIf { leg.leavesOut }, "held".takeIf { leg.from.isHeld }).joinToString("") { " $it" }
}

private fun minutesOf(date: Date?): Long? = date?.let { (it.time - NOW) / MINUTE }

/**
 * The lab for National Rail: the app's own classes read made-up answers of its boards, and the trains of a journey by them. It asks nobody. Give it the list of the
 * railway stations that comes with the app.
 */
object RailLab {
	@JvmStatic
	fun main(args: Array<String>) {
		val stations = RailStations { File(args[0]).bufferedReader() }
		names(stations)
		days(stations)
		messages(stations)
		boards(stations)
		runs(stations)
		journeys(stations)
		together(stations)
		println("\n$right things as wanted, $wrong not")
		if (wrong > 0) {
			kotlin.system.exitProcess(1)
		}
	}
}

private fun names(stations: RailStations) {
	fun at(name: String, latitude: Double, longitude: Double, vararg wanted: String) {
		val found = stations.at(LatLon(latitude, longitude), name).map { it.code }
		check("\"$name\" is ${wanted.joinToString(" and ").ifEmpty { "no railway station" }}", found == wanted.toList(), found)
	}
	at("King's Cross St. Pancras", 51.5304, -0.1239, "KGX", "STP")
	at("London Kings Cross Rail Station", 51.5309, -0.1233, "KGX")
	at("London Waterloo", 51.5032, -0.1123, "WAT")
	at("Waterloo East", 51.5041, -0.1090, "WAE")
	at("Victoria", 51.4965, -0.1408, "VIC")
	at("Manchester Piccadilly", 53.4774, -2.2309, "MAN")
	at("Edinburgh Waverley", 55.9520, -3.1893, "EDB")
	at("Embankment", 51.5073, -0.1223)
	at("Euston Square", 51.5258, -0.1359)
	at("Finchley Road", 51.5472, -0.1803)
	at("Clapham North", 51.4650, -0.1299)
	at("Gare du Nord", 48.8809, 2.3553)
}

/** Times without a day belong to the day that is nearest. */
private fun days(stations: RailStations) {
	val format = SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = ZONE }
	fun read(now: String, std: String, etd: String, vararg stops: Pair<String, String>): RailTrain {
		val points = JSONArray(stops.map { (st, et) -> JSONObject().put("locationName", "Reading").put("crs", "RDG").put("st", st).put("et", et) })
		val service = JSONObject().put("std", std).put("etd", etd).put("operator", "Great Western Railway").put("destination", JSONArray(listOf(JSONObject().put("locationName", "Reading").put("crs", "RDG"))))
			.put("subsequentCallingPoints", JSONArray(listOf(JSONObject().put("callingPoint", points))))
		return RailReader(stations).read(JSONObject().put("trainServices", JSONArray(listOf(service))), format.parse(now).time).trains.first()
	}
	val late = read("2026-12-31 23:50", "23:55", "00:10", "00:20" to "00:35", "00:40" to "On time")
	check("a train of 23:55 that leaves at 00:10 does so on the next day", format.format(late.departure.at) == "2027-01-01 00:10", format.format(late.departure.at))
	check("it was to leave on the day before", format.format(late.departure.planned!!) == "2026-12-31 23:55")
	check("and it is late", late.departure.punctuality == Punctuality.LATE, late.departure.punctuality)
	check("its stops are on the next day", late.ways.first().map { format.format(it.at!!) } == listOf("2027-01-01 00:35", "2027-01-01 00:40"), late.ways.first().map { format.format(it.at!!) })
	val early = read("2027-01-01 00:05", "23:58", "00:09*")
	check("what was to leave at 23:58 was to do so yesterday", format.format(early.departure.planned!!) == "2026-12-31 23:58", format.format(early.departure.planned!!))
	check("a star behind a time is no part of it", format.format(early.departure.at) == "2027-01-01 00:09", format.format(early.departure.at))
	val summer = read("2027-06-01 11:50", "12:00", "12:01")
	check("in summer the clocks of Britain are an hour ahead", summer.departure.at.time == SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = TimeZone.getTimeZone("UTC") }.parse("2027-06-01 11:01").time)
	check("a minute late is on time", summer.departure.punctuality == Punctuality.ON_TIME, summer.departure.punctuality)
	check("without a word on when, only the timetable has it", read("2027-06-01 11:50", "12:00", "No report").departure.punctuality == Punctuality.PLANNED)
}

private fun messages(stations: RailStations) {
	val boards = MadeUp(stations)
	boards.messages = listOf("<p>Trains through Reading are being delayed &amp; diverted. More details can be found in <a href=\"https://www.nationalrail.co.uk/x\">Latest Travel News</a>.</p>",
		"The ticket office is open until 20:00.", "<P></P>")
	val notices = boards.board(stations["PAD"]!!, null, 0, false).notices
	check("two of three messages say something", notices.size == 2, notices.map { it.text })
	check("a message has no marks of a web page", notices.first().text == "Trains through Reading are being delayed & diverted.", notices.first().text)
	check("trouble is a warning, and hours of a counter are not", notices.map { it.weight } == listOf(Notice.Weight.WARNING, Notice.Weight.WORD), notices.map { it.weight })
	check("the link is kept", notices.first().link == "https://www.nationalrail.co.uk/x", notices.first().link)
}

/** What leaves London Waterloo, all made up. */
private fun waterloo(stations: RailStations) = MadeUp(stations, arrayListOf(
	Train("South Western Railway", listOf(Call("WAT", 5), Call("CLJ", 12), Call("SUR", 25), Call("WOK", 40)), "9", coaches = 10),
	Train("South Western Railway", listOf(Call("WAT", 9, 14), Call("CLJ", 17, 14), Call("SUR", 30, 13), Call("WOK", 45, 12)), "11", reason = "This train has been delayed by a points failure"),
	Train("South Western Railway", listOf(Call("WAT", 12, null), Call("CLJ", 19, null), Call("RMD", 28, null))),
	Train("South Western Railway", listOf(Call("WAT", 15), Call("CLJ", 22), Call("RMD", 31)), "20").apply {
		isCancelled = true
		reason = "This train has been cancelled because of a shortage of train crew"
	},
	Train("South Western Railway", listOf(Call("WAT", 20), Call("CLJ", 27), Call("WOK", 50), Call("HAV", 90), Call("PMS", 105)), "7", part = listOf(Call("WOK", 50), Call("GLD", 62))),
	Train("South Western Railway", listOf(Call("WAT", 30), Call("WOK", 75)), isBus = true)))

private fun place(stations: RailStations, code: String) = stations[code]!!.let { BoardPlace(it.place, it.name, isRail = true, isBus = false) }

private fun boards(stations: RailStations) {
	val boards = waterloo(stations)
	val stops = RailStops(boards)
	var board = Board.NONE
	stops.board(place(stations, "WAT")) { board = it }
	check("six trains and buses on the board", board.rows.sumOf { it.departures.size } == 6, board.rows.map { it.line.towards })
	check("one question for that", boards.asked == 1, boards.asked)
	val woking = board.rows.first { it.line.towards == "Woking" && it.line.mode == "national-rail" }
	check("two of them to Woking, from their platforms", woking.departures.map { it.platform } == listOf("Platform 9", "Platform 11"), woking.departures.map { it.platform })
	check("the second one is late", woking.departures.map { it.punctuality } == listOf(Punctuality.ON_TIME, Punctuality.LATE), woking.departures.map { it.punctuality })
	val richmond = board.rows.first { it.line.towards == "Richmond" }
	check("of one nobody says how late it is", richmond.departures.first().isHeld && richmond.departures.first().punctuality == Punctuality.LATE)
	check("and one does not come", richmond.departures.last().isCancelled)
	check("a bus is told as one", board.rows.first { it.line.mode == RailStops.BUS }.departures.first().platform == "Replacement bus")
	check("the company in short", board.lines.map { it.shortName } == listOf("SWR"), board.lines.map { it.shortName })
	board = Board.NONE
	stops.board(BoardPlace(LatLon(51.5258, -0.1359), "Euston Square", isRail = true, isBus = false)) { board = it }
	check("nothing leaves a station of the Tube", board.stopName == null, board.stopName)
}

private fun runs(stations: RailStations) {
	val boards = waterloo(stations)
	val stops = RailStops(boards)
	var board = Board.NONE
	stops.board(place(stations, "WAT")) { board = it }
	fun open(towards: String, index: Int): Run {
		val row = board.rows.first { it.line.towards.orEmpty().startsWith(towards) }
		var run: Run? = null
		stops.run(row.line, row.departures[index]) { run = it }
		return run!!
	}
	val late = open("Woking", 1)
	check("the late train has all its stops", late.stops.map { it.id } == listOf("WAT", "CLJ", "SUR", "WOK"), late.stops.map { it.name })
	check("and is late at each of them", late.stops.map { minutesOf(it.at) } == listOf(23L, 31L, 43L, 57L), late.stops.map { minutesOf(it.at) })
	check("why is told", late.notices.map { it.text } == listOf("This train has been delayed by a points failure"), late.notices.map { it.text })
	val held = open("Richmond", 0)
	check("a train of which nobody knows when it comes is late at each stop", held.stops.all { it.isHeld && it.punctuality == Punctuality.LATE })
	val cancelled = open("Richmond", 1)
	check("of one that does not come there is the reason", cancelled.notices.first().let { it.title == "Cancelled" && it.text.contains("crew") }, cancelled.notices.map { it.text })
	val parted = open("Portsmouth", 0)
	check("a train that is parted", parted.parts.map { it.at to it.to } == listOf("Woking" to "Guildford"), parted.parts.map { it.at to it.to })
	check("goes on to its end", parted.stops.last().id == "PMS", parted.stops.map { it.name })

	// The one of 5 leaves, and is late from then on: Clapham Junction knows
	val row = board.rows.first { it.line.towards == "Woking" }
	val train = boards.trains.first()
	stops.run(row.line, row.departures.first()) { }
	train.calls.forEach { it.late = -9 }
	train.calls.drop(1).forEach { it.late = 4 }
	var followed: Run? = null
	stops.run(row.line, row.departures.first()) { followed = it }
	check("a train that has left is on the board of the next station", followed?.stops?.map { minutesOf(it.at) } == listOf(5L, 16L, 29L, 44L), followed?.stops?.map { minutesOf(it.at) })
	check("and is live there", followed?.stops?.drop(1)?.all { it.isLive } == true)

	// Not the one after it, once it has left there too
	train.calls[1].late = -14
	train.calls.drop(2).forEach { it.late = 6 }
	stops.run(row.line, row.departures.first()) { followed = it }
	check("it is not taken for the next one", followed?.stops?.last()?.planned == inMinutes(40), minutesOf(followed?.stops?.last()?.planned))
}

private fun journeys(stations: RailStations) {
	/** To Woking, and from there to Guildford: planned with 8 minutes to change. */
	fun plan(boards: MadeUp, then: Leg = ride(boards, "South Western Railway", "WOK", 48, "GLD", 56)): Journey {
		val first = ride(boards, "South Western Railway", "WAT", 5, "WOK", 40)
		return Journey(listOf(walk(spot(-5), first.from), first, walk(first.to, end(boards, "WOK", 43)), then, walk(then.to, spot(60))))
	}
	fun read(change: MadeUp.() -> Unit, then: ((MadeUp) -> Leg)? = null): Journey {
		val boards = waterloo(stations)
		boards.trains += Train("South Western Railway", listOf(Call("WOK", 48), Call("GLD", 56)), "4")
		boards.change()
		return LiveTrains(RailStops(boards)).read(if (then == null) plan(boards) else plan(boards, then(boards))) { true }
	}
	fun Journey.minutes() = legs.map { minutesOf(it.from.at) to minutesOf(it.to.at) }

	val punctual = read({})
	check("both trains are known", punctual.legs.filter { !it.isWalk }.all { it.from.isLive && it.teller == TransitService.NATIONAL_RAIL }, punctual.write())
	check("on time nothing moves", punctual.minutes() == listOf(-5L to 5L, 5L to 40L, 40L to 43L, 48L to 56L, 56L to 60L), punctual.write())
	check("the platform is there", punctual.legs[1].from.platform == "Platform 9", punctual.legs[1].from.platform)
	check("the stops have their times", punctual.legs[1].stops.map { minutesOf(it.at) } == listOf(12L, 25L, 40L), punctual.legs[1].stops.map { minutesOf(it.at) })
	check("names stay those of who planned it", punctual.lines == punctual.plan?.lines, punctual.lines)

	val late = read({ trains.first().calls.forEach { it.late = 3 } })
	check("three minutes late: one sets off later, and the change still works", !late.isBroken && late.minutes().take(3) == listOf(-2L to 8L, 8L to 43L, 43L to 46L), late.write())

	val missed = read({ trains.first().calls.forEach { it.late = 15 } })
	check("fifteen minutes late: the next train is gone", missed.isBroken && missed.legs[3].isMissed && !missed.legs[1].isMissed, missed.write())

	val without = read({ trains.first().isCancelled = true })
	check("a train that does not come", without.isBroken && without.legs[1].isCancelled && without.legs[1].notices.first().title == "Cancelled", without.write())

	val held = read({ trains.first().calls.forEach { it.late = null } })
	check("a train that is held is no reason to give up", !held.isBroken && held.legs[1].from.isHeld, held.write())

	val passing = read({ trains.first().calls.last().isCancelled = true })
	check("one that does not stop where one gets off", passing.isBroken && passing.legs[1].leavesOut && !passing.legs[1].isCancelled, passing.write())

	val tube = read({ trains.first().calls.forEach { it.late = 15 } }) { ride(it, "District", "WOK", 48, "GLD", 56, "tube") }
	check("the Tube waits for nobody, but the next one comes soon", !tube.isBroken && tube.minutes().drop(3) == listOf(58L to 66L, 66L to 70L), tube.write())

	val far = waterloo(stations).let { LiveTrains(RailStops(it)).read(Journey(listOf(ride(it, "South Western Railway", "WAT", 200, "WOK", 240)))) { true } }
	check("what leaves in three hours nobody knows yet", far.plan == null && far.legs.none { it.teller != null }, far.write())

	val boards = waterloo(stations)
	val live = LiveTrains(RailStops(boards))
	val before = plan(boards)
	check("without a question nothing is known", live.read(before, null) === before)
	val known = live.read(before) { true }
	val asked = boards.asked
	check("after one it is, and is asked for no more", live.read(before, null).legs[1].from.isLive && boards.asked == asked)
	check("a journey that nobody waits for is not looked for", live.read(before) { false } === before && boards.asked == asked)
	boards.failure = IOException("no connection")
	check("what was known stays when the connection is gone", live.read(known) { true }.legs[1].from.isLive)
}

/** A station that has the Tube too. */
private class Base(val answer: () -> Board) : StopSource {
	override val service = TransitService.TFL
	override val restMillis = 30_000L
	var stopId: String? = ""
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		stopId = place.stopId
		tell(answer())
	}
	override fun departures(line: LineAtStop): List<Departure> = emptyList()
	override fun knowsRun(line: LineAtStop, departure: Departure) = true
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) = Unit
}

private fun together(stations: RailStations) {
	val place = place(stations, "WAT")
	fun line(mode: String, id: String, name: String) = LineAtStop(mode, id, name, 0, "Somewhere", null, Stop("Waterloo", place.latLon, "HUBWAT"), ZONE)
	val departure = listOf(Departure(inMinutes(2), Punctuality.LIVE))
	fun base() = Base { Board("Waterloo", null, listOf(BoardRow(line("tube", "jubilee", "Jubilee"), departure, Base { Board.NONE }), BoardRow(line("national-rail", "thameslink", "Thameslink"), departure, Base { Board.NONE })),
		listOf(StopLine("jubilee", "Jubilee", "tube"), StopLine("overground", "Windrush", "overground"), StopLine("south-western-railway", "South Western Railway", "national-rail"))) }
	val say = { e: IOException -> Notice("silent", e.message.orEmpty(), Notice.Weight.WORD) }
	fun ask(source: StopsWithTrains, at: BoardPlace = place): Pair<List<Board>, IOException?> {
		val told = ArrayList<Board>()
		return try {
			source.board(at) { told += it }
			told to null
		} catch (e: IOException) {
			told to e
		}
	}
	val boards = waterloo(stations)
	boards.trains += Train("London Overground", listOf(Call("WAT", 4), Call("CLJ", 11)))
	val both = StopsWithTrains(base(), RailStops(boards), say)
	val (told, _) = ask(both)
	val last = told.last()
	check("the Tube of the one and the trains of the other", last.rows.map { it.line.name }.toSet() == setOf("Jubilee", "SWR"), last.rows.map { it.line.name })
	check("each with who told it", last.rows.map { it.source.service }.toSet() == setOf(TransitService.TFL, TransitService.NATIONAL_RAIL))
	check("the Overground stays with TfL", last.lines.none { it.shortName == "London Overground" } && last.lines.count { it.shortName == "SWR" } == 1, last.lines.map { it.shortName })
	val (again, _) = ask(both)
	check("asked again, the trains do not go away until the answer is there", again.all { board -> board.rows.any { it.line.name == "SWR" } }, again.map { it.rows.size })

	val letters = base()
	ask(StopsWithTrains(letters, RailStops(waterloo(stations)), say), place.copy(stopId = "WAT"))
	check("the letters of a station are not for TfL", letters.stopId == null, letters.stopId)

	val silent = waterloo(stations).apply { failure = SourceException(503) }
	val (tubeOnly, noFailure) = ask(StopsWithTrains(base(), RailStops(silent), say))
	check("without National Rail there is the Tube, and a word", noFailure == null && tubeOnly.last().let { board -> board.rows.any { it.line.name == "Jubilee" } && board.notices.any { it.title == "silent" } })
	val broken = Base { throw IOException("no connection") }
	val (trainsOnly, _) = ask(StopsWithTrains(broken, RailStops(waterloo(stations)), say))
	check("without TfL there are the trains", trainsOnly.last().rows.all { it.source.service == TransitService.NATIONAL_RAIL } && trainsOnly.last().rows.isNotEmpty())
	val (none, failure) = ask(StopsWithTrains(broken, RailStops(silent), say))
	check("without both there is the failure", none.isEmpty() && failure != null)
	val (alone, _) = ask(StopsWithTrains(null, RailStops(waterloo(stations)), say))
	check("where nobody else is asked there are the trains", alone.last().rows.size == 4, alone.last().rows.map { it.line.towards })
	val (_, refused) = ask(StopsWithTrains(null, RailStops(waterloo(stations).apply { this.failure = KeyRefusedException(401) }), say))
	check("a key that is refused is told as that", refused is KeyRefusedException, refused)
}
