package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import java.util.Date
import java.util.Random
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.system.exitProcess

private var right = 0
private var wrong = 0

private fun check(what: String, isRight: Boolean, found: Any? = null) {
	if (isRight) right++ else wrong++
	println("${if (isRight) "right" else "WRONG"} $what${if (isRight || found == null) "" else ": $found"}")
}

/** Midday of some day: the trips of the lab begin then. In seconds from it all else is counted. */
private const val START = 1_798_545_600_000L
private const val SECOND = 1000L

private fun at(seconds: Int) = Date(START + seconds * SECOND)

/** So many metres to the east and to the north of a point in the middle of London. */
private class Point(val east: Double, val north: Double) {
	val place: LatLon get() = LatLon(51.51 + north / 111_200.0, -0.12 + east / (111_200.0 * cos(Math.toRadians(51.51))))

	fun to(other: Point, share: Double) = Point(east + (other.east - east) * share, north + (other.north - north) * share)

	fun metres(other: Point) = hypot(other.east - east, other.north - north)
}

private fun p(east: Number, north: Number) = Point(east.toDouble(), north.toDouble())

private fun end(name: String, at: Int, place: Point, isLive: Boolean = false, planned: Int? = at) =
	LegEnd(name, null, null, at(at), planned?.let(::at), isLive, TimeZone.getTimeZone("Europe/London"), place.place)

private fun walk(from: Int, to: Int, vararg path: Point): Leg = Leg(Leg.WALKING, null, null, 0, null, null, end("a", from, path.first()), end("b", to, path.last()), emptyList(),
	path.toList().zipWithNext { a, b -> a.metres(b) }.sum().toInt(), path.map { it.place }, emptyList())

private fun drive(from: Int, to: Int, vararg path: Point): Leg = walk(from, to, *path).let { Leg(Leg.DRIVE, null, null, 0, null, null, it.from, it.to, it.stops, it.metres, it.path, it.notices) }

/** [stops]: where it calls, the first one is where one gets on. [path]: its way, if that is not straight from stop to stop. */
private fun ride(mode: String, leaves: Int, comes: Int, stops: List<Point>, path: List<Point> = stops, arePlaced: Boolean = true): Leg =
	Leg(mode, mode, mode, 0, "the end", null, end("on", leaves, stops.first()), end("off", comes, stops.last()),
		stops.drop(1).mapIndexed { i, stop -> Stop("stop ${i + 1}", stop.place.takeIf { arePlaced }) }, 0, path.map { it.place }, emptyList())

/** Somebody on the way: from one point to the next in so many seconds, or waiting there. */
private class Walker(start: Point, private val noise: Double = 8.0, private val accuracy: Float = 12f) {

	private class Piece(val from: Point, val to: Point, val begins: Int, val lasts: Int, val isHidden: Boolean)

	private val pieces = ArrayList<Piece>()
	private var here = start
	private val random = Random(7)
	var seconds = 0
		private set

	fun go(to: Point, speed: Double, isHidden: Boolean = false) = apply {
		val lasts = maxOf(1, (here.metres(to) / speed).toInt())
		pieces += Piece(here, to, seconds, lasts, isHidden)
		seconds += lasts
		here = to
	}

	fun stay(lasts: Int, isHidden: Boolean = false) = apply {
		pieces += Piece(here, here, seconds, maxOf(1, lasts), isHidden)
		seconds += maxOf(1, lasts)
	}

	/** Until that moment. */
	fun stayUntil(moment: Int, isHidden: Boolean = false) = apply { if (moment > seconds) stay(moment - seconds, isHidden) }

	/** From stop to stop at that speed on the average, with a halt at each of them. */
	fun ride(stops: List<Point>, speed: Double, halt: Int = 15, isHidden: Boolean = false, areStopsHidden: Boolean = isHidden) = apply {
		for ((i, stop) in stops.withIndex()) {
			go(stop, speed, isHidden)
			if (i < stops.lastIndex) {
				stay(halt, areStopsHidden)
			}
		}
	}

	/** Null where no satellites are to be seen. */
	fun fixAt(moment: Int): Fix? {
		val piece = pieces.firstOrNull { moment < it.begins + it.lasts } ?: pieces.last()
		if (piece.isHidden) {
			return null
		}
		val place = piece.from.to(piece.to, ((moment - piece.begins).toDouble() / piece.lasts).coerceIn(0.0, 1.0))
		return Fix(Point(place.east + random.nextGaussian() * noise, place.north + random.nextGaussian() * noise).place, accuracy, START + moment * SECOND)
	}
}

/** What somebody was told on the way, and when. */
private class Told(val at: Int, val progress: Progress) {
	override fun toString() = "$at s ${progress.doing} ${progress.index}${if (progress.isByClock) " by the clock" else ""}"
}

/** The trip from the beginning to [until], looked at every [step] seconds. [change]: what else happens meanwhile. */
private fun follow(journey: Journey, walker: Walker, until: Int = walker.seconds + 60, step: Int = 3, from: Int = 0, isBlind: Boolean = false,
	change: (Int, JourneyTracker) -> Unit = { _, _ -> }): List<Told> {
	val tracker = JourneyTracker(journey)
	var fix: Fix? = null
	return (from..until step step).map { moment ->
		change(moment, tracker)
		if (!isBlind) {
			walker.fixAt(moment)?.let { fix = it }
		}
		Told(moment, tracker.update(START + moment * SECOND, fix))
	}
}

/** Only where something else is to be done. */
private fun List<Told>.turns(): List<Told> = filterIndexed { i, told -> i == 0 || !told.progress.isAs(this[i - 1].progress) }

private fun List<Told>.first(doing: Doing, index: Int): Int? = firstOrNull { it.progress.doing == doing && it.progress.index == index }?.at

private fun checkTurns(what: String, told: List<Told>, vararg wanted: Triple<Doing, Int, IntRange>) {
	val turns = told.turns()
	val isRight = turns.size == wanted.size && turns.zip(wanted).all { (is_, was) -> is_.progress.doing == was.first && is_.progress.index == was.second && is_.at in was.third }
	check(what, isRight, turns)
}

/** Tells when the buses and the trains of a journey really leave, and where each of them is: [leaves] has that for the parts that go by them. */
private class Service(private val journey: Journey, private val leaves: Map<Int, List<Int>>) {

	/** What has left is not among them any more. */
	fun due(index: Int, moment: Int): List<Departure> = leaves[index].orEmpty().withIndex().filter { it.value >= moment && it.value < moment + 1800 }
		.map { Departure(at(it.value), Punctuality.LIVE, run = "$index-${it.index}", destination = "the end") }

	fun run(index: Int, departure: Departure, moment: Int): Run? {
		val leg = journey.legs[index]
		val begins = leaves[index].orEmpty().getOrNull(departure.run?.substringAfter('-')?.toInt() ?: return null) ?: return null
		val lasts = ((leg.to.at.time - leg.from.at.time) / SECOND).toInt()
		val count = leg.stops.size
		val stops = (0..count).map { Stop(if (it == 0) leg.from.name else if (it == count) leg.to.name else "stop $it", null, null, at(begins + lasts * it / count), isLive = true) }
		return Run(stops, 0, stops.indexOfFirst { it.at!! > at(moment) }.takeIf { it >= 0 }, null, leg.path)
	}
}

/** What the app has by then: what there is to do, what stands in the way, the journey, and the bus or the train that it counts on. [isOver]: it has given up. */
private class Step(val at: Int, val progress: Progress, val hitch: Pair<Hitch, Int>?, val journey: Journey, val counted: String?, val isOver: Boolean) {
	override fun toString() = "$at s ${progress.doing} ${progress.index}${if (progress.isByClock) " by the clock" else ""}, by $counted${if (hitch == null) "" else ", $hitch"}"
}

