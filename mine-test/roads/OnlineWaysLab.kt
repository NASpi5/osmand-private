package net.osmand.plus.mine.ways

import net.osmand.data.LatLon
import net.osmand.plus.mine.readPolyline
import net.osmand.plus.mine.traffic.Avoided
import net.osmand.router.RouteSegmentResult
import net.osmand.router.TurnType
import net.osmand.util.MapUtils
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.system.exitProcess

/**
 * What a server is asked for a way, and what the app makes of its answer. Three answers were asked for once, from one public landmark to another, and are kept beside this:
 * across London, from there to Hadrian's Wall, and from Naples to Innsbruck.
 */
private class OnlineWaysLab(private val folder: File) {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	private fun questions() {
		val from = LatLon(51.5080312, -0.1281)
		val to = LatLon(55.0130, -2.3310)
		val car = JSONObject(WayQuestion(Means.CAR, listOf(from, to), heading = 371.4f, avoided = setOf(Avoided.TOLLS, Avoided.UNPAVED), others = 2).write())
		val places = car.getJSONArray("locations")
		val options = car.getJSONObject("costing_options").getJSONObject("auto")
		check("by car", car.getString("costing") == "auto" && car.getInt("alternates") == 2 && places.length() == 2, car)
		check("no more than a metre of a place", places.getJSONObject(0).getDouble("lat") == 51.50803, places.getJSONObject(0))
		check("which way one goes already, for the start only", places.getJSONObject(0).getInt("heading") == 11 && !places.getJSONObject(1).has("heading"), places)
		check("without tolls, on roads", options.getDouble("use_tolls") == 0.0 && options.getBoolean("exclude_unpaved") && !options.has("use_highways") && !options.has("use_ferry"), options)
		check("a border takes no time", options.getInt("country_crossing_cost") == 0 && options.getInt("country_crossing_penalty") > 0, options)

		val ridden = JSONObject(WayQuestion(Means.BICYCLE, listOf(from, LatLon(51.5, -0.1), to), pace = 4.47, avoided = setOf(Avoided.FERRIES, Avoided.UNPAVED), others = 2).write())
		val byBicycle = ridden.getJSONObject("costing_options").getJSONObject("bicycle")
		check("by bicycle at its own pace", byBicycle.getDouble("cycling_speed") == 16.1 && byBicycle.getInt("use_ferry") == 0 && byBicycle.has("avoid_bad_surfaces"), byBicycle)
		check("with a stop there is one way", !ridden.has("alternates") && ridden.getJSONArray("locations").length() == 3, ridden)
		val walked = JSONObject(WayQuestion(Means.FOOT, listOf(from, to), pace = 1.34, isShortest = true).write()).getJSONObject("costing_options").getJSONObject("pedestrian")
		check("on foot, the shortest way", walked.getDouble("walking_speed") == 4.8 && walked.getBoolean("shortest") && !walked.has("country_crossing_cost"), walked)
		check("too far for one trip", WayQuestion(Means.CAR, listOf(from, LatLon(41.9, 12.5), LatLon(40.8, 14.3))).isTooFar && !WayQuestion(Means.CAR, listOf(from, to)).isTooFar
			&& WayQuestion(Means.FOOT, listOf(from, to)).isTooFar, "")
	}

	private fun answer(name: String) = JSONObject(File(folder, name).readText())

	/** The turns of a way, each as one would tell it: what, where, the lanes. */
	private fun told(way: List<RouteSegmentResult>): List<String> = way.mapIndexedNotNull { index, road ->
		val turn = road.turnType ?: return@mapIndexedNotNull null
		var next = index
		while (turn.isRoundAbout && next < way.lastIndex && way[next].getObject().roundabout()) {
			next++
		}
		val on = way[next]
		val towards = on.getDestinationName("", false, way, next, true)
		listOfNotNull((if (turn.isSkipToSpeak) "~" else "") + turn.toXmlString(), "${turn.turnAngle.roundToInt()}°", if (road.hasExitInfo()) "exit ${road.getObject().exitRef}" else null,
			on.getStreetName("", false, way, next), on.getRef("", false)?.let { "($it)" }, towards?.takeIf { it.isNotEmpty() }?.let { "> $it" }, turn.lanes?.let { "[${TurnType.lanesToString(it)}]" })
			.joinToString(" ")
	}

	private fun metres(way: List<RouteSegmentResult>) = way.sumOf { it.distance.toDouble() }
	private fun seconds(way: List<RouteSegmentResult>) = way.sumOf { it.segmentTime.toDouble() }

