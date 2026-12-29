package net.osmand.plus.mine.traffic

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The cars are held up from so many metres along a route to so many. */
class Jam(val from: Double, val to: Double, val flow: Flow)

/** How much longer than on empty roads a way takes, in the steps that have a colour. */
enum class Load { LIGHT, SOME, HEAVY }

/**
 * The traffic on a route of the phone's, all that was told of it at the time [at]: from [from] to [to] metres along its [way], which is the part on roads, and on a
 * trip what is still ahead. [seconds]: how long that takes. [delay]: how much of it goes to the traffic. [jams]: one after the other.
 */
class RouteTraffic internal constructor(val at: Long, internal val way: MeasuredWay, val from: Double, val to: Double, val seconds: Int, val delay: Int, val jams: List<Jam>,
	private val marks: List<Mark>) {

	val load: Load = loadOf(seconds, delay)

	/** Nobody gets through there. */
	val isClosed: Boolean get() = jams.any { it.flow == Flow.CLOSED }

	/** How long after its beginning one is at a place of that part. */
	internal fun secondsAt(metres: Double): Double {
		val next = marks.indexOfFirst { it.metres >= metres }
		if (next <= 0) {
			return if (next == 0) marks.first().seconds else marks.last().seconds
		}
		val a = marks[next - 1]
		val b = marks[next]
		return if (b.metres > a.metres) a.seconds + (b.seconds - a.seconds) * (metres - a.metres) / (b.metres - a.metres) else b.seconds
	}

	/**
	 * How many seconds each piece of the route takes. [begins]: how far along it each of them begins, one after the other. [whole]: how long the route is. [own]: how long each
	 * takes without this, which stays for those that nothing was told of. Of a piece that one is in the midst of all counts to go on as its rest.
	 */
	fun times(begins: DoubleArray, whole: Double, own: FloatArray): FloatArray = FloatArray(begins.size) { i ->
		val end = if (i < begins.lastIndex) begins[i + 1] else whole
		val first = max(begins[i], from)
		val last = min(end, to)
		val told = last - first
		if (told < min(LEAST_METRES, (end - begins[i]) * LEAST_SHARE) || told <= 0) own[i]
			else ((secondsAt(last) - secondsAt(first)) * (end - begins[i]) / told).toFloat()
	}

	internal companion object {
		private const val HEAVY_SECONDS = 240
		private const val HEAVY_SHARE = 0.35
		private const val SOME_SECONDS = 60
		private const val SOME_SHARE = 0.1
		/** So little of a piece says nothing about how long all of it takes. */
		private const val LEAST_METRES = 30.0
		private const val LEAST_SHARE = 0.5

		/** What to make of a way that takes so many [seconds], and so many of them for the traffic. */
		fun loadOf(seconds: Int, delay: Int): Load {
			val free = max(1, seconds - delay)
			return when {
				delay >= HEAVY_SECONDS && delay >= free * HEAVY_SHARE -> Load.HEAVY
				delay >= SOME_SECONDS && delay >= free * SOME_SHARE -> Load.SOME
				else -> Load.LIGHT
			}
		}

		/**
		 * Lays what was [told] of a way over the route that was asked about, whose [way] TomTom has on a map of its own: the same roads, a few metres to the side and a little longer
		 * or shorter. Null if it is not the same way.
		 */
		fun of(told: ToldWay, way: MeasuredWay, from: Double, to: Double, at: Long): RouteTraffic? {
			val their = MeasuredWay(told.points)
			if (their.length <= 0 || to <= from) {
				return null
			}
			val overlay = Overlay(their, way, from, to)
			if (overlay.found < LEAST_FOUND) {
				return null
			}
			// What TomTom counts and what its points say differ by the bends that are left out
			val scale = their.length / max(1.0, told.metres)
			val marks = ArrayList<Mark>()
			for (mark in told.marks) {
				val metres = overlay.ours(mark.metres * scale)
				val last = marks.lastOrNull()
				if (last != null && metres - last.metres < 1) {
					// One that stands still there for a while
					marks[marks.lastIndex] = Mark(last.metres, mark.seconds)
					if (marks.size == 1) {
						marks[0] = Mark(last.metres, 0.0)
					}
				} else {
					marks += Mark(metres, mark.seconds)
				}
			}
			if (marks.size < 2) {
				return null
			}
			marks[0] = Mark(from, 0.0)
			marks[marks.lastIndex] = Mark(to, told.seconds.toDouble())
			val jams = told.jams.map { Jam(overlay.ours(their.metres[it.from]), overlay.ours(their.metres[it.to]), it.flow) }
			return RouteTraffic(at, way, from, to, told.seconds, told.delay, apart(jams), marks)
		}

		/** One after the other: where several are at one place the worst of them counts. */
		private fun apart(jams: List<Jam>): List<Jam> {
			val edges = jams.flatMap { listOf(it.from, it.to) }.toSortedSet().toList()
			val told = ArrayList<Jam>()
			for (i in 1 until edges.size) {
				val from = edges[i - 1]
				val to = edges[i]
				val flow = jams.filter { it.from <= from && it.to >= to }.maxOfOrNull { it.flow } ?: continue
				val last = told.lastOrNull()
				if (last != null && last.flow == flow && from - last.to < 1) {
					told[told.lastIndex] = Jam(last.from, to, flow)
				} else {
					told += Jam(from, to, flow)
				}
			}
			return told.filter { it.to - it.from >= LEAST_JAM }
		}

		private const val LEAST_JAM = 8.0
		/** So much of its way has to be ours. */
		private const val LEAST_FOUND = 0.85
	}
}

/** Two lines for one way: how far along the second each place of the first is. [found]: how much of the first lies by the second. */
private class Overlay(their: MeasuredWay, our: MeasuredWay, from: Double, to: Double) {

	private val theirs = ArrayList<Double>()
	private val ours = ArrayList<Double>()
	val found: Double

	init {
		val stretch = (to - from) / their.length
		val step = max(STEP_METRES, their.length / MOST_STEPS)
		var seen = 0
		var all = 0
		theirs += 0.0
		ours += from
		var at = step
		while (at < their.length - step / 2) {
			// Where it would be if both went on alike from the last place that was found
			val about = ours.last() + (at - theirs.last()) * stretch
			val reach = REACH_METRES + abs(at - theirs.last()) * REACH_SHARE
			all++
			our.along(their.at(at), about, reach)?.takeIf { it >= ours.last() && it <= to }?.let {
				seen++
				theirs += at
				ours += it
			}
			at += step
		}
		theirs += their.length
		ours += to
		found = if (all == 0) 1.0 else seen.toDouble() / all
	}

	fun ours(metres: Double): Double {
		var next = theirs.binarySearch(metres)
		if (next >= 0) {
			return ours[next]
		}
		next = -next - 1
		if (next == 0) {
			return ours.first()
		}
		if (next == theirs.size) {
			return ours.last()
		}
		val share = (metres - theirs[next - 1]) / (theirs[next] - theirs[next - 1])
		return ours[next - 1] + (ours[next] - ours[next - 1]) * share
	}

	private companion object {
		const val STEP_METRES = 60.0
		const val MOST_STEPS = 1500.0
		const val REACH_METRES = 80.0
		const val REACH_SHARE = 0.4
	}
}