/** Follows somebody as the app does: looks where one is every few seconds, and asks the [service] twice a minute. Until it gives up at the latest. */
private fun accompany(journey: Journey, walker: Walker, service: Service, until: Int = walker.seconds + 60, isBlind: Boolean = false, frequent: Set<String> = FREQUENT,
	change: (Int, FollowedJourney) -> Unit = { _, _ -> }): List<Step> {
	val followed = FollowedJourney(journey, frequent)
	val end = JourneyEnd(journey, frequent)
	val steps = ArrayList<Step>()
	var fix: Fix? = null
	for (moment in 0..until step 3) {
		if (!isBlind) {
			walker.fixAt(moment)?.let { fix = it }
		}
		val now = START + moment * SECOND
		change(moment, followed)
		followed.update(now, fix)
		val ride = followed.ride
		if (ride != null && moment % 30 == 0) {
			val counted = if (followed.isBegun(ride)) followed.countedOn(ride) else followed.hear(ride, service.due(ride, moment), now)
			counted?.let { one -> service.run(ride, one, moment)?.let { followed.hear(ride, one, it) } }
		}
		val progress = followed.progress
		val hitch = followed.hitch
		val isNew = steps.lastOrNull().let { it == null || !progress.isAs(it.progress) || it.hitch != hitch }
		steps += Step(moment, progress, hitch, followed.journey, followed.ride?.let { followed.countedOn(it).run }, end.isOver(now, followed.journey, progress, hitch, followed.ride, isNew))
		if (steps.last().isOver) {
			break
		}
	}
	return steps
}

/** Only where something else is to be done, or it is another bus or train. */
private fun List<Step>.changes(): List<Step> = filterIndexed { i, step -> i == 0 || !step.progress.isAs(this[i - 1].progress) || step.counted != this[i - 1].counted || step.hitch != this[i - 1].hitch }

private fun List<Step>.told(): List<Told> = map { Told(it.at, it.progress) }

/** On foot to a bus, with it to the Tube, and from there on foot again. */
private object Town {
	val home = p(0, 0)
	val stops = listOf(p(480, 0), p(480, 400), p(480, 800), p(480, 1200), p(480, 1600))
	val station = p(620, 1750)
	val tube = listOf(station, p(1400, 1800), p(2200, 1900), p(3000, 1900), p(3800, 1800), p(4600, 1700))
	val goal = p(4900, 1500)

	fun journey(later: Int = 0) = Journey(listOf(
		walk(later, 400 + later, home, p(480, 0)),
		ride(Leg.BUS, 480 + later, 900 + later, stops),
		walk(900 + later, 1100 + later, stops.last(), station),
		ride("tube", 1200 + later, 1800 + later, tube, arePlaced = false),
		walk(1800 + later, 2160 + later, tube.last(), goal)))

	/** As the plan has it. */
	fun walker(noise: Double = 8.0, accuracy: Float = 12f, busLeaves: Int = 485, tubeLeaves: Int = 1205, goal: Point = this.goal) = Walker(home, noise, accuracy)
		.go(stops.first(), 1.3).stayUntil(busLeaves).ride(stops.drop(1), 5.0, 20).go(station, 1.3)
		.stayUntil(tubeLeaves, isHidden = true).ride(tube.drop(1), 9.0, 25, isHidden = true).stay(90, isHidden = true).go(goal, 1.3)
}

/** A service that has [trains] for who asks for trains, or knows of nothing like that, and [all] for everybody else. */
private class Answers(private val trains: List<Journey>?, private val all: List<Journey>, private val code: Int = 404) : JourneySource {
	val asked = ArrayList<TransitWish>()
	var others = 0

	override val stops: StopSource get() = throw UnsupportedOperationException()

	override fun covers(place: LatLon) = true

	override fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, isWanted: () -> Boolean): List<Journey> {
		asked += wish
		return if (Ride.TRAIN in wish.rides) trains ?: throw SourceException(code) else all
	}

	override fun others(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, known: List<Journey>, count: Int): List<Journey>? =
		if (count == 0) all.also { others++ } else null

	override fun departures(ride: Leg): List<Departure>? = null
}

object FollowLab {

	@JvmStatic
	fun main(args: Array<String>) {
		asPlanned()
		late()
		missed()
		blind()
		astray()
		begunOnTheWay()
		rail()
		stations()
		changes()
		times()
		nextOnes()
		accompanied()
		missedOnes()
		hitches()
		unseen()
		early()
		forgotten()
		driven()
		drives()
		clocks()
		days()
		lastOnes()
		println("\n$right things as wanted, $wrong not")
		if (wrong > 0) {
			exitProcess(1)
		}
	}

	private fun asPlanned() {
		val walker = Town.walker()
		val told = follow(Town.journey(), walker)
		checkTurns("on foot, by bus and by Tube", told, Triple(Doing.WALK, 0, 0..0), Triple(Doing.WAIT, 1, 320..370), Triple(Doing.RIDE, 1, 495..560), Triple(Doing.GET_OFF, 1, 720..860),
			Triple(Doing.WALK, 2, 820..880), Triple(Doing.WAIT, 3, 890..1010), Triple(Doing.RIDE, 3, 1200..1240), Triple(Doing.GET_OFF, 3, 1700..1730), Triple(Doing.WALK, 4, 1800..1840),
			Triple(Doing.THERE, 4, (walker.seconds - 40)..walker.seconds))
		val bus = told.filter { it.progress.index == 1 && it.progress.doing == Doing.RIDE }
		check("the next stop of the bus is one after the other", bus.map { it.progress.next }.distinct() == listOf(0, 1, 2, 3).filter { it in bus.map { b -> b.progress.next } }, bus.map { it.progress.next }.distinct())
		val underground = told.filter { it.progress.index == 3 && it.progress.doing == Doing.RIDE }
		check("below the ground the clock says so", underground.all { it.progress.isByClock }, underground.firstOrNull { !it.progress.isByClock })
		check("all five stops of the Tube come one after the other", told.filter { it.progress.index == 3 && it.progress.doing != Doing.WAIT }.map { it.progress.next }.distinct() == listOf(0, 1, 2, 3, 4),
			told.filter { it.progress.index == 3 }.map { it.progress.next }.distinct())
		val walk = told.filter { it.progress.index == 0 && it.progress.doing == Doing.WALK }
		check("the way to the stop becomes shorter", walk.first().progress.metres in 440..500 && walk.last().progress.metres < 90 && walk.last().progress.share > 0.8, walk.map { it.progress.metres })
		check("nobody is astray", told.none { it.progress.isAstray || it.progress.isLeft }, told.firstOrNull { it.progress.isAstray || it.progress.isLeft })

		val rough = follow(Town.journey(), Town.walker(noise = 30.0, accuracy = 60f)).turns()
		check("the same where the satellites are hardly to be seen", rough.map { it.progress.doing to it.progress.index } == told.turns().map { it.progress.doing to it.progress.index }, rough)

		val early = Walker(Town.home).stay(500).go(Town.stops.first(), 1.3).stayUntil(1085)
		checkTurns("time is left until one has to go", follow(Town.journey(600), early, 1080), Triple(Doing.LEAVE, 0, 0..0), Triple(Doing.WALK, 0, 500..545), Triple(Doing.WAIT, 1, 820..870))
		val late = Walker(Town.home).stay(580).go(Town.stops.first(), 1.3)
		check("then it is time to go", follow(Town.journey(600), late, 700).first(Doing.WALK, 0) in 538..546, follow(Town.journey(600), late, 700).turns())
	}

	private fun late() {
		// Four minutes after the timetable, and nobody says so
		val walker = Town.walker(busLeaves = 720, tubeLeaves = 1440)
		val told = follow(Town.journey(), walker)
		check("a late bus is waited for, whatever the timetable says", told.first(Doing.RIDE, 1) in 730..800, told.turns())
		check("the last walk ends where it does", told.first(Doing.THERE, 4).let { it != null && abs(it - walker.seconds) < 45 }, told.turns())
		check("the train below the ground is taken for gone too early, and nobody minds", told.none { it.progress.isAstray }, told.firstOrNull { it.progress.isAstray })

		// The same with news of it
		val known = follow(Town.journey(), walker) { moment, tracker ->
			if (moment == 300) {
				tracker.journey = Journey(tracker.journey.legs.asOf(listOf(null, news(tracker.journey.legs[1], 720), null, null, null), 0))
			}
			if (moment == 1200) {
				tracker.journey = Journey(tracker.journey.legs.asOf(listOf(null, null, null, news(tracker.journey.legs[3], 1440), null), 3))
			}
		}
		checkTurns("with news of both it is right to the minute", known, Triple(Doing.WALK, 0, 0..0), Triple(Doing.WAIT, 1, 320..370), Triple(Doing.RIDE, 1, 730..800), Triple(Doing.GET_OFF, 1, 950..1100),
			Triple(Doing.WALK, 2, 1055..1120), Triple(Doing.WAIT, 3, 1120..1250), Triple(Doing.RIDE, 3, 1440..1480), Triple(Doing.GET_OFF, 3, 1930..1970), Triple(Doing.WALK, 4, 2030..2080),
			Triple(Doing.THERE, 4, (walker.seconds - 40)..walker.seconds))
	}

