package net.osmand.plus.mine.measure

import net.osmand.data.LatLon
import net.osmand.util.MapUtils

/** A way that somebody measures on the map, from point to point as the crow flies. Its last bit goes on to wherever the middle of the map is. */
class Measured(val points: List<LatLon> = emptyList()) {

	private val length = points.zipWithNext().sumOf { (from, to) -> MapUtils.getDistance(from, to) }

	/** From the last point to the [middle], in metres. */
	fun last(middle: LatLon): Double = points.lastOrNull()?.let { MapUtils.getDistance(it, middle) } ?: 0.0

	/** All of it. */
	fun whole(middle: LatLon): Double = length + last(middle)

	/** It turns at the [middle] of the map. The same where its last point is there already. */
	fun with(middle: LatLon): Measured = if (points.isNotEmpty() && last(middle) < LEAST_METRES) this else Measured(points + middle)

	/** Without its last point. */
	fun back(): Measured = Measured(points.dropLast(1))

	private companion object {
		const val LEAST_METRES = 0.5
	}
}
