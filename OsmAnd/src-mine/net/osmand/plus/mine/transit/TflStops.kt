package net.osmand.plus.mine.transit

import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import java.io.IOException
import java.net.HttpURLConnection
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * What TfL knows of its stops: what is due there, and where each of those buses and trains goes. It tells where one is due in the
 * next half hour. The rest of its way comes from the ways that the line takes, and the times there from the line's timetable.
 */
internal class TflStops(private val tfl: Tfl) : StopSource {

	private val nearby = Kept<List<StopPoint>>(20)

	/** The bus stops with the number on their post, "" for one that TfL does not know. */
	private val posts = Kept<String>(20)
	private val routes = Kept<LineRoutes>(8)
	private val timetables = Kept<List<Map<String, Double>>>(8)
	private val tracks = Kept<List<LatLon>>(12)

	/** What a train says that it goes to, if it calls at the end of a ride: by the ride's line and its two stops. */
	private val calling = Kept<Set<String>>(40)

	/** Of trains that TfL tells without their numbers: see [startingHere]. */
	private val numbers = Kept<String>(20)
	private val states = Kept<List<Notice>>(30, STATE_MS)

	/** A large station is several of TfL's: these do not wait for one another. */
	private val asking = ThreadPoolExecutor(AT_ONCE, AT_ONCE, 10, TimeUnit.SECONDS, LinkedBlockingQueue()).apply { allowCoreThreadTimeOut(true) }

	override val service: TransitService get() = TransitService.TFL

	override val restMillis: Long get() = 25_000L

	@Throws(IOException::class)
	override fun board(place: BoardPlace, tell: (Board) -> Unit) {
		val stops = stopsFor(place)
		val first = stops.firstOrNull() ?: return tell(Board.NONE)
		val due = stops.map { stop -> asking.submit(Callable { tfl.arrivals(stop.id) }) }
		val timed = stops.map { stop -> stop.lines.filter { it.id in Tfl.TIMETABLED }.map { line -> line to asking.submit(Callable { tfl.timetabled(stop.id, line.id) }) } }
		var failure: IOException? = null
		val rows = merged(stops.flatMapIndexed { i, stop ->
			try {
				rows(stop, ofOwnLine(due[i].answer()), timed[i])
			} catch (e: IOException) {
				failure = e
				emptyList()
			}
		})
		if (rows.isEmpty()) {
			failure?.let { throw it }
		}
		val lines = stops.flatMap { it.lines }.distinctBy { it.id }.sortedWith(LINE_ORDER)
		val board = Board(first.name, first.indicator.takeIf { first.type == Tfl.BUS_STOPS }, rows.sortedBy { it.departures.first().at }, lines)
		// Whatever has to be asked for first does not hold up what is there
		val before = { tell(board) }
		tell(board.copy(notices = noticesOf(statedOf(lines), stops.map { it.id }, before)))
	}

	/** The stations named like the place (an interchange has one per network), or the bus stop or the pier at it. */
	private fun stopsFor(place: BoardPlace): List<StopPoint> {
		if (place.isRail) {
			val stations = near(place.latLon, Tfl.STATIONS, STATION_RADIUS_M)
			val wanted = words(place.name)
			val named = stations.filter { station -> station.id == place.stopId || words(station.name).any { it in wanted } }
			if (named.isNotEmpty()) {
				return named.take(MAX_STATIONS)
			}
			stations.firstOrNull { it.distance <= NEAREST_M }?.let { return listOf(it) }
		}
		if (place.isBus) {
			// The map can have it on the wrong side of the road, where another one is nearer
			val post = place.code?.let { code -> asking.submit(Callable { asked(posts, code, "", {}) { tfl.stopWith(code).orEmpty() } }) }
			val stops = near(place.latLon, Tfl.BUS_STOPS, if (post != null || place.stopId != null) NAMED_RADIUS_M else BUS_STOP_RADIUS_M)
			val id = place.stopId ?: post?.answer()
			(stops.firstOrNull { it.id == id } ?: stops.firstOrNull { it.distance <= BUS_STOP_RADIUS_M })?.let { return listOf(it) }
		}
		if (place.isPier) {
			val piers = near(place.latLon, Tfl.PIERS, STATION_RADIUS_M)
			val wanted = words(place.name) - PIER
			return listOfNotNull(piers.firstOrNull { it.id == place.stopId } ?: piers.firstOrNull { pier -> (words(pier.name) - PIER).any { it in wanted } }
				?: piers.firstOrNull { it.distance <= NEAREST_M })
		}
		return emptyList()
	}