	private fun news(ride: Leg, leaves: Int) = RideNews(Departure(at(leaves), Punctuality.LATE, planned = ride.from.planned), null)

	private fun missed() {
		val walker = Walker(Town.home).go(Town.stops.first(), 1.3).stay(1500)
		val told = follow(Town.journey(), walker, 900) { moment, tracker -> tracker.hasLeft = moment > 500 }
		check("whoever still stands at the stop a minute after the bus has missed it", told.firstOrNull { it.progress.isLeft }?.at in 541..550, told.firstOrNull { it.progress.isLeft })
		val unknown = follow(Town.journey(), walker, 900)
		check("where nobody says whether it has left, that takes five minutes", unknown.firstOrNull { it.progress.isLeft }?.at in 781..790, unknown.firstOrNull { it.progress.isLeft })
	}

	private fun blind() {
		val told = follow(Town.journey(300), Town.walker(), 3600, isBlind = true)
		checkTurns("without a location the clock does it all", told, Triple(Doing.LEAVE, 0, 0..0), Triple(Doing.WALK, 0, 240..245), Triple(Doing.WAIT, 1, 699..705), Triple(Doing.RIDE, 1, 800..806),
			Triple(Doing.GET_OFF, 1, 1109..1116), Triple(Doing.WALK, 2, 1218..1225), Triple(Doing.WAIT, 3, 1418..1427), Triple(Doing.RIDE, 3, 1520..1526), Triple(Doing.GET_OFF, 3, 2009..2016),
			Triple(Doing.WALK, 4, 2118..2125), Triple(Doing.THERE, 4, 3360..3366))
	}

	private fun astray() {
		// Two stops too far
		val far = Walker(Town.home).go(Town.stops.first(), 1.3).stayUntil(485).ride(Town.stops.drop(1) + p(480, 2000) + p(480, 2400) + p(480, 2800), 5.0, 20).stay(300)
		val passed = follow(Town.journey(), far)
		check("whoever stays in the bus is told", passed.firstOrNull { it.progress.isAstray }?.at.let { it != null && it in 880..1060 }, passed.firstOrNull { it.progress.isAstray } ?: passed.turns())
		// To the west
		val other = Walker(Town.home).go(p(-600, 0), 1.3)
		val turned = follow(Town.journey(), other)
		check("and who walks the other way", turned.firstOrNull { it.progress.isAstray }?.at.let { it != null && it in 180..300 }, turned.firstOrNull { it.progress.isAstray } ?: turned.turns())
		// By a parallel street
		val beside = Walker(Town.home).go(p(0, 110), 1.3).go(p(480, 110), 1.3).go(Town.stops.first(), 1.3)
		check("not who takes the next street", follow(Town.journey(), beside).none { it.progress.isAstray })
		// The bus comes from where one comes from, and goes there again
		val against = Journey(listOf(walk(0, 700, p(480, 900), p(480, 0)), ride(Leg.BUS, 720, 1200, Town.stops)))
		val towards = Walker(p(480, 900)).go(p(480, 0), 1.3)
		checkTurns("whoever walks along the way of the bus does not sit in it", follow(against, towards, 700), Triple(Doing.WALK, 0, 0..0), Triple(Doing.WAIT, 1, 640..700))
	}

	private fun begunOnTheWay() {
		val walker = Town.walker()
		val told = follow(Town.journey(), walker, from = 600)
		check("begun in the bus, it is there within a minute", told.first(Doing.RIDE, 1) in 600..650, told.turns())
		check("and goes on from there", told.first(Doing.THERE, 4).let { it != null && abs(it - walker.seconds) < 45 }, told.turns())
	}

	private fun rail() {
		// A railway of which only the stations are known: the track goes far around
		val stations = listOf(p(0, 0), p(9000, 0), p(20000, 3000), p(30000, 3000))
		val journey = Journey(listOf(ride("national-rail", 300, 1800, stations), walk(1800, 2100, stations.last(), p(30300, 3000))))
		fun walker(leaves: Int) = Walker(stations.first()).stayUntil(leaves).go(p(4500, 1500), 22.0).go(stations[1], 22.0).stay(60).go(p(14000, 3200), 22.0).go(stations[2], 22.0).stay(60)
			.go(p(25000, 1800), 22.0).go(stations[3], 22.0).go(p(30300, 3000), 1.3)
		val told = follow(journey, walker(305))
		// It is there after 1862 seconds, and the way out takes 230 more
		checkTurns("a train on a track that is not known", told, Triple(Doing.WAIT, 0, 0..0), Triple(Doing.RIDE, 0, 310..345), Triple(Doing.GET_OFF, 0, 1755..1815), Triple(Doing.WALK, 1, 1850..1868),
			Triple(Doing.THERE, 1, 2045..2092))
		check("its stops come one after the other", told.filter { it.progress.doing == Doing.RIDE }.map { it.progress.next }.distinct() == listOf(0, 1, 2), told.filter { it.progress.doing == Doing.RIDE }.map { it.progress.next }.distinct())
		val late = follow(journey, walker(900))
		check("ten minutes late, nobody is told to get off too soon", late.first(Doing.GET_OFF, 0) in 2350..2410 && late.first(Doing.WALK, 1) in 2445..2463, late.turns())
		check("nor that it is astray", late.none { it.progress.isAstray }, late.firstOrNull { it.progress.isAstray })
		// Into a tunnel, six minutes late, and out of it at the end
		val hidden = Walker(stations.first()).stayUntil(660).go(p(4500, 1500), 22.0).go(stations[1], 22.0).stay(60).go(p(14000, 3200), 22.0, isHidden = true).go(stations[2], 22.0, isHidden = true)
			.stay(60, isHidden = true).go(p(25000, 1800), 22.0, isHidden = true).go(stations[3], 22.0).go(p(30300, 3000), 1.3)
		val dark = follow(journey, hidden)
		check("out of sight it stays as late as it was", dark.first(Doing.GET_OFF, 0) in 2105..2170 && dark.first(Doing.WALK, 1) in 2205..2223 && dark.turns().count { it.progress.index == 1 && it.progress.doing == Doing.WALK } == 1, dark.turns())
	}

	private fun times() {
		val ride = ride("tube", 0, 600, Town.tube, arePlaced = false)
		check("the times between two that are known", JourneyTracker.timesOf(ride).map { ((it - START) / SECOND).toInt() } == listOf(120, 240, 360, 480, 600), JourneyTracker.timesOf(ride).map { (it - START) / SECOND })
		val legs = Town.journey().legs
		val later = legs.asOf(listOf(null, news(legs[1], 720), null, null, null))
		check("a late bus makes all of the journey later, and the Tube waits for nobody", later.map { ((it.to.at.time - START) / SECOND).toInt() } == listOf(640, 1140, 1340, 1940, 2300),
			later.map { (it.to.at.time - START) / SECOND })
		val walked = legs.asOf(listOf(null, null, null, null, null), 0, START + 460 * SECOND)
		check("who walks slowly has the bus of the plan as long as that is there", walked[0].to.at == at(460) && walked[1].from.at == at(480), walked.map { (it.to.at.time - START) / SECOND })
		val slow = legs.asOf(listOf(null, null, null, null, null), 0, START + 600 * SECOND)
		check("and later the next one", slow[1].from.at == at(600) && slow[3].from.at == at(1200) && slow[4].to.at == at(2160), slow.map { (it.to.at.time - START) / SECOND })
		val train = listOf(legs[0], ride("national-rail", 480, 900, Town.stops)).asOf(listOf(null, null), 0, START + 600 * SECOND)
		check("a train of the timetable is missed then", train[1].isMissed)
		val begun = legs.asOf(listOf(null, null, null, news(legs[3], 1500), null), 2, START + 1300 * SECOND)
		check("what lies behind stays as it was", begun[0] === legs[0] && begun[1] === legs[1], begun.map { (it.to.at.time - START) / SECOND })
		check("and what comes goes by what is known", begun.drop(2).map { ((it.to.at.time - START) / SECOND).toInt() } == listOf(1300, 2100, 2460) && !begun[3].isMissed, begun.map { (it.to.at.time - START) / SECOND })
		val gone = legs.asOf(listOf(null, null, null, news(legs[3], 1230), null), 2, START + 1300 * SECOND)
		check("a Tube train that leaves before one is there is as good as the next one", !gone[3].isMissed && gone[3].from.at == at(1300), gone.map { (it.to.at.time - START) / SECOND })
		val byTrain = legs.take(3) + ride("national-rail", 1200, 1800, Town.tube)
		check("any other train that leaves before one is there is missed", byTrain.asOf(listOf(null, null, null, news(byTrain[3], 1230)), 2, START + 1300 * SECOND)[3].isMissed)
		val slowly = legs.asOf(listOf(null, null, null, null, null), 2, START + 1130 * SECOND, START + 950 * SECOND)
		check("a walk begins when one sets off", slowly[2].from.at == at(950) && slowly[2].to.at == at(1130), slowly.map { (it.from.at.time - START) / SECOND })
	}

