package net.osmand.plus.mine.transit

import java.io.IOException
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Who has the boards of Britain's railway stations: [NationalRail], and in the tests what stands in for it. It is asked over the network. */
interface RailBoards {

	val stations: RailStations

	/**
	 * What leaves that station from in [offset] minutes on, for the next two hours: to all places, or only what calls at the station [to].
	 * [isWhole]: each train with all its further stops. It tells of [MOST_WHOLE] at most then, and else of many.
	 */
	@Throws(IOException::class)
	fun board(station: RailStation, to: RailStation?, offset: Int, isWhole: Boolean): RailBoard

	companion object {
		const val MOST_WHOLE = 10
	}
}

/**
 * What National Rail knows of its stations: what leaves them in the next two hours, as it really does, and all further stops of each of
 * these trains. A train that has left a station is on the board of the next one.
 */
internal class RailStops(private val boards: RailBoards) : StopSource {

	/** Stations by the names and the places that others have for them. */
	private val found = Kept<List<RailStation>>(60)

	/** The trains that were looked at, as they were known last. */
	private val seen = Kept<RailTrain>(40, SEEN_MS)

	override val service: TransitService get() = TransitService.NATIONAL_RAIL

	override val restMillis: Long get() = 30_000L

	/** The railway stations at that place; none where only the Tube or a tram stops. */
	fun stationsAt(place: BoardPlace): List<RailStation> =
		if (!place.isRail) emptyList() else boards.stations[place.stopId]?.let(::listOf) ?: found.get("${place.latLon.latitude}/${place.latLon.longitude}/${place.name}") { boards.stations.at(place.latLon, place.name) }

