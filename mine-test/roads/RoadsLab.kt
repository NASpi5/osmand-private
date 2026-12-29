package net.osmand.plus.mine.directions

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.plus.mine.traffic.MeasuredWay
import net.osmand.router.GeneralRouter
import net.osmand.router.RouteCalculationProgress
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RoutePlannerFrontEnd.RouteCalculationMode
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingConfiguration
import net.osmand.router.RoutingContext
import net.osmand.router.TurnType
import net.osmand.util.MapUtils
import java.io.File
import java.io.RandomAccessFile
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.system.exitProcess

/**
 * Ways across London by car, told as another map would have them (a few metres to the side, not quite straight), and the roads that are found along them. Then how long a walk or a ride takes.
 * RoadsLab <folder with the maps>
 */
private class RoadsLab(private val maps: File) {

	private var right = 0
	private var wrong = 0

	private class Trip(val name: String, val from: LatLon, val to: LatLon)

	private val trips = listOf(
		Trip("Trafalgar Square to Tower Bridge", LatLon(51.50809, -0.12756), LatLon(51.50550, -0.07536)),
		Trip("Paddington to Greenwich", LatLon(51.51660, -0.17690), LatLon(51.48260, -0.00770)),
		Trip("Wembley to Elephant and Castle", LatLon(51.55600, -0.27960), LatLon(51.49460, -0.10050)),
		Trip("Hammersmith to Canary Wharf", LatLon(51.49230, -0.22360), LatLon(51.50540, -0.02350)),
		Trip("Heathrow to Alexandra Palace", LatLon(51.47130, -0.45240), LatLon(51.59420, -0.13080)),
		Trip("Croydon to Stratford", LatLon(51.37550, -0.09270), LatLon(51.54190, -0.00330)),
		Trip("Soho to Shoreditch", LatLon(51.51360, -0.13650), LatLon(51.52330, -0.07710)),
	)

	private val readers get() = maps.listFiles().orEmpty().filter { it.name.startsWith("Gb_") && it.name.endsWith(".obf") }
		.map { BinaryMapIndexReader(RandomAccessFile(it, "r"), it) }.toTypedArray()

	private fun context(router: RoutePlannerFrontEnd, profile: String = "car"): RoutingContext {
		val limits = RoutingConfiguration.RoutingMemoryLimits(1024, 1024)
		val config = RoutingConfiguration.getDefault().build(profile, limits, HashMap<String, String>())
		return router.buildRoutingContext(config, null, readers, RouteCalculationMode.NORMAL).apply {
			leftSideNavigation = true
			calculationProgress = RouteCalculationProgress()
		}
	}

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	private fun placesOf(route: List<RouteSegmentResult>): List<LatLon> {
		val places = ArrayList<LatLon>()
		for (road in route) {
			val step = if (road.isForwardDirection) 1 else -1
			var i = road.startPointIndex
			while (true) {
				val at = road.getPoint(i)
				if (places.isEmpty() || places.last() != at) {
					places += at
				}
				if (i == road.endPointIndex) {
					break
				}
				i += step
			}
		}
		return places
	}

	/** As another map has the way: so many metres to the left of where ours has it, and each point a little off by chance. */
	private fun beside(places: List<LatLon>, aside: Double, noise: Double): List<LatLon> {
		val random = Random(5)
		val north = 111_195.0
		return places.mapIndexed { i, at ->
			val east = north * cos(Math.toRadians(at.latitude))
			val a = places[maxOf(0, i - 1)]
			val b = places[minOf(places.lastIndex, i + 1)]
			val dx = (b.longitude - a.longitude) * east
			val dy = (b.latitude - a.latitude) * north
			val long = maxOf(0.1, hypot(dx, dy))
			LatLon(at.latitude + (dx / long * aside + random.nextGaussian() * noise) / north, at.longitude + (-dy / long * aside + random.nextGaussian() * noise) / east)
		}
	}

	private fun metresOf(route: List<RouteSegmentResult>) = route.sumOf { it.distance.toDouble() }

	/** How much of a way runs on the roads of another. */
	private fun shared(route: List<RouteSegmentResult>, other: List<RouteSegmentResult>): Double {
		val roads = other.mapTo(HashSet()) { it.getObject().getId() }
		return route.filter { it.getObject().getId() in roads }.sumOf { it.distance.toDouble() } / metresOf(route)
	}

	private fun turnsOf(route: List<RouteSegmentResult>) = route.mapNotNull { it.turnType }.filter { !it.isSkipToSpeak && it.value != TurnType.C }

	/** Each turn by its sign and the road that it leads to, and each place that is passed twice within a short while. */
	private fun told(route: List<RouteSegmentResult>): String {
		val turns = route.filter { it.turnType.let { turn -> turn != null && !turn.isSkipToSpeak && turn.value != TurnType.C } }
			.joinToString(" ") { "${it.turnType}:${it.getObject().name ?: it.getObject().getRef("", false, true) ?: "-"}(${it.distance.toInt()})" }
		val places = placesOf(route)
		val again = places.indices.filter { i -> (maxOf(0, i - 12) until i - 1).any { places[it] == places[i] } }
		return "again at ${again.map { places[it] }}; $turns"
	}