	/** A way of the list after its own bus has left: by the next one. */
	private fun nextOnes() {
		val plan = Town.journey()
		val bus = Departure(at(1080), Punctuality.LIVE, run = "LX1")
		val next = plan.goingBy(bus)
		check("by the next bus all of the way is later, and the Tube is another one", next?.legs?.map { ((it.to.at.time - START) / SECOND).toInt() } == listOf(1000, 1500, 1700, 2300, 2660) && next.start.at == at(600),
			next?.legs?.map { (it.to.at.time - START) / SECOND })
		check("nobody holds it against the timetable of the one before", next?.firstRide?.from?.punctuality == Punctuality.LIVE && next.firstRide?.run == "LX1" && next.legs[1].to.planned == null,
			next?.firstRide?.from?.punctuality)
		check("it is the same way", next?.lines == plan.lines && next.legs.map { it.path } == plan.legs.map { it.path })
		val soon = plan.goingBy(Departure(at(530), Punctuality.LIVE), FREQUENT_ANYWHERE)
		check("a minute later the Tube of the plan is still there", soon?.legs?.get(3)?.from?.at == at(1200), soon?.legs?.map { (it.to.at.time - START) / SECOND })
		val before = plan.goingBy(Departure(at(180), Punctuality.LIVE))
		check("with a bus before the planned one all of the way is sooner", before?.legs?.map { ((it.to.at.time - START) / SECOND).toInt() } == listOf(100, 600, 800, 1500, 1860) && before.start.at == at(-300),
			before?.legs?.map { (it.to.at.time - START) / SECOND })
		val byBus = Journey(listOf(plan.legs[0], plan.legs[1], plan.legs[2], ride(Leg.BUS, 1200, 1800, Town.tube)))
		check("elsewhere than in London nobody knows when there is another bus", byBus.goingBy(bus, FREQUENT_ANYWHERE) == null && byBus.goingBy(bus) != null)
		val byTrain = Journey(listOf(plan.legs[0], plan.legs[1], plan.legs[2], ride("national-rail", 1200, 1800, Town.tube)))
		check("a train of the timetable does not wait", byTrain.goingBy(bus) == null && byTrain.goingBy(Departure(at(530), Punctuality.LIVE)) != null)
		check("and none is known that leaves before it", byTrain.goingBy(Departure(at(180), Punctuality.LIVE))?.legs?.get(3)?.from?.at == at(1200))
		check("the next train can be a slower one", Journey(listOf(byTrain.legs[3])).goingBy(bus) == null)
	}

	/** With somebody who tells where the buses and the trains are. */
	private fun accompanied() {
		val plan = Town.journey()
		val service = Service(plan, mapOf(1 to listOf(485, 965, 1445), 3 to listOf(845, 1025, 1205, 1385, 1565)))
		val walker = Town.walker(tubeLeaves = 1025)
		val steps = accompany(plan, walker, service)
		checkTurns("followed with news of each bus and train", steps.told(), Triple(Doing.WALK, 0, 0..0), Triple(Doing.WAIT, 1, 320..370), Triple(Doing.RIDE, 1, 495..560), Triple(Doing.GET_OFF, 1, 720..860),
			Triple(Doing.WALK, 2, 820..880), Triple(Doing.WAIT, 3, 890..1010), Triple(Doing.RIDE, 3, 1045..1066), Triple(Doing.GET_OFF, 3, 1500..1560), Triple(Doing.WALK, 4, 1640..1655),
			Triple(Doing.THERE, 4, (walker.seconds - 60)..walker.seconds))
		check("nothing stands in the way", steps.none { it.hitch != null }, steps.firstOrNull { it.hitch != null })
		check("it counts on the bus that one gets into", steps.filter { it.progress.index == 1 && it.at > 60 }.all { it.counted == "1-0" }, steps.changes())
		check("and on the Tube train that one can catch, before the one of the plan", steps.filter { it.progress.index == 3 && it.at > 960 }.all { it.counted == "3-1" }, steps.changes())
		val riding = steps.first { it.progress.index == 3 && it.progress.doing == Doing.RIDE }
		check("then it knows when one is there", abs((riding.journey.end.at.time - START) / SECOND - walker.seconds) < 120, "${(riding.journey.end.at.time - START) / SECOND} s, and it is ${walker.seconds} s")
		check("what is live is told as live", riding.journey.legs[3].let { it.from.punctuality == Punctuality.LIVE && it.to.isLive && it.stops.all { stop -> stop.isLive } })
		check("the times of what lies behind stay", steps.last().journey.legs[1].from.at == at(485), steps.last().journey.legs.map { (it.from.at.time - START) / SECOND })

		val blind = accompany(plan, walker, service, isBlind = true)
		check("below the ground it gets into the train that has left", blind.filter { it.progress.index == 3 && it.progress.doing != Doing.WAIT }.map { it.counted }.distinct().size == 1 && blind.none { it.hitch != null }, blind.changes())
		check("and is there about when that is", blind.told().first(Doing.WALK, 4).let { it != null && it in 1640..1850 }, blind.changes())

		// Nobody tells anything, and the bus is seven minutes late
		val late = accompany(plan, Town.walker(busLeaves = 900, tubeLeaves = 1470), Service(plan, emptyMap()))
		check("whoever comes too late for the Tube of the plan is not in it at once", late.told().first(Doing.WAIT, 3) in 1300..1440 && late.told().first(Doing.RIDE, 3) in 1445..1510, late.changes())
		check("and nothing stands in the way of who waits long", late.none { it.hitch != null }, late.changes())

		val on = FollowedJourney(plan, FREQUENT, index = 1, isAboard = true)
		var fix: Fix? = null
		val onIt = (600..900 step 3).map { moment -> Town.walker().fixAt(moment)?.let { fix = it }; Told(moment, on.update(START + moment * SECOND, fix)) }
		check("whoever sits in it already goes on from there", onIt.first().progress.doing == Doing.RIDE && onIt.first(Doing.WALK, 2) in 820..880, onIt.turns())
	}

	/** On with the next one. */
	private fun missedOnes() {
		val plan = Town.journey()
		val service = Service(plan, mapOf(1 to listOf(485, 965, 1445), 3 to listOf(1205, 1385, 1565, 1745, 1925)))
		fun after(walker: Walker) = walker.stayUntil(965).ride(Town.stops.drop(1), 5.0, 20).go(Town.station, 1.3).stayUntil(1565, isHidden = true).ride(Town.tube.drop(1), 9.0, 25, isHidden = true)
			.stay(90, isHidden = true).go(Town.goal, 1.3)
		val slow = accompany(plan, after(Walker(Town.home).go(Town.stops.first(), 0.7)), service)
		check("who walks too slowly for one bus is told of the next one, still on the way to it", slow.first { it.counted == "1-1" }.let { it.at in 300..480 && it.progress.doing == Doing.WALK }, slow.changes())
		check("without a word of a hitch", slow.none { it.hitch != null }, slow.firstOrNull { it.hitch != null })
		check("and gets into that", slow.told().first(Doing.RIDE, 1) in 970..1040 && slow.told().first(Doing.THERE, 4) != null, slow.changes())
		val full = accompany(plan, after(Walker(Town.home).go(Town.stops.first(), 1.3)), service)
		check("a bus that leaves without one: on with the next", full.first { it.counted == "1-1" }.let { it.at in 540..560 && it.progress.doing == Doing.WAIT } && full.none { it.hitch != null }, full.changes())
		check("and nobody is told that it had left before", full.filter { it.at in 560..960 }.none { it.progress.isLeft || it.progress.doing != Doing.WAIT }, full.changes())
		val elsewhere = accompany(plan, after(Walker(Town.home).go(Town.stops.first(), 1.3)), service, until = 950, frequent = FREQUENT_ANYWHERE)
		check("where a bus can be the only one of the hour, that is told", elsewhere.firstOrNull { it.hitch?.first == Hitch.LEFT }.let { it != null && it.at in 540..560 && it.hitch?.second == 1 } && elsewhere.none { it.counted == "1-1" },
			elsewhere.changes())
		check("and who gets into it after all is in it", accompany(plan, after(Walker(Town.home).go(Town.stops.first(), 1.3)), service, frequent = FREQUENT_ANYWHERE).let { all -> all.last { it.at < 1100 }.let { it.progress.doing == Doing.RIDE && it.hitch == null } })
		// It is taken out of service, some minutes before it should come
		var isGone = false
		val told = accompany(plan, after(Walker(Town.home).go(Town.stops.first(), 1.3)), Service(plan, mapOf(1 to listOf(720, 965)))) { moment, followed ->
			if (moment == 402) {
				isGone = followed.countedOn(1).run == "1-0"
				followed.hear(1, listOf(Departure(at(965), Punctuality.LIVE, run = "1-1", destination = "the end")), START + moment * SECOND)
			}
		}
		check("one that is not there any more, long before it should leave, makes way for the next", isGone && told.first { it.at >= 402 }.counted == "1-1", told.changes())
	}

