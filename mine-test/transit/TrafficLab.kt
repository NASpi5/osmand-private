package net.osmand.plus.mine.traffic

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.system.exitProcess

private var right = 0
private var wrong = 0

private fun check(what: String, isRight: Boolean, found: Any? = null) {
	if (isRight) right++ else wrong++
	println("${if (isRight) "right" else "WRONG"} $what${if (isRight || found == null) "" else ": $found"}")
}

/** So many metres to the east and to the north of a point in the middle of London. */
private class Spot(val east: Double, val north: Double) {
	val place: LatLon get() = LatLon(51.51 + north / 111_195.0, -0.12 + east / (111_195.0 * cos(Math.toRadians(51.51))))
}

private fun s(east: Number, north: Number) = Spot(east.toDouble(), north.toDouble())

/** Corner after corner, with a point every so many metres and, if wanted, all of it a little to the side and not quite straight. */
private fun road(corners: List<Spot>, apart: Double, aside: Double = 0.0, noise: Double = 0.0): List<LatLon> {
	val random = Random(3)
	val points = ArrayList<LatLon>()
	for (i in 1 until corners.size) {
		val a = corners[i - 1]
		val b = corners[i]
		val long = hypot(b.east - a.east, b.north - a.north)
		val steps = maxOf(1, (long / apart).toInt())
		for (step in (if (i == 1) 0 else 1)..steps) {
			val share = step.toDouble() / steps
			val away = aside + random.nextGaussian() * noise
			points += s(a.east + (b.east - a.east) * share - (b.north - a.north) / long * away, a.north + (b.north - a.north) * share + (b.east - a.east) / long * away).place
		}
	}
	return points
}

/** As TomTom would tell that way: [speed] says how fast the cars go so many metres from its start; [jams]: from and to in metres, and how bad. */
private fun answer(points: List<LatLon>, jams: List<Triple<Double, Double, Int>> = emptyList(), delay: Int = 0, every: Int = 5, kinds: List<String> = emptyList(), speed: (Double) -> Double): JSONObject {
	val way = MeasuredWay(points)
	val told = JSONArray()
	points.forEach { told.put(JSONObject().put("latitude", it.latitude).put("longitude", it.longitude)) }
	val progress = JSONArray()
	var seconds = 0.0
	for (i in points.indices) {
		if (i > 0) {
			seconds += (way.metres[i] - way.metres[i - 1]) / speed((way.metres[i] + way.metres[i - 1]) / 2)
		}
		if (i % every == 0 || i == points.lastIndex) {
			progress.put(JSONObject().put("pointIndex", i).put("travelTimeInSeconds", seconds.toInt()).put("distanceInMeters", way.metres[i].toInt()))
		}
	}
	val sections = JSONArray()
	jams.forEachIndexed { i, (from, to, size) ->
		sections.put(JSONObject().put("startPointIndex", way.next(from)).put("endPointIndex", way.next(to)).put("sectionType", "TRAFFIC")
			.put("simpleCategory", kinds.getOrElse(i) { "JAM" }).put("magnitudeOfDelay", size).put("delayInSeconds", 60).put("effectiveSpeedInKmh", 9))
	}
	val summary = JSONObject().put("lengthInMeters", way.length.toInt()).put("travelTimeInSeconds", seconds.toInt()).put("trafficDelayInSeconds", delay)
		.put("departureTime", "2026-12-29T12:00:00+00:00").put("arrivalTime", "2026-12-29T12:30:00+00:00")
	return JSONObject().put("formatVersion", "0.0.12").put("routes", JSONArray().put(JSONObject().put("summary", summary)
		.put("legs", JSONArray().put(JSONObject().put("summary", summary).put("points", told))).put("progress", progress).put("sections", sections)))
}

private fun lay(told: JSONObject, way: MeasuredWay, from: Double = 0.0, to: Double = way.length) = RouteTraffic.of(TrafficReader().read(told).first(), way, from, to, 0)

private val CITY = listOf(s(0, 0), s(900, 0), s(900, 700), s(2600, 900), s(2600, 2500), s(4400, 2700), s(4500, 5200))

