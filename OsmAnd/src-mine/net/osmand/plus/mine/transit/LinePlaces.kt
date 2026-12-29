package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import net.osmand.util.MapUtils

/** A line on the map, and the places along it that it passes one after the other. */
internal class LinePlaces(private val line: List<LatLon>) {

	/** On the line, somewhere after that point of it. */
	class Spot(val after: Int, val place: LatLon, val metres: Double)

	/** Where it passes each of the [places]: at the first time that it comes close, for it can come by again later on. */
	fun find(places: List<LatLon>): List<Spot> {
		var from = 0
		return places.map { place ->
			var best = Spot(from, line[from], MapUtils.getDistance(line[from], place))
			for (i in from until line.lastIndex) {
				val a = line[i]
				val b = line[i + 1]
				val on = MapUtils.getProjection(place.latitude, place.longitude, a.latitude, a.longitude, b.latitude, b.longitude)
				val metres = MapUtils.getDistance(on, place)
				if (metres < best.metres) {
					best = Spot(i, on, metres)
				} else if (best.metres < CLOSE_M && metres > best.metres + AWAY_M) {
					break
				}
			}
			from = best.after
			best
		}
	}

	fun part(from: Spot, to: Spot): List<LatLon> =
		if (to.after < from.after) listOf(from.place, to.place)
		else listOf(from.place) + line.subList(from.after + 1, to.after + 1) + to.place

	private companion object {
		const val CLOSE_M = 60.0
		const val AWAY_M = 150.0
	}
}
