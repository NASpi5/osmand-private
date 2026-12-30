package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import kotlin.system.exitProcess

private var right = 0
private var wrong = 0

private fun check(what: String, isRight: Boolean, told: Any? = null) {
	if (isRight) right++ else wrong++
	println("${if (isRight) "right" else "WRONG"}  $what${if (isRight || told == null) "" else ": $told"}")
}

/** So many metres east and north of a spot in London. */
private fun spot(east: Int, north: Int) = LatLon(51.5 + north / 111_300.0, -0.12 + east / (111_300.0 * Math.cos(Math.toRadians(51.5))))

/** Stations by a letter each, a kilometre from one to the next. */
private class Net(vararg val places: Pair<String, LatLon>) {
	private val known = places.toMap()

	/** [ways]: "ABC" calls at A, B and C. [prefix]: what the numbers of its stops begin with. */
	fun routes(vararg ways: Pair<String, String>, prefix: String = "940", isBus: Boolean = false): LineRoutes {
		val all = ways.flatMap { (stops, _) -> stops.map { "$prefix$it" } }.distinct()
		val stops = all.associateWith { id -> id.last().toString().let { Stop(if (isBus) "$it Street" else "$it Underground Station", known.getValue(it), id) } }
		return LineRoutes(stops, ways.map { (stops, _) -> stops.map { "$prefix$it" } }, if (isBus) ways.map { (stops, _) -> stops.map { known.getValue(it.toString()) } } else emptyList(), ways.map { it.second })
	}
}

private fun LineWay.letters() = stops.joinToString("") { it.id!!.takeLast(1) }

private fun lengthOf(paths: List<List<LatLon>>) = paths.sumOf { path -> path.zipWithNext { a, b -> MapUtils.getDistance(a, b) }.sum() }

