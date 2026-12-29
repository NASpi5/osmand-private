package net.osmand.plus.mine.directions

import net.osmand.binary.RouteDataObject
import net.osmand.data.LatLon
import net.osmand.plus.mine.traffic.MeasuredWay
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RouteResultPreparation
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.max

/**
 * Finds the roads of the phone's maps that a line goes along: a way that a service has worked out on a map of its own becomes one of ours, with turns and names.
 *
 * Two maps have a road some metres apart, and where a side street or a slip road begins it is as near to the line as the road itself. So this is not about which road is the nearest
 * at each place: of all the ways through the roads beside the line it takes the one that keeps near to it with no more turns and other roads than that needs.
 *
 * [context] is for this alone: what it has of the maps is read by readers of its own.
 */
internal class RoadsAlong(private val router: RoutePlannerFrontEnd, private val context: RoutingContext) {

	/**
	 * A road from one of its points to the one next to it, the way it is driven, at the end of the best way that leads there. [along]: how far along the line that way has come.
	 * [cost]: what it costs until then, in metres, with more for each that is off the line and something for each turn.
	 */
	private class Step(val road: RouteDataObject, val from: Int, val to: Int, val before: Step?, val along: Double, val cost: Double) {
		val isForward: Boolean get() = to > from
		/** OsmAnd counts the points of a road in 11 bits. */
		val id: Long get() = (road.getId() shl 12) + (from shl 1) + if (isForward) 1 else 0
	}

	/** So far along the last line, in metres, roads were found. */
	var reached = 0.0
		private set

	/** The roads, one after the other. Null if the maps have none for a part of the line. */
	fun find(line: List<LatLon>): List<RouteSegmentResult>? {
		val way = MeasuredWay(line)
		reached = 0.0
		val last = Search(way).run() ?: return null
		val roads = joined(generateSequence(last) { it.before }.toList().asReversed())
		RouteResultPreparation().prepareResult(context, roads)
		router.makeSegmentPointPrecise(context, roads.first(), line.first(), true)
		router.makeSegmentPointPrecise(context, roads.last(), line.last(), false)
		// A line that is not quite straight is longer than its roads
		val metres = roads.sumOf { it.distance.toDouble() }
		return roads.takeIf { metres > way.length * LEAST_LONG - ENDS_METRES && metres < way.length * MOST_LONG + ENDS_METRES }
	}

	/** For the best way along the line, from its beginning to its end. */
	private inner class Search(private val line: MeasuredWay) {

		private val end = line.points.last()
		private val open = PriorityQueue<Step>(compareBy { it.cost })

		/** The last piece of the best way that was found so far. */
		private var best: Step? = null

		fun run(): Step? {
			begin()
			// How far along the line one is with each piece. A line that comes back beside itself has the same road twice
			val done = HashMap<Long, Double>()
			while (context.calculationProgress?.isCancelled != true) {
				val step = open.poll()
				val found = best
				if (step == null || found != null && step.cost >= found.cost) {
					return found
				}
				val before = done[step.id]
				if (before == null || step.along > before + AGAIN_METRES) {
					done[step.id] = step.along
					reached = max(reached, step.along)
					goOn(step)
				}
			}
			return null
		}

		/** The way can begin on each of the roads by the first point, in both directions. */
		private fun begin() {
			val start = line.points.first()
			val nearest = router.findRouteSegment(start.latitude, start.longitude, context, null) ?: return
			for (point in listOf(nearest) + nearest.others.orEmpty()) {
				val at = point.preciseLatLon
				val away = MapUtils.getDistance(at, start)
				if (away <= MeasuredWay.BESIDE_METRES) {
					val low = point.segmentStart.toInt()
					val high = point.segmentEnd.toInt()
					add(point.getRoad(), low, high, null, at, costOf(away))
					add(point.getRoad(), high, low, null, at, costOf(away))
				}
			}
		}

		private fun goOn(step: Step) {
			val at = placeOf(step.road, step.to)
			var segment = context.loadRouteSegment(step.road.getPoint31XTile(step.to), step.road.getPoint31YTile(step.to), context.config.memoryLimitation)
			while (segment != null) {
				for (next in listOf(segment, segment.initRouteSegment(!segment.isPositive))) {
					if (next != null) {
						val from = next.segmentStart.toInt()
						val to = next.segmentEnd.toInt()
						add(next.getRoad(), from, to, step, at, costOf(step, next.getRoad(), from, to))
					}
				}
				segment = segment.getNext()
			}
		}

		/** That piece of a road is one to go on with, from the place [begins] on, and the last one if the line ends beside it. */
		private fun add(road: RouteDataObject, from: Int, to: Int, before: Step?, begins: LatLon, extra: Double) {
			val oneWay = context.router.isOneWay(road)
			if (if (to > from) oneWay < 0 else oneWay > 0) {
				return
			}
			val ends = placeOf(road, to)
			step(road, from, to, before, begins, ends, extra)?.let { open += it }
			val at = between(begins, ends, MapUtils.getProjectionCoeff(end.latitude, end.longitude, begins.latitude, begins.longitude, ends.latitude, ends.longitude))
			val away = MapUtils.getDistance(at, end)
			if (away <= MeasuredWay.BESIDE_METRES && (before?.along ?: 0.0) + MapUtils.getDistance(begins, at) >= line.length - ENDS_METRES) {
				val last = step(road, from, to, before, begins, at, extra + costOf(away))
				val found = best
				if (last != null && last.along >= line.length - ENDS_METRES && (found == null || last.cost < found.cost)) {
					best = last
				}
			}
		}

		/** The piece from one place on it to another. Null if it is not beside the line, or goes back. */
		private fun step(road: RouteDataObject, from: Int, to: Int, before: Step?, begins: LatLon, ends: LatLon, extra: Double): Step? {
			val metres = MapUtils.getDistance(begins, ends)
			val parts = max(1, ceil(metres / LOOK_METRES).toInt())
			val long = metres / parts
			var along = before?.along ?: 0.0
			var cost = (before?.cost ?: 0.0) + extra
			for (part in 1..parts) {
				val spot = between(begins, ends, part.toDouble() / parts)
				val at = line.along(spot, along + long, long + REACH_METRES) ?: return null
				if (at < along - BACK_METRES) {
					return null
				}
				val off = max(0.0, MapUtils.getDistance(line.at(at), spot) - NEAR_METRES) / OFF_METRES
				// To leave out a loop of the line is no way to get on
				cost += long * (1 + off * off) + max(0.0, at - along - long) * LEFT_OUT_COST
				along = max(along, at)
			}
			return Step(road, from, to, before, along, cost)
		}
	}