	private fun near(place: LatLon, types: String, metres: Int): List<StopPoint> =
		nearby.get("$types/$metres/${place.latitude}/${place.longitude}") { tfl.stopsNear(place, types, metres) }

	private fun <T> Future<T>.answer(): T = try {
		get()
	} catch (e: ExecutionException) {
		throw e.cause as? IOException ?: e
	}

	private fun rows(stop: StopPoint, arrivals: List<Arrival>, timed: List<Pair<StopLine, Future<List<TimetabledTrain>>>>): List<BoardRow> {
		val at = Stop(Tfl.shortName(stop.name), stop.place, stop.id, platform = stop.indicator)
		val rows = arrivals.filter { due -> !due.endsHere && timed.none { (line, _) -> line.id == due.lineId } }.groupBy { it.lineName to it.heading }.map { (_, due) ->
			val first = due.first()
			BoardRow(LineAtStop(first.mode, first.lineId, first.lineName, TflColors.of(first.lineId, first.mode), first.heading, first.direction, at, Tfl.LONDON),
				due.map(::departure).distinctBy { it.run ?: it.at }, this)
		}
		return rows + timed.flatMap { (line, answer) ->
			trains(line.id, arrivals) { answer.answer() }.groupBy { it.destination.orEmpty() }.map { (destination, trains) ->
				val direction = arrivals.firstOrNull { it.lineId == line.id && it.destinationId == trains.first().destinationId && it.direction != null }?.direction
				BoardRow(LineAtStop(line.mode, line.id, line.shortName, line.color, Tfl.shortName(destination), direction, at, Tfl.LONDON), trains, this)
			}
		}
	}

	/**
	 * A train that does not say where it goes is told for each of the lines that it can be of. Its number is like the others of its own
	 * one: those of the Metropolitan line begin with a four.
	 */
	private fun ofOwnLine(arrivals: List<Arrival>): List<Arrival> {
		val unsure = arrivals.filter { it.destination.isEmpty() && it.vehicle != null }.groupBy { it.vehicle to it.platform }.values.filter { it.size > 1 }
		val others = unsure.flatMap { same ->
			val own = same.firstOrNull { due -> arrivals.any { it.lineId == due.lineId && it.destination.isNotEmpty() && it.vehicle?.first() == due.vehicle?.first() } } ?: same.first()
			same - own
		}
		return arrivals - others.toSet()
	}

	/** Trains that call at two of a station's parts are told by each of them. The part that has the timetable knows more. */
	private fun merged(rows: List<BoardRow>): List<BoardRow> = rows.groupBy { it.line.key }.values.map { same ->
		val best = same.maxByOrNull { row -> row.departures.count { it.planned != null } }
		if (best == null || same.size == 1) {
			return@map same.first()
		}
		val departures = best.departures.toMutableList()
		for (departure in same.filter { it !== best }.flatMap { it.departures }) {
			val known = departures.indexOfFirst { it.run != null && it.run == departure.run || it.isSameAs(departure) }
			if (known < 0) {
				departures.add(departure)
			} else if (departures[known].run == null) {
				departures[known] = departures[known].copy(run = departure.run)
			}
		}
		BoardRow(best.line, departures.sortedBy { it.at }, this)
	}

	private fun departure(arrival: Arrival) = Departure(arrival.at, Punctuality.LIVE, arrival.platform.takeIf { arrival.mode != Leg.BUS }, null, arrival.vehicle,
		arrival.destination.ifEmpty { null }, arrival.destinationId, arrival.heading)