	private fun hitches() {
		val first = listOf(p(0, 0), p(9000, 0), p(20000, 0))
		val second = listOf(p(20000, 0), p(20000, 9000), p(20000, 20000))
		val plan = Journey(listOf(walk(0, 240, p(-300, 0), p(0, 0)), ride("national-rail", 300, 1500, first), ride("national-rail", 1800, 3000, second), walk(3000, 3200, second.last(), p(20200, 20000))))
		fun begun() = FollowedJourney(plan, FREQUENT).also { it.update(START, Fix(p(-300, 0).place, 10f, START)) }
		fun train(index: Int, leaves: Int, isCancelled: Boolean = false, passes: Boolean = false) = plan.legs[index].let { leg ->
			val by = leaves * SECOND + START - leg.from.at.time
			RideNews(Departure(at(leaves), Punctuality.LATE, planned = leg.from.planned, isCancelled = isCancelled), leg.stops.mapIndexed { i, stop ->
				Stop(stop.name, stop.place, null, Date((if (i == leg.stops.lastIndex) leg.to.at.time else leg.from.at.time + 600 * SECOND) + by), isLive = true, isCancelled = passes && i == leg.stops.lastIndex)
			})
		}
		check("as long as all goes well nothing stands in the way", begun().hitch == null)
		val late = begun()
		late.hear(1, train(1, 720))
		check("a late train makes one miss the next one", late.hitch == (Hitch.MISSED to 2), late.hitch)
		check("the journey says so too", late.journey.isBroken && late.journey.legs[2].isMissed)
		late.hear(2, train(2, 2100))
		check("not if that is late as well", late.hitch == null && !late.journey.isBroken, late.hitch)
		val cancelled = begun()
		cancelled.hear(2, train(2, 1800, isCancelled = true))
		check("one that does not come", cancelled.hitch == (Hitch.CANCELLED to 2), cancelled.hitch)
		val passing = begun()
		passing.hear(1, train(1, 300, passes = true))
		check("one that does not stop there", passing.hitch == (Hitch.PASSES to 1), passing.hitch)
	}

	/** Two trains of a timetable, one after the other, with a walk before them and one after. */
	private object Line {
		val first = listOf(p(0, 0), p(9000, 0), p(20000, 0))
		val second = listOf(p(20000, 0), p(20000, 9000), p(20000, 20000))
		val plan = Journey(listOf(walk(0, 240, p(-300, 0), p(0, 0)), ride("national-rail", 300, 1500, first), ride("national-rail", 1800, 3000, second), walk(3000, 3200, second.last(), p(20200, 20000))))

		fun train(index: Int, leaves: Int, isCancelled: Boolean = false, isHeldAtEnd: Boolean = false) = plan.legs[index].let { leg ->
			val by = leaves * SECOND + START - leg.from.at.time
			RideNews(Departure(at(leaves), Punctuality.LATE, planned = leg.from.planned, isCancelled = isCancelled), leg.stops.mapIndexed { i, stop ->
				Stop(stop.name, stop.place, null, Date((if (i == leg.stops.lastIndex) leg.to.at.time else leg.from.at.time + 600 * SECOND) + by), isLive = true, isHeld = isHeldAtEnd && i == leg.stops.lastIndex)
			})
		}

		/** Somebody whom no satellite sees, or who stands [at] one place, and hears of the trains at that time. */
		fun follow(until: Int, vararg news: Pair<Int, Pair<Int, RideNews>>, at: Point? = null): List<Step> {
			val told = news.toMap()
			return accompany(plan, Walker(at ?: p(0, 0), noise = 3.0).stay(until), Service(plan, emptyMap()), until, isBlind = at == null) { moment, followed -> told[moment]?.let { (index, train) -> followed.hear(index, train) } }
		}
	}

	/** What the clock may not say where nobody sees one. */
	private fun unseen() {
		val cancelled = Line.follow(1500, 60 to (1 to Line.train(1, 300, isCancelled = true)))
		check("nobody sits in a train that does not come", cancelled.none { it.progress.doing == Doing.RIDE } && cancelled.last().let { it.hitch == (Hitch.CANCELLED to 1) && it.progress.doing == Doing.WAIT }, cancelled.changes())
		val seen = Line.follow(1500, 60 to (1 to Line.train(1, 300, isCancelled = true)), at = p(0, 0))
		check("and it has not left either, on the platform", seen.last().at == 1500 && seen.last().hitch == (Hitch.CANCELLED to 1) && seen.none { it.hitch?.first == Hitch.LEFT }, seen.changes())
		val late = Line.follow(2400, 60 to (1 to Line.train(1, 900)))
		check("who comes too late for the next train is told of it before", late.filter { it.at in 63..2100 }.all { it.hitch == (Hitch.MISSED to 2) }, late.changes())
		check("and does not sit in it once there", late.none { it.progress.index == 2 && it.progress.doing == Doing.RIDE } && late.last().hitch == (Hitch.LEFT to 2), late.changes())
		val held = Line.follow(5400, 60 to (1 to Line.train(1, 300, isHeldAtEnd = true)))
		check("nobody is told to get off by the time of a train that is late, nobody knows how much", held.filter { it.at in 330..3000 }.all { it.progress.doing == Doing.RIDE && it.progress.index == 1 }, held.changes())
		check("but some time after it all the same", held.told().first(Doing.GET_OFF, 1) != null, held.changes())
		val plan = Town.journey()
		val service = Service(plan, mapOf(1 to listOf(485, 965, 1445), 3 to listOf(845, 1025, 1205, 1385, 1565)))
		val blind = accompany(plan, Town.walker(tubeLeaves = 1025), service, until = 5400, isBlind = true)
		check("the last walk is over some time after its end", blind.told().first(Doing.THERE, 4).let { it != null && it in 2700..3300 } && blind.last().isOver, blind.changes())
		check("and the journey ends when one was there", blind.last().let { abs((it.journey.end.at.time - START) / SECOND - blind.told().first(Doing.WALK, 4)!!) < 420 }, blind.last().journey.end.at)

		// The bus is told for 485 s, and stands there until 565
		val standing = accompany(plan, Town.walker(busLeaves = 565), Service(plan, mapOf(1 to listOf(485, 1085), 3 to listOf(1205, 1385, 1565))))
		check("a bus that stands longer than anybody says is not the next one", standing.told().first(Doing.RIDE, 1).let { it != null && it in 570..650 } && standing.none { it.hitch != null }, standing.changes())
		check("and it counts on that again", standing.filter { it.progress.index == 1 && it.at > 650 }.all { it.counted == "1-0" }, standing.changes())
		check("with its times", standing.first { it.progress.index == 1 && it.at > 660 }.journey.legs[1].to.at < at(1100), standing.first { it.progress.index == 1 && it.at > 660 }.journey.legs[1].to.at)
	}