	/** The pieces of a route by the place where no roads were found any more: how far along the route each ends, and where on the line that is. */
	private fun around(route: List<RouteSegmentResult>, line: MeasuredWay, metres: Double): String {
		val told = ArrayList<String>()
		var along = 0.0
		for (road in route) {
			val step = if (road.isForwardDirection) 1 else -1
			var i = road.startPointIndex
			while (i != road.endPointIndex) {
				val from = road.getPoint(i)
				val to = road.getPoint(i + step)
				along += MapUtils.getDistance(from, to)
				if (along > metres - 120 && along < metres + 200) {
					val at = line.along(to, along, 60.0)
					told += "%.0f>%.0f %.0f off, %s %d[%d>%d]%s".format(along, at ?: -1.0, at?.let { MapUtils.getDistance(line.at(it), to) } ?: -1.0,
						road.getObject().name ?: "-", road.getObject().getId(), i, i + step, if (road.getObject().getOneway() != 0) " one way" else "")
				}
				i += step
			}
		}
		return told.joinToString("; ")
	}

	fun run(): Boolean {
		for (trip in trips) {
			val router = RoutePlannerFrontEnd().apply { setDefaultHHRoutingConfig() }
			val route = router.searchRoute(context(router), trip.from, trip.to, null)?.list.orEmpty()
			if (route.isEmpty()) {
				check(trip.name, false, "no route")
				continue
			}
			val places = placesOf(route)
			for ((how, aside, noise) in listOf(Triple("the same map", 0.0, 0.0), Triple("5 m to the side", 5.0, 1.5), Triple("12 m to the side", 12.0, 2.5))) {
				val line = MeasuredWay(beside(places, aside, noise)).outline(most = 5000)
				val began = System.nanoTime()
				val finder = RoutePlannerFrontEnd()
				val roads = RoadsAlong(finder, context(finder))
				val found = roads.find(line)
				val took = (System.nanoTime() - began) / 1_000_000
				if (found == null) {
					val way = MeasuredWay(line)
					check("${trip.name}, $how", false, "nothing, in $took ms: roads for ${roads.reached.toInt()} m of ${way.length.toInt()}, until ${way.at(roads.reached)}")
					println("  there: " + around(route, way, roads.reached))
					continue
				}
				val there = shared(route, found)
				val back = shared(found, route)
				val gaps = found.zipWithNext().count { (a, b) -> a.endPoint != b.startPoint }
				val ends = MapUtils.getDistance(found.first().startPoint, route.first().startPoint) to MapUtils.getDistance(found.last().endPoint, route.last().endPoint)
				val turns = turnsOf(found).size
				// So far off as the last one is no map: there a street beside the road is nearer to the line than the road for long stretches
				val isNear = aside < 10
				val mostOff = if (isNear) 8 + aside else 25.0
				check("${trip.name}, $how", there > (if (isNear) 0.985 else 0.93) && back > (if (isNear) 0.985 else 0.93) && gaps == 0 && ends.first < mostOff && ends.second < mostOff
						&& abs(turns - turnsOf(route).size) <= turnsOf(route).size * (if (isNear) 0.1 else 0.5) + 1,
					"%.1f of %.1f km, %.1f %% of the way and %.1f %% of what was found are shared, %d turns of %d, ends %.0f and %.0f m off, %d gaps, %d points, %d ms".format(
						metresOf(found) / 1000, metresOf(route) / 1000, there * 100, back * 100, turns, turnsOf(route).size, ends.first, ends.second, gaps, line.size, took))
				if (aside == 0.0) {
					println("  the route: " + told(route))
				}
				println("  the roads: " + told(found))
			}
		}
		paces()
		println("$right ways as wanted, $wrong not")
		return wrong == 0
	}

	/** On foot three miles an hour and by bicycle ten, a little less where it goes up, whatever there is on the way. */
	private fun paces() {
		val walks = listOf(
			Trip("Trafalgar Square to King's Cross", LatLon(51.50800, -0.12810), LatLon(51.53080, -0.12380)),
			Trip("Trafalgar Square to the British Museum", LatLon(51.50800, -0.12810), LatLon(51.51940, -0.12700)),
			Trip("Hyde Park Corner to the Natural History Museum", LatLon(51.50270, -0.15270), LatLon(51.49670, -0.17640)),
			Trip("Kentish Town to Highgate", LatLon(51.55040, -0.14060), LatLon(51.57130, -0.14910)),
			Trip("Waterloo to Greenwich", LatLon(51.50310, -0.11320), LatLon(51.48270, -0.00960)),
		)
		for (profile in listOf("pedestrian", "bicycle")) {
			for (trip in walks) {
				val router = RoutePlannerFrontEnd().apply { setDefaultHHRoutingConfig() }
				val context = context(router, profile)
				val way = router.searchRoute(context, trip.from, trip.to, null)?.list.orEmpty()
				val before = way.sumOf { it.segmentTime.toDouble() }
				Pace.of(context.router as GeneralRouter, null)?.tell(way)
				val after = way.sumOf { it.segmentTime.toDouble() }
				val metres = metresOf(way)
				val fast = metres / after * 3.6
				// Highgate is ninety metres up
				val (least, most) = if (profile == "bicycle") 12.0 to 16.2 else if ("Highgate" in trip.name) 3.5 to 4.5 else 4.2 to 4.9
				check("${trip.name}, $profile", way.isNotEmpty() && fast in least..most,
					"%.2f km, %.0f min instead of %.0f, %.1f km/h".format(metres / 1000, after / 60, before / 60, fast))
			}
		}
		val router = RoutePlannerFrontEnd()
		check("a car has none", Pace.of(context(router).router as GeneralRouter, null) == null, null)
	}
}

fun main(args: Array<String>) {
	if (!RoadsLab(File(args[0])).run()) {
		exitProcess(1)
	}
}