	/**
	 * Of the lines of which TfL has the timetable too. All that set out from a station it calls due there now, up to an hour before they
	 * leave: so the times are those of its other answer, which has no numbers. Those come from the [arrivals].
	 */
	private fun trains(line: String, arrivals: List<Arrival>, ask: () -> List<TimetabledTrain>): List<Departure> {
		val own = arrivals.filter { it.lineId == line && !it.endsHere }
		val now = System.currentTimeMillis()
		val trains = try {
			ask()
		} catch (e: IOException) {
			return own.filter { it.at.time > now + SETS_OUT_MS }.map(::departure)
		}
		return trains.mapNotNull { train ->
			// One that ends here has none
			val at = train.departure ?: train.planned ?: return@mapNotNull null
			// It should have left, and nobody knows of it: it has, or it does not come
			if (train.departure == null && at.time < now - GONE_MS) {
				return@mapNotNull null
			}
			val same = train.arrival?.let { arrival ->
				own.filter { it.destinationId == train.destinationId && abs(it.at.time - arrival.time) < SAME_TRAIN_MS }.minByOrNull { abs(it.at.time - arrival.time) }
			}
			Departure(at, if (train.departure == null) Punctuality.PLANNED else Punctuality.of(at, train.planned), train.platform, train.planned, same?.vehicle,
				train.destination, train.destinationId, Tfl.shortName(train.destination).ifEmpty { null }, train.isCancelled)
		}.sortedBy { it.at }
	}

	/**
	 * Where buses and trains are, not where the timetable has them. National Rail tells TfL nothing of the kind but for Thameslink. A
	 * line that splits has trains that do not go to the end of a ride: those due there say what the right ones call themselves.
	 */
	@Throws(IOException::class)
	override fun departures(line: LineAtStop): List<Departure>? {
		val id = line.lineId
		val stop = line.stop.id
		if (id == null || stop == null || line.mode !in Tfl.LIVE_MODES && id != Tfl.THAMESLINK) {
			return null
		}
		val until = line.until
		val right = when {
			until == null || id == Tfl.THAMESLINK -> setOfNotNull(line.towards)
			line.mode == Leg.BUS -> null
			else -> callingAt(line, id, stop, until)
		}
		if (id in Tfl.TIMETABLED) {
			val arrivals = if (id == Tfl.THAMESLINK) emptyList() else tfl.arrivals(id, stop, null)
			return trains(id, arrivals) { tfl.timetabled(stop, id) }.filter { !it.isCancelled && Tfl.shortName(it.destination.orEmpty()) in right.orEmpty() }
		}
		return tfl.arrivals(id, stop, line.direction).filter { !it.endsHere && (right == null || it.heading in right) }.map(::departure)
			.distinctBy { it.run ?: it.at }
	}

	private fun callingAt(line: LineAtStop, id: String, stop: String, until: Stop): Set<String> {
		val key = "$id/$stop/${until.id}"
		calling.find(key)?.let { return it }
		val named = setOfNotNull(line.towards)
		val end = until.id ?: return named
		val there = tfl.arrivals(id, end, line.direction).map { it.heading }.toSet()
		// None is due there in the next half hour: what the journey says, until some are
		return if (there.isEmpty()) named else (there + named).also { calling.put(key, it) }
	}

	override fun knowsRun(line: LineAtStop, departure: Departure): Boolean =
		line.lineId != null && line.stop.id != null && line.mode in Tfl.LIVE_MODES && !departure.isCancelled

	@Throws(IOException::class)
	override fun run(line: LineAtStop, departure: Departure, tell: (Run) -> Unit) {
		if (!knowsRun(line, departure)) {
			return
		}
		val id = line.lineId ?: return
		val stop = line.stop.id ?: return
		val due = if (departure.run != null) tfl.vehicle(departure.run) else if (id in Tfl.TIMETABLED) startingHere(line, id, stop, departure) else emptyList()
		val fit = fit(line, id, stop, departure, ahead(due.filter { it.lineId == id }, departure.destination)) ?: return
		var run = write(fit, departure)
		val before = { tell(run) }
		run = bridge(prolong(run, id, stop, before))
		run = run.copy(notices = noticesOf(listOf(id), listOf(stop), before))
		if (line.mode != Leg.BUS) {
			run = run.copy(path = track(run, line.mode, id, departure.at, before).ifEmpty { run.path })
		}
		tell(run)
	}

