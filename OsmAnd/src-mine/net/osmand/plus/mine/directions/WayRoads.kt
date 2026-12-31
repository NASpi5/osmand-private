package net.osmand.plus.mine.directions

import net.osmand.binary.RouteDataObject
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
 */
class WayRoads private constructor(private val rides: DoubleArray, /** Where a bicycle may only be pushed, in metres. */ val pushed: Double,
	/** Without a hard surface, in metres. */ val unpaved: Double, /** How many flights of them. */ val stairs: Int, val hasTolls: Boolean, val hasFerry: Boolean,
	/** Where a car that is not clean enough costs something or may not go, in metres. */ val zone: Double) {

	/** So far one goes on such roads, in metres. */
	fun metres(ride: Ride): Double = rides[ride.ordinal]

	/** The part of them of all that one rides, from 0 to 1. */
	fun share(ride: Ride): Double = rides.sum().let { if (it > 0) rides[ride.ordinal] / it else 0.0 }

	private class Sums {
		private val rides = DoubleArray(Ride.entries.size)
		private var pushed = 0.0
		private var unpaved = 0.0
		private var stairs = 0
		private var hasTolls = false
		private var hasFerry = false
		private var zone = 0.0
		private var isOnStairs = false

		fun add(stretch: RouteSegmentResult) {
			val road = Road(stretch.getObject(), stretch.isForwardDirection)
			val metres = stretch.distance.toDouble()
			val before = isOnStairs
			isOnStairs = road.highway == "steps"
			when {
				road.isFerry -> hasFerry = true
				isOnStairs -> if (!before) stairs++
				road.isPushed -> pushed += metres
				else -> rides[road.ride.ordinal] += metres
			}
			hasTolls = hasTolls || road.hasToll
			if (road.isUnpaved) {
				unpaved += metres
			}
			if (road.isInZone) {
				zone += metres
			}
		}

		fun told() = WayRoads(rides, pushed, unpaved, stairs, hasTolls, hasFerry, zone)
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
		var hasToll = false
			private set
		var isFerry = false
			private set
		var isInZone = false
			private set

		init {
			// One that is there for who goes against the traffic of a one-way street is none for the others
			val isAgainst = road.oneway.let { it == 0 || it > 0 != isForward }
			for (type in road.types ?: IntArray(0)) {
				val told = road.region.quickGetEncodingRule(type) ?: continue
				val value = told.value.orEmpty()
				when (told.tag) {
					"highway" -> highway = value.removeSuffix("_link")
					"bicycle" -> bicycle = value
					"cycleway" -> hasLane = hasLane || value in LANES || isAgainst && value in LANES_AGAINST
					"bicycle_road", "cyclestreet", "path_bicycle_designated" -> isForBicycles = isForBicycles || value != "no"
					"surface" -> surface = value
					"tracktype" -> trackType = value
					"toll" -> hasToll = value == "yes"
					"route" -> isFerry = value == "ferry"
					"low_emission_zone" -> isInZone = value != "no"
				}
			}
		}

		/** On the pavement, and where one is told to get off. */
		val isPushed get() = bicycle == "dismount" || bicycle == "no" || highway in FOR_WALKERS && bicycle.isEmpty() && !isForBicycles

		val ride get() = when {
			hasLane || isForBicycles || highway == "cycleway" -> Ride.LANE
			highway in WITHOUT_CARS -> if (bicycle == "designated") Ride.LANE else Ride.PATH
			highway in MAIN_ROADS -> Ride.MAIN_ROAD
			else -> Ride.STREET
		}

		val isUnpaved get() = if (surface.isEmpty()) highway == "track" && trackType != "grade1" else surface in SOFT
	}

	companion object {

		/** Of a way piece by piece, as the router has it. It looks at each: not on the UI thread. */
		fun of(route: List<RouteSegmentResult>): WayRoads = Sums().also { route.forEach(it::add) }.told()

		private val LANES = setOf("lane", "track", "share_busway")
		private val LANES_AGAINST = setOf("opposite_lane", "opposite_track", "opposite_share_busway")
		private val FOR_WALKERS = setOf("footway", "pedestrian")
		private val WITHOUT_CARS = setOf("footway", "pedestrian", "path", "bridleway", "track")
		private val MAIN_ROADS = setOf("motorway", "trunk", "primary", "secondary")
		private val SOFT = setOf("unpaved", "compacted", "fine_gravel", "gravel", "pebblestone", "ground", "earth", "dirt", "grass", "grass_paver", "sand", "mud", "woodchips")
	}
}