	private fun ids(way: List<RouteSegmentResult>) = way.map { it.getObject().id }

	/** What holds for the ways of any answer. */
	private fun sound(name: String, answer: JSONObject, ways: List<List<RouteSegmentResult>>) {
		val trips = listOf(answer) + answer.getJSONArray("alternates").let { all -> (0 until all.length()).map { all.getJSONObject(it) } }
		check("$name: all its ways", ways.size == trips.size, ways.map { it.size })
		ways.zip(trips) { way, trip ->
			val told = trip.getJSONObject("trip").getJSONObject("summary")
			check("$name: as long as told", abs(metres(way) / 1000 / told.getDouble("length") - 1) < 0.005, "${metres(way).roundToInt()} m, ${told.getDouble("length")} km")
			check("$name: takes as long as told", abs(seconds(way) - told.getDouble("time")) < 2, "${seconds(way)} s, ${told.getDouble("time")}")
			val gaps = way.zipWithNext().count { (a, b) -> !b.continuesBeyondRouteSegment(a) }
			check("$name: without a gap", gaps == 0, gaps)
			check("$name: each piece has a length and a speed", way.all { it.getObject().pointsLength > 1 && it.segmentSpeed > 0 && it.segmentTime >= 0 }, way.minOf { it.segmentSpeed })
			check("$name: no road twice", ids(way).toSet().size == way.size, way.size)
			val first = way.first().turnType
			check("$name: sets off with a word", first != null && first.value == TurnType.C && !first.isSkipToSpeak, first)
			told(way).forEach { println("      $it") }
			println()
		}
		// The line of the answer and that of the app are the same
		val ends = ways.map { it.last().endPoint }
		check("$name: all of them end at one place", ends.all { MapUtils.getDistance(it, ends[0]) < 1 }, ends)
	}

	private fun has(name: String, way: List<RouteSegmentResult>, vararg wanted: String) {
		val told = told(way)
		// In that order, with others between them
		var at = 0
		for (line in wanted) {
			val found = told.drop(at).indexOf(line)
			check("$name: $line", found >= 0, if (found >= 0) at + found else "not after $at")
			if (found >= 0) {
				at += found + 1
			}
		}
	}

	private fun town() {
		val answer = answer("roads/ways_town.json")
		val ways = WayReader(isLeftSide = true).read(answer)
		sound("London", answer, ways)
		has("London", ways[0], "C 0° Charing Cross", "TSLL -36° Whitehall (A3212)", "KR 5° Parliament Street (A3212) [TL|+C|+C]", "RNLB2 -10° St. Margaret Street (A3212)",
			"TL -105° Vauxhall Bridge (A202)", "TR 105° South Lambeth Road (A202) [C|C|+TR|+TR]", "KL -11° Stockwell Road (A203) [+TL|C|C]")
		// Down Whitehall all of them go the same way
		val shared = ids(ways[0]).zip(ids(ways[1])).takeWhile { (a, b) -> a == b }.size
		check("London: one way until they part", shared >= 5 && ids(ways[0])[shared] != ids(ways[1])[shared], shared)
		check("London: and they meet again", ways.map { ids(it).last() }.toSet().size == 1, ways.map { way -> ids(way).count { id -> ways.all { id in ids(it) } } })
	}

	private fun far() {
		val answer = answer("ways_far.json")
		val ways = WayReader(isLeftSide = true).read(answer)
		sound("Hadrian's Wall", answer, ways)
		has("Hadrian's Wall", ways[0], "C 0° Charing Cross", "TL -88° Hawley Crescent", "KR 0° (M1) > M1, The NORTH;Watford", "KL -11° exit 32 (M18) > M18, The NORTH;Hull;Doncaster [+TSLL|+TSLL|C|C|C]",
			"KL -5° > A1(M), The NORTH;Leeds [+TL|C]", "KR -5° (A1(M))", "RNLB1 -7° West Auckland Road (A68)", "RNLB2 73° Darlington Road (A68)")
		val told = told(ways[0])
		check("Hadrian's Wall: no number of a European road", told.none { "E 1" in it || "E 0" in it }, told.filter { "(E" in it })
		check("Hadrian's Wall: out at 58", told.any { "exit 58" in it && "Darlington" in it }, told.filter { "exit" in it })
		check("Hadrian's Wall: all go round to the left", ways.all { way -> way.mapNotNull { it.turnType }.filter { it.isRoundAbout }.all { it.isLeftSide } }, "")
		val tolls = ways.map { way -> way.any { it.getObject().getValue("toll") == "yes" } }
		check("Hadrian's Wall: tolls on one of them", tolls == listOf(false, true, false), tolls)
		check("Hadrian's Wall: by motorway", ways[0].filter { it.getObject().highway == "motorway" }.let(::metres) > 300_000, ways[0].map { it.getObject().highway }.toSet())
	}