	@Throws(IOException::class)
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		val stations = stationsAt(place)
		val first = stations.firstOrNull() ?: return tell(Board.NONE)
		var failure: IOException? = null
		val rows = ArrayList<BoardRow>()
		val notices = ArrayList<Notice>()
		for (station in stations) {
			try {
				val board = boards.board(station, null, 0, false)
				rows += rows(station, board.trains, stations.size > 1)
				notices += board.notices
			} catch (e: IOException) {
				failure = e
			}
		}
		failure?.let { if (rows.isEmpty()) throw it }
		tell(Board(first.name, null, rows.sortedBy { it.departures.first().at }, rows.map { it.line }.distinctBy { it.lineId }.map { StopLine(it.lineId ?: it.name, it.name, it.mode, it.color) },
			notices.distinctBy { it.text }.sortedByDescending { it.weight }))
	}

	/** [isNamed]: there is another station on the board, so that the platform alone does not say where to go. */
	private fun rows(station: RailStation, trains: List<RailTrain>, isNamed: Boolean): List<BoardRow> {
		val stop = Stop(station.name, station.place, station.code)
		return trains.groupBy { Triple(it.company, it.isBus, it.towards) }.values.map { same ->
			val train = same.first()
			val departures = same.map { it.departure }.map { if (isNamed) it.copy(platform = listOfNotNull(station.name, it.platform).joinToString(", ")) else it }
			BoardRow(LineAtStop(if (train.isBus) BUS else RAIL, idOf(train.company), shortLineName(train.company, RAIL), TflColors.of(null, RAIL), train.towards,
				train.ends.joinToString("+"), stop, Tfl.LONDON), departures, this)
		}
	}

	/** The line of a ride as it is asked for here: from station to station. Null if it is no train, or not one of Britain. */
	fun lineOf(line: LineAtStop): LineAtStop? {
		val until = line.until ?: return null
		if (line.mode != RAIL) {
			return null
		}
		val from = stationOf(line.stop) ?: return null
		val to = stationOf(until)?.takeIf { it.code != from.code } ?: return null
		return LineAtStop(line.mode, line.lineId, line.name, line.color, line.towards, line.direction, Stop(line.stop.name, from.place, from.code, platform = line.stop.platform), Tfl.LONDON,
			Stop(until.name, to.place, to.code))
	}

	private fun stationOf(stop: Stop): RailStation? = stop.place?.let { place -> stationsAt(BoardPlace(place, stop.name, isRail = true, isBus = false)).firstOrNull() }

	/** Those of the same company, and from the board of a station those that take the same way. */
	@Throws(IOException::class)
	override fun departures(line: LineAtStop): List<Departure>? {
		val from = boards.stations[line.stop.id] ?: return null
		val to = goalOf(line)
		val trains = boards.board(from, to, 0, true).trains.filter { train -> isOf(train, line) && (line.until != null || train.towards == line.towards) }
		return trains.map { it.departure.copy(known = runOf(from, it, to, null)) }
	}

	private fun goalOf(line: LineAtStop): RailStation? = boards.stations[line.until?.id ?: line.direction?.substringBefore('+')]

	/** It is one of the lines of these boards. */
	fun knows(line: LineAtStop): Boolean = isStation(line.stop.id)

	/** These are the letters of one of the stations. */
	fun isStation(id: String?): Boolean = boards.stations[id] != null

	/** Not everybody calls the companies the same: "first-hull-trains" are Hull Trains, and "cross-country" is CrossCountry. */
	private fun isOf(train: RailTrain, line: LineAtStop): Boolean {
		val company = keyOf(train.company)
		return company == keyOf(line.lineId.orEmpty()) || company == keyOf(line.name) || shortLineName(train.company, RAIL) == line.name
	}

	private fun keyOf(company: String): String = company.lowercase(Locale.UK).split(NOT_LETTERS).filter { it !in COMMON_WORDS }.joinToString("")

	override fun knowsRun(line: LineAtStop, departure: Departure): Boolean = knows(line)

	@Throws(IOException::class)
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) {
		val train = train(line, departure.planned ?: departure.at, departure.towards ?: line.towards) ?: return
		tell(runOf(boards.stations[line.stop.id] ?: return, train, goalOf(line), departure.platform))
	}

	/** [platform]: as it was told before, once the train has left. */
	private fun runOf(from: RailStation, train: RailTrain, to: RailStation?, platform: String?): Run {
		val departure = train.departure
		val way = train.way(to?.code)
		val own = Stop(from.name, from.place, from.code, departure.at, departure.planned, departure.punctuality != Punctuality.PLANNED, departure.platform ?: platform, departure.isCancelled,
			departure.isHeld)
		val stops = listOf(own) + way
		val now = System.currentTimeMillis()
		// Where it is before it comes here, the board does not say
		val hasLeft = own.isLive && !departure.isHeld && departure.at.time < now
		val next = if (hasLeft) stops.indexOfFirst { !it.isCancelled && it.at.let { at -> at != null && at.time > now } }.takeIf { it > 0 } else null
		return Run(stops, 0, next, null, stops.mapNotNull { it.place }, noticesOf(train), train.company, parts = train.partsBeside(way), coaches = train.coaches)
	}

	fun noticesOf(train: RailTrain): List<Notice> = listOfNotNull(if (train.departure.isCancelled) Notice.cancelled(train.reason)
		else train.reason?.let { Notice(null, it, Notice.Weight.WORD) })

	/**
	 * The train that is to leave at that minute, as it is known now. On its way it is looked for at the stop that it comes to next. [isAsking]: false if what
	 * is known already is good enough. Null if the board has none.
	 */
	@Throws(IOException::class)
	fun train(line: LineAtStop, planned: Date, towards: String?, isAsking: Boolean = true): RailTrain? {
		val from = boards.stations[line.stop.id] ?: return null
		val to = goalOf(line)
		val key = "${from.code}/${to?.code}/${planned.time / 60_000}/${line.lineId}"
		val before = seen.find(key)
		if (!isAsking) {
			return before
		}
		if (before == null) {
			return find(from, to, planned, towards, line)?.also { seen.put(key, it) }
		}
		val isThere = before.departure.isHeld || System.currentTimeMillis() < before.departure.at.time + ON_BOARD_MS
		val newer = (if (isThere) find(from, to, planned, towards, line) else null) ?: ahead(before, to)
		return newer?.also { seen.put(key, it) } ?: before
	}

	/** It has left. What it does from its next stop on, that one knows; what lies behind is as it was known last. */
	private fun ahead(train: RailTrain, to: RailStation?): RailTrain? {
		val now = System.currentTimeMillis()
		val way = train.way(to?.code)
		val index = way.indexOfFirst { !it.isCancelled && now < (it.at ?: return@indexOfFirst false).time + ON_BOARD_MS }
		// Nothing leaves where it ends
		if (index < 0 || index == way.lastIndex) {
			return null
		}
		val stop = way[index]
		val rest = way.drop(index + 1)
		val station = boards.stations[stop.id] ?: return null
		val end = to?.takeIf { goal -> rest.any { it.id == goal.code } } ?: boards.stations[rest.last().id]
		// The one that is at the same stations at the same minutes from there on. When it leaves that one, nobody had said
		val there = boards.board(station, end, 0, true).trains.firstOrNull { other ->
			other.company == train.company && other.ways.any { stops -> stops.any { a -> a.planned != null && rest.any { it.id == a.id && it.planned == a.planned } } }
		} ?: return null
		val departure = there.departure
		val here = Stop(stop.name, stop.place, stop.id, departure.at, departure.planned, departure.punctuality != Punctuality.PLANNED, departure.platform, departure.isCancelled, departure.isHeld)
		return train.copy(ways = listOf(way.take(index) + here + there.way(end?.code)), reason = there.reason ?: train.reason)
	}

	/** On the board of a station, or if it is later than the trains on that on one that begins with it. */
	private fun find(from: RailStation, to: RailStation?, planned: Date, towards: String?, line: LineAtStop): RailTrain? {
		val board = boards.board(from, to, 0, true).trains
		pick(board, planned, towards, line)?.let { return it }
		val last = board.lastOrNull()?.departure?.planned ?: return null
		val offset = ((planned.time - System.currentTimeMillis()) / 60_000).toInt() - 2
		return if (board.size < RailBoards.MOST_WHOLE || planned < last || offset !in 1..LATEST_MIN) null else pick(boards.board(from, to, offset, true).trains, planned, towards, line)
	}

	/** Two can leave at the same minute: then the one of the same company, and of those the one with the same words on its front. */
	private fun pick(trains: List<RailTrain>, planned: Date, towards: String?, line: LineAtStop): RailTrain? =
		trains.filter { abs(it.departure.planned!!.time - planned.time) < SAME_TRAIN_MS }
			.minWithOrNull(compareBy({ !isOf(it, line) }, { abs(it.departure.planned!!.time - planned.time) }, { it.towards != towards }))

	companion object {
		const val RAIL = "national-rail"
		/** One that goes in place of a train. It is on the board of the station with the trains. */
		const val BUS = "replacement-bus"
		/** A train is on the board for so long after it has left. */
		private const val ON_BOARD_MS = 120_000L
		private const val SAME_TRAIN_MS = 90_000L
		private const val SEEN_MS = 6 * 3600_000L
		/** The boards end there. */
		private const val LATEST_MIN = 119
		private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")
		private val COMMON_WORDS = setOf("", "first", "train", "trains", "rail", "railway", "railways")

		/** As TfL writes it: "South Western Railway" is south-western-railway. */
		fun idOf(company: String): String = company.lowercase(Locale.UK).replace(' ', '-')
	}
}