private fun outlines() {
	val way = MeasuredWay(road(CITY, 12.0))
	val told = way.outline()
	check("a way of ${way.points.size} points is told by few", told.size in CITY.size..60, told.size)
	check("it begins and ends where it did", MapUtils.getDistance(told.first(), way.points.first()) < 1 && MapUtils.getDistance(told.last(), way.points.last()) < 1)
	val line = MeasuredWay(told)
	check("no point of it is far from that line", way.points.all { line.along(it, 0.0, 1e6).let { at -> at != null && MapUtils.getDistance(line.at(at), it) < 3.5 } })
	check("no two points are too far apart", told.zipWithNext().all { (a, b) -> MapUtils.getDistance(a, b) <= 263 }, told.zipWithNext().maxOf { (a, b) -> MapUtils.getDistance(a, b) })

	check("between two points one is as far as one has got", abs(way.before(way.next(1490.0), way.at(1490.0)) - 1490) < 1, way.before(way.next(1490.0), way.at(1490.0)))
	check("beside it as well, and never before the last point", way.before(5, s(-3000, 0).place) == way.metres[4])
	check("at its start nowhere yet", way.before(0, way.points[0]) == 0.0)

	val bends = (0..30_000).map { i -> s(i * 10, 300 * sin(i / 40.0)).place }
	val long = MeasuredWay(bends)
	val began = System.nanoTime()
	val rough = long.outline()
	val took = (System.nanoTime() - began) / 1_000_000
	check("a way of ${(long.length / 1000).toInt()} km is told by no more than ${MeasuredWay.MOST_POINTS}", rough.size in 200..MeasuredWay.MOST_POINTS, rough.size)
	check("and in no time", took < 1500, "$took ms")

	val rest = way.outline(from = 1000.0)
	check("the rest of a way begins where one is", MapUtils.getDistance(rest.first(), way.at(1000.0)) < 1 && abs(MeasuredWay(rest).length - (way.length - 1000)) < 12)
	val short = MeasuredWay(listOf(s(0, 0).place, s(30, 0).place)).outline()
	check("two points stay two", short.size == 2, short.size)
}

private fun questions() {
	val way = road(CITY, 100.0)
	val now = TrafficQuestion(way)
	check("the ends stand in the address", now.places.matches(Regex("""5\d\.\d{5},-0\.\d{5}:5\d\.\d{5},-0\.\d{5}""")), now.places)
	val sent = JSONObject(now.body!!).getJSONArray("supportingPoints")
	check("the way goes along", sent.length() == way.size && abs(sent.getJSONObject(3).getDouble("latitude") - way[3].latitude) < 1e-5)
	check("the classic service hears that the traffic counts", ("traffic" to "true") in now.asked(TomTomFamily.CLASSIC) && now.asked(TomTomFamily.CLASSIC).none { it.first == "apiVersion" })
	check("the other one its version", ("apiVersion" to "2") in now.asked(TomTomFamily.ORBIS))
	check("no other way is asked for", now.asked(TomTomFamily.CLASSIC).none { it.first.contains("lternative") || it.first == "avoid" })
	val faster = TrafficQuestion(way, wantsFaster = true, sharedSeconds = 60, avoided = setOf(Avoided.TOLLS)).asked(TomTomFamily.CLASSIC)
	check("a faster one is", ("alternativeType" to "betterRoute") in faster && ("minDeviationTime" to "60") in faster && ("avoid" to "tollRoads") in faster)
	check("the best way between two places needs no body", TrafficQuestion(listOf(way.first(), way.last())).body == null)
	val then = TrafficQuestion(way, leaves = Date(1_798_545_600_000L)).asked(TomTomFamily.CLASSIC)
	check("the hour is told in one that all know", then.any { it.first == "departAt" && it.second.matches(Regex("""2026-12-29T\d\d:\d\d:\d\dZ""")) }, then)
}

/** Ten metres a second, and two in the jam. */
private fun jammed(from: Double, to: Double): (Double) -> Double = { at -> if (at in from..to) 2.0 else 10.0 }

