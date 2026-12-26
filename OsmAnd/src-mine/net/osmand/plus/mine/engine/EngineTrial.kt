package net.osmand.plus.mine.engine

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.simulation.OsmAndLocationSimulation.LocationSimulationListener
import net.osmand.plus.simulation.SimulatedLocation
import net.osmand.plus.simulation.SimulationProvider
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A trip without leaving the room: the location goes down the route that is followed as a car in town would,
 * a fix a second, and the map goes after it. For whoever tunes how the engine's map follows a trip: at a desk
 * nothing else moves the location, and in an emulator nothing at all.
 *
 * The fixes are made here and handed out by OsmAnd's own thread for trips that are simulated, which leaves the
 * phone's real fixes aside meanwhile. A trial is asked for before the trip starts (the layers sheet), is good
 * for one trip that starts soon after, and the screen says when it begins and when it is over: a location
 * that is not the phone's must not go unnoticed.
 */
internal object EngineTrial {

	private val LOG = PlatformUtil.getLog(EngineTrial::class.java)
	private val main = Handler(Looper.getMainLooper())

	/** When a trial was asked for, in the phone's time since its start. 0: none is. */
	@Volatile
	private var armedAt = 0L

	// On the main thread
	private var driving = false
	private var listener: LocationSimulationListener? = null

	/** The next trip that starts is driven from here, if it starts within [ARMED_MILLIS]. */
	var armed: Boolean
		get() = armedAt != 0L && SystemClock.elapsedRealtime() - armedAt <= ARMED_MILLIS
		set(on) {
			armedAt = if (on) SystemClock.elapsedRealtime().coerceAtLeast(1L) else 0L
		}

	/**
	 * A trip is followed: called some times a second while its panels are on the screen. A trial that was
	 * asked for begins once the trip has its route.
	 */
	fun onTrip(app: OsmandApplication) {
		if (armedAt == 0L || driving) {
			return
		}
		if (!armed) {
			// Asked for too long ago to be meant for this trip
			armedAt = 0L
			return
		}
		val routing = app.routingHelper
		val simulation = app.locationProvider.locationSimulation
		if (!routing.isFollowingMode || !routing.isRouteCalculated || routing.isRouteBeingCalculated
			|| simulation.isRouteAnimating || simulation.isLoadingRouteLocations) {
			return
		}
		armedAt = 0L
		val fixes = fixesAlong(ArrayList(routing.route.routeLocations), System.currentTimeMillis())
		if (fixes.size < LEAST_FIXES) {
			LOG.info("Map engine: no trial drive, the route is too short for one")
			return
		}
		// One listener, for good: OsmAnd goes through its list of them on the thread that ends a drive, and
		// taking this one out from the main thread meanwhile could break that walk
		if (listener == null) {
			val heard = LocationSimulationListener { simulating ->
				if (!simulating) {
					// From the thread that hands out the fixes, at its end, or from whoever stops the trip
					main.post { over(app) }
				}
			}
			listener = heard
			simulation.addSimulationListener(heard)
		}
		// What is told of the trial is of the trial alone
		MapEngine.moves?.closeTrip()
		driving = true
		simulation.startSimulationThread(app, fixes, true, 1f)
		app.showToastMessage(R.string.mine_engine_trial_begun)
		LOG.info("Map engine: trial drive begins, ${fixes.size} fixes a second apart")
	}

	private fun over(app: OsmandApplication) {
		if (!driving) {
			return
		}
		driving = false
		MapEngine.moves?.closeTrip()
		// The last made-up fix does not stay the phone's location: the last one the phone itself knows takes
		// its place, or none, until the next real fix
		val provider = app.locationProvider
		if (!provider.locationSimulation.isRouteAnimating) {
			provider.setLocationFromSimulation(provider.getFirstTimeRunDefaultLocation(null))
		}
		app.showToastMessage(R.string.mine_engine_trial_over)
		LOG.info("Map engine: trial drive over")
	}