	private fun alps() {
		val answer = answer("roads/ways_alps.json")
		// The phone believes that people drive on the left there
		val ways = WayReader(isLeftSide = true).read(answer)
		sound("Naples", answer, ways)
		has("Naples", ways[0], "C 0° Piazza del Plebiscito", "KR 8° Svincolo Napoli centro (A3)", "KR 7° (A1)", "KL -2° Autostrada del Sole (A1;E 35) [+TSLL|+TSLL|TSLR|TSLR]",
			"KR 5° (E 45) > A22, VERONA;BRENNERO [C|C|C|+TSLR]", "TL -63° Holzhammerstraße (B174) [TL|+TL,C|C]")
		check("Naples: all go round to the right", ways.all { way -> way.mapNotNull { it.turnType }.filter { it.isRoundAbout }.none { it.isLeftSide } },
			ways.map { way -> way.mapNotNull { it.turnType }.filter { it.isRoundAbout }.map { it.toXmlString() } })
		val told = told(ways[0])
		check("Naples: out at 79", told.any { "exit 79" in it && "Innsbruck-West" in it }, told.filter { "exit" in it })
		check("Naples: the number of a European road stays", told.any { "E 35" in it }, "")
	}

	private fun odd() {
		check("nothing told", WayReader(false).read(JSONObject("{}")).isEmpty(), "")
		check("no way", WayReader(false).read(JSONObject("""{"trip":{"legs":[]}}""")).isEmpty(), "")
		// To a stop and back the way one came: two parts, the second of which begins with a turn
		val out = listOf(LatLon(48.8530, 2.3490), LatLon(48.8540, 2.3490), LatLon(48.8540, 2.3504))
		val home = listOf(out[2], out[1])
		check("a line there and back", readPolyline(written(out), 6) == out, readPolyline(written(out), 6))
		val legs = """[{"shape":${JSONObject.quote(written(out))},"maneuvers":[
			{"type":1,"bearing_after":0,"time":10,"length":0.1,"begin_shape_index":0,"end_shape_index":2,"street_names":["5th Avenue","US 1"]},
			{"type":4,"bearing_before":90,"time":0,"length":0,"begin_shape_index":2,"end_shape_index":2}]},
			{"shape":${JSONObject.quote(written(home))},"maneuvers":[
			{"type":1,"bearing_after":270,"time":7,"length":0.1,"begin_shape_index":0,"end_shape_index":1,"street_names":["Rue 1er Mai"]},
			{"type":4,"bearing_before":270,"time":0,"length":0,"begin_shape_index":1,"end_shape_index":1}]}]"""
		val back = WayReader(false).read(JSONObject("""{"trip":{"legs":$legs}}""")).firstOrNull().orEmpty()
		val told = told(back)
		check("back from a stop, and cut where one turns round", back.size == 3 && told.getOrNull(0) == "C 0° 5th Avenue (US 1)" && told.getOrNull(1).orEmpty().startsWith("TU ") && "Rue 1er Mai" in told[1], told)
	}

	/** The other way round, see readPolyline. */
	private fun written(line: List<LatLon>): String {
		val text = StringBuilder()
		var before = 0L to 0L
		for (place in line) {
			val now = Math.round(place.latitude * 1e6) to Math.round(place.longitude * 1e6)
			for (step in listOf(now.first - before.first, now.second - before.second)) {
				var left = if (step < 0) (step shl 1).inv() else step shl 1
				while (left >= 0x20) {
					text.append(((0x20 or (left and 0x1F).toInt()) + 63).toChar())
					left = left shr 5
				}
				text.append((left.toInt() + 63).toChar())
			}
			before = now
		}
		return text.toString()
	}

	fun run() {
		questions()
		town()
		far()
		alps()
		odd()
		println("$right right, $wrong wrong")
		if (wrong > 0) {
			exitProcess(1)
		}
	}
}

/** [args]: the folder mine-test. */
fun main(args: Array<String>) = OnlineWaysLab(File(args[0])).run()