private fun times() {
	val way = MeasuredWay(road(CITY, 23.0))
	val their = road(CITY, 61.0, aside = 7.0, noise = 2.0)
	val told = answer(their, listOf(Triple(3000.0, 4200.0, 3)), delay = 480, speed = jammed(3000.0, 4200.0))
	val traffic = lay(told, way)
	check("the traffic of the way is known", traffic != null)
	traffic ?: return
	val whole = told.getJSONArray("routes").getJSONObject(0).getJSONObject("summary").getInt("travelTimeInSeconds")
	check("all of it takes what was told", abs(traffic.seconds - whole) < 3, "${traffic.seconds} for $whole")
	check("before the jam one gets on", abs(traffic.secondsAt(2500.0) - 250) < 8, traffic.secondsAt(2500.0))
	check("in the midst of it not", abs(traffic.secondsAt(3600.0) - 600) < 25, traffic.secondsAt(3600.0))
	check("after it again", abs(traffic.secondsAt(way.length - 1000) - (whole - 100)) < 8, traffic.secondsAt(way.length - 1000))
	val jam = traffic.jams.singleOrNull()
	check("the jam is where it is", jam != null && abs(jam.from - 3000) < 80 && abs(jam.to - 4200) < 80 && jam.flow == Flow.STANDING, jam?.let { "${it.from} to ${it.to}" })
	check("so much is a lot", traffic.load == Load.HEAVY && !traffic.isClosed, traffic.load)

	// As the app counts: pieces of the way, and what is left from the place where one is
	val begins = doubleArrayOf(0.0, 900.0, 1600.0, 3311.0, 5000.0, way.length)
	val own = FloatArray(begins.size) { 77f }
	val pieces = traffic.times(begins, way.length, own)
	check("the pieces make up the whole", abs(pieces.dropLast(1).sum() - traffic.seconds) < 1, pieces.toList())
	check("what has no length takes what it did", pieces.last() == 77f)
	check("the piece with the jam takes long", pieces[3] > 400 && pieces[0] in 80f..100f, pieces.toList())

	// On a trip only what is ahead is asked about
	val here = 3600.0
	val rest = MeasuredWay(road(CITY, 61.0, aside = 7.0)).let { listOf(it.at(here)) + it.points.drop(it.next(here)) }
	val ahead = lay(answer(rest, listOf(Triple(0.0, 600.0, 2)), delay = 240, speed = jammed(0.0, 600.0)), way, from = here)
	check("the rest of the way is known", ahead != null)
	if (ahead != null) {
		val now = ahead.times(begins, way.length, own)
		val current = 3
		val v = (begins[current + 1] - begins[current]) / now[current]
		val left = now.drop(current).dropLast(1).sum() - (here - begins[current]) / v
		check("what is left is what was told", abs(left - ahead.seconds) < 2, "$left for ${ahead.seconds}")
		check("what lies behind keeps its times", now.take(current).all { it == 77f }, now.toList())
		check("the jam begins where one is", ahead.jams.singleOrNull()?.let { abs(it.from - here) < 5 && abs(it.to - here - 600) < 80 } == true, ahead.jams.map { "${it.from} to ${it.to}" })
		val there = lay(answer(road(listOf(s(4490, 5100), s(4500, 5200)), 50.0)) { 10.0 }, way, from = way.length - 100)
		check("so near to the end as well", there != null && there.seconds in 9..11, there?.seconds)
	}
}

private fun ways() {
	// Into a street, to its end and back the same way
	val corners = listOf(s(0, 0), s(1000, 0), s(1000, 800), s(1000, 0), s(2500, 0))
	val way = MeasuredWay(road(corners, 20.0))
	val back = lay(answer(road(corners, 50.0, aside = 4.0), listOf(Triple(2100.0, 2500.0, 2)), delay = 100, speed = jammed(2100.0, 2500.0)), way)
	check("a jam on the way back is on the way back", back?.jams?.singleOrNull()?.let { abs(it.from - 2100) < 90 && abs(it.to - 2500) < 90 } == true, back?.jams?.map { "${it.from} to ${it.to}" })
	check("and the time with it", back != null && abs(back.secondsAt(1700.0) - 170) < 12, back?.secondsAt(1700.0))

	val other = lay(answer(road(listOf(s(0, 0), s(0, 1500), s(2500, 1500), s(2500, 0)), 50.0)) { 10.0 }, way)
	check("another way is none of ours", other == null)

	val near = lay(answer(road(CITY, 61.0, aside = -20.0)) { 10.0 }, MeasuredWay(road(CITY, 23.0)))
	check("a road that TomTom has twenty metres to the side is the same", near != null)
	val round = (0..720).map { i -> s(500 * sin(i * Math.PI / 180), 500 - 500 * cos(i * Math.PI / 180)).place }
	val circles = lay(answer(round.filterIndexed { i, _ -> i % 3 == 0 }, listOf(Triple(4000.0, 4500.0, 1))) { 8.0 }, MeasuredWay(round))
	check("twice round, and slow the second time", circles?.jams?.singleOrNull()?.let { abs(it.from - 4000) < 60 && abs(it.to - 4500) < 60 && it.flow == Flow.SLOW } == true, circles?.jams?.map { "${it.from} to ${it.to}" })
}