	/**
	 * A fix a second down a line of places, at the pace of a car in town: it sets off and stops gently, and
	 * slows down for the corners. The first fix is where the line begins, at the time [start]; each has the
	 * time, the speed and the way of travel that a phone's fix would have.
	 */
	fun fixesAlong(line: List<Location>, start: Long): ArrayList<SimulatedLocation> {
		// The line without places that come twice
		val places = ArrayList<Location>(line.size)
		for (place in line) {
			val last = places.lastOrNull()
			if (last == null || apart(last, place) > SAME_PLACE) {
				places += place
			}
		}
		val fixes = ArrayList<SimulatedLocation>()
		val count = places.size
		if (count < 2) {
			return fixes
		}
		val lengths = DoubleArray(count - 1) { apart(places[it], places[it + 1]) }
		val ways = FloatArray(count - 1) { places[it].bearingTo(places[it + 1]) }
		// The most speed at each place of the line: slow round a corner, at rest at the end, and no more
		// than lets the car brake for what comes after
		val most = DoubleArray(count) { CRUISE }
		for (at in 1 until count - 1) {
			val corner = abs(MapUtils.degreesDiff(ways[at].toDouble(), ways[at - 1].toDouble()))
			most[at] = when {
				corner > SHARP_DEGREES -> SHARP
				corner > BEND_DEGREES -> BEND
				else -> CRUISE
			}
		}
		most[count - 1] = 0.0
		for (at in count - 2 downTo 0) {
			most[at] = min(most[at], sqrt(most[at + 1] * most[at + 1] + 2 * BRAKE * lengths[at]))
		}
		var at = 0
		var along = 0.0
		var speed = 0.0
		var time = start
		fixes += fix(places[0], places[0], 0.0, ways[0], 0.0, time)
		while (fixes.size < MOST_FIXES) {
			// As fast as still lets it brake for the next place of the line, and no slower than a crawl,
			// which gets it there
			val may = sqrt(most[at + 1] * most[at + 1] + 2 * BRAKE * (lengths[at] - along))
			val next = max(min(min(speed + GAIN, may), CRUISE), CRAWL)
			var way = (speed + next) / 2
			speed = next
			while (at < count - 1 && way >= lengths[at] - along) {
				way -= lengths[at] - along
				at++
				along = 0.0
			}
			time += FIX_MILLIS
			if (at >= count - 1) {
				// The end of the line
				fixes += fix(places[count - 1], places[count - 1], 0.0, ways[count - 2], speed, time)
				break
			}
			along += way
			fixes += fix(places[at], places[at + 1], along / lengths[at], ways[at], speed, time)
		}
		return fixes
	}

	private fun apart(one: Location, other: Location) =
		MapUtils.getDistance(one.latitude, one.longitude, other.latitude, other.longitude)

	/** A fix [part] of the way from one place to the next. */
	private fun fix(from: Location, to: Location, part: Double, way: Float, speed: Double, time: Long): SimulatedLocation {
		val place = Location(SimulationProvider.SIMULATED_PROVIDER)
		place.latitude = from.latitude + (to.latitude - from.latitude) * part
		place.longitude = from.longitude + (to.longitude - from.longitude) * part
		place.bearing = way
		place.speed = speed.toFloat()
		place.accuracy = ACCURACY
		place.time = time
		return SimulatedLocation(place, SimulationProvider.SIMULATED_PROVIDER)
	}

	/** A trial that was asked for is good for a trip that starts within this time, in milliseconds. */
	private const val ARMED_MILLIS = 10 * 60_000L

	/** A route of fewer fixes than this is not worth a trial; one of more ends there. */
	private const val LEAST_FIXES = 8
	private const val MOST_FIXES = 900
	private const val FIX_MILLIS = 1000L

	/** In metres a second: on the open road, round a bend, round a corner, and the least that still gets there. */
	private const val CRUISE = 13.0
	private const val BEND = 8.0
	private const val SHARP = 4.5
	private const val CRAWL = 1.6

	/** The line turns by more than so many degrees at a bend and at a corner. */
	private const val BEND_DEGREES = 25.0
	private const val SHARP_DEGREES = 60.0

	/** Metres a second gained in a second, and lost in one. */
	private const val GAIN = 1.5
	private const val BRAKE = 1.5

	/** Places of the line closer than this are one, in metres; and how sure a fix says it is. */
	private const val SAME_PLACE = 0.5
	private const val ACCURACY = 4f
}