	/**
	 * One that sets out from here has no number with its departure. The next stop has it with its number: it is the first one there for
	 * the same place, but for those that were on their way there already.
	 */
	private fun startingHere(line: LineAtStop, id: String, stop: String, departure: Departure): List<Arrival> {
		val key = "$id/$stop/${departure.destinationId}/${(departure.planned ?: departure.at).time}"
		numbers.find(key)?.let { return tfl.vehicle(it) }
		val own = Due(arrayListOf(stop), line.stop.name, false, departure.at.time)
		val goal = Goal(departure.destinationId, departure.destination, false)
		for (routes in routesOf(id, line.direction)) {
			val way = routes.ways.firstOrNull { way ->
				val at = way.indexOfFirst { own.isAt(it, routes) }
				at in 0 until way.lastIndex && goal.find(way, routes, at + 1) != null
			} ?: continue
			val next = way[way.indexOfFirst { own.isAt(it, routes) } + 1]
			val metres = routes.stops[next]?.place?.let { there -> line.stop.place?.let { MapUtils.getDistance(it, there) } } ?: 0.0
			val soonest = departure.at.time + (metres / FASTEST * 1000).toLong()
			val number = tfl.arrivals(id, next, null).firstOrNull { it.vehicle != null && it.destinationId == departure.destinationId && it.at.time - soonest in 0..NEXT_STOP_MS }?.vehicle
				?: return emptyList()
			numbers.put(key, number)
			return tfl.vehicle(number)
		}
		return emptyList()
	}

	/** The ways of a line, one direction after the other: first the one that it most likely is. */
	private fun routesOf(line: String, direction: String?): Sequence<LineRoutes> =
		(if (direction == OUTBOUND) sequenceOf(OUTBOUND, INBOUND) else sequenceOf(INBOUND, OUTBOUND)).map { way -> routes.get("$line/$way") { tfl.routes(line, way) } }

	/**
	 * What is ahead of one bus or train, each stop once. A number can be in use on several lines, so where it goes has to be right too,
	 * unless it was sent elsewhere meanwhile.
	 */
	private fun ahead(due: List<Arrival>, destination: String?): List<Due> {
		val right = due.filter { it.destination.ifEmpty { null } == destination }.ifEmpty { due.filter { it.destination == due.first().destination } }
		val ahead = ArrayList<Due>()
		for (arrival in right) {
			val isBus = arrival.mode == Leg.BUS
			val next = Due(arrayListOf(arrival.stopId), arrival.stopName, isBus, arrival.at.time, arrival.direction, arrival.whereabouts)
			val same = ahead.firstOrNull { (arrival.stopId in it.ids || !isBus && it.key == next.key) && next.at - it.at < SAME_STATION_MS }
			if (same == null) {
				ahead.add(next)
			} else if (arrival.stopId !in same.ids) {
				same.ids.add(arrival.stopId)
			}
		}
		return ahead
	}

	/** Which of the ways of its line it is on, and where. */
	private fun fit(line: LineAtStop, id: String, stop: String, departure: Departure, ahead: List<Due>): LineFit? {
		val isBus = line.mode == Leg.BUS
		// It can have left there already, or be there later than in half an hour
		val there = ahead.firstOrNull { stop in it.ids }
		val own = there ?: Due(arrayListOf(stop), line.stop.name, isBus, departure.at.time, isTold = false)
		val dues = if (there != null) ahead else (ahead + own).sortedBy { it.at }
		val until = line.until?.let { Due(listOfNotNull(it.id).toMutableList(), it.name, isBus, 0) }
		val goal = Goal(departure.destinationId, departure.destination ?: line.towards?.substringBefore(" via ")?.takeIf { it != Tfl.UNSURE }, isBus)
		val direction = ahead.firstNotNullOfOrNull { it.direction } ?: line.direction
		val isCut = dues.last().at > System.currentTimeMillis() + TOLD_MS
		var best: LineFit? = null
		for (routes in routesOf(id, direction)) {
			// A train is told at stations too that it only passes: the line does not stop there
			val stopped = dues.filter { due -> due === own || due.ids.any { it in routes.stops } || !isBus && due.key in routes.keys.values }
			val fit = LineFit.find(routes, stopped, own, goal, until, isCut)
			best = listOfNotNull(best, fit).maxWithOrNull(LineFit.BEST)
			if (best?.isRight == true) {
				break
			}
		}
		return best?.takeIf { it.isUseful }
	}