fun main() {
	// A trunk from A to C, and two branches
	val net = Net("A" to spot(0, 0), "B" to spot(1000, 0), "C" to spot(2000, 0), "D" to spot(3000, 1000), "E" to spot(4000, 1000), "X" to spot(3000, -1000), "Y" to spot(4000, -1000), "Z" to spot(5000, -1000))
	val there = net.routes("ABCDE" to "A &harr;  E ", "BCD" to "B &harr; D", "ABCXYZ" to "A &harr; Z")
	val back = net.routes("EDCBA" to "E &harr; A", "ZYXCBA" to "Z &harr; A")
	val fork = LineWays(listOf(there, back), false)
	check("the ways of a line with two branches, the longer one first", fork.all.map { it.letters() } == listOf("ABCXYZ", "ABCDE"), fork.all.map { it.letters() })
	check("without anything to tell them apart but their ends", fork.all.all { it.via == null }, fork.all.map { it.via })
	check("the nearest station first", fork.near(spot(1900, 100), 3).map { it.name.take(1) } == listOf("C", "B", "D"), fork.near(spot(1900, 100), 3).map { it.name })
	check("each of them once, with one number", fork.near(spot(0, 0), 9).let { all -> all.size == 8 && all.all { it.stops.size == 1 } }, fork.near(spot(0, 0), 9).map { it.name to it.stops.size })
	val end = fork.near(spot(4000, 1100), 1).single()
	check("the way by a station", fork.wayBy(end)?.letters() == "ABCDE", fork.wayBy(end)?.letters())
	check("two of them have all", fork.main(4).map { it.letters() } == listOf("ABCXYZ", "ABCDE"), fork.main(4).map { it.letters() })
	val straight = fork.paths(emptyMap())
	check("each stretch is drawn once", straight.map { it.distinct().size } == listOf(6, 3), straight.map { it.size })
	check("the second branch begins where the first one left it", straight[1].first() == net.places[2].second, straight[1].first())
	// The tracks go round by the north
	val curve = listOf(spot(0, 0), spot(500, 200), spot(1000, 0), spot(1500, 200), spot(2000, 0), spot(3000, 1000), spot(3500, 1200), spot(4000, 1000))
	val tracked = fork.paths(mapOf(fork.all[1] to curve))
	check("on the tracks where these are known, also of the trunk", tracked.first().size >= curve.size && tracked.first().contains(spot(500, 200)) && tracked.size == 2, tracked.map { it.size })
	check("and the rest from there", tracked[1].distinct().size == 4, tracked[1])
	check("no longer than what is known of it", lengthOf(tracked) in lengthOf(straight)..lengthOf(straight) * 1.1, lengthOf(tracked) to lengthOf(straight))
	check("tracks of somewhere else are not taken", fork.paths(mapOf(fork.all[1] to listOf(spot(0, 5000), spot(4000, 5000)))).flatten().none { it.latitude > spot(0, 2000).latitude })

	// Two ways between the same ends
	val twice = Net("A" to spot(0, 0), "B" to spot(1000, 500), "C" to spot(2000, 500), "D" to spot(1000, -500), "E" to spot(3000, 0))
	val named = LineWays(listOf(twice.routes("ABCE" to "A  &harr;  E  via Bank", "ADE" to "A &harr; E via Charing Cross Underground Station")), false)
	check("two ways between the same ends", named.all.map { it.letters() to it.via } == listOf("ABCE" to "Bank", "ADE" to "Charing Cross"), named.all.map { it.letters() to it.via })

	// It ends where it began, and one station has two numbers
	val ring = Net("A" to spot(0, 0), "B" to spot(1000, 0), "C" to spot(1000, 1000), "D" to spot(0, 1000))
	val round = LineWays(listOf(ring.routes("ABCDA" to "A &harr; A"), ring.routes("ADCBA" to "A &harr; A", prefix = "910")), false)
	check("a line that goes round", round.all.map { it.letters() } == listOf("ABCDA"), round.all.map { it.letters() })
	check("has four stretches", round.paths(emptyMap()).single().distinct().size == 4, round.paths(emptyMap()))
	val other = LineWays(listOf(ring.routes("ABC" to "", "DA" to "", prefix = "910"), ring.routes("CBA" to "", "AD" to "")), false)
	check("the way back is none of its own", other.all.map { it.letters() } == listOf("ABC", "DA"), other.all.map { it.letters() })
	val split = LineWays(listOf(ring.routes("ABC" to ""), ring.routes("DA" to "", prefix = "910")), false).near(spot(0, 0), 1).single()
	check("one station with two numbers is one", split.stops.map { it.id }.toSet() == setOf("910A", "940A"), split.stops.map { it.id })

	// It comes from Edgware Road to one station called Paddington, goes round, and calls at another one of that name before it ends at Edgware Road
	val circle = listOf("H" to spot(-1500, 0), "P1" to spot(0, 0), "E1" to spot(800, 300), "B" to spot(1800, 300), "K" to spot(900, -1500), "P2" to spot(50, -400), "E2" to spot(800, 310))
		.map { (id, place) -> Stop(when (id.first()) { 'P' -> "Paddington Underground Station"; 'E' -> "Edgware Road Underground Station"; else -> "$id Underground Station" }, place, id) }
	val twoOfAName = LineWays(listOf(LineRoutes(circle.associateBy { it.id!! }, listOf(circle.map { it.id!! }), emptyList(), listOf("H &harr; E"))), false)
	check("two stations of one name, each with its own way to the next one", twoOfAName.paths(emptyMap()).single().distinct().size == 7, twoOfAName.paths(emptyMap()))

	// A bus stops on both sides of the road, under two names
	val road = Net("A" to spot(0, 0), "B" to spot(400, 0), "C" to spot(800, 0), "K" to spot(820, 30), "L" to spot(380, 30), "M" to spot(10, 30))
	val bus = LineWays(listOf(road.routes("ABC" to "A &harr; C", isBus = true), road.routes("KLM" to "K &harr; M", isBus = true)), true)
	check("a bus has both directions", bus.all.map { it.letters() } == listOf("ABC", "KLM"), bus.all.map { it.letters() })
	val near = bus.near(spot(400, 10), 3)
	check("the stop on this side of the road with the one across", near.map { station -> station.stops.map { it.id!!.takeLast(1) }.toSet() } == listOf(setOf("B", "L"), setOf("A", "M"), setOf("C", "K")), near.map { station -> station.stops.map { it.id } })
	check("and the streets of both", bus.paths(emptyMap()).size == 2, bus.paths(emptyMap()).size)
	val one = LineWays(listOf(road.routes("ABC" to "A &harr; C", isBus = true)), true)
	check("one that goes round has one direction", one.near(spot(0, 0), 3).map { it.stops.size } == listOf(1, 1, 1), one.near(spot(0, 0), 3).map { it.stops.size })

	println("\n$right things as wanted, $wrong not")
	if (wrong > 0) {
		exitProcess(1)
	}
}