	/** With an hour left before one has to go. */
	private fun early() {
		val plan = Town.journey(3600)
		val near = p(0, 100)
		// The bus is five seconds later than by the plan
		fun isAsPlanned(step: Step) = step.progress.doing == Doing.LEAVE && step.journey.start.at.time - plan.start.at.time in 0..5 * SECOND
		fun steps(walker: Walker, until: Int = 3000) = accompany(plan, walker, Service(plan, mapOf(1 to listOf(485, 965, 4085, 4565))), until)
		val stray = steps(Walker(Town.home, noise = 3.0).stay(300).go(near, 200.0).stay(2).go(Town.home, 200.0).stay(300).go(near, 200.0).stay(2).stay(2000, isHidden = true))
		check("one wrong fix does not begin the walk", stray.all { it.progress.doing == Doing.LEAVE } && stray.any { it.progress.isByClock }, stray.changes())
		// To a shop 180 m away and back
		val shop = p(180, 0)
		val errand = steps(Walker(Town.home, noise = 3.0).stay(300).go(shop, 1.3).stay(240).go(Town.home, 1.3).stay(3000))
		check("whoever comes back home has time left again", errand.any { it.progress.doing == Doing.WALK } && errand.filter { it.at > 780 }.all(::isAsPlanned), errand.changes())
		val inside = steps(Walker(Town.home, noise = 3.0).stay(300).go(shop, 1.3).stay(600, isHidden = true).go(Town.home, 1.3).stay(3000))
		check("also if nobody saw one in the shop", inside.any { it.progress.doing == Doing.WALK } && inside.filter { it.at > 1200 }.all(::isAsPlanned), inside.changes())
		// Two hours ahead, and most of that time somewhere else
		val later = Town.journey(7200)
		val walk = Walker(Town.home, noise = 3.0).stay(300).go(p(-900, 0), 1.3).stay(3600).go(Town.home, 1.3).stayUntil(7190).go(Town.stops.first(), 1.3).stay(200)
		val away = accompany(later, walk, Service(later, mapOf(1 to listOf(7685, 8165))), 7600)
		check("whoever is somewhere else until it is time to go is still followed then", away.any { it.progress.isAstray } && away.none { it.isOver } && away.last().let { it.at > 7590 && it.progress.doing in setOf(Doing.WALK, Doing.WAIT) },
			away.changes().takeLast(6) + away.last())
		// A train at half past, half an hour's walk away: it is cancelled long before that, and nobody does anything about it yet
		val train = Journey(listOf(walk(7200, 7500, Town.home, Town.stops.first()), ride("national-rail", 7600, 9000, Town.stops)))
		val told = accompany(train, walk, Service(train, emptyMap()), 7600) { moment, followed ->
			if (moment == 600) {
				followed.hear(1, RideNews(Departure(at(7600), Punctuality.LATE, planned = at(7600), isCancelled = true), null))
			}
		}
		check("nor has anybody given up a cancelled train hours before it", told.any { it.hitch?.first == Hitch.CANCELLED } && told.none { it.isOver }, told.changes().takeLast(6) + told.last())
		val sooner = steps(Walker(Town.home, noise = 3.0).stay(300).go(Town.stops.first(), 1.3).stay(1500), 2000)
		check("who really goes much too early is on the way within two minutes", sooner.told().first(Doing.WALK, 0).let { it != null && it in 345..420 } && sooner.last().progress.let { it.doing == Doing.WAIT && it.index == 1 }, sooner.changes())
	}

	/** Nobody goes on with it, and nobody says so. */
	private fun forgotten() {
		val plan = Town.journey()
		val night = 8 * 3600
		val near = p(4900, 1580)
		val service = Service(plan, mapOf(1 to (0..100).map { 485 + it * 480 }, 3 to (0..200).map { 845 + it * 180 }))
		val inside = accompany(plan, Town.walker(goal = near).stay(night), service, night)
		check("whoever stays some way from where the path ends is not followed all night", inside.last().let { it.isOver && it.at in 6600..8400 && it.progress.doing == Doing.WALK }, inside.changes())
		val home = accompany(plan, Walker(Town.home, noise = 3.0).stay(night), service, night)
		check("nor who stays at home", home.last().let { it.isOver && it.at in 6600..8400 }, listOf(home.changes().first(), home.last()))
		val stop = accompany(plan, Walker(Town.home).go(Town.stops.first(), 1.3).stay(night), service, night)
		check("nor who lets one bus after the other go", stop.last().let { it.isOver && it.at in 6600..9000 && it.progress.doing == Doing.WAIT }, listOf(stop.changes().first(), stop.last()))
		// The second train is cancelled when one has just got into the first one, and that takes an hour
		val long = Journey(listOf(ride("national-rail", 60, 4000, Line.first), ride("national-rail", 4300, 5000, Line.second)))
		val far = Line.first.last()
		val riding = Walker(Line.first.first(), noise = 3.0).stayUntil(65).go(far, 5.0).stay(6000)
		val kept = accompany(long, riding, Service(long, emptyMap()), 12_000) { moment, followed ->
			if (moment == 300) {
				followed.hear(1, RideNews(Departure(at(4300), Punctuality.LATE, planned = at(4300), isCancelled = true), null))
			}
		}
		val off = kept.told().first(Doing.WAIT, 1)
		check("whoever sits in the first train stays followed although the second one does not come", off != null && off > 3600 && kept.first { it.at > 330 }.hitch == (Hitch.CANCELLED to 1), kept.changes())
		check("and has given up some time after that", kept.last().let { it.isOver && it.at - off!! in 2650..2790 }, kept.last())
		val arrived = accompany(plan, Town.walker(), service, 6000)
		check("a minute after one is there it is over", arrived.last().let { it.isOver && it.at - arrived.told().first(Doing.THERE, 4)!! in 60..69 }, arrived.changes())
	}

	/** Far from any stop at both ends: a taxi to the station, an hour by train, and another one from there. */
	private fun driven() {
		val home = p(0, 0)
		val station = p(9000, 0)
		val rails = listOf(p(9080, 0), p(30_000, 9000), p(60_000, 20_000))
		val goal = p(61_000, 32_000)
		fun plan(by: Int = 0) = Journey(listOf(drive(by, 720 + by, home, p(4500, 300), station), walk(720 + by, 900 + by, station, rails.first()),
			ride("national-rail", 1200 + by, 4800 + by, rails), drive(4800 + by, 5760 + by, rails.last(), goal)))
		val journey = plan()
		check("what one is driven is no walk", journey.walk == 3 && journey.walkBefore == 15 && journey.rides == 1 && journey.driven == TripEnd.entries.toSet(),
			listOf(journey.walk, journey.walkBefore, journey.rides))
		check("where one walks to the stop only the other end is driven to", Journey(journey.legs.drop(1)).driven == setOf(TripEnd.DESTINATION) && Town.journey().driven.isEmpty())

		val walker = Walker(home).go(p(4500, 300), 13.0).go(station, 13.0).go(rails.first(), 0.6).stayUntil(1210).ride(rails.drop(1), 18.0, 60).go(goal, 12.6)
		val told = follow(journey, walker)
		checkTurns("by taxi, by train and by taxi", told, Triple(Doing.WALK, 0, 0..0), Triple(Doing.WALK, 1, 670..692), Triple(Doing.WAIT, 2, 675..705), Triple(Doing.RIDE, 2, 1215..1260),
			Triple(Doing.GET_OFF, 2, 4150..4260), Triple(Doing.WALK, 3, 4250..4330), Triple(Doing.THERE, 3, (walker.seconds - 30)..walker.seconds))
		check("the taxi goes to the station as far as anybody sees", told.none { it.progress.isAstray }, told.firstOrNull { it.progress.isAstray })

		// Two minutes seen on the road, and then never again: at the pace of somebody on foot it would take two hours more
		val tunnel = Walker(home).go(p(1560, 100), 13.0).stay(4000, isHidden = true)
		val hidden = follow(journey, tunnel, 900)
		check("out of sight a car goes on as fast as a car", hidden.first(Doing.WALK, 1).let { it != null && it in 600..760 }, hidden.turns())
		checkTurns("by the clock a drive lasts as long as planned", follow(plan(300), walker, 7100, isBlind = true), Triple(Doing.LEAVE, 0, 0..0), Triple(Doing.WALK, 0, 240..245), Triple(Doing.WALK, 1, 1019..1026),
			Triple(Doing.WAIT, 2, 1199..1206), Triple(Doing.RIDE, 2, 1518..1527), Triple(Doing.GET_OFF, 2, 5008..5017), Triple(Doing.WALK, 3, 5118..5127), Triple(Doing.THERE, 3, 6958..6967))

		val later = RideNews(Departure(at(1800), Punctuality.LATE, planned = at(1200)), null)
		val late = accompany(journey, Walker(home).go(p(4500, 300), 13.0).go(station, 13.0).go(rails.first(), 0.6).stayUntil(1810).ride(rails.drop(1), 18.0, 60).go(goal, 12.6),
			Service(journey, emptyMap()), frequent = FREQUENT_ANYWHERE) { moment, followed -> if (moment == 60) followed.hear(2, later) }
		check("ten minutes late, one is there ten minutes later", late.first { it.at in 1500..1520 }.journey.end.at == at(6360), late.first { it.at in 1500..1520 }.journey.end.at.time.let { (it - START) / SECOND })
		val road = late.filter { it.progress.index == 3 && it.progress.doing == Doing.WALK }.map { it.at to (it.journey.end.at.time - START) / SECOND - it.at }
		val middle = road.first { it.first >= road.first().first + 480 }
		check("on the road the time of arrival goes by how fast one is driven there", road.first().second in 900..990 && middle.second in 430..530, listOf(road.first(), middle))

		// As the service plans it: at the station five minutes before the train leaves, which are a walk of eighty metres to it
		val tight = Journey(listOf(drive(0, 720, home, p(4500, 300), station), walk(720, 1020, station, rails.first()), ride("national-rail", 1020, 4620, rails), drive(4620, 5580, rails.last(), goal)))
		fun comes(by: Int) = tight.legs.asOf(List(4) { null }, ready = START + (720 + by) * SECOND, frequent = FREQUENT_ANYWHERE)
		check("the minutes that one has at the station are there to be lost", comes(180).let { !it[2].isMissed && it[1].from.at == at(900) && it[1].to.at == at(1020) && it[3].to.at == at(5580) }, comes(180).map { it.to.at })
		check("but no more than those", comes(300).let { it[2].isMissed && it[1].to.at.time in START + 1100 * SECOND..START + 1115 * SECOND }, comes(300).map { it.to.at })
		check("and the train is to be caught as long as that is so", tight.wayToRide in 800_000L..815_000L && Town.journey().wayToRide == 400_000L, listOf(tight.wayToRide, Town.journey().wayToRide))
		// The road is some way from the house, and there is half an hour left
		val street = p(160, 0)
		val off = Journey(listOf(drive(1800, 2520, street, p(4500, 300), station).let { Leg(Leg.DRIVE, null, null, 0, null, null, end("home", 1800, home), it.to, it.stops, it.metres, it.path, it.notices) }) + plan(1800).legs.drop(1))
		val inside = follow(off, Walker(home, noise = 3.0).stay(1700), 1600)
		check("in the house, some way from the road, nobody has set off yet", inside.all { it.progress.doing == Doing.LEAVE }, inside.turns())
		check("whoever goes to the road early has", follow(off, Walker(home, noise = 3.0).stay(300).go(street, 1.3).go(p(1000, 70), 13.0).stay(300), 700).any { it.progress.doing == Doing.WALK })
		// The way that the service knows ends in the street, and the last steps to the door are a part of their own
		val door = p(61_000, 32_036)
		val last = Journey(plan().legs + walk(5760, 5790, goal, door))
		val there = follow(last, Walker(home).go(p(4500, 300), 13.0).go(station, 13.0).go(rails.first(), 0.6).stayUntil(1210).ride(rails.drop(1), 18.0, 60).go(p(60_990, 31_500), 12.6).go(door, 9.0).stay(120))
		check("in front of the house one is there", there.last().progress.doing == Doing.THERE && there.first(Doing.THERE, 4) != null, there.turns().takeLast(3))
	}

