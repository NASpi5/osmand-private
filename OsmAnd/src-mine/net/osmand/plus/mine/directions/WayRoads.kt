package net.osmand.plus.mine.directions

import net.osmand.binary.RouteDataObject
import net.osmand.router.RouteResultPreparation
import net.osmand.router.RouteSegmentResult

/** What a stretch of road is to somebody on a bicycle. */
enum class Ride {
	/** Made for bicycles: a lane or a track beside the cars, a path of their own, a street that is theirs. */
	LANE,
	/** Shared with who walks, and without cars. */
	PATH,
	/** Among cars, on none of the main roads. */
	STREET,
	/** Among the cars of a main road. */
	MAIN_ROAD
}

/**
 * What the roads of a way are like: what one wants to know of them before one sets off, and what tells two ways to one place apart. It is told by the tags of OpenStreetMap that the
 * phone's maps have for each road. They do not say on which side of a road its lane is: one that is there for one way only counts for both.
 *
 * [rides]: so many metres on each kind of road, as [Ride] has them. [pushed]: where a bicycle may only be pushed, and [unpaved]: without a hard surface, both in metres.
 * [stairs]: how many flights of them.
 */
class WayRoads internal constructor(private val rides: DoubleArray, val pushed: Double = 0.0, val unpaved: Double = 0.0, val stairs: Int = 0) {

	/** So far one goes on such roads, in metres. */
	fun metres(ride: Ride): Double = rides[ride.ordinal]

	/** The part of them of all that one rides, from 0 to 1. */
	fun share(ride: Ride): Double = rides.sum().let { if (it > 0) rides[ride.ordinal] / it else 0.0 }

	/** So far one rides where no car does or on a lane beside them, in metres, and the part of that. */
	val onLanesOrPaths: Double get() = metres(Ride.LANE) + metres(Ride.PATH)
	val shareOnLanesOrPaths: Double get() = share(Ride.LANE) + share(Ride.PATH)

	private val percents = inSteps()

	/** The same part to be read: in steps of five of a hundred. All of them are a hundred together, which they are not if each is rounded for itself. */
	fun percent(ride: Ride): Int = percents[ride.ordinal]
	val percentOnLanesOrPaths: Int get() = percent(Ride.LANE) + percent(Ride.PATH)

	/** Those that have lost the most by being rounded down get what is missing. */
	private fun inSteps(): IntArray {
		val whole = rides.sum()
		if (whole <= 0) {
			return IntArray(rides.size)
		}
		val exact = rides.map { it / whole * STEPS }
		val steps = IntArray(rides.size) { exact[it].toInt() }
		exact.indices.sortedByDescending { exact[it] - steps[it] }.take(STEPS - steps.sum()).forEach { steps[it]++ }
		return IntArray(rides.size) { steps[it] * 100 / STEPS }
	}

	private class Sums {
		private val rides = DoubleArray(Ride.entries.size)
		private var pushed = 0.0
		private var unpaved = 0.0
		private var stairs = 0
		private var isOnStairs = false

		fun add(stretch: RouteSegmentResult) {
			val road = Road(stretch.getObject(), stretch.isForwardDirection)
			val metres = stretch.distance.toDouble()
			val before = isOnStairs
			isOnStairs = road.highway == "steps"
			when {
				road.isFerry || road.isNone -> return
				isOnStairs -> if (!before) stairs++
				road.isPushed -> pushed += metres
				else -> rides[road.ride.ordinal] += metres
			}
			if (road.isUnpaved) {
				unpaved += metres
			}
		}

		fun told() = WayRoads(rides, pushed, unpaved, stairs)
	}

	/** One road by what the map says of it, for who goes along it that way. */
	private class Road(road: RouteDataObject, isForward: Boolean) {
		var highway = ""
			private set
		private var bicycle = ""
		private var hasLane = false
		private var isForBicycles = false
		private var surface = ""
		private var trackType = ""
		var isFerry = false
			private set

