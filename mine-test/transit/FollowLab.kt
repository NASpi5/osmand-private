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
	fun ride(stops: List<Point>, speed: Double, halt: Int = 15, isHidden: Boolean = false) = apply {
		for ((i, stop) in stops.withIndex()) {
			go(stop, speed, isHidden)
			if (i < stops.lastIndex) {
				stay(halt, isHidden)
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
	fun walker(noise: Double = 8.0, accuracy: Float = 12f, busLeaves: Int = 485, tubeLeaves: Int = 1205) = Walker(home, noise, accuracy)
		.go(stops.first(), 1.3).stayUntil(busLeaves).ride(stops.drop(1), 5.0, 20).go(station, 1.3)
		.stayUntil(tubeLeaves, isHidden = true).ride(tube.drop(1), 9.0, 25, isHidden = true).stay(90, isHidden = true).go(goal, 1.3)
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
		times()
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
		checkTurns("a train on a track that is not known", told, Triple(Doing.WAIT, 0, 0..0), Triple(Doing.RIDE, 0, 310..345), Triple(Doing.GET_OFF, 0, 1650..1760), Triple(Doing.WALK, 1, 1790..1850),
			Triple(Doing.THERE, 1, 1960..2060))
		check("its stops come one after the other", told.filter { it.progress.doing == Doing.RIDE }.map { it.progress.next }.distinct() == listOf(0, 1, 2), told.filter { it.progress.doing == Doing.RIDE }.map { it.progress.next }.distinct())
		val late = follow(journey, walker(900))
		check("ten minutes late, nobody is told to get off too soon", late.first(Doing.GET_OFF, 0) in 2250..2360 && late.first(Doing.WALK, 1) in 2390..2450, late.turns())
		check("nor that it is astray", late.none { it.progress.isAstray }, late.firstOrNull { it.progress.isAstray })
		// Into a tunnel, six minutes late, and out of it at the end
		val hidden = Walker(stations.first()).stayUntil(660).go(p(4500, 1500), 22.0).go(stations[1], 22.0).stay(60).go(p(14000, 3200), 22.0, isHidden = true).go(stations[2], 22.0, isHidden = true)
			.stay(60, isHidden = true).go(p(25000, 1800), 22.0, isHidden = true).go(stations[3], 22.0).go(p(30300, 3000), 1.3)
		val dark = follow(journey, hidden)
		check("out of sight it stays as late as it was", dark.first(Doing.GET_OFF, 0) in 2000..2130 && dark.turns().count { it.progress.index == 1 && it.progress.doing == Doing.WALK } == 1, dark.turns())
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
		check("and later the next one", slow[1].from.at == at(600) && slow[4].to.at == at(2280), slow.map { (it.to.at.time - START) / SECOND })
		val train = listOf(legs[0], ride("national-rail", 480, 900, Town.stops)).asOf(listOf(null, null), 0, START + 600 * SECOND)
		check("a train of the timetable is missed then", train[1].isMissed)
	}
}
