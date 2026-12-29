package net.osmand.plus.mine.directions

import net.osmand.LocationsHolder
import net.osmand.binary.RouteDataObject
import net.osmand.data.LatLon
import net.osmand.router.GpxRouteApproximation
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RouteResultPreparation
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Finds the roads of the phone's maps that a line goes along: a way that a service has worked out on a map of its own becomes one of ours, with turns and names.
 * [context] is for this alone: what it has of the maps is read by readers of its own.
 */
internal class RoadsAlong(private val router: RoutePlannerFrontEnd, private val context: RoutingContext) {

	/** A road from one of its points to the one next to it, the way it is driven. */
	private class Piece(val road: RouteDataObject, val from: Int, val to: Int) {
		val start: LatLon get() = placeOf(from)
		val end: LatLon get() = placeOf(to)
		val metres: Double get() = MapUtils.getDistance(start, end)

		fun isBackFrom(other: Piece): Boolean = road.getId() == other.road.getId() && isAt(from, other, other.to) && isAt(to, other, other.from)

		fun metresTo(place: LatLon): Double = MapUtils.getOrthogonalDistance(place.latitude, place.longitude, start.latitude, start.longitude, end.latitude, end.longitude)

		private fun isAt(point: Int, other: Piece, there: Int) =
			road.getPoint31XTile(point) == other.road.getPoint31XTile(there) && road.getPoint31YTile(point) == other.road.getPoint31YTile(there)

		private fun placeOf(point: Int) = LatLon(MapUtils.get31LatitudeY(road.getPoint31YTile(point)), MapUtils.get31LongitudeX(road.getPoint31XTile(point)))
	}

	/** The roads, one after the other. Null if the maps have none for a part of the line, or if what was found is another way. */
	fun find(line: List<LatLon>): List<RouteSegmentResult>? {
		router.setUseNativeApproximation(false)
		router.setUseGeometryBasedApproximation(true)
		val places = close(line)
		val found = GpxRouteApproximation(context)
		router.searchGpxRoute(found, router.generateGpxPoints(found, LocationsHolder(places)), null, false)
		if (context.calculationProgress?.isCancelled == true) {
			return null
		}
		val way = between(withoutStubs(found.fullRoute), line.first(), line.last())
		if (way.isEmpty()) {
			return null
		}
		val roads = joined(way)
		RouteResultPreparation().prepareResult(context, roads)
		router.makeSegmentPointPrecise(context, roads.first(), line.first(), true)
		router.makeSegmentPointPrecise(context, roads.last(), line.last(), false)
		// Where no road was found the line itself stands in for one
		val missing = roads.filter { it.getObject().getId() == NO_ROAD }.sumOf { it.distance.toDouble() }
		val length = roads.sumOf { it.distance.toDouble() }
		val wanted = places.zipWithNext().sumOf { (a, b) -> MapUtils.getDistance(a, b) }
		return roads.takeIf { missing <= MOST_MISSING && abs(length - wanted) <= wanted * MOST_LONGER + ENDS_METRES }
	}

	/** On a long straight road a line has few points, and its roads are looked for from point to point. */
	private fun close(line: List<LatLon>): List<LatLon> {
		val places = ArrayList<LatLon>()
		for (i in line.indices) {
			if (i > 0) {
				val a = line[i - 1]
				val b = line[i]
				val steps = ceil(MapUtils.getDistance(a, b) / APART_METRES).toInt()
				for (step in 1 until steps) {
					val share = step.toDouble() / steps
					places += LatLon(a.latitude + (b.latitude - a.latitude) * share, a.longitude + (b.longitude - a.longitude) * share)
				}
			}
			places += line[i]
		}
		return places
	}

	/** Where a line runs beside its road the first metres of a side road can be as near to it, and what is found goes in there and out again. No way does. */
	private fun withoutStubs(roads: List<RouteSegmentResult>): List<Piece> {
		val way = ArrayList<Piece>()
		for (road in roads) {
			val step = if (road.isForwardDirection) 1 else -1
			var i = road.startPointIndex
			while (i != road.endPointIndex) {
				val piece = Piece(road.getObject(), i, i + step)
				if (way.isNotEmpty() && piece.isBackFrom(way.last())) {
					way.removeAt(way.lastIndex)
				} else {
					way += piece
				}
				i += step
			}
		}
		return way
	}

	/** A line begins and ends somewhere along a road: what was found before and after that is not part of the way. */
	private fun between(way: List<Piece>, start: LatLon, end: LatLon): List<Piece> {
		val first = nearest(way, start)
		val last = way.lastIndex - nearest(way.asReversed(), end)
		return if (first <= last) way.subList(first, last + 1) else emptyList()
	}

	/** Which of the first pieces of a way is the one by that place; the last of them if several are. */
	private fun nearest(way: List<Piece>, place: LatLon): Int {
		var best = 0
		var least = Double.MAX_VALUE
		var before = 0.0
		for ((i, piece) in way.withIndex()) {
			if (before > ENDS_METRES) {
				break
			}
			val metres = piece.metresTo(place)
			if (metres <= least + ALIKE_METRES) {
				best = i
				least = minOf(least, metres)
			}
			before += piece.metres
		}
		return best
	}

	private fun joined(way: List<Piece>): MutableList<RouteSegmentResult> {
		val roads = ArrayList<RouteSegmentResult>()
		var last: Piece? = null
		for (piece in way) {
			val before = last
			if (before != null && before.road === piece.road && before.to == piece.from && before.from < before.to == piece.from < piece.to) {
				roads.last().endPointIndex = piece.to
			} else {
				roads += RouteSegmentResult(piece.road, piece.from, piece.to)
			}
			last = piece
		}
		return roads
	}

	private companion object {
		const val NO_ROAD = -1L
		const val APART_METRES = 40.0
		const val MOST_MISSING = 60.0
		const val MOST_LONGER = 0.06
		const val ENDS_METRES = 80.0
		const val ALIKE_METRES = 0.5
	}
}
