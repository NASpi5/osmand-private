package net.osmand.plus.mine.search

import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.router.RouteSegmentResult
import kotlin.math.cos
import kotlin.math.sqrt

/** Which third of a longer trip a place is in. */
enum class TripPart { SOON, HALFWAY, LATE }

/** The piece of a trip that a stop beside its route can change, and how many [seconds] the trip takes for it without the stop. */
class Detour(val from: Location, val to: LatLon, val seconds: Double)

/**
 * What is left of a trip's route, as a line. [speeds]: from each of the [points] to the next one, in metres per second, as the phone's router has them. [beyond]: the
 * route goes on for so many metres after the last of them.
 */
class WayAhead(val points: List<Location>, speeds: List<Double>, private val beyond: Double = 0.0) {

	/** How far each of the points is, and how long it takes to there. */
	private val travelled = DoubleArray(points.size)
	private val passed = DoubleArray(points.size)

	val metres: Double get() = travelled.last()
	val seconds: Double get() = passed.last()

	init {
		for (i in 1 until points.size) {
			val step = points[i - 1].distanceTo(points[i]).toDouble()
			travelled[i] = travelled[i - 1] + step
			passed[i] = passed[i - 1] + step / speeds[i - 1]
		}
	}

	/** Where the way is nearest to that spot: how far ahead, and how far from there. */
	fun nearest(at: LatLon): Pair<Double, Double> {
		var least = Double.MAX_VALUE
		var ahead = 0.0
		for (i in 1 until points.size) {
			// From one point of a route to the next the earth is flat
			val east = METRES_IN_DEGREE * cos(Math.toRadians(points[i].latitude))
			val x = (points[i - 1].longitude - at.longitude) * east
			val y = (points[i - 1].latitude - at.latitude) * METRES_IN_DEGREE
			val dx = (points[i].longitude - points[i - 1].longitude) * east
			val dy = (points[i].latitude - points[i - 1].latitude) * METRES_IN_DEGREE
			val square = dx * dx + dy * dy
			val share = if (square == 0.0) 0.0 else (-(x * dx + y * dy) / square).coerceIn(0.0, 1.0)
			val off = (x + dx * share).let { it * it } + (y + dy * share).let { it * it }
			if (off < least) {
				least = off
				ahead = travelled[i - 1] + (travelled[i] - travelled[i - 1]) * share
			}
		}
		return ahead to sqrt(least)
	}

	/** In which part of the trip that is. Null for a trip that is over soon: all of it is near then. */
	fun partAt(ahead: Double): TripPart? =
		if (seconds < LONG_SECONDS && beyond == 0.0) null
		else TripPart.entries[(ahead / (metres + beyond) * TripPart.entries.size).toInt().coerceIn(0, TripPart.entries.lastIndex)]

	/**
	 * What a stop at a [place] can change of the trip: the route from some minutes before it to well after it, and more of that for a place that is far off. The way on from there is another
	 * one for a while, or all the way to the end. It ends at the [stops] that the trip has already. Null where nothing of the route is left there.
	 */
	fun detour(place: LatLon, stops: List<LatLon>): Detour? {
		val (ahead, off) = nearest(place)
		val about = passed[travelled.indexOfFirst { it >= ahead }.let { if (it < 0) points.lastIndex else it }]
		val reach = off * REACH_SHARE
		val halts = stops.map { nearest(it).first }
		val begin = halts.filter { it <= ahead }.maxOrNull() ?: 0.0
		val end = halts.filter { it > ahead }.minOrNull() ?: metres
		var first = 0
		while (first < points.lastIndex && (travelled[first] < begin
				|| passed[first + 1] <= about - BEFORE_SECONDS && travelled[first + 1] <= ahead - reach)) {
			first++
		}
		var last = points.lastIndex
		while (last > first && (travelled[last] > end || passed[last - 1] >= about + AFTER_SECONDS && travelled[last - 1] >= ahead + reach)) {
			last--
		}
		if (last == first) {
			return null
		}
		// Who comes along the route does not turn round on it
		val from = if (first == 0) points[0] else Location(points[first]).apply { bearing = bearingTo(points[first + 1]) }
		return Detour(from, points[last].let { LatLon(it.latitude, it.longitude) }, passed[last] - passed[first])
	}

	companion object {
		const val METRES_IN_DEGREE = 111_195.0
		/** The last exit of a motorway is within these, as a rule. */
		private const val BEFORE_SECONDS = 15 * 60
		/** With less than that a third of the stops near the beginning of a drive across London cost some minutes too much. */
		private const val AFTER_SECONDS = 40 * 60
		/** So many times as far along the route as the place is off it. */
		private const val REACH_SHARE = 3.0
		private const val LONG_SECONDS = 30 * 60
		private const val WALKED = 1.34

		/** How fast the phone's router goes along a piece of a route, with the halts on it. In metres per second. */
		fun speedOf(piece: RouteSegmentResult?): Double = when {
			piece == null -> WALKED
			piece.segmentTime > 0 && piece.distance > 0 -> piece.distance.toDouble() / piece.segmentTime
			piece.segmentSpeed > 0 -> piece.segmentSpeed.toDouble()
			else -> WALKED
		}
	}
}