	/** At which ends somebody has to drive: the service is asked for one after the other. */
	private fun drives() {
		val asked = ArrayList<Set<TripEnd>>()
		val start = setOf(TripEnd.START)
		val end = setOf(TripEnd.DESTINATION)
		val both = start + end
		fun way(leaves: Int, comes: Int, driven: Set<TripEnd> = emptySet()): Journey {
			val far = listOf(p(9080, 0), p(60_000, 20_000))
			return Journey(listOf(if (TripEnd.START in driven) drive(leaves, leaves + 600, p(0, 0), far.first()) else walk(leaves, leaves + 600, p(8000, 0), far.first()),
				ride("national-rail", leaves + 600, comes - 600, far), if (TripEnd.DESTINATION in driven) drive(comes - 600, comes, far.last(), p(61_000, 32_000)) else walk(comes - 600, comes, far.last(), p(60_500, 20_000))))
		}
		fun drives(before: Set<TripEnd>? = null, isWanted: () -> Boolean = { true }, answers: (Set<TripEnd>) -> List<Journey>) = asked.clear().let { Drives(before, isWanted) { ends -> asked += ends; answers(ends) } }
		fun only(at: Set<TripEnd>) = { ends: Set<TripEnd> -> if (ends == at) listOf(way(0, 9000, at)) else emptyList() }

		drives(answers = only(end)).let { check("the end of the trip is the first that somebody may drive at", it.all().size == 1 && asked == listOf(end) && it.ends == end, asked) }
		drives(answers = only(both)).let { check("then its start, and then both", it.all().size == 1 && asked == listOf(end, start, both) && it.ends == both, asked) }
		drives(both, answers = only(both)).let { check("what is known from before is asked for first", it.all().size == 1 && asked == listOf(both), asked) }
		drives(both, answers = only(start)).let { check("and no other end twice", it.all().size == 1 && asked == listOf(both, end, start) && it.ends == start, asked) }
		drives { emptyList() }.let { check("where there is nothing that way either there is nothing", it.all().isEmpty() && it.ends == emptySet<TripEnd>()) }
		drives { if (it == end) throw SourceException(400) else only(start)(it) }.let { check("a question that the service does not understand is as if it had nothing", it.all().size == 1 && it.ends == start) }
		drives { if (it == end) throw SourceException(500) else only(start)(it) }.let { check("nor does any other failure keep it from the other ends", it.all().size == 1) }
		check("but it is told if there is nothing at these", runCatching { drives { if (it == end) throw SourceException(500) else emptyList() }.all() }.exceptionOrNull().let { it is SourceException && it.code == 500 } && asked.size == 3, asked)
		check("a service that is busy is asked no further", runCatching { drives { throw SourceException(503) }.all() }.exceptionOrNull().let { it is SourceException && it.code == 503 } && asked.size == 1, asked)
		var isWanted = true
		drives(isWanted = { isWanted }) { isWanted = false; emptyList() }.let { check("nor one that nobody waits for any more", it.all().isEmpty() && asked.size == 1 && it.ends == null, asked) }

		// It is noon. Without a car one is there at noon of the next day, with one in the evening
		val now = START
		val hour = 3600
		val slow = listOf(way(5 * hour, 24 * hour), way(6 * hour, 25 * hour))
		val quick = listOf(way(2 * hour, 7 * hour, end), way(hour, 6 * hour, end), way(hour, 23 * hour, end), way(hour, 5 * hour))
		drives { if (it == end) quick else emptyList() }.let {
			check("with a car one is there in the evening and not the next day: that is told too", it.better(slow, TripTime.NOW, now) == listOf(quick[1], quick[0]) && it.ends == end, asked)
		}
		drives { if (it == start) listOf(way(hour, 6 * hour, start)) else quick.takeLast(2) }.let {
			check("if it is the start that is far from everything, that is found too", it.better(slow, TripTime.NOW, now).size == 1 && asked == listOf(end, start), asked)
		}
		drives { quick }.let { check("whoever is there on the same day without a car hears nothing of it", it.better(slow + way(hour, 11 * hour), TripTime.NOW, now).isEmpty() && asked.isEmpty() && it.ends == null) }
		drives { quick }.let { check("nor who is there soon after midnight", it.better(listOf(way(11 * hour, 12 * hour + 600)), TripTime(at(11 * hour), false), now).isEmpty() && asked.isEmpty()) }
		drives(emptySet()) { quick }.let { check("nor where it is known that there is nothing better", it.better(slow, TripTime.NOW, now).isEmpty() && asked.isEmpty()) }
		drives { throw SourceException(503) }.let { check("what goes wrong with it is no reason to go without the others", it.better(slow, TripTime.NOW, now).isEmpty() && it.ends == null) }
		// To be there at nine in the evening of the next day
		val by = TripTime(at(33 * hour), true)
		drives { listOf(way(22 * hour, 31 * hour, end), way(24 * hour, 32 * hour, end), way(8 * hour, 30 * hour, end)) }.let {
			check("whoever wants to be there by a time leaves later that way", it.better(listOf(way(7 * hour, 26 * hour)), by, now).map { way -> way.start.at } == listOf(at(24 * hour), at(22 * hour)))
		}
		drives { quick }.let { check("the last connection is one without a car", it.better(slow, TripTime(at(40 * hour), true, isLast = true), now).isEmpty() && asked.isEmpty()) }
	}

