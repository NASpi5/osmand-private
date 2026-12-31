package net.osmand.plus.mine.directions

import net.osmand.Location
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.plus.mine.search.TripPart
import net.osmand.plus.mine.search.WayAhead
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
 * Ways across London by car, told as another map would have them (a few metres to the side, not quite straight), and the roads that are found along them. Then how long a walk or a ride takes, and
 * what a stop beside the route costs.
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

	private val readers by lazy { maps.listFiles().orEmpty().filter { it.name.startsWith("Gb_") && it.name.endsWith(".obf") }
		.map { BinaryMapIndexReader(RandomAccessFile(it, "r"), it) }.toTypedArray() }

	/** [wish]: one of the router's options that is on. */
	private fun context(router: RoutePlannerFrontEnd, profile: String = "car", wish: String = ""): RoutingContext {
		val limits = RoutingConfiguration.RoutingMemoryLimits(1024, 1024)
		val config = RoutingConfiguration.getDefault().build(profile, limits, HashMap<String, String>(if (wish.isEmpty()) emptyMap() else mapOf(wish to "true")))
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
		stops()
		kinds()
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

	/** A way as the app has it: by a place on the way, and for who comes from that side. */
	private fun way(profile: String, from: LatLon, to: LatLon, by: LatLon? = null, bearing: Float? = null): List<RouteSegmentResult> {
		val router = RoutePlannerFrontEnd().apply { setDefaultHHRoutingConfig() }
		val context = context(router, profile)
		context.config.initialDirection = bearing?.let { Math.toRadians(it.toDouble()) }
		val way = router.searchRoute(context, from, to, by?.let(::listOf))?.list.orEmpty()
		Pace.of(context.router as GeneralRouter, null)?.tell(way)
		return way
	}

	private fun secondsOf(way: List<RouteSegmentResult>) = way.sumOf { it.segmentTime.toDouble() }

	private fun aheadOn(route: List<RouteSegmentResult>): WayAhead {
		val points = ArrayList<Location>()
		val speeds = ArrayList<Double>()
		fun add(at: LatLon) = points.add(Location("", at.latitude, at.longitude))
		for (road in route) {
			val step = if (road.isForwardDirection) 1 else -1
			var i = road.startPointIndex
			while (i != road.endPointIndex) {
				add(road.getPoint(i))
				speeds += WayAhead.speedOf(road)
				i += step
			}
		}
		add(route.last().endPoint)
		return WayAhead(points, speeds)
	}

	/** So many metres to the side of a route, where so much of it is behind one. */
	private fun spotBeside(way: WayAhead, share: Double, aside: Double): LatLon {
		val at = way.points.indices.first { i -> i > 0 && way.nearest(way.points[i].let { LatLon(it.latitude, it.longitude) }).first >= way.metres * share }
		return MapUtils.rhumbDestinationPoint(LatLon(way.points[at].latitude, way.points[at].longitude), aside, way.points[at - 1].bearingTo(way.points[at]) + 90.0)
	}

	/** What a stop costs is told from the piece of the route around it: by the whole of the trip it has to come out much the same. */
	private fun stops() {
		val drives = listOf(trips[0], trips[1], trips[4], trips[5])
		val walks = listOf(Trip("Trafalgar Square to King's Cross", LatLon(51.50800, -0.12810), LatLon(51.53080, -0.12380)))
		for ((profile, asides, some) in listOf(Triple("car", listOf(60.0, 400.0, 1500.0), drives), Triple("pedestrian", listOf(40.0, 300.0), walks), Triple("bicycle", listOf(40.0, 500.0), walks))) {
			for (trip in some) {
				val route = way(profile, trip.from, trip.to)
				val ahead = aheadOn(route)
				val all = secondsOf(route)
				check("${trip.name}, $profile, takes as long piece by piece", abs(ahead.seconds - all) <= all * 0.01 + 5, "%.0f s and %.0f".format(ahead.seconds, all))
				for (share in listOf(0.15, 0.5, 0.85)) {
					for (aside in asides) {
						// To the left and to the right by turns
						val spot = spotBeside(ahead, share, if (share == 0.5) -aside else aside)
						val detour = ahead.detour(spot, emptyList())
						val told = detour?.let { secondsOf(way(profile, LatLon(it.from.latitude, it.from.longitude), it.to, spot, if (it.from.hasBearing()) it.from.bearing else null)) - it.seconds }
						val meant = secondsOf(way(profile, trip.from, trip.to, spot)) - all
						check("${trip.name}, $profile, a stop after %.0f %%, %.0f m aside".format(share * 100, aside), told != null && abs(told - meant) <= maxOf(60.0, meant * 0.15),
							"%.0f s by the piece around it, of %.0f s, and %.0f by all of the trip".format(told ?: -1.0, detour?.seconds ?: -1.0, meant))
					}
				}
			}
		}
		stopsOf(aheadOn(way("car", trips[1].from, trips[1].to)))
	}

	/** What the roads of a way are like, and that by the map itself. */
	private fun kinds() {
		// By the map of the day on which this was written: lanes and paths along the Embankment and the canal, next to none up to Highgate
		val rides = mapOf(
			Trip("Westminster Bridge to the Tower", LatLon(51.50115, -0.12330), LatLon(51.50960, -0.07650)) to 0.7..1.0,
			Trip("Little Venice to Camden Lock", LatLon(51.52190, -0.18300), LatLon(51.54150, -0.14560)) to 0.6..1.0,
			Trip("Trafalgar Square to King's Cross", LatLon(51.50800, -0.12810), LatLon(51.53080, -0.12380)) to 0.1..0.6,
			Trip("Waterloo to Greenwich", LatLon(51.50310, -0.11320), LatLon(51.48270, -0.00960)) to 0.2..0.7,
			Trip("Paddington to Stratford", LatLon(51.51660, -0.17690), LatLon(51.54190, -0.00330)) to 0.25..0.7,
			Trip("Hyde Park Corner to the Natural History Museum", LatLon(51.50270, -0.15270), LatLon(51.49670, -0.17640)) to 0.4..0.9,
			Trip("Kentish Town to Highgate", LatLon(51.55040, -0.14060), LatLon(51.57130, -0.14910)) to 0.0..0.25,
		)
		val drives = trips + listOf(
			Trip("Greenwich to Poplar", LatLon(51.48270, -0.00960), LatLon(51.51060, -0.01690)),
			Trip("Woolwich to North Woolwich", LatLon(51.49160, 0.06500), LatLon(51.50050, 0.06250)),
		)
		val walks = rides.keys.take(3) + Trip("Embankment to the National Theatre", LatLon(51.50720, -0.12230), LatLon(51.50710, -0.11420))
		for ((profile, some) in listOf("bicycle" to rides.keys, "car" to drives, "pedestrian" to walks)) {
			for (trip in some) {
				for (style in if (profile == "bicycle") listOf("", "driving_style_safety", "driving_style_speed") else listOf("")) {
					val router = RoutePlannerFrontEnd().apply { setDefaultHHRoutingConfig() }
					val way = router.searchRoute(context(router, profile, style), trip.from, trip.to, null)?.list.orEmpty()
					val roads = WayRoads.of(way)
					val lanes = lanesOf(way)
					println("${trip.name}, $profile $style: %.1f km; %s; pushed %.0f m, unpaved %.0f m, stairs %d; %d pieces of lanes, %.0f m".format(metresOf(way) / 1000,
						Ride.entries.joinToString { "%s %.0f %%".format(it, roads.share(it) * 100) }, roads.pushed, roads.unpaved, roads.stairs, lanes.size, lanes.sum()))
					println("  " + tagsOf(way))
					if (profile == "bicycle") {
						check("${trip.name}: what is told in hundreds is a hundred together", Ride.entries.sumOf { roads.percent(it) } == 100, Ride.entries.map { roads.percent(it) })
						// A crossing between two of them counts as one of them here, and one of a few metres does not count
						check("${trip.name}: as far on lanes and paths by the map as in all", abs(lanes.sum() - roads.onLanesOrPaths) < metresOf(way) * 0.08 + 50, "%.0f m, %.0f m in all".format(lanes.sum(), roads.onLanesOrPaths))
						rides[trip]?.let { check("${trip.name}: so much on lanes and paths", style.isNotEmpty() || roads.shareOnLanesOrPaths in it, "%.0f %%".format(roads.shareOnLanesOrPaths * 100)) }
					}
				}
			}
		}
		doors()
		marks()
	}

	/** Neither the straight piece from a door to the nearest road is a street or a lane nor the one from the last road to where one wants to go. And parts in hundreds, made up. */
	private fun doors() {
		val all = way("bicycle", LatLon(51.50115, -0.12330), LatLon(51.50960, -0.07650))
		// Up to a stretch that is a lane or a path itself
		val last = all.indices.drop(1).last { lanesOf(all.take(it + 1)).sum() > lanesOf(all.take(it)).sum() + 50 }
		val way = all.take(last + 1)
		val from = way.first().startPoint
		val to = way.last().endPoint
		val door = LatLon(from.latitude - 0.002, from.longitude)
		val end = LatLon(to.latitude + 0.002, to.longitude)
		val roads = WayRoads.of(way)
		val there = WayRoads.of(listOf(straight(door, from)) + way + straight(to, end))
		check("the way from a door and to one is no street", Ride.entries.all { abs(there.metres(it) - roads.metres(it)) < 0.1 }, Ride.entries.map { "%.0f m, %.0f m without".format(there.metres(it), roads.metres(it)) })
		check("and no lane", abs(lanesOf(way, door, end).sum() - lanesOf(way).sum()) < 1, "%.0f m, %.0f m without".format(lanesOf(way, door, end).sum(), lanesOf(way).sum()))
		for (parts in listOf(listOf(1, 1, 1, 0), listOf(100, 2, 2, 2), listOf(5, 0, 0, 0), listOf(333, 333, 167, 167), listOf(12, 12, 12, 964), listOf(125, 125, 375, 375))) {
			val told = WayRoads(DoubleArray(parts.size) { parts[it].toDouble() }).let { made -> Ride.entries.map(made::percent) }
			check("$parts are a hundred together", told.sum() == 100 && told.zip(parts).all { (part, metres) -> abs(part - metres * 100.0 / parts.sum()) < 5 }, told)
		}
		check("nothing is ridden: no part of it", Ride.entries.all { WayRoads(DoubleArray(Ride.entries.size)).percent(it) == 0 }, "")
	}

	private fun straight(from: LatLon, to: LatLon): RouteSegmentResult = RoutePlannerFrontEnd.generateStraightLineSegment(1f, listOf(from, to))

	/** How long each of the pieces is that the map would have in green. [door], [end]: beside the roads. */
	private fun lanesOf(way: List<RouteSegmentResult>, door: LatLon? = null, end: LatLon? = null): List<Double> {
		// Point by point, as OsmAnd makes a route of it
		val points = ArrayList<LatLon>()
		val roads = ArrayList<RouteSegmentResult?>()
		for ((index, stretch) in way.withIndex()) {
			val step = if (stretch.isForwardDirection) 1 else -1
			var i = stretch.startPointIndex
			while (i != stretch.endPointIndex) {
				points += stretch.getPoint(i)
				roads += stretch
				i += step
			}
			if (index == way.lastIndex) {
				points += stretch.getPoint(i)
				roads += stretch
			}
		}
		if (door != null) {
			roads.add(0, straight(door, points.first()))
			points.add(0, door)
		}
		if (end != null) {
			// The last road has its own last point, and what leads on from there has nothing but its end
			roads += straight(points.last(), end)
			points += end
		}
		val measured = MeasuredWay(points)
		return WayRoads.lanesAlong(roads) { measured.metres[it] }.map { measured.metres[it.last] - measured.metres[it.first] }
	}

	/** What is said of one way beside the others: made up, so that each word has its turn. */
	private fun marks() {
		fun way(lanes: Int = 0, paths: Int = 0, streets: Int = 0, main: Int = 0, stairs: Int = 0) =
			WayRoads(doubleArrayOf(lanes.toDouble(), paths.toDouble(), streets.toDouble(), main.toDouble()), stairs = stairs)
		fun said(what: String, wanted: List<WayMark?>, roads: List<WayRoads?>, climbs: List<Double?> = roads.map { null }) {
			val found = marksOf(roads, climbs)
			check(what, found == wanted, found)
		}
		said("one way alone has nothing to say", listOf(null), listOf(way(lanes = 4000)))
		said("more lanes", listOf(null, WayMark.LANES), listOf(way(lanes = 1000, streets = 3000), way(lanes = 2500, streets = 1700)))
		said("paths count as well", listOf(WayMark.LANES, null), listOf(way(lanes = 1000, paths = 1500, streets = 1000), way(lanes = 1000, streets = 2500)))
		said("a few more lanes are not worth a word", listOf(null, null), listOf(way(lanes = 1000, streets = 3000), way(lanes = 1300, streets = 2700)))
		said("as long on lanes, and longer in all", listOf(null, null), listOf(way(lanes = 2000, streets = 2000), way(lanes = 2100, streets = 4000)))
		said("fewer main roads", listOf(null, WayMark.MAIN_ROADS), listOf(way(streets = 2000, main = 1800), way(streets = 3900, main = 300)))
		said("one word for each, the lanes first", listOf(WayMark.FLATTER, WayMark.LANES), listOf(way(streets = 2000, main = 1000), way(lanes = 2800, streets = 500)), listOf(20.0, 60.0))
		said("flatter", listOf(WayMark.FLATTER, null), listOf(way(streets = 3000), way(streets = 3000)), listOf(30.0, 80.0))
		said("a bridge is no hill", listOf(null, null), listOf(way(streets = 3000), way(streets = 3000)), listOf(4.0, 16.0))
		said("the heights of one are not known", listOf(null, null), listOf(way(streets = 3000), way(streets = 3000)), listOf(null, 80.0))
		said("no stairs", listOf(null, WayMark.STAIRS, WayMark.STAIRS), listOf(way(streets = 3000, stairs = 1), way(streets = 3000), way(streets = 3100)))
		said("a server has told one of them", listOf(null, null), listOf(way(lanes = 3000), null))
	}

	/** So many metres of a way are on roads with such tags, the most first. */
	private fun tagsOf(way: List<RouteSegmentResult>): String {
		val metres = HashMap<String, Double>()
		for (stretch in way) {
			val road = stretch.getObject()
			val tags = (road.types.orEmpty().map { road.region.quickGetEncodingRule(it) }.filter { it.tag in TAGS }.map { if (it.tag == "highway") it.value else "${it.tag}=${it.value}" }
				+ listOfNotNull(if (road.oneway != 0) "oneway" else null)).sorted().joinToString("+")
			metres[tags] = (metres[tags] ?: 0.0) + stretch.distance
		}
		return metres.entries.sortedByDescending { it.value }.take(9).joinToString("; ") { "%s %.0f".format(it.key, it.value) }
	}

	private fun IntArray?.orEmpty() = this ?: IntArray(0)

	private companion object {
		val TAGS = setOf("highway", "bicycle", "cycleway", "bicycle_road", "cyclestreet", "path_bicycle_designated", "surface", "tracktype", "toll", "route", "footway")
	}

	/** Where the piece of the route begins and ends. */
	private fun stopsOf(way: WayAhead) {
		val spots = listOf(0.3, 0.5, 0.7).map { spotBeside(way, it, 20.0) }
		fun along(at: LatLon) = way.nearest(at).first
		val alone = way.detour(spots[1], emptyList())!!
		val between = way.detour(spots[1], listOf(spots[0], spots[2]))!!
		check("a stop between two others changes nothing beyond them", along(LatLon(between.from.latitude, between.from.longitude)) >= along(spots[0]) - 1 && along(between.to) <= along(spots[2]) + 1
				&& between.seconds <= alone.seconds, "%.0f s, alone %.0f s".format(between.seconds, alone.seconds))
		check("a long trip has three parts", listOf(0.1, 0.5, 0.9).map { way.partAt(way.metres * it) } == if (way.seconds >= 1800) TripPart.entries else listOf(null, null, null), way.seconds)
	}
}

fun main(args: Array<String>) {
	if (!RoadsLab(File(args[0])).run()) {
		exitProcess(1)
	}
}