	private fun write(fit: LineFit, departure: Departure): Run {
		val times = timesOf(fit)
		val stops = (fit.start..fit.end).map { at ->
			val known = fit.stop(at)
			val name = known?.name.orEmpty()
			// Both answers are live, and one can be older than the other: the times of all stops are from the same one
			val own = if (departure.planned == null) times[at]?.let(::Date) ?: departure.at else departure.at
			if (at == fit.own) Stop(name, known?.place, fit.way[at], own, departure.planned, departure.punctuality != Punctuality.PLANNED, departure.platform ?: known?.platform)
			else Stop(name, known?.place, fit.way[at], times[at]?.let(::Date), isLive = times[at] != null, platform = known?.platform)
		}
		val now = System.currentTimeMillis()
		val (due, at) = fit.chain.firstOrNull { it.first.isTold } ?: (null to 0)
		// It is still at the own stop when only what comes after that is told
		val next = if (at > fit.own && departure.at.time > now) fit.own else at
		// One that waits at the first stop, or is on its way there from its last trip, is not on this way yet
		val isUnderWay = due != null && next > 0 && due.at - now < UNDER_WAY_MS
		val places = stops.mapNotNull { it.place }
		val isBus = fit.chain.first().first.isBus
		return Run(stops, fit.own - fit.start, if (isUnderWay) next - fit.start else null, if (isUnderWay) due?.whereabouts else null,
			if (isBus) fit.routes.streets(places) else places, isWhole = fit.hasEnd || isBus)
	}

	/** When it is at each stop of the way: never earlier than at the one before. */
	private fun timesOf(fit: LineFit): Array<Long?> {
		val times = arrayOfNulls<Long>(fit.way.size)
		var latest = 0L
		for ((due, at) in fit.chain) {
			latest = maxOf(latest, due.at)
			times[at] = latest
		}
		val all = fit.chain.first().second..fit.chain.last().second
		for (due in fit.astray) {
			val at = all.firstOrNull { times[it] == null && due.isAt(fit.way[it], fit.routes) } ?: continue
			val before = (at downTo all.first).firstNotNullOf { times[it] }
			val after = (at..all.last).firstNotNullOf { times[it] }
			times[at] = due.at.coerceIn(before, after)
		}
		return times
	}

	/** Where it is later than in half an hour, only the timetable tells. */
	private fun prolong(run: Run, line: String, stop: String, before: () -> Unit): Run {
		val last = run.stops.last()
		if (last.at != null || last.id == null || line == Tfl.ELIZABETH) {
			return run
		}
		val tables = asked(timetables, "$line/$stop/${last.id}", emptyList(), before) { tfl.timetable(line, stop, last.id) }
		val table = tables.maxByOrNull { table -> run.stops.count { it.id in table } } ?: return run
		val from = run.stops.indexOfLast { it.at != null && it.id in table }
		val base = run.stops.getOrNull(from)?.takeIf { from >= run.own } ?: return run
		fun minutes(at: Stop) = ((table[at.id] ?: 0.0) * 60_000).toLong()
		return run.copy(stops = run.stops.mapIndexed { index, it ->
			if (index <= from || it.id !in table) it
			else Stop(it.name, it.place, it.id, Date(base.at!!.time + maxOf(0, minutes(it) - minutes(base))), platform = it.platform)
		})
	}