	/** Six in the evening is that by the clocks of the place. */
	private fun clocks() {
		val london = TimeZone.getTimeZone("Europe/London")
		val rome = TimeZone.getTimeZone("Europe/Rome")
		val trip = Town.journey().legs.let { legs ->
			val end = legs.last().to
			Journey(legs.dropLast(1) + Leg(Leg.WALKING, null, null, 0, null, null, legs.last().from, LegEnd(end.name, null, null, end.at, null, false, rome, end.place), emptyList(), 0, emptyList(), emptyList()))
		}
		val six = TripTime(at(6 * 3600), true)
		check("whoever wants to be there by six means six by the clocks there", six.there(trip, london).at == at(5 * 3600) && six.there(trip, london).arriving)
		check("whoever sets off at six goes by those of the start", TripTime(at(6 * 3600), false).there(trip, london).at == at(6 * 3600) && TripTime(at(6 * 3600), false).there(trip, rome).at == at(7 * 3600))
		check("the last connection stays that", TripTime(at(16 * 3600), true, true).there(trip, london).let { it.isLast && it.arriving && it.at == at(15 * 3600) })
		check("now is now everywhere", TripTime.NOW.there(trip, rome) === TripTime.NOW)
	}

	/** The lab's day begins at noon: twelve hours later it is another one. */
	private fun days() {
		val noon = end("a", 0, p(0, 0))
		check("a minute before midnight it is still that day", end("b", 12 * 3600 - 60, p(0, 0)).day == noon.day && end("c", -12 * 3600, p(0, 0)).day == noon.day)
		check("and then the next", end("d", 12 * 3600, p(0, 0)).day == noon.day + 1 && end("e", -12 * 3600 - 1, p(0, 0)).day == noon.day - 1)
		check("by the clocks that are there", dayOf(START + 12 * 3600 * SECOND - 60 * SECOND, TimeZone.getTimeZone("Europe/Rome")) == noon.day + 1)
	}

	/** The phone knows where it is in the stations of the Tube, by their Wi-Fi, and nowhere between them. */
	private fun stations() {
		val walker = Walker(Town.home, noise = 25.0, accuracy = 45f).go(Town.stops.first(), 1.3).stayUntil(485).ride(Town.stops.drop(1), 5.0, 20).go(Town.station, 1.3)
			.stayUntil(1500).ride(Town.tube.drop(1), 9.0, 30, isHidden = true, areStopsHidden = false).stay(60).go(Town.goal, 1.3)
		val told = follow(Town.journey(), walker)
		// Five minutes late, and nobody says so: it is there after about 2090 seconds
		check("five minutes late, seen at the stations only, nobody is told to get off too soon", told.first(Doing.GET_OFF, 3).let { it != null && it in 1930..2060 }, told.turns())
		check("and each stop comes after the other", told.filter { it.progress.index == 3 && it.progress.doing in setOf(Doing.RIDE, Doing.GET_OFF) && it.at > 1600 }.map { it.progress.next }.let { it == it.sorted() },
			told.filter { it.progress.index == 3 }.map { it.progress.next }.distinct())
		check("on the platform it is not gone yet", told.last { it.progress.index == 3 && it.progress.doing == Doing.WAIT }.at in 1495..1560, told.turns())
	}

	/** From one train into the next one, on the same platform or without a word of the way between them. */
	private fun changes() {
		val first = Town.tube.take(4)
		val second = listOf(first.last(), p(3000, 2700), p(3000, 3600), p(3000, 4500))
		val journey = Journey(listOf(ride("tube", 60, 460, first), ride("dlr", 580, 980, second)))
		val walker = Walker(first.first()).stayUntil(65).ride(first.drop(1), 8.0, 20).stayUntil(585).ride(second.drop(1), 8.0, 20).stay(60)
		checkTurns("from one train into the next", follow(journey, walker), Triple(Doing.WAIT, 0, 0..0), Triple(Doing.RIDE, 0, 75..110), Triple(Doing.GET_OFF, 0, 270..370), Triple(Doing.WAIT, 1, 330..400),
			Triple(Doing.RIDE, 1, 600..640), Triple(Doing.GET_OFF, 1, 790..900), Triple(Doing.THERE, 1, 930..980))
		// The first one is so quick that the clock is still in it when the second one is on its way
		val quick = Walker(first.first()).stayUntil(10).ride(first.drop(1), 14.0, 10).stayUntil(300, isHidden = true).ride(second.drop(1), 10.0, 10)
		val told = follow(Journey(listOf(ride("tube", 60, 460, first), ride("dlr", 290, 700, second))), quick)
		check("whoever caught an earlier one is found in it", told.first(Doing.RIDE, 1).let { it != null && it in 300..380 }, told.turns())
		// Off it one stop too soon, and on foot from there
		val soon = Walker(Town.home).go(Town.stops.first(), 1.3).stayUntil(485).ride(Town.stops.subList(1, 4), 5.0, 20).go(Town.stops.last(), 1.3).go(Town.station, 1.3).stay(30)
		val off = follow(Town.journey(), soon)
		check("whoever gets off one stop too soon is at the next one all the same", off.first(Doing.WALK, 2) != null && off.none { it.progress.isAstray }, off.turns())
	}

	/** The last connection of a day: trains first, and what goes after them. */
	private fun lastOnes() {
		val from = p(0, 0)
		val to = p(5000, 0)
		fun way(mode: String, leaves: Int, walk: Int) = Journey(listOf(walk(leaves, leaves + 300, from, p(300, 0)), ride(mode, leaves + 400, leaves + 1300, listOf(p(300, 0), p(4000, 0))),
			walk(leaves + 1300, leaves + 1300 + walk * 60, p(4000, 0), to)))
		val onFoot = Journey(listOf(walk(0, 3600, from, to)))
		val trains = listOf(way("tube", 0, 9), way("tube", 200, 9), way("tube", 600, 24), way("tube", 700, 26), onFoot)
		val buses = listOf(way(Leg.BUS, 9000, 5), way(Leg.BUS, 9600, 5))
		fun search(source: JourneySource, wish: TransitWish = TransitWish(), isLast: Boolean = true, now: Int = -600) =
			JourneySearch(source, from.place, to.place, TripTime(at(20_000), true, isLast), wish, START + now * SECOND)

		val usual = Answers(trains, buses)
		search(usual, isLast = false).let {
			check("for any other time the question is the one that it was", it.first() == buses && usual.asked.single().isNone)
			check("and so are those after it", it.more(buses) == buses && it.more(buses) == null && usual.others == 1)
		}
		val both = Answers(trains, buses)
		search(both).let {
			check("the last trains come first, but none that ends in a long walk, nor the walk alone", it.first() == trains.take(3), it.first().map { way -> way.walk })
			check("they are asked for without the buses", Ride.BUS !in both.asked.first().rides && Ride.METRO in both.asked.first().rides, both.asked.first())
			check("and only from stations that one can walk to: a bus may go where there is none", both.asked.first().isOnFoot)
			check("then what goes later", it.more(trains) == buses && both.asked.last().isNone && !both.asked.last().isOnFoot && it.more(trains) == null && both.others == 0)
		}
		val slow = Journey(way("tube", 800, 0).legs.dropLast(1) + ride("tube", 6600, 7000, listOf(p(4000, 0), p(4900, 0))) + walk(7000, 7100, p(4900, 0), to))
		val waiting = Answers(trains + slow, buses)
		search(waiting).let { check("nor one with such a long wait that one is there sooner on foot", slow.minutes > 100 && it.first() == trains.take(3), listOf(slow.minutes, it.first().size)) }
		val none = Answers(null, buses)
		search(none).let { check("where there is no train all is asked for at once", it.first() == buses && it.more(buses) == null && none.asked.size == 2) }
		val walked = Answers(listOf(onFoot), buses)
		search(walked).let { check("and where the train is no way but the feet", it.first() == buses && it.more(buses) == null) }
		val wished = Answers(trains, buses)
		search(wished, TransitWish(setOf(Ride.BUS), RouteWish.LESS_WALKING)).let {
			check("whoever wants buses gets the last one of these", it.first() == buses && it.more(buses) == null && wished.asked.single().let { wish -> wish.rides == setOf(Ride.BUS) && wish.route == RouteWish.LESS_WALKING })
		}
		val late = Answers(trains, buses)
		search(late, now = 400).let { check("a train that has left is the last one no more", it.first() == trains.subList(2, 4) && it.more(trains) == buses, it.first().map { way -> (way.start.at.time - START) / SECOND }) }
		val gone = Answers(trains, buses)
		search(gone, now = 5000).let { check("once all of them have left there are the buses", it.first() == buses && it.more(buses) == null) }
		check("other failures are told", runCatching { search(Answers(null, buses, 500)).first() }.exceptionOrNull().let { it is SourceException && it.code == 500 })
	}
}
