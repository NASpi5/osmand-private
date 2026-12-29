package net.osmand.plus.mine.traffic

import net.osmand.data.LatLon
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** A way from point to point, and how far along it each of them is. */
internal class MeasuredWay(val points: List<LatLon>) {

	/** For each of the points, in metres from the first. */
	val metres = DoubleArray(points.size)

	val length: Double get() = if (metres.isEmpty()) 0.0 else metres.last()

	init {
		for (i in 1 until points.size) {
			metres[i] = metres[i - 1] + MapUtils.getDistance(points[i - 1], points[i])
		}
	}

	/** The first of the points that is not before so many metres. */
	fun next(along: Double): Int {
		var low = 0
		var high = points.size
		while (low < high) {
			val middle = (low + high) / 2
			if (metres[middle] < along) low = middle + 1 else high = middle
		}
		return minOf(low, points.lastIndex)
	}

	/** How far along the way somebody is at a place [at], on the way to its point [next]. */
	fun before(next: Int, at: LatLon): Double {
		val point = next.coerceIn(0, points.lastIndex)
		return maxOf(if (point > 0) metres[point - 1] else 0.0, metres[point] - MapUtils.getDistance(at, points[point]))
	}

	/** The place so many metres along the way. */
	fun at(along: Double): LatLon {
		val next = next(along)
		if (next == 0) {
			return points[0]
		}
		val long = metres[next] - metres[next - 1]
		val share = if (long > 0) ((along - metres[next - 1]) / long).coerceIn(0.0, 1.0) else 1.0
		val a = points[next - 1]
		val b = points[next]
		return LatLon(a.latitude + (b.latitude - a.latitude) * share, a.longitude + (b.longitude - a.longitude) * share)
	}

	/** The way from so many metres on to so many. */
	fun part(from: Double, to: Double): List<LatLon> {
		val line = ArrayList<LatLon>()
		line += at(from)
		var i = next(from)
		while (i < points.size && metres[i] < to) {
			if (metres[i] > from) {
				line += points[i]
			}
			i++
		}
		line += at(to)
		return line
	}

	/**
	 * How far along the way a [spot] beside it is, looked for no further than [reach] metres before and after [about]: a way can come by one spot twice.
	 * Null if the spot is not by the way there.
	 */
	fun along(spot: LatLon, about: Double, reach: Double): Double? {
		val north = METRES_PER_DEGREE
		val east = METRES_PER_DEGREE * cos(Math.toRadians(spot.latitude))
		var best: Double? = null
		var least = Double.MAX_VALUE
		var i = maxOf(1, next(about - reach))
		while (i < points.size && metres[i - 1] <= about + reach) {
			// All of it in metres from the spot
			val x = (points[i - 1].longitude - spot.longitude) * east
			val y = (points[i - 1].latitude - spot.latitude) * north
			val dx = (points[i].longitude - points[i - 1].longitude) * east
			val dy = (points[i].latitude - points[i - 1].latitude) * north
			val square = dx * dx + dy * dy
			val share = if (square > 0) (-(x * dx + y * dy) / square).coerceIn(0.0, 1.0) else 0.0
			val away = hypot(x + dx * share, y + dy * share)
			val at = metres[i - 1] + (metres[i] - metres[i - 1]) * share
			// Where the way comes back beside itself the place that is meant is the one where it was looked for, also if the other is a little nearer
			val off = away + abs(at - about) * STRAY
			if (away < BESIDE_METRES && off < least) {
				least = off
				best = at
			}
			i++
		}
		return best
	}

	/**
	 * The way from so many metres on with no more points than it takes: no spot of it is further off than some metres, and none of the points too far from the
	 * next one. A longer way is told more roughly, for it not to be more than [most].
	 */
	fun outline(from: Double = 0.0, to: Double = length, most: Int = MOST_POINTS): List<LatLon> {
		var rough = 1.0
		while (true) {
			val told = outline(from, to, OFF_METRES * rough, APART_METRES * rough)
			if (told.size <= most || rough > ROUGHEST) {
				return told
			}
			rough *= 2
		}
	}

	private fun outline(from: Double, to: Double, off: Double, apart: Double): List<LatLon> {
		val line = part(from, to)
		val told = arrayListOf(line.first())
		var kept = 0
		var since = 0.0
		for (j in 1 until line.size) {
			val step = MapUtils.getDistance(line[j - 1], line[j])
			// The point before this one stays if the way without it is another
			if (j - 1 > kept && (since + step > apart || (kept + 1 until j).any { isOff(line[it], line[kept], line[j], off) })) {
				told += line[j - 1]
				kept = j - 1
				since = 0.0
			}
			since += step
		}
		told += line.last()
		return told
	}

	private fun isOff(point: LatLon, from: LatLon, to: LatLon, metres: Double): Boolean =
		MapUtils.getOrthogonalDistance(point.latitude, point.longitude, from.latitude, from.longitude, to.latitude, to.longitude) > metres

	companion object {
		private const val METRES_PER_DEGREE = 111_195.0
		/** Two maps have the middle of one road so far apart. */
		const val BESIDE_METRES = 45.0
		/** So much further off a place counts for each metre that it is from where it was looked for. */
		private const val STRAY = 0.15
		private const val OFF_METRES = 3.0
		private const val APART_METRES = 250.0
		const val MOST_POINTS = 900
		private const val ROUGHEST = 64.0
	}
}