	/** Now and then a stop is left out: it is there between the one before and the one behind, as far as they lie apart. */
	private fun bridge(run: Run): Run {
		val stops = run.stops.toMutableList()
		var from = stops.indexOfFirst { it.at != null }
		for (to in from + 1..stops.lastIndex) {
			val end = stops[to].at ?: continue
			val begin = stops[from].at ?: continue
			val lasts = (from until to).map { at -> HALT_S + (stops[at].place?.let { a -> stops[at + 1].place?.let { b -> MapUtils.getDistance(a, b) } } ?: 0.0) / AVERAGE }
			var passed = 0.0
			for (at in from + 1 until to) {
				passed += lasts[at - from - 1]
				stops[at] = stops[at].let { Stop(it.name, it.place, it.id, Date(begin.time + ((end.time - begin.time) * passed / lasts.sum()).toLong()), platform = it.platform) }
			}
			from = to
		}
		return run.copy(stops = stops)
	}

	/** Empty as long as they are not known. */
	private fun track(run: Run, mode: String, line: String, at: Date, before: () -> Unit): List<LatLon> {
		val from = run.stops.first().id ?: return emptyList()
		val to = run.stops.last().id ?: return emptyList()
		val names = run.stops.map { stationKey(it.name) }.toSet()
		return asked(tracks, "$line/$from/$to/${names.hashCode()}", emptyList(), before) { tfl.track(line, mode, from, to, names, at) }
	}

	/** Of a station the trains: it has a word for each of its twenty buses too, but these are at stops of their own. */
	private fun statedOf(lines: List<StopLine>): List<String> = lines.filter { it.mode != Leg.BUS && it.mode != "national-rail" || it.id == Tfl.THAMESLINK }
		.ifEmpty { lines.filter { it.mode == Leg.BUS } }.map { it.id }.take(MOST_STATED)

	private fun noticesOf(lines: List<String>, stops: List<String>, before: () -> Unit): List<Notice> {
		val ofLines = if (lines.isEmpty()) emptyList() else asked(states, "lines/${lines.joinToString(",")}", emptyList(), before) { tfl.states(lines).flatMap { it.notices } }
		return (ofLines + asked(states, "stops/${stops.joinToString(",")}", emptyList(), before) { tfl.disruptions(stops) }).sortedByDescending { it.weight }
	}

	/** All the ways that a line takes, in both directions. */
	@Throws(IOException::class)
	fun ways(line: StopLine): LineWays {
		var failure: IOException? = null
		val both = listOf(INBOUND, OUTBOUND).mapNotNull { way ->
			try {
				routes.get("${line.id}/$way") { tfl.routes(line.id, way) }
			} catch (e: SourceException) {
				if (e.isBusy || e.code >= HttpURLConnection.HTTP_INTERNAL_ERROR) {
					throw e
				}
				// A bus that goes round in a circle has only one
				failure = e
				null
			}
		}
		if (both.all { it.ways.isEmpty() }) {
			throw failure ?: IOException("No ways of ${line.id}")
		}
		return LineWays(both, line.mode == Leg.BUS)
	}

	/** What that line has next at those stops: a row for each place that it goes to from there, in an order that stays. */
	@Throws(IOException::class)
	fun due(line: StopLine, stops: List<Stop>): List<BoardRow> {
		val points = stops.mapNotNull { stop -> stop.id?.let { StopPoint(it, stop.name, stop.platform, "", 0.0, listOf(line), stop.place) } }
		val due = points.map { asking.submit(Callable { tfl.arrivals(line.id, it.id, null) }) }
		val timed = points.map { stop -> if (line.id !in Tfl.TIMETABLED) emptyList() else listOf(line to asking.submit(Callable { tfl.timetabled(stop.id, line.id) })) }
		return merged(points.flatMapIndexed { i, stop -> rows(stop, due[i].answer(), timed[i]) }).sortedWith(compareBy({ it.line.direction.orEmpty() }, { it.line.towards.orEmpty() }))
	}