		init {
			val oneWay = road.oneway
			// One that is there for who goes against the traffic of a one-way street is none for the others
			val isAgainst = oneWay == 0 || oneWay > 0 != isForward
			for (type in road.types ?: IntArray(0)) {
				val told = road.region.quickGetEncodingRule(type) ?: continue
				val value = told.value.orEmpty()
				when (told.tag) {
					"highway" -> highway = value.removeSuffix("_link")
					"bicycle" -> bicycle = value
					// OsmAnd's maps have "opposite" for a track at one side that is there both ways, and for a one-way street that bicycles may take the other way: that is no lane
					"cycleway" -> hasLane = hasLane || value in LANES || isAgainst && value in LANES_AGAINST || oneWay == 0 && value == "opposite"
					"bicycle_road", "cyclestreet", "path_bicycle_designated" -> isForBicycles = isForBicycles || value != "no"
					"surface" -> surface = value
					"tracktype" -> trackType = value
					"route" -> isFerry = value == "ferry"
				}
			}
		}

		/** From a door to the nearest road, or from the last one to where one wants to go, OsmAnd has a straight line for one. */
		val isNone get() = highway == RouteResultPreparation.UNMATCHED_HIGHWAY_TYPE

		/** On the pavement, and where one is told to get off. */
		val isPushed get() = bicycle == "dismount" || bicycle == "no" || highway in FOR_WALKERS && bicycle.isEmpty() && !isForBicycles

		val ride get() = when {
			hasLane || isForBicycles || highway == "cycleway" -> Ride.LANE
			highway in WITHOUT_CARS -> if (bicycle == "designated") Ride.LANE else Ride.PATH
			highway in MAIN_ROADS -> Ride.MAIN_ROAD
			else -> Ride.STREET
		}

		val isUnpaved get() = if (surface.isEmpty()) highway == "track" && trackType != "grade1" else surface in SOFT

		/** One rides there, and not among cars. */
		val isFree get() = !isFerry && !isNone && !isPushed && highway != "steps" && (ride == Ride.LANE || ride == Ride.PATH)
	}

	companion object {

		/** Of a way piece by piece, as the router has it. It looks at each: not on the UI thread. */
		fun of(route: List<RouteSegmentResult>): WayRoads = Sums().also { route.forEach(it::add) }.told()

		/**
		 * Where one rides on a lane or a path, from which point of the way to which. [roads]: the road that leads on from each point. [metres]: how far along the way a point is.
		 * A crossing between two such stretches belongs to them, and one of a few metres is none.
		 */
		fun lanesAlong(roads: List<RouteSegmentResult?>, metres: (Int) -> Double): List<IntRange> {
			val lanes = ArrayList<IntRange>()
			var last: RouteSegmentResult? = null
			var isFree = false
			// The last road ends at its last point: from there it is not that one that leads on to where one wants to go
			val isBeside = roads.lastOrNull()?.let { Road(it.getObject(), it.isForwardDirection).isNone } == true
			for (i in 0 until roads.lastIndex - if (isBeside) 1 else 0) {
				val road = roads[i]
				if (road !== last) {
					last = road
					isFree = road != null && Road(road.getObject(), road.isForwardDirection).isFree
				}
				if (!isFree) {
					continue
				}
				val before = lanes.lastOrNull()
				if (before != null && metres(i) - metres(before.last) <= CROSSING_METRES) {
					lanes[lanes.lastIndex] = before.first..i + 1
				} else {
					lanes += i..i + 1
				}
			}
			return lanes.filter { metres(it.last) - metres(it.first) >= LEAST_LANE_METRES }
		}

		private const val STEPS = 20
		private const val CROSSING_METRES = 25.0
		private const val LEAST_LANE_METRES = 40.0

		/** "separate": the track is a way of its own on the map, right beside the road. */
		private val LANES = setOf("lane", "track", "share_busway", "separate")
		private val LANES_AGAINST = setOf("opposite_lane", "opposite_track", "opposite_share_busway")
		private val FOR_WALKERS = setOf("footway", "pedestrian")
		private val WITHOUT_CARS = setOf("footway", "pedestrian", "path", "bridleway", "track")
		private val MAIN_ROADS = setOf("motorway", "trunk", "primary", "secondary")
		private val SOFT = setOf("unpaved", "compacted", "fine_gravel", "gravel", "pebblestone", "ground", "earth", "dirt", "grass", "grass_paver", "sand", "mud", "woodchips")
	}
}