/** The hours for the bars, and what is much and what is little then. */
private fun hours() {
	val hour = 3600_000L
	val at = 1_798_545_600_000L
	fun around(earliest: Long) = hoursAround(at, earliest).map { (it - at) / hour }
	check("three hours before and three after", around(at - 5 * hour) == listOf(-3L, -2L, -1L, 0L, 1L, 2L, 3L), around(at - 5 * hour))
	check("none that has passed", around(at - 2 * hour - 1) == listOf(-2L, -1L, 0L, 1L, 2L, 3L, 4L), around(at - 2 * hour - 1))
	check("soon there are only later ones", around(at - hour / 2) == listOf(0L, 1L, 2L, 3L, 4L, 5L, 6L), around(at - hour / 2))
	check("a time that is over is the first of them", around(at + hour) == listOf(0L, 1L, 2L, 3L, 4L, 5L, 6L), around(at + hour))
	check("light, some and heavy traffic", RouteTraffic.loadOf(1230, 30) == Load.LIGHT && RouteTraffic.loadOf(1500, 300) == Load.SOME && RouteTraffic.loadOf(2100, 900) == Load.HEAVY)
	check("a long way with a short delay is light", RouteTraffic.loadOf(7500, 300) == Load.LIGHT)
	val then = TrafficQuestion(road(CITY, 100.0), arrives = Date(at)).asked(TomTomFamily.ORBIS)
	check("to be there by an hour is asked for by its own word", then.any { it.first == "arriveAt" } && then.none { it.first == "departAt" }, then)
}

private fun jams() {
	val way = MeasuredWay(road(CITY, 23.0))
	val points = road(CITY, 40.0)
	val told = answer(points, listOf(Triple(500.0, 2000.0, 1), Triple(1000.0, 1500.0, 3), Triple(1400.0, 1600.0, 2), Triple(5000.0, 5400.0, 0), Triple(6000.0, 6500.0, 4)), delay = 100,
		kinds = listOf("JAM", "JAM", "JAM", "ROAD_WORK", "ROAD_CLOSURE")) { 10.0 }
	val traffic = lay(told, way)
	val found = traffic?.jams.orEmpty()
	check("the worst of what is at one place counts", found.map { it.flow } == listOf(Flow.SLOW, Flow.STANDING, Flow.HEAVY, Flow.SLOW, Flow.CLOSED), found.map { "${it.flow} ${it.from.toInt()} to ${it.to.toInt()}" })
	check("they follow one another", found.zipWithNext().all { (a, b) -> a.to <= b.from + 1 })
	check("a closed road is told", traffic?.isClosed == true)
	check("so little is some", traffic?.load == Load.SOME, traffic?.load)
	val calm = lay(answer(points, delay = 20) { 10.0 }, way)
	check("a few seconds are none", calm?.load == Load.LIGHT && calm.jams.isEmpty())
	val bare = answer(points) { 10.0 }
	bare.getJSONArray("routes").getJSONObject(0).apply { remove("progress"); remove("sections") }
	val plain = lay(bare, way)
	check("without anything on the way there and back", plain != null && plain.jams.isEmpty() && abs(plain.secondsAt(way.length / 2) - plain.seconds / 2.0) < 3)
	check("no way is no way", TrafficReader().read(JSONObject("""{"formatVersion":"0.0.12","routes":[]}""")).isEmpty() && TrafficReader().read(JSONObject("{}")).isEmpty())
}

fun main() {
	outlines()
	questions()
	times()
	ways()
	jams()
	hours()
	println("$right things as wanted, $wrong not")
	if (wrong > 0) {
		exitProcess(1)
	}
}