	/** How the line runs; null if TfL does not say. */
	fun stateOf(line: String): List<Notice>? = "lines/$line".let { key ->
		states.find(key) ?: try {
			tfl.states(listOf(line)).flatMap { it.notices }.also { states.put(key, it) }
		} catch (e: IOException) {
			null
		}
	}

	/** How all lines run but the buses. */
	@Throws(IOException::class)
	fun states(): List<LineState> = tfl.states()

	/** The tracks of one of the ways of a line of trains: empty if TfL has none, and null if it cannot be asked just now. */
	fun track(line: StopLine, way: LineWay): List<LatLon>? {
		val from = way.stops.first().id ?: return emptyList()
		val to = way.stops.last().id ?: return emptyList()
		val names = way.stops.map { stationKey(it.name) }.toSet()
		val key = "${line.id}/$from/$to/${names.hashCode()}"
		return tracks.find(key) ?: try {
			tfl.track(line.id, line.mode, from, to, names, Date()).also { tracks.put(key, it) }
		} catch (e: SourceException) {
			if (e.isPassing) null else emptyList<LatLon>().also { tracks.put(key, it) }
		} catch (e: IOException) {
			null
		}
	}

	/** What is good to know besides: [without] it the rest is good enough. A line of which TfL has none is not asked for again. */
	private fun <T> asked(kept: Kept<T>, key: String, without: T, before: () -> Unit, ask: () -> T): T {
		kept.find(key)?.let { return it }
		before()
		return try {
			ask().also { kept.put(key, it) }
		} catch (e: SourceException) {
			LOG.info("Public transport: ${e.message} for ${key.substringBeforeLast('/')}")
			if (e.isPassing) without else without.also { kept.put(key, it) }
		} catch (e: IOException) {
			without
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TflStops::class.java)
		private const val INBOUND = "inbound"
		private const val OUTBOUND = "outbound"
		private const val STATE_MS = 120_000L
		private const val SETS_OUT_MS = 5_000L
		private const val SAME_TRAIN_MS = 45_000L
		private const val SAME_STATION_MS = 180_000L
		private const val NEXT_STOP_MS = 6 * 60_000L
		private const val UNDER_WAY_MS = 10 * 60_000L
		private const val GONE_MS = 45_000L
		/** TfL tells of buses and of the Tube what is due in the next half hour: what is told until then goes on after it. */
		private const val TOLD_MS = 25 * 60_000L
		/** In metres a second: no train is faster from one station to the next, and most are as fast as that. */
		private const val FASTEST = 25.0
		private const val AVERAGE = 11.0
		private const val HALT_S = 30.0
		private const val AT_ONCE = 3
		private const val MOST_STATED = 20
		private const val STATION_RADIUS_M = 300
		private const val NEAREST_M = 120.0
		private const val BUS_STOP_RADIUS_M = 60
		private const val NAMED_RADIUS_M = 150
		private const val MAX_STATIONS = 3
		private const val PIER = "pier"
		private val MODE_ORDER = listOf("tube", "elizabeth-line", "overground", "dlr", "tram", "national-rail", "river-bus", "cable-car", Leg.BUS, "coach")

		/** Trains before buses, as on Google's sheet; buses by number, night buses after the others. */
		val LINE_ORDER = compareBy<StopLine>(
			{ MODE_ORDER.indexOf(it.mode).let { i -> if (i < 0) MODE_ORDER.size else i } },
			{ if (it.name.length > 1 && it.name[0] == 'N' && it.name.drop(1).all(Char::isDigit)) 1 else 0 },
			{ it.name.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE },
			{ it.name })

		private val COMMON_WORDS = setOf("station", "underground", "rail", "railway", "dlr", "overground", "line", "elizabeth",
			"london", "the", "and", "st", "tube", "stn", "international", "tram", "stop", "road", "street", "lane")
		private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")

		private fun words(name: String): Set<String> =
			name.lowercase(Locale.UK).split(NOT_LETTERS).filter { it.length > 1 && it !in COMMON_WORDS }.toSet()
	}
}