	/** What it costs that the first or the last point of the line is so far from the road there. */
	private fun costOf(away: Double): Double = (away / OFF_METRES) * (away / OFF_METRES) * AWAY_COST

	/** What it costs to go on with that road: a turn by how sharp it is, and that it is another road. */
	private fun costOf(step: Step, road: RouteDataObject, from: Int, to: Int): Double {
		val turn = abs(MapUtils.degreesDiff(bearing(step.road, step.from, step.to), bearing(road, from, to))) / 180
		val isOther = road.getId() != step.road.getId() && (road.highway != step.road.highway || road.name != step.road.name)
		return turn * turn * TURN_COST + if (isOther) OTHER_COST else 0.0
	}

	private fun bearing(road: RouteDataObject, from: Int, to: Int): Double = Math.toDegrees(
		atan2((road.getPoint31XTile(to) - road.getPoint31XTile(from)).toDouble(), (road.getPoint31YTile(from) - road.getPoint31YTile(to)).toDouble()))

	private fun joined(steps: List<Step>): MutableList<RouteSegmentResult> {
		val roads = ArrayList<RouteSegmentResult>()
		var last: Step? = null
		for (step in steps) {
			val before = last
			if (before != null && before.road.getId() == step.road.getId() && before.to == step.from && before.isForward == step.isForward) {
				roads.last().endPointIndex = step.to
			} else {
				roads += RouteSegmentResult(step.road, step.from, step.to)
			}
			last = step
		}
		return roads
	}

	private fun placeOf(road: RouteDataObject, point: Int) =
		LatLon(MapUtils.get31LatitudeY(road.getPoint31YTile(point)), MapUtils.get31LongitudeX(road.getPoint31XTile(point)))

	private fun between(a: LatLon, b: LatLon, share: Double) =
		LatLon(a.latitude + (b.latitude - a.latitude) * share, a.longitude + (b.longitude - a.longitude) * share)

	private companion object {
		/** So far apart two maps have one road without it telling anything. */
		const val NEAR_METRES = 6.0
		/** So much further off a metre costs twice as much, and five times as much at twice that. */
		const val OFF_METRES = 8.0
		/** For turning round. A right angle costs a quarter of that. */
		const val TURN_COST = 120.0
		const val OTHER_COST = 25.0
		const val AWAY_COST = 25.0
		/** For each metre of the line that has no road. */
		const val LEFT_OUT_COST = 2.0
		/** A long piece of road is compared with the line at places so far apart. */
		const val LOOK_METRES = 40.0
		const val REACH_METRES = 60.0
		const val BACK_METRES = 30.0
		const val AGAIN_METRES = 40.0
		const val ENDS_METRES = 50.0
		const val LEAST_LONG = 0.85
		const val MOST_LONG = 1.06
	}
}
